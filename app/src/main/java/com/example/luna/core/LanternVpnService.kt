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
import java.util.concurrent.atomic.AtomicBoolean

class LanternVpnService : VpnService() {

    companion object {
        fun fetchAvailableServers(configDir: String): List<Pair<String, String>> {
            if (!isNativeBridgePresent()) return emptyList()
            return try {
                val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
                val method = bridgeClass.getMethod("getServers", String::class.java)
                val rawJson = method.invoke(null, configDir) as? String ?: "[]"
                val arr = org.json.JSONArray(rawJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(obj.getString("tag") to obj.optString("location", obj.getString("tag")))
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
        const val ACTION_CONNECT = "com.luna.vpn.LANTERN_CONNECT"
        const val ACTION_DISCONNECT = "com.luna.vpn.LANTERN_DISCONNECT"
        const val EXTRA_CONFIG = "extra_config"

        private const val CHANNEL_ID = "luna_vpn_channel"
        private const val NOTIFICATION_ID = 1002

        val serviceState = MutableStateFlow(VpnState.DISCONNECTED)
        val serviceError = MutableStateFlow<String?>(null)

        fun isNativeBridgePresent(): Boolean {
            return try {
                Class.forName("lanternbridge.Lanternbridge")
                true
            } catch (_: ClassNotFoundException) {
                false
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
            serviceError.value =
                "Lantern core binary (lantern-core.aar) is not in app/libs/ yet."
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
                // Stop any previous Go bridge session before opening a new TUN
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

                // CRITICAL: detachFd() hands ownership to Go/tun2socks so Android fdsan
                // does NOT kill the app with SIGABRT when Go closes the FD on stop().
                detachedFd = pfd.detachFd()
                val configDir = filesDir.absolutePath

                val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
                val startMethod = bridgeClass.getMethod(
                    "start",
                    Long::class.javaPrimitiveType,
                    String::class.java,
                    String::class.java
                )
                startMethod.invoke(null, detachedFd.toLong(), configDir, config)

                handedToGo = true
                bridgeRunning.set(true)
                serviceState.value = VpnState.CONNECTED

                withContext(Dispatchers.Main) {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(NOTIFICATION_ID, buildNotification("Connected via Lantern"))
                }
            } catch (e: Exception) {
                // Only close the FD ourselves if Go never took ownership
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