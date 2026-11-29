package com.luna.vpn.core

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class LanternCore(private val context: Context) : VpnCore {

    override val type: VpnCoreType = VpnCoreType.LANTERN
    override val state: StateFlow<VpnState> = LanternVpnService.serviceState
    override val lastError: StateFlow<String?> = LanternVpnService.serviceError

    private val _stats = MutableStateFlow(TrafficStats())
    override val stats: StateFlow<TrafficStats> = _stats

    override fun isAvailable(): Boolean = LanternVpnService.isNativeBridgePresent()

    override suspend fun connect(profile: VpnProfile) {
        if (!isAvailable()) {
            LanternVpnService.serviceError.value =
                "Lantern core binary (lantern-core.aar) is not in app/libs/ yet."
            LanternVpnService.serviceState.value = VpnState.ERROR
            return
        }

        LanternVpnService.serviceError.value = null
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
}