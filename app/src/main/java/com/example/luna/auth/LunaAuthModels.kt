package com.luna.vpn.auth

data class RegisteredDevice(
    val id: String,
    val deviceName: String,
    val lastSeenAt: String,
    val isCurrent: Boolean
)

data class BetaUser(
    val id: String,
    val email: String,
    val status: String,
    val maxDevices: Int,
    val activeDevices: Int,
    val devices: List<RegisteredDevice> = emptyList()
)

sealed interface AuthUiState {
    data object Checking : AuthUiState
    data object SignedOut : AuthUiState
    data class Pending(val user: BetaUser, val lastCheckedMs: Long = System.currentTimeMillis()) : AuthUiState
    data class Rejected(val user: BetaUser, val reason: String) : AuthUiState
    data class DeviceLimit(
        val email: String,
        val maxDevices: Int,
        val replaceToken: String,
        val devices: List<RegisteredDevice>,
        val message: String
    ) : AuthUiState
    data class Approved(val user: BetaUser) : AuthUiState
}