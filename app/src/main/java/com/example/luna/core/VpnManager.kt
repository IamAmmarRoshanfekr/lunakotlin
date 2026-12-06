package com.luna.vpn.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class VpnManager(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val cores: Map<VpnCoreType, VpnCore> = mapOf(
        VpnCoreType.WIREGUARD to WireGuardCore(context),
        VpnCoreType.LANTERN to LanternCore(context),
        VpnCoreType.FIREFOX to FirefoxCore(context)
    )

    private val _selectedCoreType = MutableStateFlow(VpnCoreType.WIREGUARD)
    val selectedCoreType: StateFlow<VpnCoreType> = _selectedCoreType

    private val _activeProfile = MutableStateFlow<VpnProfile?>(null)
    val activeProfile: StateFlow<VpnProfile?> = _activeProfile

    private val _vpnState = MutableStateFlow(VpnState.DISCONNECTED)
    val vpnState: StateFlow<VpnState> = _vpnState

    private val _trafficStats = MutableStateFlow(TrafficStats())
    val trafficStats: StateFlow<TrafficStats> = _trafficStats

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage

    init {
        // Mirror state/stats/errors from whichever core is currently active
        cores.values.forEach { core ->
            scope.launch {
                combine(core.state, core.stats, core.lastError) { s, st, err ->
                    Triple(s, st, err)
                }.collect { (s, st, err) ->
                    if (_selectedCoreType.value == core.type) {
                        _vpnState.value = s
                        _trafficStats.value = st
                        _errorMessage.value = err
                    }
                }
            }
        }
    }

    fun isCoreAvailable(type: VpnCoreType): Boolean = cores[type]?.isAvailable() == true

    suspend fun selectCore(type: VpnCoreType) {
        if (_selectedCoreType.value == type) return
        // Safely disconnect current core before switching
        if (_vpnState.value == VpnState.CONNECTED || _vpnState.value == VpnState.CONNECTING) {
            disconnect()
        }
        _selectedCoreType.value = type
        val target = cores.getValue(type)
        _vpnState.value = target.state.value
        _trafficStats.value = target.stats.value
        _errorMessage.value = target.lastError.value
    }

    @Volatile
    var preConnectGuard: (suspend () -> Boolean)? = null

    suspend fun connect(profile: VpnProfile) {
        val guard = preConnectGuard
        if (guard != null && !guard()) {
            return
        }
        if (profile.coreType != _selectedCoreType.value) {
            selectCore(profile.coreType)
        }
        _activeProfile.value = profile
        cores.getValue(profile.coreType).connect(profile)
    }

    suspend fun disconnect() {
        val current = cores.getValue(_selectedCoreType.value)
        current.disconnect()
    }
}