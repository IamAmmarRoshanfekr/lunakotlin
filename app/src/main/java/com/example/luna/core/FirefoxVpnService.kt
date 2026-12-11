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
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.luna.vpn.MainActivity
import com.luna.vpn.ui.theme.LunaLanguage
import com.luna.vpn.ui.theme.LunaUiPrefs
import com.luna.vpn.data.FirefoxPrefs
import com.luna.vpn.data.MtuPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean

data class FirefoxSessionInfo(
    val loggedIn: Boolean = false,
    val needs2FA: Boolean = false,
    val email: String = "",
    val quotaLimit: Long = 0L,
    val quotaRemaining: Long = 0L,
    val quotaUnlimited: Boolean = false
)

data class FirefoxAccountItem(
    val email: String,
    val isActive: Boolean = false,
    val quotaLimit: Long = 0L,
    val quotaRemaining: Long = 0L,
    val quotaUnlimited: Boolean = false
)

data class FirefoxServerItem(
    val code: String,
    val name: String,
    val city: String,
    val hostname: String,
    val port: Int = 2499,
    val pingMs: Int = -1
)

class FirefoxVpnService : VpnService() {

    companion object {
        private const val TAG = "FirefoxVpnService"
        private const val CHANNEL_ID = "luna_firefox_vpn"
        private const val NOTIF_ID = 2042

        const val ACTION_CONNECT = "com.luna.vpn.FIREFOX_CONNECT"
        const val ACTION_DISCONNECT = "com.luna.vpn.FIREFOX_DISCONNECT"

        const val EXTRA_SERVER_HOST = "server_host"
        const val EXTRA_SERVER_PORT = "server_port"
        const val EXTRA_PROTOCOL = "protocol"
        const val EXTRA_FRAGMENT = "fragment"
        const val EXTRA_RELAY_URL = "relay_url"
        const val EXTRA_SMART_BYPASS = "smart_bypass"
        const val EXTRA_CLEAN_IP = "clean_ip"

        val serviceState = MutableStateFlow(VpnState.DISCONNECTED)
        val serviceError = MutableStateFlow<String?>(null)
        val statusMessage = MutableStateFlow("")

        @Volatile
        private var pendingNeeds2FA = false

        @Volatile
        private var pendingLoginEmail = ""

        @Volatile
        private var pending2FAStartedAtMs = 0L

        fun clearPending2FA() {
            pendingNeeds2FA = false
            pendingLoginEmail = ""
            pending2FAStartedAtMs = 0L
        }

        fun isPending2FAValid(): Boolean {
            if (!pendingNeeds2FA || pendingLoginEmail.isBlank()) return false
            val ageMs = System.currentTimeMillis() - pending2FAStartedAtMs
            if (ageMs > 10 * 60 * 1000L) {
                clearPending2FA()
                return false
            }
            return true
        }

        private fun markPending2FA(email: String) {
            pendingLoginEmail = email.trim()
            pending2FAStartedAtMs = System.currentTimeMillis()
            pendingNeeds2FA = true
        }

        private fun bridgeClass(): Class<*>? = try {
            Class.forName("firefoxbridge.Firefoxbridge")
        } catch (_: Throwable) {
            null
        }

        fun isNativeBridgePresent(): Boolean = bridgeClass() != null

        private fun invokeBridge(names: List<String>, vararg args: Any): Any? {
            val cls = bridgeClass() ?: error("luna-core.aar (firefoxbridge) not loaded")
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
            error("Native method not found: ${names.joinToString("/")} (${args.size} args)")
        }

        fun setSmartBypassLive(enabled: Boolean) {
            runCatching { invokeBridge(listOf("setSmartBypass"), enabled) }
        }

        fun setCleanIpLive(ip: String) {
            runCatching { invokeBridge(listOf("setCleanEdgeIP"), ip.trim()) }
        }

        fun getSessionInfo(dataDir: String): FirefoxSessionInfo {
            val active2FA = isPending2FAValid()
            if (!isNativeBridgePresent()) {
                return FirefoxSessionInfo(needs2FA = active2FA, email = if (active2FA) pendingLoginEmail else "")
            }
            val parsed = try {
                val raw = invokeBridge(
                    listOf("getSessionInfoJSON", "sessionInfoJSON", "getAccountInfoJSON", "getSessionJSON", "getStatusJSON"),
                    dataDir
                ) as? String
                if (raw.isNullOrBlank()) null else JSONObject(raw)
            } catch (e: Throwable) {
                Log.w(TAG, "getSessionInfo failed: ${e.message}")
                null
            }

            if (parsed != null) {
                val loggedIn = parsed.optBoolean(
                    "loggedIn",
                    parsed.optBoolean("logged_in", parsed.optBoolean("signedIn", parsed.optBoolean("authenticated", false)))
                )
                // Only show 6-digit 2FA screen when triggered during THIS login attempt (never stale disk state)
                val needs2FA = active2FA
                val email = parsed.optString("email", "").ifBlank { if (active2FA) pendingLoginEmail else "" }
                val quotaLimit = parsed.optLong("quotaLimit", parsed.optLong("quota_limit", parsed.optLong("quotaMax", 0L)))
                val quotaRemaining = parsed.optLong("quotaRemaining", parsed.optLong("quota_remaining", parsed.optLong("quotaLeft", 0L)))
                val quotaUnlimited = parsed.optBoolean("quotaUnlimited", parsed.optBoolean("quota_unlimited", false))
                if (loggedIn || needs2FA) {
                    return FirefoxSessionInfo(
                        loggedIn = loggedIn,
                        needs2FA = needs2FA,
                        email = email,
                        quotaLimit = quotaLimit,
                        quotaRemaining = quotaRemaining,
                        quotaUnlimited = quotaUnlimited
                    )
                }
            }

            val active = getAccounts(dataDir).firstOrNull { it.isActive } ?: getAccounts(dataDir).firstOrNull()
            if (active != null && active.email.isNotBlank()) {
                return FirefoxSessionInfo(
                    loggedIn = true,
                    needs2FA = active2FA,
                    email = active.email,
                    quotaLimit = active.quotaLimit,
                    quotaRemaining = active.quotaRemaining,
                    quotaUnlimited = active.quotaUnlimited
                )
            }

            return FirefoxSessionInfo(
                loggedIn = false,
                needs2FA = active2FA,
                email = if (active2FA) pendingLoginEmail else ""
            )
        }

        fun getAccounts(dataDir: String): List<FirefoxAccountItem> {
            if (!isNativeBridgePresent()) return emptyList()
            return try {
                val raw = invokeBridge(
                    listOf("listAccountsJSON", "getAccountsJSON", "accountsJSON"),
                    dataDir
                ) as? String ?: return emptyList()
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            FirefoxAccountItem(
                                email = o.optString("email", ""),
                                isActive = o.optBoolean("isActive", o.optBoolean("active", false)),
                                quotaLimit = o.optLong("quotaLimit", o.optLong("quota_limit", o.optLong("quotaMax", 0L))),
                                quotaRemaining = o.optLong("quotaRemaining", o.optLong("quota_remaining", o.optLong("quotaLeft", 0L))),
                                quotaUnlimited = o.optBoolean("quotaUnlimited", o.optBoolean("quota_unlimited", false))
                            )
                        )
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "getAccounts failed: ${e.message}")
                emptyList()
            }
        }

        fun switchAccount(dataDir: String, email: String): Result<Unit> = runCatching {
            clearPending2FA()
            invokeBridge(listOf("switchAccount"), dataDir, email)
            Unit
        }

        fun removeAccount(dataDir: String, email: String) {
            clearPending2FA()
            runCatching { invokeBridge(listOf("removeAccount", "deleteAccount"), dataDir, email) }
        }

        fun refreshQuota(dataDir: String, relayUrl: String): Result<Unit> = runCatching {
            try {
                invokeBridge(listOf("refreshQuota", "syncQuotaJSON", "syncQuota"), dataDir, relayUrl)
            } catch (_: Throwable) {
                invokeBridge(listOf("refreshQuota", "syncQuotaJSON", "syncQuota"), dataDir)
            }
            Unit
        }

        fun login(dataDir: String, email: String, password: String, relayUrl: String): Result<String> = runCatching {
            clearPending2FA()
            val trimmedEmail = email.trim()
            val status = (invokeBridge(listOf("login", "beginLogin", "startLogin"), dataDir, trimmedEmail, password, relayUrl) as? String)
                ?: "OK"
            if (status == "NEEDS_EMAIL_2FA" || status == "NEEDS_TOTP_2FA") {
                markPending2FA(trimmedEmail)
            } else if (status == "OK") {
                clearPending2FA()
            }
            status
        }

        fun getCaptchaImage(): String = runCatching {
            (invokeBridge(listOf("getCaptchaImage", "getPendingCaptcha")) as? String) ?: ""
        }.getOrDefault("")

        fun submitCaptcha(answer: String): Result<String> = runCatching {
            val status = (invokeBridge(listOf("submitCaptcha", "solveCaptcha"), answer) as? String) ?: "OK"
            if (status == "NEEDS_EMAIL_2FA" || status == "NEEDS_TOTP_2FA") {
                markPending2FA(pendingLoginEmail.ifBlank { "account" })
            } else if (status == "OK") {
                clearPending2FA()
            }
            status
        }

        fun verifyCode(dataDir: String, code: String, relayUrl: String): Result<String> = runCatching {
            val res = try {
                invokeBridge(listOf("verifyCode", "completeVerification", "verify2FA"), dataDir, code, relayUrl)
            } catch (_: Throwable) {
                try {
                    invokeBridge(listOf("verifyCode", "completeVerification", "verify2FA"), dataDir, code)
                } catch (_: Throwable) {
                    invokeBridge(listOf("verifyCode", "completeVerification", "verify2FA"), code)
                }
            }
            val status = (res as? String) ?: "OK"
            if (status == "OK") {
                clearPending2FA()
            }
            status
        }

        fun logout(dataDir: String) {
            clearPending2FA()
            runCatching { invokeBridge(listOf("logout", "clearSession"), dataDir) }
        }

        fun fetchServers(dataDir: String, relayUrl: String): List<FirefoxServerItem> {
            if (!isNativeBridgePresent()) return emptyList()
            return try {
                val raw = try {
                    invokeBridge(listOf("fetchServersJSON", "getServersJSON", "listServersJSON"), dataDir, relayUrl)
                } catch (_: Throwable) {
                    invokeBridge(listOf("fetchServersJSON", "getServersJSON", "listServersJSON"), dataDir)
                } as? String ?: return emptyList()
                parseServers(raw)
            } catch (e: Throwable) {
                Log.w(TAG, "fetchServers failed: ${e.message}")
                emptyList()
            }
        }

        fun pingServers(dataDir: String, relayUrl: String, fragment: Boolean): List<FirefoxServerItem> {
            if (!isNativeBridgePresent()) return emptyList()
            val baseServers = fetchServers(dataDir, relayUrl)

            // 1. Prefer concurrent DoH + uTLS fast pinger from server_ping.go (bypasses Iran DNS poisoning)
            if (baseServers.isNotEmpty()) {
                val fastPings = runCatching {
                    val hostArr = JSONArray()
                    baseServers.forEach { hostArr.put(it.hostname) }
                    val raw = invokeBridge(
                        listOf("pingFirefoxServersFast"),
                        hostArr.toString(),
                        "",
                        fragment
                    ) as? String
                    if (raw.isNullOrBlank()) null else JSONArray(raw)
                }.getOrNull()

                if (fastPings != null && fastPings.length() > 0) {
                    val map = HashMap<String, Int>(fastPings.length())
                    for (i in 0 until fastPings.length()) {
                        val o = fastPings.optJSONObject(i) ?: continue
                        val host = o.optString("host", "")
                        val ok = o.optBoolean("ok", false)
                        val ms = if (ok) o.optInt("pingMs", -1) else -1
                        if (host.isNotBlank()) map[host] = ms
                    }
                    return baseServers
                        .map { srv -> srv.copy(pingMs = map[srv.hostname] ?: -1) }
                        .sortedWith(compareBy<FirefoxServerItem> { it.pingMs <= 0 }.thenBy { it.pingMs })
                }
            }

            // 2. Fallback to legacy native pingServersJSON
            return try {
                val raw = try {
                    invokeBridge(listOf("pingServersJSON", "pingServers"), dataDir, relayUrl, fragment)
                } catch (_: Throwable) {
                    invokeBridge(listOf("pingServersJSON", "pingServers"), dataDir, fragment)
                } as? String ?: return baseServers
                parseServers(raw)
            } catch (e: Throwable) {
                Log.w(TAG, "pingServers failed: ${e.message}")
                baseServers
            }
        }

        private fun parseServers(raw: String): List<FirefoxServerItem> {
            val arr = JSONArray(raw)
            return buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FirefoxServerItem(
                            code = o.optString("code", o.optString("countryCode", "")),
                            name = o.optString("name", o.optString("country", "Auto")),
                            city = o.optString("city", ""),
                            hostname = o.optString("hostname", o.optString("host", "")),
                            port = o.optInt("port", 2499).takeIf { it > 0 } ?: 2499,
                            pingMs = o.optInt("pingMs", o.optInt("ping_ms", -1))
                        )
                    )
                }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isStopping = AtomicBoolean(false)

    private var connectJob: Job? = null
    private var tunInterface: ParcelFileDescriptor? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetworkHandle: Long = -1L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_STICKY
        val action = intent.action ?: return START_STICKY
        if (action == ACTION_DISCONNECT || action.endsWith("STOP") || action.endsWith("DISCONNECT")) {
            stopVpn(keepError = false)
            return START_NOT_STICKY
        }

        val prefs = FirefoxPrefs(applicationContext)
        val host = intent.getStringExtra(EXTRA_SERVER_HOST) ?: "p.m1.fastly-masque.net"
        val port = intent.getIntExtra(EXTRA_SERVER_PORT, 2499)
        val protocol = intent.getStringExtra(EXTRA_PROTOCOL) ?: "h2"
        val fragment = intent.getBooleanExtra(EXTRA_FRAGMENT, true)
        val relayUrl = intent.getStringExtra(EXTRA_RELAY_URL) ?: ""
        val smartBypass = if (intent.hasExtra(EXTRA_SMART_BYPASS)) {
            intent.getBooleanExtra(EXTRA_SMART_BYPASS, true)
        } else {
            prefs.getSmartBypass()
        }
        val cleanIp = intent.getStringExtra(EXTRA_CLEAN_IP) ?: prefs.getCleanIp()

        startForeground(NOTIF_ID, buildNotification(linaNotifText("connecting", 0), false))
        startVpn(host, port, protocol, fragment, relayUrl, smartBypass, cleanIp)
        return START_STICKY
    }

    private fun startVpn(
        serverHost: String,
        serverPort: Int,
        protocol: String,
        fragment: Boolean,
        relayUrl: String,
        smartBypass: Boolean,
        cleanIp: String
    ) {
        connectJob?.cancel()
        serviceError.value = null
        serviceState.value = VpnState.CONNECTING
        val mtu = MtuPrefs.getFirefoxMtu(this)
        statusMessage.value = "Refreshing Firefox proxy pass (MTU $mtu)..."
        registerNetworkHandoffMonitor()

        connectJob = serviceScope.launch {
            try {
                // 1. Pre-connect Guardian pass refresh & strict 3-part JWT check (fixes HTTP 401)
                runCatching {
                    refreshQuota(filesDir.absolutePath, relayUrl)
                }
                runCatching {
                    invokeBridge(
                        listOf("ensureFreshFirefoxPass"),
                        filesDir.absolutePath,
                        relayUrl,
                        fragment
                    )
                }.onFailure { err ->
                    Log.w(TAG, "ensureFreshFirefoxPass warning: ${err.message}")
                }

                // 2. Push user's chosen MTU to Go sing-tun engine
                runCatching {
                    invokeBridge(listOf("setFastSessionMtu"), mtu.toLong())
                }

                statusMessage.value = "Warming 4x Fastly tunnel pool..."

                val hostInterface = Class.forName("firefoxbridge.AndroidHost")
                val hostProxy = Proxy.newProxyInstance(
                    hostInterface.classLoader,
                    arrayOf(hostInterface)
                ) { _, method, args ->
                    when (method.name) {
                        "protect" -> {
                            val fd = (args?.firstOrNull() as? Number)?.toInt() ?: -1
                            this@FirefoxVpnService.protect(fd)
                        }
                        "openTun" -> openTunInterface(mtu).toLong()
                        "onStatus" -> {
                            val msg = args?.firstOrNull()?.toString().orEmpty()
                            statusMessage.value = msg
                            updateNotification(msg)
                            null
                        }
                        else -> null
                    }
                }

                invokeBridge(
                    listOf("startFastSession"),
                    filesDir.absolutePath,
                    serverHost,
                    serverPort.toLong(),
                    protocol,
                    fragment,
                    smartBypass,
                    cleanIp,
                    hostProxy
                )

                serviceState.value = VpnState.CONNECTED
                VpnSessionClock.markConnected()
                updateNotification(linaNotifText("connected", mtu), true)
            } catch (e: Throwable) {
                Log.e(TAG, "Firefox VPN start failed", e)
                val cause = e.cause ?: e
                serviceError.value = cause.message ?: "Lina connection failed"
                serviceState.value = VpnState.ERROR
                stopVpn(keepError = true)
            }
        }
    }

    private fun openTunInterface(mtu: Int): Int {
        runCatching { tunInterface?.close() }
        val builder = Builder()
            .setSession("Luna Firefox VPN")
            .setMtu(mtu)
            .addAddress("10.11.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")
        runCatching { builder.addDisallowedApplication(packageName) }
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
                runCatching { setUnderlyingNetworks(arrayOf(network)) }
                val handle = network.networkHandle
                if (lastNetworkHandle != -1L && lastNetworkHandle != handle && serviceState.value == VpnState.CONNECTED) {
                    serviceScope.launch {
                        runCatching { invokeBridge(listOf("resetNetwork")) }
                    }
                }
                lastNetworkHandle = handle
            }

            override fun onLost(network: Network) {
                runCatching { setUnderlyingNetworks(null) }
            }
        }
        networkCallback = cb
        runCatching { cm.registerNetworkCallback(request, cb) }
    }

    private fun unregisterNetworkHandoffMonitor() {
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        lastNetworkHandle = -1L
    }

    private fun stopVpn(keepError: Boolean) {
        if (!isStopping.compareAndSet(false, true)) return
        connectJob?.cancel()
        connectJob = null
        if (!keepError) {
            serviceState.value = VpnState.DISCONNECTING
        }
        teardownScope.launch {
            try {
                unregisterNetworkHandoffMonitor()
                runCatching { invokeBridge(listOf("stopFastSession")) }
                runCatching { invokeBridge(listOf("stop", "stopSession")) }
                runCatching { tunInterface?.close() }
                tunInterface = null
            } finally {
                statusMessage.value = ""
                if (!keepError) {
                    serviceState.value = VpnState.DISCONNECTED
                }
                withContext(Dispatchers.Main) {
                    VpnSessionClock.clear()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                isStopping.set(false)
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep Lina VPN foreground service alive when app is swiped from Recents
    }

    override fun onRevoke() {
        stopVpn(keepError = false)
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn(keepError = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun linaNotifText(stage: String, mtu: Int): String {
        val isFa = runCatching { LunaUiPrefs.getLanguage(applicationContext) == LunaLanguage.FARSI }.getOrDefault(false)
        return when (stage) {
            "connecting" -> if (isFa) "\u062F\u0631 \u062D\u0627\u0644 \u0627\u062A\u0635\u0627\u0644 \u0628\u0647 \u0644\u06CC\u0646\u0627\u2026" else "Connecting Lina\u2026"
            else -> if (isFa) "\u0645\u062A\u0635\u0644 \u0634\u062F \u00B7 \u0644\u06CC\u0646\u0627 (MTU $mtu)" else "Connected \u00B7 Fastly Pool (MTU $mtu)"
        }
    }

    private fun buildNotification(text: String, isConnected: Boolean = false): Notification {
        val isFa = runCatching { LunaUiPrefs.getLanguage(applicationContext) == LunaLanguage.FARSI }.getOrDefault(false)
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_ID,
            if (isFa) "\u0644\u0648\u0646\u0627 \u00B7 \u0644\u06CC\u0646\u0627" else "Luna Lina VPN",
            NotificationManager.IMPORTANCE_LOW
        )
        nm?.createNotificationChannel(ch)

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_OPEN_CORE, VpnCoreType.FIREFOX.name)
        }
        val pi = PendingIntent.getActivity(
            this,
            3001,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val disconnectIntent = Intent(this, FirefoxVpnService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPi = PendingIntent.getService(
            this,
            3002,
            disconnectIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(if (isFa) "\u0644\u0648\u0646\u0627 \u00B7 \u0644\u06CC\u0646\u0627" else "Luna \u00B7 Lina")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(pi)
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

    private fun updateNotification(text: String, isConnected: Boolean = false) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text, isConnected))
    }
}