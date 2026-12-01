package com.luna.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    val configValue: String, // "auto", "country=DE", or "tag=..."
    val isAuto: Boolean = false,
    val isLiveNode: Boolean = false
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

    private val defaultLanternLocations = listOf(
        LanternLocationItem("auto", "Auto (Fastest)", "Smart routing • Best free server", "🌐", "auto", isAuto = true),
        LanternLocationItem("country_US", "United States", "Free Relay • North America", "🇺🇸", "country=US"),
        LanternLocationItem("country_DE", "Germany", "Free Relay • Europe", "🇩🇪", "country=DE"),
        LanternLocationItem("country_NL", "Netherlands", "Free Relay • Europe", "🇳🇱", "country=NL"),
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
        val loaded = repository.loadProfiles()
        _profiles.value = loaded
        selectDefaultProfileForCore(vpnManager.selectedCoreType.value)
    }

    fun hasLanternRadianceCore(): Boolean = LanternVpnService.hasRadianceCore()

    fun selectLanternLocation(location: LanternLocationItem) {
        _selectedLanternLocationId.value = location.id
        // If Lantern is already connected, notify user to reconnect to switch location
        if (vpnManager.selectedCoreType.value == VpnCoreType.LANTERN &&
            vpnManager.vpnState.value == VpnState.CONNECTED
        ) {
            viewModelScope.launch {
                vpnManager.disconnect()
                val profile = buildLanternProfile(location)
                vpnManager.connect(profile)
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

    fun refreshLanternFreeServers() {
        viewModelScope.launch(Dispatchers.IO) {
            _isRefreshingLantern.value = true
            try {
                if (!LanternVpnService.hasRadianceCore()) {
                    _uiMessage.value =
                        "Rebuild lantern-core.aar with getlantern/radiance first to fetch live free servers."
                    return@launch
                }
                val dir = getApplication<Application>().filesDir.absolutePath
                val live = LanternVpnService.fetchAvailableServers(dir)
                if (live.isEmpty()) {
                    _uiMessage.value =
                        "Bootstrapping Lantern servers… tap Connect on Auto first, then refresh."
                    return@launch
                }
                val liveItems = live.map { srv ->
                    LanternLocationItem(
                        id = "live_${srv.tag}",
                        title = srv.location,
                        subtitle = "Live Free Server • ${srv.type}",
                        flag = flagForLocation(srv.location),
                        configValue = "tag=${srv.tag}",
                        isLiveNode = true
                    )
                }
                _lanternLocations.value = listOf(defaultLanternLocations.first()) +
                        liveItems +
                        defaultLanternLocations.drop(1)
                _uiMessage.value = "Loaded ${liveItems.size} live Lantern free servers!"
            } finally {
                _isRefreshingLantern.value = false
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

            // Lantern uses the selected Auto / Country / Live Server directly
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