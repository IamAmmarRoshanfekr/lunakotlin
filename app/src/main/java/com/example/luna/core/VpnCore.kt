package com.luna.vpn.core

import kotlinx.coroutines.flow.StateFlow

enum class VpnCoreType(val displayName: String, val subtitle: String) {
    WIREGUARD("WireGuard", "Fast kernel/Go UDP tunnel"),
    LANTERN("Lantern", "Censorship-resistant Go core")
    // Later: XRAY, SINGBOX, PSIPHON, TOR...
}

enum class VpnState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

data class TrafficStats(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L
)

data class VpnProfile(
    val id: String,
    val name: String,
    val coreType: VpnCoreType,
    val configContent: String, // WireGuard .conf text OR Lantern YAML/JSON/proxy config
    val sourceUrl: String? = null
)

interface VpnCore {
    val type: VpnCoreType
    val state: StateFlow<VpnState>
    val stats: StateFlow<TrafficStats>
    val lastError: StateFlow<String?>

    fun isAvailable(): Boolean = true
    suspend fun connect(profile: VpnProfile)
    suspend fun disconnect()
}