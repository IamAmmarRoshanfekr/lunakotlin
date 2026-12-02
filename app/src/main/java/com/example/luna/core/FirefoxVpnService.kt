package com.luna.vpn.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.luna.vpn.data.FirefoxPrefs
import firefoxbridge.AndroidHost
import firefoxbridge.Firefoxbridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FirefoxVpnService : VpnService() {

    companion object {
        private const val TAG = "FirefoxVpnService"
        private const val CHANNEL_ID = "luna_firefox_vpn"
        private const val NOTIF_ID = 2042

        const val ACTION_START = "com.luna.vpn.FIREFOX_START"
        const val ACTION_STOP = "com.luna.vpn.FIREFOX_STOP"

        const val EXTRA_SERVER_HOST = "server_host"
        const val EXTRA_SERVER_PORT = "server_port"
        const val EXTRA_PROTOCOL = "protocol"
        const val EXTRA_FRAGMENT = "fragment"
        const val EXTRA_SMART_BYPASS = "smart_bypass"
        const val EXTRA_CLEAN_IP = "clean_ip"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _statusText = MutableStateFlow("Ready")
        val statusText: StateFlow<String> = _statusText.asStateFlow()

        fun setSmartBypassLive(enabled: Boolean) {
            try {
                Firefoxbridge.setSmartBypass(enabled)
            } catch (e: Exception) {
                Log.w(TAG, "setSmartBypass failed: ${e.message}")
            }
        }

        fun setCleanIpLive(ip: String) {
            try {
                Firefoxbridge.setCleanEdgeIP(ip.trim())
            } catch (e: Exception) {
                Log.w(TAG, "setCleanEdgeIP failed: ${e.message}")
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var lastNetworkHandle: Long = -1L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        if (action == ACTION_STOP || action.endsWith("STOP") || action.endsWith("DISCONNECT")) {
            stopVpn()
            return START_NOT_STICKY
        }

        val prefs = FirefoxPrefs(applicationContext)
        val host = intent.getStringExtra(EXTRA_SERVER_HOST)
            ?: intent.getStringExtra("host")
            ?: "p.m1.fastly-masque.net"
        val port = intent.getIntExtra(EXTRA_SERVER_PORT, intent.getIntExtra("port", 2499))
        val protocol = intent.getStringExtra(EXTRA_PROTOCOL) ?: "http2"
        val fragment = intent.getBooleanExtra(EXTRA_FRAGMENT, true)
        val smartBypass = if (intent.hasExtra(EXTRA_SMART_BYPASS)) {
            intent.getBooleanExtra(EXTRA_SMART_BYPASS, true)
        } else {
            prefs.getSmartBypass()
        }
        val cleanIp = intent.getStringExtra(EXTRA_CLEAN_IP) ?: prefs.getCleanIp()

        startForeground(NOTIF_ID, buildNotification("Connecting Firefox VPN..."))
        startVpn(host, port, protocol, fragment, smartBypass, cleanIp)
        return START_STICKY
    }

    private fun startVpn(
        serverHost: String,
        serverPort: Int,
        protocol: String,
        fragment: Boolean,
        smartBypass: Boolean,
        cleanIp: String
    ) {
        _statusText.value = "Warming 4x Fastly tunnel pool..."
        registerNetworkHandoffMonitor()

        serviceScope.launch {
            try {
                val dataDir = filesDir.absolutePath
                val androidHost = object : AndroidHost {
                    override fun protect(fd: Long): Boolean {
                        return this@FirefoxVpnService.protect(fd.toInt())
                    }

                    override fun openTun(): Long {
                        return openTunInterface().toLong()
                    }

                    override fun onStatus(msg: String?) {
                        val text = msg ?: return
                        _statusText.value = text
                        updateNotification(text)
                    }
                }

                Firefoxbridge.startFastSession(
                    dataDir,
                    serverHost,
                    serverPort.toLong(),
                    protocol,
                    fragment,
                    smartBypass,
                    cleanIp,
                    androidHost
                )
                _isRunning.value = true
            } catch (e: Exception) {
                Log.e(TAG, "Firefox VPN start failed", e)
                _statusText.value = e.message ?: "Connection failed"
                stopVpn()
            }
        }
    }

    private fun openTunInterface(): Int {
        try {
            tunInterface?.close()
        } catch (_: Exception) {}

        val builder = Builder()
            .setSession("Luna Firefox VPN")
            .setMtu(4096)
            .addAddress("10.11.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")

        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {}

        val pfd = builder.establish() ?: return -1
        tunInterface = pfd
        return pfd.fd
    }

    private fun registerNetworkHandoffMonitor() {
        unregisterNetworkHandoffMonitor()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                    try {
                        setUnderlyingNetworks(arrayOf(network))
                    } catch (_: Exception) {}
                }
                val handle = network.networkHandle
                if (lastNetworkHandle != -1L && lastNetworkHandle != handle && _isRunning.value) {
                    serviceScope.launch {
                        try {
                            Firefoxbridge.resetNetwork()
                        } catch (e: Exception) {
                            Log.w(TAG, "resetNetwork failed: ${e.message}")
                        }
                    }
                }
                lastNetworkHandle = handle
            }

            override fun onLost(network: Network) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                    try {
                        setUnderlyingNetworks(null)
                    } catch (_: Exception) {}
                }
            }
        }

        networkCallback = cb
        try {
            cm.registerNetworkCallback(request, cb)
        } catch (e: Exception) {
            Log.w(TAG, "registerNetworkCallback failed: ${e.message}")
        }
    }

    private fun unregisterNetworkHandoffMonitor() {
        networkCallback?.let { cb ->
            try {
                connectivityManager?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {}
        }
        networkCallback = null
        lastNetworkHandle = -1L
    }

    private fun stopVpn() {
        unregisterNetworkHandoffMonitor()
        try {
            Firefoxbridge.stopFastSession()
        } catch (_: Exception) {}
        try {
            tunInterface?.close()
        } catch (_: Exception) {}
        tunInterface = null
        _isRunning.value = false
        _statusText.value = "Disconnected"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(text: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Luna Firefox VPN",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Luna · Firefox VPN")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text))
    }
}