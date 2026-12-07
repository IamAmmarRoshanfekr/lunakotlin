package com.luna.vpn.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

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

    private val connectInFlight = AtomicBoolean(false)

    suspend fun connect(profile: VpnProfile) {
        if (!connectInFlight.compareAndSet(false, true)) return
        try {
            if (profile.coreType != _selectedCoreType.value) {
                selectCore(profile.coreType)
            }
            // Immediately update UI so button responds on the very first frame
            _errorMessage.value = null
            _vpnState.value = VpnState.CONNECTING

            val guard = preConnectGuard
            if (guard != null && !guard()) {
                _vpnState.value = VpnState.DISCONNECTED
                return
            }
            _activeProfile.value = profile
            cores.getValue(profile.coreType).connect(profile)
        } catch (t: Throwable) {
            _errorMessage.value = t.message?.take(100) ?: "Failed to start VPN"
            _vpnState.value = VpnState.ERROR
        } finally {
            connectInFlight.set(false)
        }
    }

    suspend fun disconnect() {
        _vpnState.value = VpnState.DISCONNECTING
        val current = cores.getValue(_selectedCoreType.value)
        current.disconnect()
    }
}