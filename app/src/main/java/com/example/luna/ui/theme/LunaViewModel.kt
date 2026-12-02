package com.luna.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luna.vpn.core.LanternLiveServer
import com.luna.vpn.core.LanternVpnService
import com.luna.vpn.core.VpnCoreType
import com.luna.vpn.core.VpnManager
import com.luna.vpn.core.VpnProfile
import com.luna.vpn.core.VpnState
import com.luna.vpn.data.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class LanternLocationItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val flag: String,
    val configValue: String,
    val isAuto: Boolean = false,
    val isLiveNode: Boolean = false,
    val pingMs: Int? = null
)

class LunaViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ProfileRepository(application)
    val vpnManager = VpnManager(application)

    private val _profiles = MutableStateFlow<List<VpnProfile>>(emptyList())
    val profiles: StateFlow<List<VpnProfile>> = _profiles

    private val _selectedProfileId = MutableStateFlow<String?>(null)
    val selectedProfileId: StateFlow<String?> = _selectedProfileId

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage

    private val _isFetchingUrl = MutableStateFlow(false)
    val isFetchingUrl: StateFlow<Boolean> = _isFetchingUrl

    private val _isRefreshingLantern = MutableStateFlow(false)
    val isRefreshingLantern: StateFlow<Boolean> = _isRefreshingLantern

    private val _isBenchmarking = MutableStateFlow(false)
    val isBenchmarking: StateFlow<Boolean> = _isBenchmarking

    private val _iranSmartRouting = MutableStateFlow(repository.isIranSmartRoutingEnabled())
    val iranSmartRouting: StateFlow<Boolean> = _iranSmartRouting

    val activeLanternServer: StateFlow<String?> = LanternVpnService.activeServerName

    private val defaultLanternLocations = listOf(
        LanternLocationItem("auto", "Auto (Fastest)", "Smart routing • Best free server", "🌐", "auto", isAuto = true),
        LanternLocationItem("country_DE", "Germany", "Free Relay • Europe", "🇩🇪", "country=DE"),
        LanternLocationItem("country_NL", "Netherlands", "Free Relay • Europe", "🇳🇱", "country=NL"),
        LanternLocationItem("country_US", "United States", "Free Relay • North America", "🇺🇸", "country=US"),
        LanternLocationItem("country_GB", "United Kingdom", "Free Relay • Europe", "🇬🇧", "country=GB"),
        LanternLocationItem("country_FR", "France", "Free Relay • Europe", "🇫🇷", "country=FR"),
        LanternLocationItem("country_CH", "Switzerland", "Free Relay • Europe", "🇨🇭", "country=CH"),
        LanternLocationItem("country_SG", "Singapore", "Free Relay • Asia", "🇸🇬", "country=SG"),
        LanternLocationItem("country_JP", "Japan", "Free Relay • Asia", "🇯🇵", "country=JP"),
        LanternLocationItem("country_CA", "Canada", "Free Relay • North America", "🇨🇦", "country=CA")
    )

    private val _lanternLocations = MutableStateFlow(defaultLanternLocations)
    val lanternLocations: StateFlow<List<LanternLocationItem>> = _lanternLocations

    private val _selectedLanternLocationId = MutableStateFlow("auto")
    val selectedLanternLocationId: StateFlow<String> = _selectedLanternLocationId

    init {
        LanternVpnService.currentSmartRouting = _iranSmartRouting.value
        val loaded = repository.loadProfiles()
        _profiles.value = loaded
        selectDefaultProfileForCore(vpnManager.selectedCoreType.value)
    }

    fun hasLanternRadianceCore(): Boolean = LanternVpnService.hasRadianceCore()

    fun prewarmLantern() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            LanternVpnService.prewarm(dir, _iranSmartRouting.value)
        }
    }

    fun toggleIranSmartRouting(enabled: Boolean) {
        _iranSmartRouting.value = enabled
        repository.setIranSmartRoutingEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            LanternVpnService.setSmartRoutingLive(dir, enabled)
        }
        _uiMessage.value = if (enabled) {
            "Iran Smart Routing ON — .ir sites & banking apps bypass VPN directly"
        } else {
            "Full Tunnel ON — 100% of traffic goes through Lantern"
        }
    }

    fun selectLanternLocation(location: LanternLocationItem) {
        _selectedLanternLocationId.value = location.id
        if (vpnManager.selectedCoreType.value == VpnCoreType.LANTERN &&
            vpnManager.vpnState.value == VpnState.CONNECTED
        ) {
            viewModelScope.launch {
                vpnManager.disconnect()
                vpnManager.connect(buildLanternProfile(location))
            }
        }
    }

    private fun buildLanternProfile(location: LanternLocationItem): VpnProfile {
        return VpnProfile(
            id = "lantern_${location.id}",
            name = "Lantern • ${location.title}",
            coreType = VpnCoreType.LANTERN,
            configContent = location.configValue
        )
    }

    private fun mergeLiveServers(live: List<LanternLiveServer>) {
        val liveItems = live.map { srv ->
            LanternLocationItem(
                id = "live_${srv.tag}",
                title = srv.location,
                subtitle = "Live Free Server • ${srv.type}",
                flag = flagForLocation(srv.location),
                configValue = "tag=${srv.tag}",
                isLiveNode = true,
                pingMs = srv.pingMs.takeIf { it > 0 }
            )
        }
        _lanternLocations.value = listOf(defaultLanternLocations.first()) +
                liveItems +
                defaultLanternLocations.drop(1)
    }

    fun refreshLanternFreeServers() {
        viewModelScope.launch(Dispatchers.IO) {
            _isRefreshingLantern.value = true
            try {
                if (!LanternVpnService.hasRadianceCore()) {
                    _uiMessage.value = "Rebuild lantern-core.aar with Radiance first."
                    return@launch
                }
                val dir = getApplication<Application>().filesDir.absolutePath
                val live = LanternVpnService.fetchAvailableServers(dir)
                if (live.isEmpty()) {
                    _uiMessage.value = "Bootstrapping servers… tap Test Fastest or Connect Auto."
                    return@launch
                }
                mergeLiveServers(live)
                _uiMessage.value = "Loaded ${live.size} live Lantern free servers!"
            } finally {
                _isRefreshingLantern.value = false
            }
        }
    }

    /** Benchmarks all Lantern free servers, sorts by lowest ping, and auto-switches to the fastest. */
    fun testAndSwitchFastestLantern() {
        viewModelScope.launch(Dispatchers.IO) {
            if (_isBenchmarking.value) return@launch
            _isBenchmarking.value = true
            try {
                val dir = getApplication<Application>().filesDir.absolutePath
                val tested = LanternVpnService.benchmarkServers(dir)
                if (tested.isEmpty()) {
                    _uiMessage.value = "No servers responded yet — check connection and retry."
                    return@launch
                }
                mergeLiveServers(tested)

                val fastest = tested.firstOrNull { it.pingMs > 0 } ?: tested.first()
                val fastestItem = _lanternLocations.value.firstOrNull { it.id == "live_${fastest.tag}" }
                if (fastestItem != null) {
                    _selectedLanternLocationId.value = fastestItem.id
                    val pingLabel = if (fastest.pingMs > 0) " (${fastest.pingMs} ms)" else ""
                    if (vpnManager.selectedCoreType.value == VpnCoreType.LANTERN &&
                        vpnManager.vpnState.value == VpnState.CONNECTED
                    ) {
                        vpnManager.disconnect()
                        vpnManager.connect(buildLanternProfile(fastestItem))
                        _uiMessage.value = "Switched to fastest: ${fastest.location}$pingLabel"
                    } else {
                        _uiMessage.value = "Fastest server ready: ${fastest.location}$pingLabel — tap Connect!"
                    }
                }
            } finally {
                _isBenchmarking.value = false
            }
        }
    }

    private fun flagForLocation(location: String): String {
        val u = location.uppercase()
        return when {
            "US" in u || "UNITED STATES" in u -> "🇺🇸"
            "DE" in u || "GERMANY" in u -> "🇩🇪"
            "NL" in u || "NETHERLANDS" in u -> "🇳🇱"
            "GB" in u || "UK" in u || "UNITED KINGDOM" in u -> "🇬🇧"
            "FR" in u || "FRANCE" in u -> "🇫🇷"
            "CH" in u || "SWITZERLAND" in u -> "🇨🇭"
            "SG" in u || "SINGAPORE" in u -> "🇸🇬"
            "JP" in u || "JAPAN" in u -> "🇯🇵"
            "CA" in u || "CANADA" in u -> "🇨🇦"
            "SE" in u || "SWEDEN" in u -> "🇸🇪"
            "FI" in u || "FINLAND" in u -> "🇫🇮"
            "PL" in u || "POLAND" in u -> "🇵🇱"
            "TR" in u || "TURKEY" in u -> "🇹🇷"
            "AE" in u || "EMIRATES" in u -> "🇦🇪"
            else -> "🌍"
        }
    }

    fun selectCore(coreType: VpnCoreType) {
        viewModelScope.launch {
            vpnManager.selectCore(coreType)
            selectDefaultProfileForCore(coreType)
        }
    }

    private fun selectDefaultProfileForCore(coreType: VpnCoreType) {
        val first = _profiles.value.firstOrNull { it.coreType == coreType }
        _selectedProfileId.value = first?.id
    }

    fun selectProfile(profile: VpnProfile) {
        _selectedProfileId.value = profile.id
    }

    fun addManualProfile(name: String, coreType: VpnCoreType, configContent: String) {
        if (configContent.isBlank()) {
            _uiMessage.value = "Config cannot be empty"
            return
        }
        val profile = VpnProfile(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "${coreType.displayName} Profile" },
            coreType = coreType,
            configContent = configContent.trim()
        )
        val updated = _profiles.value + profile
        _profiles.value = updated
        repository.saveProfiles(updated)
        _selectedProfileId.value = profile.id
        _uiMessage.value = "Added \"${profile.name}\""
    }

    fun importProfileFromUrl(name: String, coreType: VpnCoreType, url: String) {
        viewModelScope.launch {
            try {
                _isFetchingUrl.value = true
                val content = repository.fetchConfigFromUrl(url)
                val profile = VpnProfile(
                    id = UUID.randomUUID().toString(),
                    name = name.ifBlank { "${coreType.displayName} (URL)" },
                    coreType = coreType,
                    configContent = content,
                    sourceUrl = url.trim()
                )
                val updated = _profiles.value + profile
                _profiles.value = updated
                repository.saveProfiles(updated)
                _selectedProfileId.value = profile.id
                _uiMessage.value = "Imported from URL!"
            } catch (e: Exception) {
                _uiMessage.value = "URL import failed: ${e.message}"
            } finally {
                _isFetchingUrl.value = false
            }
        }
    }

    fun deleteProfile(profile: VpnProfile) {
        val updated = _profiles.value.filterNot { it.id == profile.id }
        _profiles.value = updated
        repository.saveProfiles(updated)
        if (_selectedProfileId.value == profile.id) {
            selectDefaultProfileForCore(vpnManager.selectedCoreType.value)
        }
    }

    fun showMessage(message: String) {
        _uiMessage.value = message
    }

    fun toggleConnection() {
        viewModelScope.launch {
            val state = vpnManager.vpnState.value
            if (state == VpnState.CONNECTED || state == VpnState.CONNECTING) {
                vpnManager.disconnect()
                return@launch
            }

            if (vpnManager.selectedCoreType.value == VpnCoreType.LANTERN) {
                val chosen = _lanternLocations.value.firstOrNull {
                    it.id == _selectedLanternLocationId.value
                } ?: defaultLanternLocations.first()
                vpnManager.connect(buildLanternProfile(chosen))
                return@launch
            }

            val profile = _profiles.value.firstOrNull { it.id == _selectedProfileId.value }
            if (profile == null) {
                _uiMessage.value =
                    "Import or add a ${vpnManager.selectedCoreType.value.displayName} .conf profile first"
                return@launch
            }
            vpnManager.connect(profile)
        }
    }

    fun clearUiMessage() {
        _uiMessage.value = null
    }
}