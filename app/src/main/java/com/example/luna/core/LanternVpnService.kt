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
                Class.forName("lanternbridge.Lanternbridge")
                true
            } catch (_: ClassNotFoundException) {
                false
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val config = intent.getStringExtra(EXTRA_CONFIG).orEmpty()
                startLanternTunnel(config)
            }
            ACTION_DISCONNECT -> {
                stopLanternTunnel()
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

        serviceError.value = null
        serviceState.value = VpnState.CONNECTING
        startForeground(NOTIFICATION_ID, buildNotification("Connecting Lantern..."))

        scope.launch {
            try {
                val builder = Builder()
                    .setSession("Luna Lantern")
                    .setMtu(1500)
                    .addAddress("10.10.0.2", 30)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")
                    // Crucial: exclude Luna itself so Lantern's outbound proxy sockets don't loop!
                    .addDisallowedApplication(packageName)

                val pfd = builder.establish()
                    ?: throw IllegalStateException("Failed to establish Android VPN TUN interface")

                tunInterface = pfd
                val tunFd = pfd.fd.toLong()
                val configDir = filesDir.absolutePath

                // Calls gomobile function: lanternbridge.Start(tunFd int64, configDir string, config string) error
                val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
                val startMethod = bridgeClass.getMethod(
                    "start",
                    Long::class.javaPrimitiveType,
                    String::class.java,
                    String::class.java
                )
                startMethod.invoke(null, tunFd, configDir, config)

                serviceState.value = VpnState.CONNECTED
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, buildNotification("Connected via Lantern"))
            } catch (e: Exception) {
                val cause = e.cause ?: e
                serviceError.value = cause.message ?: "Lantern core failed to start"
                serviceState.value = VpnState.ERROR
                stopLanternTunnel(keepError = true)
            }
        }
    }

    private fun stopLanternTunnel(keepError: Boolean = false) {
        if (!keepError) {
            serviceState.value = VpnState.DISCONNECTING
        }
        scope.launch {
            try {
                if (isNativeBridgePresent()) {
                    val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
                    bridgeClass.getMethod("stop").invoke(null)
                }
            } catch (_: Exception) {
            }

            try {
                tunInterface?.close()
            } catch (_: Exception) {
            }
            tunInterface = null

            if (!keepError) {
                serviceState.value = VpnState.DISCONNECTED
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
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
        scope.cancel()
        super.onDestroy()
    }
}