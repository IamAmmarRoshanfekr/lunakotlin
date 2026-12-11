package com.luna.vpn.core
import kotlinx.coroutines.delay

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

const val EXTRA_OPEN_CORE = "com.luna.vpn.EXTRA_OPEN_CORE"

object VpnSessionClock {
    private val _connectedSinceElapsedMs = MutableStateFlow<Long?>(null)
    val connectedSinceElapsedMs: StateFlow<Long?> = _connectedSinceElapsedMs

    @Volatile
    private var connectedWallMs: Long = 0L

    fun markConnected() {
        if (_connectedSinceElapsedMs.value == null) {
            _connectedSinceElapsedMs.value = SystemClock.elapsedRealtime()
            connectedWallMs = System.currentTimeMillis()
        }
    }

    fun clear() {
        _connectedSinceElapsedMs.value = null
        connectedWallMs = 0L
    }

    fun elapsedSeconds(): Long {
        val start = _connectedSinceElapsedMs.value ?: return 0L
        return ((SystemClock.elapsedRealtime() - start) / 1000L).coerceAtLeast(0L)
    }

    fun connectedWallClockMs(): Long {
        val w = connectedWallMs
        return if (w > 0L) w else System.currentTimeMillis()
    }
}

class VpnManager(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val cores: Map<VpnCoreType, VpnCore> = mapOf(
        VpnCoreType.WIREGUARD to WireGuardCore(context),
        VpnCoreType.LANTERN to LanternCore(context),
        VpnCoreType.FIREFOX to FirefoxCore(context),
        VpnCoreType.URSA to UrsaCore(context)
    )

    private val _selectedCoreType = MutableStateFlow(VpnCoreType.LANTERN)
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
        // Immediately re-attach to any foreground VPN service already running (e.g. after Recents swipe)
        val runningCore = cores.values.firstOrNull {
            it.state.value == VpnState.CONNECTED || it.state.value == VpnState.CONNECTING
        }
        if (runningCore != null) {
            _selectedCoreType.value = runningCore.type
            _vpnState.value = runningCore.state.value
            _trafficStats.value = runningCore.stats.value
            _errorMessage.value = runningCore.lastError.value
            if (runningCore.state.value == VpnState.CONNECTED) {
                VpnSessionClock.markConnected()
            }
        }

        // Mirror state/stats/errors from whichever core is active
        cores.values.forEach { core ->
            scope.launch {
                combine(core.state, core.stats, core.lastError) { s, st, err ->
                    Triple(s, st, err)
                }.collect { (s, st, err) ->
                    if (s == VpnState.CONNECTED) {
                        VpnSessionClock.markConnected()
                        if (_selectedCoreType.value != core.type) {
                            _selectedCoreType.value = core.type
                        }
                    } else if (s == VpnState.CONNECTING && _vpnState.value != VpnState.CONNECTED) {
                        if (_selectedCoreType.value != core.type) {
                            _selectedCoreType.value = core.type
                        }
                    }

                    if (_selectedCoreType.value == core.type) {
                        _vpnState.value = s
                        _trafficStats.value = st
                        _errorMessage.value = err
                        if (s == VpnState.DISCONNECTED || s == VpnState.ERROR) {
                            val anyStillLive = cores.values.any {
                                it.state.value == VpnState.CONNECTED || it.state.value == VpnState.CONNECTING
                            }
                            if (!anyStillLive) {
                                VpnSessionClock.clear()
                            }
                        }
                    }
                }
            }
        }
    }

    fun isCoreAvailable(type: VpnCoreType): Boolean = cores[type]?.isAvailable() == true

    suspend fun selectCore(type: VpnCoreType) {
        if (_selectedCoreType.value == type) return
        // Do NOT disconnect a live VPN just because user opened another page;
        // if the user is browsing while another core is live, only disconnect on explicit connect().
        val currentLive = _vpnState.value == VpnState.CONNECTED || _vpnState.value == VpnState.CONNECTING
        if (currentLive) return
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
                if (_vpnState.value == VpnState.CONNECTED || _vpnState.value == VpnState.CONNECTING) {
                    disconnect()
                    delay(550L)
                }
                _selectedCoreType.value = profile.coreType
            }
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
            VpnSessionClock.clear()
        } finally {
            connectInFlight.set(false)
        }
    }

    suspend fun disconnect() {
        _vpnState.value = VpnState.DISCONNECTING
        val current = cores.getValue(_selectedCoreType.value)
        current.disconnect()
        VpnSessionClock.clear()
    }
}