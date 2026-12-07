package com.luna.vpn.core

import android.content.Context
import android.content.Intent
import android.net.TrafficStats as AndroidTrafficStats
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LanternCore(private val context: Context) : VpnCore {
    override val type: VpnCoreType = VpnCoreType.LANTERN
    override val state: StateFlow<VpnState> = LanternVpnService.serviceState
    override val lastError: StateFlow<String?> = LanternVpnService.serviceError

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

    override fun isAvailable(): Boolean = LanternVpnService.isNativeBridgePresent()

    override suspend fun connect(profile: VpnProfile) {
        if (!isAvailable()) {
            LanternVpnService.serviceError.value =
                "Lantern core binary (lantern-core.aar) is not in app/libs/ yet."
            LanternVpnService.serviceState.value = VpnState.ERROR
            return
        }
        LanternVpnService.serviceError.value = null
        LanternVpnService.serviceState.value = VpnState.CONNECTING
        val intent = Intent(context, LanternVpnService::class.java).apply {
            action = LanternVpnService.ACTION_CONNECT
            putExtra(LanternVpnService.EXTRA_CONFIG, profile.configContent)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override suspend fun disconnect() {
        if (!isAvailable() || state.value == VpnState.DISCONNECTED || state.value == VpnState.ERROR) {
            LanternVpnService.serviceError.value = null
            LanternVpnService.serviceState.value = VpnState.DISCONNECTED
            return
        }
        val intent = Intent(context, LanternVpnService::class.java).apply {
            action = LanternVpnService.ACTION_DISCONNECT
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
                delay(1000)
            }
        }
    }
}