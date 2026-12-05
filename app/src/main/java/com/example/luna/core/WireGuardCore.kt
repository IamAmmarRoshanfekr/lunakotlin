package com.luna.vpn.core

import android.content.Context
import com.luna.vpn.data.MtuPrefs
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.StringReader

class WireGuardCore(context: Context) : VpnCore {
    override val type: VpnCoreType = VpnCoreType.WIREGUARD

    private val appContext = context.applicationContext
    private val backend = GoBackend(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(VpnState.DISCONNECTED)
    override val state: StateFlow<VpnState> = _state

    private val _stats = MutableStateFlow(TrafficStats())
    override val stats: StateFlow<TrafficStats> = _stats

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError

    private var statsJob: Job? = null

    private val tunnel = object : Tunnel {
        override fun getName(): String = "luna_wg"
        override fun onStateChange(newState: Tunnel.State) {
            _state.value = when (newState) {
                Tunnel.State.UP -> VpnState.CONNECTED
                Tunnel.State.DOWN -> VpnState.DISCONNECTED
                Tunnel.State.TOGGLE -> VpnState.CONNECTING
            }
        }
    }

    override suspend fun connect(profile: VpnProfile) {
        withContext(Dispatchers.IO) {
            try {
                _lastError.value = null
                _state.value = VpnState.CONNECTING
                val configuredMtu = MtuPrefs.getWireGuardMtu(appContext)
                val adjustedConfig = MtuPrefs.applyWireGuardMtu(profile.configContent, configuredMtu)
                val config = Config.parse(BufferedReader(StringReader(adjustedConfig)))
                backend.setState(tunnel, Tunnel.State.UP, config)
                _state.value = VpnState.CONNECTED
                startStatsPolling()
            } catch (e: Exception) {
                _lastError.value = e.message ?: "WireGuard connection failed"
                _state.value = VpnState.ERROR
            }
        }
    }

    override suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            try {
                _state.value = VpnState.DISCONNECTING
                statsJob?.cancel()
                backend.setState(tunnel, Tunnel.State.DOWN, null)
                _stats.value = TrafficStats()
                _state.value = VpnState.DISCONNECTED
            } catch (e: Exception) {
                _lastError.value = e.message ?: "WireGuard disconnect failed"
                _state.value = VpnState.DISCONNECTED
            }
        }
    }

    private fun startStatsPolling() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive && _state.value == VpnState.CONNECTED) {
                try {
                    val s = backend.getStatistics(tunnel)
                    _stats.value = TrafficStats(
                        rxBytes = s.totalRx(),
                        txBytes = s.totalTx()
                    )
                } catch (_: Exception) {
                }
                delay(1000)
            }
        }
    }
}