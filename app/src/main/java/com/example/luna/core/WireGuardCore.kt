package com.luna.vpn.core

import android.content.Context
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.BadConfigException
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

    private val backend = GoBackend(context.applicationContext)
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

                val cleaned = sanitizeWireGuardConfig(profile.configContent)
                val config = Config.parse(BufferedReader(StringReader(cleaned)))
                backend.setState(tunnel, Tunnel.State.UP, config)

                _state.value = VpnState.CONNECTED
                startStatsPolling()
            } catch (e: BadConfigException) {
                _lastError.value =
                    "Invalid WireGuard .conf (${e.section} -> ${e.location}: ${e.reason})"
                _state.value = VpnState.ERROR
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

    /**
     * Strips UTF-8 BOM, inline comments, empty values, and non-Android wg-quick/AmneziaWG keys
     * that otherwise make com.wireguard.config.Config.parse() reject valid .conf files.
     */
    private fun sanitizeWireGuardConfig(raw: String): String {
        val allowedInterfaceKeys = setOf(
            "address", "dns", "excludedapplications", "includedapplications",
            "listenport", "mtu", "privatekey"
        )
        val allowedPeerKeys = setOf(
            "allowedips", "endpoint", "persistentkeepalive", "presharedkey", "publickey"
        )

        var currentSection = ""
        val out = StringBuilder()

        raw.removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .lineSequence()
            .forEach { originalLine ->
                val noComment = originalLine.substringBefore('#').trim()
                if (noComment.isEmpty() || noComment.startsWith(";")) return@forEach

                if (noComment.startsWith("[") && noComment.endsWith("]")) {
                    currentSection = noComment.lowercase()
                    out.appendLine(noComment)
                    return@forEach
                }

                val eqIndex = noComment.indexOf('=')
                if (eqIndex <= 0) return@forEach

                val key = noComment.substring(0, eqIndex).trim()
                val value = noComment.substring(eqIndex + 1).trim()
                if (value.isEmpty()) return@forEach

                val keyLower = key.lowercase()
                val keep = when (currentSection) {
                    "[interface]" -> keyLower in allowedInterfaceKeys
                    "[peer]" -> keyLower in allowedPeerKeys
                    else -> false
                }
                if (keep) {
                    out.appendLine("$key = $value")
                }
            }

        return out.toString()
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