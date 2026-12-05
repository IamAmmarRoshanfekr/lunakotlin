package com.luna.vpn.core

import android.content.Context
import android.content.Intent
import android.net.TrafficStats as AndroidTrafficStats
import androidx.core.content.ContextCompat
import com.luna.vpn.data.FirefoxPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class FirefoxCore(private val context: Context) : VpnCore {
    override val type: VpnCoreType = VpnCoreType.FIREFOX
    override val state: StateFlow<VpnState> = FirefoxVpnService.serviceState
    override val lastError: StateFlow<String?> = FirefoxVpnService.serviceError

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _stats = MutableStateFlow(TrafficStats())
    override val stats: StateFlow<TrafficStats> = _stats

    private var statsJob: Job? = null

    init {
        scope.launch {
            state.collect { s ->
                if (s == VpnState.CONNECTED) {
                    startStatsPolling()
                } else {
                    statsJob?.cancel()
                    _stats.value = TrafficStats()
                }
            }
        }
    }

    override fun isAvailable(): Boolean = FirefoxVpnService.isNativeBridgePresent()

    override suspend fun connect(profile: VpnProfile) {
        if (!isAvailable()) {
            FirefoxVpnService.serviceError.value =
                "luna-core.aar is missing from app/libs/. Run the PowerShell build script first."
            FirefoxVpnService.serviceState.value = VpnState.ERROR
            return
        }

        val cfg = runCatching { JSONObject(profile.configContent) }.getOrElse { JSONObject() }
        val prefs = FirefoxPrefs(context)

        val serverHost = cfg.optString("host", "p.m1.fastly-masque.net").ifBlank { "p.m1.fastly-masque.net" }
        val serverPort = cfg.optInt("port", 2499).takeIf { it > 0 } ?: 2499
        val protocol = cfg.optString("protocol", "h2").ifBlank { "h2" }
        val fragment = cfg.optBoolean("fragment", true)
        val relayUrl = cfg.optString("relayUrl", "")
        val smartBypass = prefs.getSmartBypass()
        val cleanIp = prefs.getCleanIp()

        FirefoxVpnService.serviceError.value = null
        val intent = Intent(context, FirefoxVpnService::class.java).apply {
            action = FirefoxVpnService.ACTION_CONNECT
            putExtra(FirefoxVpnService.EXTRA_SERVER_HOST, serverHost)
            putExtra(FirefoxVpnService.EXTRA_SERVER_PORT, serverPort)
            putExtra(FirefoxVpnService.EXTRA_PROTOCOL, protocol)
            putExtra(FirefoxVpnService.EXTRA_FRAGMENT, fragment)
            putExtra(FirefoxVpnService.EXTRA_RELAY_URL, relayUrl)
            putExtra(FirefoxVpnService.EXTRA_SMART_BYPASS, smartBypass)
            putExtra(FirefoxVpnService.EXTRA_CLEAN_IP, cleanIp)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override suspend fun disconnect() {
        if (!isAvailable() || state.value == VpnState.DISCONNECTED || state.value == VpnState.ERROR) {
            FirefoxVpnService.serviceError.value = null
            FirefoxVpnService.serviceState.value = VpnState.DISCONNECTED
            return
        }
        val intent = Intent(context, FirefoxVpnService::class.java).apply {
            action = FirefoxVpnService.ACTION_DISCONNECT
        }
        context.startService(intent)
    }

    private fun startStatsPolling() {
        statsJob?.cancel()
        val baseRx = AndroidTrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        val baseTx = AndroidTrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        statsJob = scope.launch {
            while (isActive && state.value == VpnState.CONNECTED) {
                val rx = (AndroidTrafficStats.getTotalRxBytes() - baseRx).coerceAtLeast(0L)
                val tx = (AndroidTrafficStats.getTotalTxBytes() - baseTx).coerceAtLeast(0L)
                _stats.value = TrafficStats(rxBytes = rx, txBytes = tx)
                delay(1000L)
            }
        }
    }
}