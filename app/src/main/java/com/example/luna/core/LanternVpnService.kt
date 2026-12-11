package com.luna.vpn.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.luna.vpn.MainActivity
import com.luna.vpn.ui.theme.LunaLanguage
import com.luna.vpn.ui.theme.LunaUiPrefs
import com.luna.vpn.data.MtuPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class LanternLiveServer(
    val tag: String,
    val location: String,
    val type: String = "free",
    val pingMs: Int = -1
)

class LanternVpnService : VpnService() {
    companion object {
        private const val TAG = "LanternVpnService"
        const val ACTION_CONNECT = "com.luna.vpn.LANTERN_CONNECT"
        const val ACTION_DISCONNECT = "com.luna.vpn.LANTERN_DISCONNECT"
        const val EXTRA_CONFIG = "extra_config"
        private const val CHANNEL_ID = "luna_vpn_channel"
        private const val NOTIFICATION_ID = 1002

        val serviceState = MutableStateFlow(VpnState.DISCONNECTED)
        val serviceError = MutableStateFlow<String?>(null)
        val activeServerName = MutableStateFlow<String?>(null)

        @Volatile
        var currentSmartRouting: Boolean = true

        private fun bridgeClass(): Class<*>? = try {
            Class.forName("lanternbridge.Lanternbridge")
        } catch (_: Throwable) {
            null
        }

        fun isNativeBridgePresent(): Boolean = bridgeClass() != null

        fun hasRadianceCore(): Boolean {
            val cls = bridgeClass() ?: return false
            return cls.methods.any {
                it.name.equals("startSession", ignoreCase = true) ||
                    it.name.equals("prewarm", ignoreCase = true) ||
                    it.name.equals("getServers", ignoreCase = true) ||
                    it.name.equals("benchmarkServers", ignoreCase = true) ||
                    it.name.equals("start", ignoreCase = true)
            }
        }

        private fun invokeBridge(names: List<String>, vararg args: Any): Any? {
            val cls = bridgeClass() ?: error("luna-core.aar (lanternbridge) not loaded")
            val methods = cls.methods
            for (name in names) {
                val match = methods.firstOrNull { m ->
                    m.name.equals(name, ignoreCase = true) && m.parameterTypes.size == args.size
                }
                if (match != null) {
                    val coerced = args.mapIndexed { idx, arg ->
                        val pt = match.parameterTypes[idx]
                        when {
                            (pt == Long::class.javaPrimitiveType || pt == Long::class.java) && arg is Int -> arg.toLong()
                            (pt == Int::class.javaPrimitiveType || pt == Int::class.java) && arg is Long -> arg.toInt()
                            else -> arg
                        }
                    }.toTypedArray()
                    return try {
                        match.invoke(null, *coerced)
                    } catch (ite: InvocationTargetException) {
                        throw (ite.targetException ?: ite)
                    }
                }
            }
            error("Lantern method not found: ${names.joinToString("/")} (${args.size} args)")
        }

        fun prewarm(configDir: String, smartRouting: Boolean) {
            currentSmartRouting = smartRouting
            if (!isNativeBridgePresent()) return
            val tz = TimeZone.getDefault().id
            val loc = Locale.getDefault().toLanguageTag()
            runCatching {
                invokeBridge(listOf("prewarm"), configDir, tz, loc, smartRouting)
            }.onFailure {
                runCatching { invokeBridge(listOf("prewarm", "bootstrap", "initRadiance"), configDir, smartRouting) }
                    .onFailure { runCatching { invokeBridge(listOf("prewarm", "bootstrap", "initRadiance"), configDir) } }
            }
        }

        fun setSmartRoutingLive(configDir: String, enabled: Boolean) {
            currentSmartRouting = enabled
            if (!isNativeBridgePresent()) return
            runCatching {
                invokeBridge(listOf("setSmartRouting", "setIranSmartRouting"), configDir, enabled)
            }.onFailure {
                runCatching { invokeBridge(listOf("setSmartRouting", "setIranSmartRouting"), enabled) }
            }
        }

        fun fetchAvailableServers(configDir: String): List<LanternLiveServer> {
            if (!isNativeBridgePresent()) return emptyList()
            return try {
                val raw = invokeBridge(
                    listOf("getServers", "fetchAvailableServersJSON", "fetchServersJSON", "listServersJSON", "getServersJSON"),
                    configDir
                ) as? String ?: return emptyList()
                parseServers(raw)
            } catch (e: Throwable) {
                Log.w(TAG, "fetchAvailableServers failed: ${e.message}")
                emptyList()
            }
        }

        fun benchmarkServers(configDir: String): List<LanternLiveServer> {
            if (!isNativeBridgePresent()) return emptyList()
            val st = serviceState.value
            if (st == VpnState.CONNECTED || st == VpnState.CONNECTING || st == VpnState.DISCONNECTING) {
                Log.i(TAG, "benchmarkServers skipped while VPN state is $st")
                return emptyList()
            }
            val tested = try {
                val raw = invokeBridge(
                    listOf("benchmarkServers", "benchmarkServersJSON", "pingServersJSON", "testServersJSON"),
                    configDir
                ) as? String
                if (raw.isNullOrBlank()) emptyList() else parseServers(raw)
            } catch (e: Throwable) {
                Log.w(TAG, "benchmarkServers native failed: ${e.message}")
                emptyList()
            }

            return tested.sortedWith(compareBy<LanternLiveServer> { it.pingMs <= 0 }.thenBy { it.pingMs })
        }

        private fun parseServers(raw: String): List<LanternLiveServer> {
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val tag = o.optString("tag", o.optString("id", o.optString("name", "")))
                    if (tag.isBlank()) continue
                    add(
                        LanternLiveServer(
                            tag = tag,
                            location = o.optString("location", o.optString("country", tag)),
                            type = o.optString("type", o.optString("protocol", "free")),
                            pingMs = o.optInt("pingMs", o.optInt("ping_ms", o.optInt("latencyMs", -1)))
                        )
                    )
                }
            }
        }
    }

    private data class NetSnapshot(
        val network: Network?,
        val ifaceName: String,
        val ifaceIndex: Int,
        val ifaceAddrs: String,
        val ifaceDns: String,
        val isCellular: Boolean,
        val isMetered: Boolean
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dnsExecutor = Executors.newCachedThreadPool()
    private var tunInterface: ParcelFileDescriptor? = null
    @Volatile
    private var underlyingNetwork: Network? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_STICKY
        when (intent.action) {
            ACTION_CONNECT -> {
                val config = intent.getStringExtra(EXTRA_CONFIG).orEmpty()
                startLanternTunnel(config)
                return START_STICKY
            }
            ACTION_DISCONNECT -> {
                stopLanternTunnel()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep Crystal VPN foreground service alive when app is swiped from Recents
    }

    private fun readNetSnapshot(cm: ConnectivityManager, net: Network? = cm.activeNetwork): NetSnapshot {
        val lp: LinkProperties? = net?.let { cm.getLinkProperties(it) }
        val caps: NetworkCapabilities? = net?.let { cm.getNetworkCapabilities(it) }
        val ifaceName = lp?.interfaceName.orEmpty().ifBlank { "wlan0" }
        val ifaceIndex = runCatching { NetworkInterface.getByName(ifaceName)?.index ?: 1 }.getOrDefault(1)
        val ifaceAddrs = lp?.linkAddresses
            ?.mapNotNull { la ->
                val ip = la.address.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                "$ip/${la.prefixLength}"
            }
            ?.joinToString(",")
            .orEmpty()
        val ifaceDns = lp?.dnsServers
            ?.mapNotNull { it.hostAddress?.substringBefore('%') }
            ?.joinToString(",")
            .orEmpty()
            .ifBlank { "1.1.1.1,8.8.8.8" }
        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val isMetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false || cm.isActiveNetworkMetered
        return NetSnapshot(net, ifaceName, ifaceIndex, ifaceAddrs, ifaceDns, isCellular, isMetered)
    }

    private fun registerDefaultNetworkMonitor(cm: ConnectivityManager) {
        unregisterDefaultNetworkMonitor(cm)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) return
                underlyingNetwork = network
                runCatching { setUnderlyingNetworks(arrayOf(network)) }
                val snap = readNetSnapshot(cm, network)
                runCatching {
                    invokeBridge(
                        listOf("updateNetwork"),
                        snap.ifaceName,
                        snap.ifaceIndex,
                        snap.ifaceAddrs,
                        snap.ifaceDns,
                        snap.isCellular,
                        snap.isMetered
                    )
                }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                val caps = cm.getNetworkCapabilities(network)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) return
                underlyingNetwork = network
                val snap = readNetSnapshot(cm, network)
                runCatching {
                    invokeBridge(
                        listOf("updateNetwork"),
                        snap.ifaceName,
                        snap.ifaceIndex,
                        snap.ifaceAddrs,
                        snap.ifaceDns,
                        snap.isCellular,
                        snap.isMetered
                    )
                }
            }
        }
        networkCallback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
    }

    private fun unregisterDefaultNetworkMonitor(cm: ConnectivityManager) {
        networkCallback?.let { cb ->
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
    }

    private fun startLanternTunnel(config: String) {
        startForeground(NOTIFICATION_ID, buildNotification(crystalNotifText("starting", 0), false))
        if (!isNativeBridgePresent()) {
            serviceError.value = "Lantern core binary (luna-core.aar) is not in app/libs/ yet."
            serviceState.value = VpnState.ERROR
            VpnSessionClock.clear()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        serviceError.value = null
        serviceState.value = VpnState.CONNECTING
        val userMtu = MtuPrefs.getLanternMtu(this)
        startForeground(NOTIFICATION_ID, buildNotification(crystalNotifText("connecting", userMtu), false))

        scope.launch {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val snap = readNetSnapshot(cm)
                underlyingNetwork = snap.network
                snap.network?.let { runCatching { setUnderlyingNetworks(arrayOf(it)) } }

                val supportsRawDns = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                val timeZone = TimeZone.getDefault().id
                val locale = Locale.getDefault().toLanguageTag()
                val configDir = filesDir.absolutePath

                val hostInterface = Class.forName("lanternbridge.AndroidHost")
                val hostProxy = Proxy.newProxyInstance(
                    hostInterface.classLoader,
                    arrayOf(hostInterface)
                ) { proxy, method, args ->
                    when (method.name) {
                        "protect" -> {
                            val fd = (args?.getOrNull(0) as? Number)?.toInt() ?: -1
                            if (fd >= 0) protect(fd) else false
                        }
                        "openTun" -> {
                            val reqMtu = (args?.getOrNull(0) as? Number)?.toInt() ?: 9000
                            val addr4Csv = (args?.getOrNull(1) as? String).orEmpty()
                            val addr6Csv = (args?.getOrNull(2) as? String).orEmpty()
                            val dnsCsv = (args?.getOrNull(3) as? String).orEmpty()
                            val route4Csv = (args?.getOrNull(4) as? String).orEmpty()
                            val route6Csv = (args?.getOrNull(5) as? String).orEmpty()
                            val effectiveMtu = MtuPrefs.clamp(userMtu.takeIf { it > 0 } ?: reqMtu).coerceAtMost(reqMtu.coerceAtLeast(1280))
                            openLanternTun(effectiveMtu, addr4Csv, addr6Csv, dnsCsv, route4Csv, route6Csv)
                        }
                        "rawDnsQuery" -> {
                            val query = args?.getOrNull(0) as? ByteArray ?: ByteArray(0)
                            executeRawDnsQuery(query, snap.ifaceDns)
                        }
                        "lookupHost" -> {
                            val domain = (args?.getOrNull(0) as? String).orEmpty()
                            resolveHostViaNetwork(domain)
                        }
                        "toString" -> "LanternAndroidHost"
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === args?.getOrNull(0)
                        else -> null
                    }
                }

                registerDefaultNetworkMonitor(cm)

                invokeBridge(
                    listOf("startSession"),
                    configDir,
                    config,
                    snap.ifaceName,
                    snap.ifaceIndex,
                    snap.ifaceAddrs,
                    snap.ifaceDns,
                    snap.isCellular,
                    snap.isMetered,
                    supportsRawDns,
                    currentSmartRouting,
                    timeZone,
                    locale,
                    hostProxy
                )

                activeServerName.value = runCatching {
                    (invokeBridge(listOf("getActiveServer", "activeServer")) as? String)?.takeIf { it.isNotBlank() }
                }.getOrNull() ?: config.removePrefix("tag=").removePrefix("country=").ifBlank { "Auto" }

                serviceState.value = VpnState.CONNECTED
                val nm = getSystemService(NotificationManager::class.java)
                VpnSessionClock.markConnected()
                nm.notify(NOTIFICATION_ID, buildNotification(crystalNotifText("connected", userMtu), true))
            } catch (e: Throwable) {
                val cause = e.cause ?: e
                Log.e(TAG, "Lantern start failed", cause)
                serviceError.value = formatFriendlyError(cause.message)
                serviceState.value = VpnState.ERROR
                stopLanternTunnel(keepError = true)
            }
        }
    }

    private fun formatFriendlyError(raw: String?): String {
        val msg = raw.orEmpty().trim()
        val low = msg.lowercase()
        return when {
            msg.isBlank() -> "Crystal failed to connect. Tap Retry."
            "already connected" in low -> "Already connected. Tap Disconnect first."
            "tunnel is currently" in low -> "Tunnel is busy. Wait a moment and tap Retry."
            "no outbounds" in low || "no servers" in low -> "No servers loaded yet. Tap Refresh or retry."
            "timeout" in low || "deadline exceeded" in low -> "Connection timed out. Try another server or retry."
            "unreachable" in low || "no active network" in low || "no route" in low -> "No internet connection detected."
            "dns" in low || "lookup" in low -> "DNS lookup failed. Check your connection and retry."
            else -> {
                val cleaned = msg
                    .substringBefore("|")
                    .replace(Regex("""time="[^"]*"\s*"""), "")
                    .replace(Regex("""level=\w+\s*"""), "")
                    .replace(Regex("""pkg=\S+\s*"""), "")
                    .replace(Regex("""source\.\w+=\S+\s*"""), "")
                    .replace("msg=", "")
                    .replace("\"", "")
                    .trim()
                if (cleaned.length > 95) cleaned.take(92) + "..." else cleaned.ifBlank { "Connection failed. Tap Retry." }
            }
        }
    }

    private fun openLanternTun(
        mtu: Int,
        addr4Csv: String,
        addr6Csv: String,
        dnsCsv: String,
        route4Csv: String,
        route6Csv: String
    ): Int {
        try {
            tunInterface?.close()
        } catch (_: Throwable) {
        }
        tunInterface = null

        val builder = Builder()
            .setSession("Luna Lantern")
            .setMtu(mtu)
            .addDisallowedApplication(packageName)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        underlyingNetwork?.let { net ->
            runCatching { builder.setUnderlyingNetworks(arrayOf(net)) }
        }

        val addrs4 = addr4Csv.split(",").map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf("10.10.1.1/30") }
        addrs4.forEach { cidr ->
            val parts = cidr.split("/")
            val ip = parts.getOrNull(0)?.trim().orEmpty()
            val prefix = parts.getOrNull(1)?.toIntOrNull() ?: 30
            if (ip.isNotBlank()) {
                runCatching { builder.addAddress(ip, prefix) }
            }
        }

        val addrs6 = addr6Csv.split(",").map { it.trim() }.filter { it.isNotBlank() }
        addrs6.forEach { cidr ->
            val parts = cidr.split("/")
            val ip = parts.getOrNull(0)?.trim().orEmpty()
            val prefix = parts.getOrNull(1)?.toIntOrNull() ?: 126
            if (ip.isNotBlank()) {
                runCatching { builder.addAddress(ip, prefix) }
            }
        }

        val routes4 = route4Csv.split(",").map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf("0.0.0.0/0") }
        routes4.forEach { cidr ->
            val parts = cidr.split("/")
            val ip = parts.getOrNull(0)?.trim().orEmpty()
            val prefix = parts.getOrNull(1)?.toIntOrNull() ?: 0
            if (ip.isNotBlank()) {
                runCatching { builder.addRoute(ip, prefix) }
            }
        }

        if (addrs6.isNotEmpty()) {
            val routes6 = route6Csv.split(",").map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf("::/0") }
            routes6.forEach { cidr ->
                val parts = cidr.split("/")
                val ip = parts.getOrNull(0)?.trim().orEmpty()
                val prefix = parts.getOrNull(1)?.toIntOrNull() ?: 0
                if (ip.isNotBlank()) {
                    runCatching { builder.addRoute(ip, prefix) }
                }
            }
        }

        val dnsServers = dnsCsv.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("10.10.1.2") }
        dnsServers.forEach { dns ->
            runCatching { builder.addDnsServer(dns) }
        }

        val pfd = builder.establish() ?: return -1
        tunInterface = pfd
        return pfd.fd
    }
    private fun executeRawDnsQuery(query: ByteArray, fallbackDnsCsv: String): ByteArray {
        if (query.isEmpty()) return ByteArray(0)

        // 1. Native Android DnsResolver.rawQuery on underlying network (API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val net = underlyingNetwork
            if (net != null) {
                val ansRef = AtomicReference<ByteArray?>(null)
                val latch = CountDownLatch(1)
                val cancelSignal = CancellationSignal()
                try {
                    DnsResolver.getInstance().rawQuery(
                        net,
                        query,
                        DnsResolver.FLAG_EMPTY,
                        dnsExecutor,
                        cancelSignal,
                        object : DnsResolver.Callback<ByteArray> {
                            override fun onAnswer(answer: ByteArray, rcode: Int) {
                                ansRef.set(answer)
                                latch.countDown()
                            }

                            override fun onError(error: DnsResolver.DnsException) {
                                latch.countDown()
                            }
                        }
                    )
                    if (!latch.await(3500, TimeUnit.MILLISECONDS)) {
                        cancelSignal.cancel()
                    }
                    val ans = ansRef.get()
                    if (ans != null && ans.isNotEmpty()) {
                        return ans
                    }
                } catch (_: Throwable) {
                    cancelSignal.cancel()
                }
            }
        }

        // 2. Fallback: protected UDP DNS query
        val candidates = buildList {
            fallbackDnsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() && !it.contains(":") }.forEach { add(it) }
            add("1.1.1.1")
            add("8.8.8.8")
        }.distinct()

        for (dnsHost in candidates) {
            val respBytes = runCatching {
                DatagramSocket().use { sock ->
                    protect(sock)
                    sock.soTimeout = 2500
                    val dst = InetAddress.getByName(dnsHost)
                    sock.send(DatagramPacket(query, query.size, dst, 53))
                    val buf = ByteArray(4096)
                    val resp = DatagramPacket(buf, buf.size)
                    sock.receive(resp)
                    buf.copyOf(resp.length)
                }
            }.getOrNull()
            if (respBytes != null && respBytes.isNotEmpty()) {
                return respBytes
            }
        }
        return ByteArray(0)
    }

    private fun resolveHostViaNetwork(domain: String): String {
        if (domain.isBlank()) return ""
        return runCatching {
            val net = underlyingNetwork
            val addrs = net?.getAllByName(domain) ?: InetAddress.getAllByName(domain)
            // sing-box libbox.ExchangeContext.Success expects newline-separated IPs
            addrs.mapNotNull { it.hostAddress?.substringBefore('%') }
                .filter { !it.startsWith("10.10.34.") }
                .joinToString("\n")
        }.getOrDefault("")
    }

    private fun stopLanternTunnel(keepError: Boolean = false) {
        if (!keepError) {
            serviceState.value = VpnState.DISCONNECTING
        }
        scope.launch {
            runCatching {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                unregisterDefaultNetworkMonitor(cm)
            }
            try {
                if (isNativeBridgePresent()) {
                    runCatching { invokeBridge(listOf("stop")) }
                }
            } catch (_: Throwable) {
            }
            try {
                tunInterface?.close()
            } catch (_: Throwable) {
            }
            tunInterface = null
            underlyingNetwork = null
            activeServerName.value = null
            if (!keepError) {
                if (!keepError) serviceState.value = VpnState.DISCONNECTED
            }
            VpnSessionClock.clear()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun crystalNotifText(stage: String, mtu: Int): String {
        val isFa = runCatching { LunaUiPrefs.getLanguage(applicationContext) == LunaLanguage.FARSI }.getOrDefault(false)
        return when (stage) {
            "starting" -> if (isFa) "\u062F\u0631 \u062D\u0627\u0644 \u0631\u0627\u0647\u200C\u0627\u0646\u062F\u0627\u0632\u06CC \u06A9\u0631\u06CC\u0633\u062A\u0627\u0644\u2026" else "Starting Crystal\u2026"
            "connecting" -> if (isFa) "\u062F\u0631 \u062D\u0627\u0644 \u0627\u062A\u0635\u0627\u0644 \u0628\u0647 \u06A9\u0631\u06CC\u0633\u062A\u0627\u0644 (MTU $mtu)\u2026" else "Connecting Crystal (MTU $mtu)\u2026"
            else -> if (isFa) "\u0645\u062A\u0635\u0644 \u0634\u062F \u00B7 \u06A9\u0631\u06CC\u0633\u062A\u0627\u0644 (MTU $mtu)" else "Connected via Crystal (MTU $mtu)"
        }
    }

    private fun buildNotification(text: String, isConnected: Boolean = false): Notification {
        val isFa = runCatching { LunaUiPrefs.getLanguage(applicationContext) == LunaLanguage.FARSI }.getOrDefault(false)
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            if (isFa) "\u0633\u0631\u0648\u06CC\u0633 \u0648\u06CC\u200C\u067E\u06CC\u200C\u0627\u0646 \u0644\u0648\u0646\u0627" else "Luna VPN Service",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_CORE, VpnCoreType.LANTERN.name)
        }
        val contentPi = PendingIntent.getActivity(
            this,
            2001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(this, LanternVpnService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPi = PendingIntent.getService(
            this,
            2002,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(if (isFa) "\u0644\u0648\u0646\u0627 \u00B7 \u06A9\u0631\u06CC\u0633\u062A\u0627\u0644" else "Luna \u00B7 Crystal")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(contentPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                if (isFa) "\u0642\u0637\u0639 \u0627\u062A\u0635\u0627\u0644" else "Disconnect",
                disconnectPi
            )

        if (isConnected) {
            builder.setWhen(VpnSessionClock.connectedWallClockMs())
                .setShowWhen(true)
                .setUsesChronometer(true)
        }
        return builder.build()
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            unregisterDefaultNetworkMonitor(cm)
        }
        try {
            tunInterface?.close()
        } catch (_: Throwable) {
        }
        tunInterface = null
        dnsExecutor.shutdownNow()
        scope.cancel()
    }
}