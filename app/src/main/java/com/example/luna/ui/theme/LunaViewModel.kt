package com.luna.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luna.vpn.core.VpnCoreType
import com.luna.vpn.core.VpnManager
import com.luna.vpn.core.VpnProfile
import com.luna.vpn.core.VpnState
import com.luna.vpn.data.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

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

    init {
        val loaded = repository.loadProfiles()
        _profiles.value = loaded
        selectDefaultProfileForCore(vpnManager.selectedCoreType.value)
    }

    fun refreshLanternFreeServers() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            val servers = com.luna.vpn.core.LanternVpnService.fetchAvailableServers(dir)
            if (servers.isEmpty()) {
                _uiMessage.value = "No Lantern servers loaded yet — connect Auto first or retry in a few seconds."
                return@launch
            }
            val existingTags = _profiles.value.map { it.configContent }.toSet()
            val newProfiles = servers
                .filter { (tag, _) -> "tag=$tag" !in existingTags }
                .map { (tag, location) ->
                    VpnProfile(
                        id = UUID.randomUUID().toString(),
                        name = "Lantern • $location",
                        coreType = VpnCoreType.LANTERN,
                        configContent = "tag=$tag"
                    )
                }
            if (newProfiles.isNotEmpty()) {
                val updated = _profiles.value + newProfiles
                _profiles.value = updated
                repository.saveProfiles(updated)
                _uiMessage.value = "Loaded ${newProfiles.size} Lantern free servers!"
            } else {
                _uiMessage.value = "Lantern free servers are already up to date."
            }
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

            val profile = _profiles.value.firstOrNull { it.id == _selectedProfileId.value }
            if (profile == null) {
                _uiMessage.value = "Add or select a ${vpnManager.selectedCoreType.value.displayName} profile first"
                return@launch
            }
            vpnManager.connect(profile)
        }
    }

    fun clearUiMessage() {
        _uiMessage.value = null
    }
}