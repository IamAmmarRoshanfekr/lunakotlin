package com.luna.vpn.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.system.Os
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.lang.reflect.Proxy
import java.net.Inet6Address
import java.util.Locale
import java.util.TimeZone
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

    private data class PhysicalNetInfo(
        val network: Network?,
        val ifaceName: String,
        val ifaceIndex: Int,
        val addrsCsv: String,
        val dnsCsv: String,
        val isCellular: Boolean,
        val isMetered: Boolean,
        val hasGlobalIpv6: Boolean
    )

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

    private fun readPhysicalNetwork(): PhysicalNetInfo {
        val cm = getSystemService(ConnectivityManager::class.java)
        val active = cm?.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        val link = active?.let { cm.getLinkProperties(it) }

        val ifaceName = link?.interfaceName.orEmpty()
        val ifaceIndex = if (ifaceName.isNotEmpty()) {
            runCatching { Os.if_nametoindex(ifaceName) }.getOrDefault(0)
        } else 0

        val addrsCsv = link?.linkAddresses
            ?.mapNotNull { la -> la.address.hostAddress?.let { "$it/${la.prefixLength}" } }
            ?.joinToString(",")
            .orEmpty()

        val dnsCsv = link?.dnsServers
            ?.mapNotNull { it.hostAddress }
            ?.joinToString(",")
            .orEmpty()

        val hasGlobalIpv6 = link?.linkAddresses?.any { la ->
            val addr = la.address
            addr is Inet6Address && !addr.isLinkLocalAddress && !addr.isLoopbackAddress
        } == true

        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val isMetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false

        return PhysicalNetInfo(
            network = active,
            ifaceName = ifaceName,
            ifaceIndex = ifaceIndex,
            addrsCsv = addrsCsv,
            dnsCsv = dnsCsv,
            isCellular = isCellular,
            isMetered = isMetered,
            hasGlobalIpv6 = hasGlobalIpv6
        )
    }

    private fun establishAndroidTun(net: PhysicalNetInfo, mtu: Int, dns: String): Int {
        val builder = Builder()
            .setSession("Luna Lantern")
            .setMtu(if (mtu > 0) mtu else 9000)
            .addAddress("10.10.1.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(dns.ifBlank { "10.10.1.2" })

        if (net.hasGlobalIpv6) {
            builder.addAddress("fdfe:dcba:9876::1", 126)
            builder.addRoute("::", 0)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        if (net.network != null) {
            runCatching { builder.setUnderlyingNetworks(arrayOf(net.network)) }
        }

        val pfd = builder.establish() ?: return -1
        return pfd.detachFd()
    }

    private fun startLanternTunnel(config: String) {
        startForeground(NOTIFICATION_ID, buildNotification("Starting Lantern..."))

        if (!hasRadianceCore()) {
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
            try {
                if (bridgeRunning.compareAndSet(true, false)) {
                    runCatching { stopNativeBridge() }
                }

                // Read the real 4G/Wi-Fi interface BEFORE any VPN TUN is created
                val physNet = readPhysicalNetwork()
                val configDir = filesDir.absolutePath
                val tz = TimeZone.getDefault().id.ifBlank { "Asia/Tehran" }
                val locale = Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
                val trimmed = config.trim().ifBlank { "auto" }

                val bridgeClass = Class.forName("lanternbridge.Lanternbridge")
                val hostClass = Class.forName("lanternbridge.AndroidHost")

                val hostProxy = Proxy.newProxyInstance(
                    hostClass.classLoader,
                    arrayOf(hostClass)
                ) { _, method, args ->
                    when (method.name) {
                        "protect" -> {
                            val fd = (args?.getOrNull(0) as? Int) ?: -1
                            if (fd >= 0) this@LanternVpnService.protect(fd) else false
                        }
                        "openTun" -> {
                            val mtu = (args?.getOrNull(0) as? Int) ?: 9000
                            val dns = (args?.getOrNull(1) as? String) ?: "10.10.1.2"
                            establishAndroidTun(physNet, mtu, dns)
                        }
                        else -> null
                    }
                }

                val startSession = bridgeClass.getMethod(
                    "startSession",
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    Int::class.javaPrimitiveType,
                    String::class.java,
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    String::class.java,
                    String::class.java,
                    hostClass
                )

                startSession.invoke(
                    null,
                    configDir,
                    trimmed,
                    physNet.ifaceName,
                    physNet.ifaceIndex,
                    physNet.addrsCsv,
                    physNet.dnsCsv,
                    physNet.isCellular,
                    physNet.isMetered,
                    tz,
                    locale,
                    hostProxy
                )

                bridgeRunning.set(true)
                serviceState.value = VpnState.CONNECTED

                withContext(Dispatchers.Main) {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(NOTIFICATION_ID, buildNotification("Connected via Lantern"))
                }
            } catch (e: Throwable) {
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