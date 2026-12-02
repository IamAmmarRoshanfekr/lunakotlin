package com.luna.vpn.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicBoolean

data class LanternLiveServer(
    val tag: String,
    val type: String,
    val location: String
)

class LanternVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.luna.vpn.LANTERN_CONNECT"
        const val ACTION_DISCONNECT = "com.luna.vpn.LANTERN_DISCONNECT"
        const val EXTRA_CONFIG = "extra_config"

        private const val CHANNEL_ID = "luna_vpn_channel"
        private const val NOTIFICATION_ID = 1002

        val serviceState = MutableStateFlow(VpnState.DISCONNECTED)
        val serviceError = MutableStateFlow<String?>(null)

        fun isNativeBridgePresent(): Boolean {
            return try {
                Class.forName(
                    "lanternbridge.Lanternbridge",
                    false,
                    LanternVpnService::class.java.classLoader
                )
                true
            } catch (_: Throwable) {
                false
            }
        }

        fun hasRadianceCore(): Boolean {
            return try {
                val cls = Class.forName(
                    "lanternbridge.Lanternbridge",
                    false,
                    LanternVpnService::class.java.classLoader
                )
                cls.getMethod("getServers", String::class.java)
                true
            } catch (_: Throwable) {
                false
            }
        }

        fun fetchAvailableServers(configDir: String): List<LanternLiveServer> {
            if (!hasRadianceCore()) return emptyList()
            return try {
                val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
                val method = bridgeClass.getMethod("getServers", String::class.java)
                val rawJson = method.invoke(null, configDir) as? String ?: "[]"
                val arr = JSONArray(rawJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val tag = obj.optString("tag")
                        if (tag.isNotBlank()) {
                            add(
                                LanternLiveServer(
                                    tag = tag,
                                    type = obj.optString("type", "lantern"),
                                    location = obj.optString("location", tag)
                                )
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bridgeRunning = AtomicBoolean(false)
    private val isStopping = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val config = intent.getStringExtra(EXTRA_CONFIG).orEmpty()
                startLanternTunnel(config)
            }
            ACTION_DISCONNECT -> {
                stopLanternTunnel(keepError = false)
            }
        }
        return START_NOT_STICKY
    }

    private fun startLanternTunnel(config: String) {
        startForeground(NOTIFICATION_ID, buildNotification("Starting Lantern..."))

        if (!isNativeBridgePresent()) {
            serviceError.value = "lantern-core.aar is missing from app/libs/."
            serviceState.value = VpnState.ERROR
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val trimmed = config.trim()
        val isCustomExternalProxy = trimmed.startsWith("proxy=") &&
                !trimmed.endsWith("127.0.0.1:8787")

        if (!hasRadianceCore() && !isCustomExternalProxy) {
            serviceError.value =
                "lantern-core.aar does not include Radiance. Rebuild & copy lantern-core.aar into app/libs/."
            serviceState.value = VpnState.ERROR
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        isStopping.set(false)
        serviceError.value = null
        serviceState.value = VpnState.CONNECTING
        startForeground(NOTIFICATION_ID, buildNotification("Connecting Lantern..."))

        scope.launch {
            var detachedFd = -1
            var handedToGo = false
            try {
                if (bridgeRunning.compareAndSet(true, false)) {
                    runCatching { stopNativeBridge() }
                }

                val builder = Builder()
                    .setSession("Luna Lantern")
                    .setMtu(1500)
                    .addAddress("10.10.0.2", 30)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")
                    .addDisallowedApplication(packageName)

                val pfd = builder.establish()
                    ?: throw IllegalStateException("Failed to establish Android VPN TUN interface")

                detachedFd = pfd.detachFd()
                val configDir = filesDir.absolutePath

                val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
                val startMethod = bridgeClass.getMethod(
                    "start",
                    Long::class.javaPrimitiveType,
                    String::class.java,
                    String::class.java
                )
                startMethod.invoke(null, detachedFd.toLong(), configDir, trimmed.ifBlank { "auto" })

                handedToGo = true
                bridgeRunning.set(true)
                serviceState.value = VpnState.CONNECTED

                withContext(Dispatchers.Main) {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(NOTIFICATION_ID, buildNotification("Connected via Lantern"))
                }
            } catch (e: Throwable) {
                if (!handedToGo && detachedFd >= 0) {
                    runCatching { ParcelFileDescriptor.adoptFd(detachedFd).close() }
                }
                val cause = e.cause ?: e
                serviceError.value = cause.message ?: "Lantern core failed to start"
                serviceState.value = VpnState.ERROR
                stopLanternTunnel(keepError = true)
            }
        }
    }

    private fun stopNativeBridge() {
        if (!isNativeBridgePresent()) return
        val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
        bridgeClass.getMethod("stop").invoke(null)
    }

    private fun stopLanternTunnel(keepError: Boolean = false) {
        if (!isStopping.compareAndSet(false, true)) return

        if (!keepError) {
            serviceState.value = VpnState.DISCONNECTING
        }

        scope.launch {
            try {
                if (bridgeRunning.compareAndSet(true, false)) {
                    runCatching { stopNativeBridge() }
                }
            } finally {
                if (!keepError) {
                    serviceState.value = VpnState.DISCONNECTED
                }
                withContext(Dispatchers.Main) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                isStopping.set(false)
            }
        }
    }

    override fun onRevoke() {
        stopLanternTunnel(keepError = false)
        super.onRevoke()
    }

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Luna VPN Service",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Luna VPN")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        if (bridgeRunning.compareAndSet(true, false)) {
            runCatching { stopNativeBridge() }
        }
        scope.cancel()
        super.onDestroy()
    }
}