package com.luna.vpn.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.CancellationSignal
import android.system.Os
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.lang.reflect.Proxy
import java.net.Inet6Address
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import android.os.ParcelFileDescriptor

data class LanternLiveServer(
    val tag: String,
    val type: String,
    val location: String,
    val pingMs: Int = -1
)

class LanternVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.luna.vpn.LANTERN_CONNECT"
        const val ACTION_DISCONNECT = "com.luna.vpn.LANTERN_DISCONNECT"
        const val EXTRA_CONFIG = "extra_config"
        const val EXTRA_SMART_ROUTING = "extra_smart_routing"

        private const val CHANNEL_ID = "luna_vpn_channel"
        private const val NOTIFICATION_ID = 1002

        val serviceState = MutableStateFlow(VpnState.DISCONNECTED)
        val serviceError = MutableStateFlow<String?>(null)
        val activeServerName = MutableStateFlow<String?>(null)

        @Volatile
        var currentSmartRouting: Boolean = true

        fun isNativeBridgePresent(): Boolean = runCatching {
            Class.forName(
                "lanternbridge.Lanternbridge",
                false,
                LanternVpnService::class.java.classLoader
            )
            true
        }.getOrDefault(false)

        fun hasRadianceCore(): Boolean = runCatching {
            val cls = Class.forName(
                "lanternbridge.Lanternbridge",
                false,
                LanternVpnService::class.java.classLoader
            )
            cls.getMethod("getServers", String::class.java)
            true
        }.getOrDefault(false)

        fun prewarm(configDir: String, smartRouting: Boolean) {
            if (!hasRadianceCore()) return
            runCatching {
                val cls = Class.forName("lanternbridge.Lanternbridge")
                val tz = TimeZone.getDefault().id.ifBlank { "Asia/Tehran" }
                val locale = Locale.getDefault().toLanguageTag().ifBlank { "fa-IR" }
                cls.getMethod(
                    "prewarm",
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    Boolean::class.javaPrimitiveType
                ).invoke(null, configDir, tz, locale, smartRouting)
            }
        }

        fun setSmartRoutingLive(configDir: String, enabled: Boolean) {
            currentSmartRouting = enabled
            if (!hasRadianceCore()) return
            runCatching {
                val cls = Class.forName("lanternbridge.Lanternbridge")
                cls.getMethod(
                    "setSmartRouting",
                    String::class.java,
                    Boolean::class.javaPrimitiveType
                ).invoke(null, configDir, enabled)
            }
        }

        fun fetchAvailableServers(configDir: String): List<LanternLiveServer> {
            return parseServersJson {
                val cls = Class.forName("lanternbridge.Lanternbridge")
                cls.getMethod("getServers", String::class.java).invoke(null, configDir) as? String
            }
        }

        fun benchmarkServers(configDir: String): List<LanternLiveServer> {
            return parseServersJson {
                val cls = Class.forName("lanternbridge.Lanternbridge")
                cls.getMethod("benchmarkServers", String::class.java).invoke(null, configDir) as? String
            }
        }

        fun refreshActiveServerName(): String? {
            if (!hasRadianceCore()) return null
            val name = runCatching {
                val cls = Class.forName("lanternbridge.Lanternbridge")
                (cls.getMethod("getActiveServer").invoke(null) as? String)?.takeIf { it.isNotBlank() }
            }.getOrNull()
            activeServerName.value = name
            return name
        }

        private fun parseServersJson(loader: () -> String?): List<LanternLiveServer> {
            if (!hasRadianceCore()) return emptyList()
            return try {
                val rawJson = loader() ?: "[]"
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
                                    location = obj.optString("location", tag),
                                    pingMs = obj.optInt("pingMs", -1)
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
    private val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectJob: kotlinx.coroutines.Job? = null
    private val bridgeRunning = AtomicBoolean(false)
    private val isStopping = AtomicBoolean(false)
    private var tunInterface: ParcelFileDescriptor? = null

    @Synchronized
    private fun closeTunInterface() {
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    @Volatile
    private var activePhysicalNetwork: Network? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val config = intent.getStringExtra(EXTRA_CONFIG).orEmpty()
                val smartRouting = intent.getBooleanExtra(EXTRA_SMART_ROUTING, currentSmartRouting)
                currentSmartRouting = smartRouting
                startLanternTunnel(config, smartRouting)
            }
            ACTION_DISCONNECT -> {
                stopLanternTunnel(keepError = false)
            }
        }
        return START_NOT_STICKY
    }

    private fun inspectNetwork(network: Network?): PhysicalNetInfo {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = network?.let { cm?.getNetworkCapabilities(it) }
        val link = network?.let { cm?.getLinkProperties(it) }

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
            network = network,
            ifaceName = ifaceName,
            ifaceIndex = ifaceIndex,
            addrsCsv = addrsCsv,
            dnsCsv = dnsCsv,
            isCellular = isCellular,
            isMetered = isMetered,
            hasGlobalIpv6 = hasGlobalIpv6
        )
    }

    private fun findBestPhysicalNetwork(): Network? {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return null
        val active = cm.activeNetwork
        val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
        if (active != null && activeCaps != null &&
            activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        ) {
            return active
        }
        return cm.allNetworks.firstOrNull { net ->
            val c = cm.getNetworkCapabilities(net)
            c != null &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } ?: active
    }

    private fun startNetworkMonitor() {
        stopNetworkMonitor()
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handlePhysicalNetworkChange(network)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (network == activePhysicalNetwork || activePhysicalNetwork == null) {
                    handlePhysicalNetworkChange(network)
                }
            }

            override fun onLost(network: Network) {
                if (network == activePhysicalNetwork) {
                    val fallback = findBestPhysicalNetwork()
                    handlePhysicalNetworkChange(fallback)
                }
            }
        }
        networkCallback = cb
        runCatching { cm.registerNetworkCallback(request, cb) }
    }

    private fun stopNetworkMonitor() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(ConnectivityManager::class.java)
        runCatching { cm?.unregisterNetworkCallback(cb) }
    }

    private fun handlePhysicalNetworkChange(network: Network?) {
        activePhysicalNetwork = network
        if (network != null) {
            runCatching { setUnderlyingNetworks(arrayOf(network)) }
        }
        if (!bridgeRunning.get()) return
        val info = inspectNetwork(network)
        scope.launch {
            runCatching {
                val cls = Class.forName("lanternbridge.Lanternbridge")
                cls.getMethod(
                    "updateNetwork",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                    String::class.java,
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType
                ).invoke(
                    null,
                    info.ifaceName,
                    info.ifaceIndex,
                    info.addrsCsv,
                    info.dnsCsv,
                    info.isCellular,
                    info.isMetered
                )
            }
        }
    }

    /** Native Android raw DNS query bound directly to physical 4G/Wi-Fi network (API 29+). */
    private fun executeRawDnsQuery(query: ByteArray): ByteArray {
        val net = activePhysicalNetwork ?: findBestPhysicalNetwork() ?: return ByteArray(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ByteArray(0)

        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<ByteArray>(ByteArray(0))
        val signal = CancellationSignal()

        try {
            DnsResolver.getInstance().rawQuery(
                net,
                query,
                DnsResolver.FLAG_NO_RETRY,
                Dispatchers.IO.asExecutor(),
                signal,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) {
                        if (answer.isNotEmpty()) {
                            resultRef.set(answer)
                        }
                        latch.countDown()
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        latch.countDown()
                    }
                }
            )
            if (!latch.await(4, TimeUnit.SECONDS)) {
                signal.cancel()
            }
        } catch (_: Throwable) {
            signal.cancel()
        }
        return resultRef.get()
    }

    /** Native Android host lookup bound directly to physical 4G/Wi-Fi network. */
    private fun executeHostLookup(domain: String): String {
        val net = activePhysicalNetwork ?: findBestPhysicalNetwork() ?: return ""
        return runCatching {
            net.getAllByName(domain)
                .mapNotNull { it.hostAddress }
                .joinToString("\n")
        }.getOrDefault("")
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

        val underlying = activePhysicalNetwork ?: net.network
        if (underlying != null) {
            runCatching { builder.setUnderlyingNetworks(arrayOf(underlying)) }
        }

        closeTunInterface()
        val pfd = builder.establish() ?: return -1
        tunInterface = pfd
        return pfd.fd
    }

    private fun startLanternTunnel(config: String, smartRouting: Boolean) {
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
        activeServerName.value = null
        serviceState.value = VpnState.CONNECTING
        startForeground(NOTIFICATION_ID, buildNotification("Connecting Lantern..."))

        scope.launch {
            try {
                if (bridgeRunning.compareAndSet(true, false)) {
                    runCatching { stopNativeBridge() }
                }

                val initialNet = findBestPhysicalNetwork()
                activePhysicalNetwork = initialNet
                val physNet = inspectNetwork(initialNet)
                startNetworkMonitor()

                val configDir = filesDir.absolutePath
                val tz = TimeZone.getDefault().id.ifBlank { "Asia/Tehran" }
                val locale = Locale.getDefault().toLanguageTag().ifBlank { "fa-IR" }
                val trimmed = config.trim().ifBlank { "auto" }
                val supportsRawDns = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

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
                        "rawDnsQuery" -> {
                            val query = (args?.getOrNull(0) as? ByteArray) ?: ByteArray(0)
                            if (query.isNotEmpty()) executeRawDnsQuery(query) else ByteArray(0)
                        }
                        "lookupHost" -> {
                            val domain = (args?.getOrNull(0) as? String).orEmpty()
                            if (domain.isNotBlank()) executeHostLookup(domain) else ""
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
                    supportsRawDns,
                    smartRouting,
                    tz,
                    locale,
                    hostProxy
                )

                bridgeRunning.set(true)
                val activeNode = refreshActiveServerName()
                serviceState.value = VpnState.CONNECTED

                withContext(Dispatchers.Main) {
                    val nm = getSystemService(NotificationManager::class.java)
                    val label = activeNode?.let { "Connected • $it" } ?: "Connected via Lantern"
                    nm.notify(NOTIFICATION_ID, buildNotification(label))
                }
            } catch (e: Throwable) {
                stopNetworkMonitor()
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

        connectJob?.cancel()
        connectJob = null

        if (!keepError) {
            serviceState.value = VpnState.DISCONNECTING
        }

        teardownScope.launch {
            try {
                stopNetworkMonitor()
                bridgeRunning.set(false)
                // Always call native stop() so TUN & Radiance close even if tapped while CONNECTING
                runCatching { stopNativeBridge() }
                closeTunInterface()
            } finally {
                activeServerName.value = null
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

    override fun onDestroy() {
        connectJob?.cancel()
        stopNetworkMonitor()
        if (bridgeRunning.compareAndSet(true, false)) {
            teardownScope.launch { runCatching { stopNativeBridge() } }
        }
        scope.cancel()
        super.onDestroy()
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

}