package com.luna.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luna.vpn.core.LanternLiveServer
import com.luna.vpn.core.LanternVpnService
import com.luna.vpn.core.VpnCoreType
import com.luna.vpn.core.VpnManager
import com.luna.vpn.core.VpnProfile
import com.luna.vpn.core.FirefoxAccountItem
import com.luna.vpn.core.VpnState
import com.luna.vpn.data.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.luna.vpn.auth.AuthApiResult
import com.luna.vpn.auth.AuthUiState
import com.luna.vpn.auth.BetaUser
import com.luna.vpn.auth.ConnectCheckResult
import com.luna.vpn.auth.LunaAuthApi
import com.luna.vpn.auth.LunaAuthStore
import java.util.UUID
import com.luna.vpn.core.FirefoxServerItem
import com.luna.vpn.core.FirefoxSessionInfo
import com.luna.vpn.core.FirefoxVpnService
import org.json.JSONObject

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

    private val authStore = LunaAuthStore(application)
    private val authApi = LunaAuthApi(application)

    private val _authState = MutableStateFlow<AuthUiState>(AuthUiState.Checking)
    val authState: StateFlow<AuthUiState> = _authState

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError

    private var pendingPollJob: Job? = null

    init {
        vpnManager.preConnectGuard = { verifyApprovedBeforeConnect() }
        verifySessionOnLaunch()
    }

    fun clearAuthError() {
        _authError.value = null
    }

    private fun startPendingAutoSync() {
        if (pendingPollJob?.isActive == true) return
        pendingPollJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && _authState.value is AuthUiState.Pending) {
                delay(15_000L)
                if (_authState.value is AuthUiState.Pending) {
                    refreshBetaStatusInternal(silent = true)
                }
            }
        }
    }

    private fun stopPendingAutoSync() {
        pendingPollJob?.cancel()
        pendingPollJob = null
    }

    private suspend fun applyBetaUser(user: BetaUser) {
        when (user.status.lowercase()) {
            "approved" -> {
                stopPendingAutoSync()
                _authError.value = null
                _authState.value = AuthUiState.Approved(user)
            }
            "pending" -> {
                if (vpnManager.vpnState.value == VpnState.CONNECTED || vpnManager.vpnState.value == VpnState.CONNECTING) {
                    vpnManager.disconnect()
                }
                _authState.value = AuthUiState.Pending(user, System.currentTimeMillis())
                startPendingAutoSync()
            }
            else -> {
                stopPendingAutoSync()
                if (vpnManager.vpnState.value == VpnState.CONNECTED || vpnManager.vpnState.value == VpnState.CONNECTING) {
                    vpnManager.disconnect()
                }
                val reason = if (user.status.equals("suspended", ignoreCase = true)) {
                    "Your beta account has been suspended by an administrator."
                } else {
                    "Your closed-beta access request was not approved."
                }
                _authState.value = AuthUiState.Rejected(user, reason)
            }
        }
    }

    fun verifySessionOnLaunch() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = authStore.getToken()
            if (token.isNullOrBlank()) {
                stopPendingAutoSync()
                _authState.value = AuthUiState.SignedOut
                return@launch
            }
            _authState.value = AuthUiState.Checking
            refreshBetaStatusInternal(silent = false)
        }
    }

    fun refreshBetaStatus(silent: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            refreshBetaStatusInternal(silent)
        }
    }

    private suspend fun refreshBetaStatusInternal(silent: Boolean) {
        val token = authStore.getToken()
        if (token.isNullOrBlank()) {
            stopPendingAutoSync()
            _authState.value = AuthUiState.SignedOut
            return
        }
        if (!silent) _authBusy.value = true
        try {
            when (val res = authApi.getMe(token)) {
                is AuthApiResult.Success -> {
                    _authError.value = null
                    applyBetaUser(res.user)
                }
                is AuthApiResult.Unauthorized -> {
                    stopPendingAutoSync()
                    if (vpnManager.vpnState.value == VpnState.CONNECTED || vpnManager.vpnState.value == VpnState.CONNECTING) {
                        vpnManager.disconnect()
                    }
                    authStore.clearSession()
                    _authError.value = res.message
                    _authState.value = AuthUiState.SignedOut
                }
                is AuthApiResult.Failure -> {
                    if (!silent) _authError.value = res.message
                    if (_authState.value is AuthUiState.Checking) {
                        // Do NOT bypass into Hub on startup error; hold safely on Pending/Sign-In
                        val cachedEmail = authStore.getCachedEmail()
                        if (!cachedEmail.isNullOrBlank()) {
                            _authState.value = AuthUiState.Pending(
                                BetaUser(id = "", email = cachedEmail, status = "pending", maxDevices = 2, activeDevices = 1)
                            )
                            startPendingAutoSync()
                        } else {
                            _authState.value = AuthUiState.SignedOut
                        }
                    }
                }
                is AuthApiResult.DeviceLimit -> Unit
            }
        } finally {
            if (!silent) _authBusy.value = false
        }
    }

    fun betaLogin(email: String, password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (_authBusy.value) return@launch
            _authBusy.value = true
            _authError.value = null
            try {
                val res = authApi.login(
                    email = email,
                    password = password,
                    deviceId = authStore.getOrCreateDeviceId(),
                    deviceName = authStore.getDeviceDisplayName()
                )
                handleAuthResult(res)
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun betaRegister(email: String, password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (_authBusy.value) return@launch
            _authBusy.value = true
            _authError.value = null
            try {
                val res = authApi.register(
                    email = email,
                    password = password,
                    deviceId = authStore.getOrCreateDeviceId(),
                    deviceName = authStore.getDeviceDisplayName()
                )
                handleAuthResult(res)
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun replaceBetaDevice(replaceToken: String, revokeDeviceId: String, password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (_authBusy.value) return@launch
            _authBusy.value = true
            _authError.value = null
            try {
                val res = authApi.replaceDevice(replaceToken, revokeDeviceId, password)
                handleAuthResult(res)
            } finally {
                _authBusy.value = false
            }
        }
    }

    private suspend fun handleAuthResult(res: AuthApiResult) {
        when (res) {
            is AuthApiResult.Success -> {
                if (!res.token.isNullOrBlank()) {
                    authStore.saveSession(res.token, res.user.email)
                }
                applyBetaUser(res.user)
            }
            is AuthApiResult.DeviceLimit -> {
                _authState.value = AuthUiState.DeviceLimit(
                    email = res.email,
                    maxDevices = res.maxDevices,
                    replaceToken = res.replaceToken,
                    devices = res.devices,
                    message = res.message
                )
            }
            is AuthApiResult.Unauthorized -> {
                _authError.value = res.message
            }
            is AuthApiResult.Failure -> {
                _authError.value = res.message
            }
        }
    }

    fun betaSignOut() {
        viewModelScope.launch(Dispatchers.IO) {
            stopPendingAutoSync()
            if (vpnManager.vpnState.value == VpnState.CONNECTED || vpnManager.vpnState.value == VpnState.CONNECTING) {
                vpnManager.disconnect()
            }
            val token = authStore.getToken()
            if (!token.isNullOrBlank()) {
                authApi.logout(token)
            }
            authStore.clearSession()
            _authError.value = null
            _authState.value = AuthUiState.SignedOut
        }
    }

    private suspend fun verifyApprovedBeforeConnect(): Boolean {
        val token = authStore.getToken()
        if (token.isNullOrBlank()) {
            _authState.value = AuthUiState.SignedOut
            _uiMessage.value = "Sign in to connect."
            return false
        }
        return withContext(Dispatchers.IO) {
            when (val check = authApi.connectCheck(token)) {
                is ConnectCheckResult.Allowed -> {
                    val current = (_authState.value as? AuthUiState.Approved)?.user
                    if (current != null) {
                        _authState.value = AuthUiState.Approved(
                            current.copy(activeDevices = check.activeDevices, maxDevices = check.maxDevices)
                        )
                    }
                    true
                }
                is ConnectCheckResult.Denied -> {
                    val cachedEmail = authStore.getCachedEmail() ?: ""
                    val updated = BetaUser(
                        id = "",
                        email = cachedEmail,
                        status = check.status,
                        maxDevices = 2,
                        activeDevices = 1
                    )
                    applyBetaUser(updated)
                    _uiMessage.value = check.message
                    false
                }
                is ConnectCheckResult.Unauthorized -> {
                    stopPendingAutoSync()
                    authStore.clearSession()
                    _authError.value = check.message
                    _authState.value = AuthUiState.SignedOut
                    _uiMessage.value = check.message
                    false
                }
                is ConnectCheckResult.NetworkError -> {
                    _uiMessage.value = check.message
                    false
                }
            }
        }
    }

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
        val state = vpnManager.vpnState.value
        if (state == VpnState.CONNECTED || state == VpnState.CONNECTING || state == VpnState.DISCONNECTING) {
            _uiMessage.value = "Disconnect VPN before pinging servers."
            return
        }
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
            if (vpnManager.selectedCoreType.value == VpnCoreType.FIREFOX) {
                if (!_firefoxSession.value.loggedIn) {
                    _uiMessage.value = "Sign in with your Mozilla/Firefox account first"
                    return@launch
                }
                vpnManager.connect(buildFirefoxProfile())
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
    private val _firefoxSession = MutableStateFlow(FirefoxSessionInfo())
    val firefoxSession: StateFlow<FirefoxSessionInfo> = _firefoxSession

    private val _firefoxServers = MutableStateFlow<List<FirefoxServerItem>>(emptyList())
    val firefoxServers: StateFlow<List<FirefoxServerItem>> = _firefoxServers

    private val _firefoxSelectedHost = MutableStateFlow(repository.getFirefoxServerHost())
    val firefoxSelectedHost: StateFlow<String> = _firefoxSelectedHost

    private val _firefoxFragment = MutableStateFlow(repository.isFirefoxFragmentEnabled())
    val firefoxFragment: StateFlow<Boolean> = _firefoxFragment

    private val _firefoxProtocol = MutableStateFlow(repository.getFirefoxProtocol())
    val firefoxProtocol: StateFlow<String> = _firefoxProtocol

    private val _firefoxRelayUrl = MutableStateFlow(repository.getFirefoxRelayUrl())
    val firefoxRelayUrl: StateFlow<String> = _firefoxRelayUrl

    private val _firefoxAuthBusy = MutableStateFlow(false)
    val firefoxAuthBusy: StateFlow<Boolean> = _firefoxAuthBusy

    private val _firefoxCaptchaImage = MutableStateFlow("")
    val firefoxCaptchaImage: StateFlow<String> = _firefoxCaptchaImage


    private val _firefoxAccounts = MutableStateFlow<List<FirefoxAccountItem>>(emptyList())
    val firefoxAccounts: StateFlow<List<FirefoxAccountItem>> = _firefoxAccounts

    private val _isPingingFirefox = MutableStateFlow(false)
    val isPingingFirefox: StateFlow<Boolean> = _isPingingFirefox

    private val _showAddFirefoxAccount = MutableStateFlow(false)
    val showAddFirefoxAccount: StateFlow<Boolean> = _showAddFirefoxAccount

    val firefoxStatusMsg: StateFlow<String> = FirefoxVpnService.statusMessage

    fun setShowAddFirefoxAccount(show: Boolean) {
        _showAddFirefoxAccount.value = show
    }

    fun loadFirefoxState() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            _firefoxSession.value = FirefoxVpnService.getSessionInfo(dir)
            _firefoxAccounts.value = FirefoxVpnService.getAccounts(dir)
            if (_firefoxServers.value.isEmpty()) {
                val list = FirefoxVpnService.fetchServers(dir, _firefoxRelayUrl.value)
                _firefoxServers.value = list
                if (_firefoxSelectedHost.value.isBlank() && list.isNotEmpty()) {
                    _firefoxSelectedHost.value = list.first().hostname
                }
            }
        }
    }

    private fun handleFirefoxAuthStatus(dir: String, res: Result<String>) {
        res.onSuccess { status ->
            _firefoxSession.value = FirefoxVpnService.getSessionInfo(dir)
            _firefoxAccounts.value = FirefoxVpnService.getAccounts(dir)
            if (status == "NEEDS_CAPTCHA") {
                _firefoxCaptchaImage.value = FirefoxVpnService.getCaptchaImage()
                _uiMessage.value = "Complete Mozilla's security CAPTCHA below."
            } else {
                _firefoxCaptchaImage.value = ""
                if (status == "OK") {
                    _showAddFirefoxAccount.value = false
                    _uiMessage.value = "Account added & ProxyPass ready!"
                    loadFirefoxState()
                } else {
                    _uiMessage.value = when (status) {
                        "NEEDS_EMAIL_2FA" -> "Check your email for Mozilla's 6-digit code."
                        "NEEDS_TOTP_2FA" -> "Enter the 6-digit code from your authenticator app."
                        else -> "Signed in!"
                    }
                }
            }
        }.onFailure { err ->
            _firefoxCaptchaImage.value = ""
            _uiMessage.value = err.message ?: "Mozilla sign-in failed"
        }
    }

    fun firefoxSwitchAccount(email: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            FirefoxVpnService.switchAccount(dir, email).onSuccess {
                _firefoxSession.value = FirefoxVpnService.getSessionInfo(dir)
                _firefoxAccounts.value = FirefoxVpnService.getAccounts(dir)
                _uiMessage.value = "Switched active account to $email"
                if (vpnManager.selectedCoreType.value == VpnCoreType.FIREFOX &&
                    vpnManager.vpnState.value == VpnState.CONNECTED
                ) {
                    vpnManager.disconnect()
                    vpnManager.connect(buildFirefoxProfile())
                }
            }
        }
    }

    fun firefoxRemoveAccount(email: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            FirefoxVpnService.removeAccount(dir, email)
            _firefoxSession.value = FirefoxVpnService.getSessionInfo(dir)
            _firefoxAccounts.value = FirefoxVpnService.getAccounts(dir)
            if (!_firefoxSession.value.loggedIn &&
                vpnManager.selectedCoreType.value == VpnCoreType.FIREFOX &&
                vpnManager.vpnState.value == VpnState.CONNECTED
            ) {
                vpnManager.disconnect()
            }
            _uiMessage.value = "Removed $email"
        }
    }

    fun firefoxRefreshQuota() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            FirefoxVpnService.refreshQuota(dir, _firefoxRelayUrl.value)
                .onSuccess {
                    _firefoxSession.value = FirefoxVpnService.getSessionInfo(dir)
                    _firefoxAccounts.value = FirefoxVpnService.getAccounts(dir)
                    _uiMessage.value = "Updated 50 GB quota usage"
                }
                .onFailure { _uiMessage.value = it.message ?: "Could not refresh quota" }
        }
    }

    fun firefoxPingServers() {
        val state = vpnManager.vpnState.value
        if (state == VpnState.CONNECTED || state == VpnState.CONNECTING || state == VpnState.DISCONNECTING) {
            _uiMessage.value = "Disconnect VPN before pinging servers."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (_isPingingFirefox.value) return@launch
            _isPingingFirefox.value = true
            try {
                val dir = getApplication<Application>().filesDir.absolutePath
                val pinged = FirefoxVpnService.pingServers(dir, _firefoxRelayUrl.value, _firefoxFragment.value)
                if (pinged.isNotEmpty()) {
                    _firefoxServers.value = pinged
                    val fastest = pinged.firstOrNull { it.pingMs > 0 }
                    if (fastest != null) {
                        _firefoxSelectedHost.value = fastest.hostname
                        repository.setFirefoxServerHost(fastest.hostname)
                        _uiMessage.value = "Fastest: ${fastest.name} (${fastest.pingMs} ms)"
                    } else {
                        _uiMessage.value = "No servers responded to ping"
                    }
                }
            } finally {
                _isPingingFirefox.value = false
            }
        }
    }
    fun firefoxLogin(email: String, password: String, relayUrl: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _firefoxAuthBusy.value = true
            repository.setFirefoxRelayUrl(relayUrl)
            _firefoxRelayUrl.value = relayUrl.trim()
            try {
                val dir = getApplication<Application>().filesDir.absolutePath
                val res = FirefoxVpnService.login(dir, email, password, _firefoxRelayUrl.value)
                handleFirefoxAuthStatus(dir, res)
            } finally {
                _firefoxAuthBusy.value = false
            }
        }
    }

    fun firefoxSubmitCaptcha(answer: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _firefoxAuthBusy.value = true
            try {
                val dir = getApplication<Application>().filesDir.absolutePath
                val res = FirefoxVpnService.submitCaptcha(answer)
                handleFirefoxAuthStatus(dir, res)
            } finally {
                _firefoxAuthBusy.value = false
            }
        }
    }

    fun firefoxVerifyCode(code: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _firefoxAuthBusy.value = true
            try {
                val dir = getApplication<Application>().filesDir.absolutePath
                val res = FirefoxVpnService.verifyCode(dir, code, _firefoxRelayUrl.value)
                handleFirefoxAuthStatus(dir, res)
            } finally {
                _firefoxAuthBusy.value = false
            }
        }
    }

    fun firefoxLogout() {
        viewModelScope.launch(Dispatchers.IO) {
            if (vpnManager.selectedCoreType.value == VpnCoreType.FIREFOX &&
                vpnManager.vpnState.value == VpnState.CONNECTED
            ) {
                vpnManager.disconnect()
            }
            val dir = getApplication<Application>().filesDir.absolutePath
            FirefoxVpnService.logout(dir)
            _firefoxSession.value = FirefoxSessionInfo()
            _uiMessage.value = "Signed out of Firefox VPN"
        }
    }

    fun setFirefoxRelayUrl(url: String) {
        _firefoxRelayUrl.value = url.trim()
        repository.setFirefoxRelayUrl(url)
    }

    fun toggleFirefoxFragment(enabled: Boolean) {
        _firefoxFragment.value = enabled
        repository.setFirefoxFragmentEnabled(enabled)
        _uiMessage.value = if (enabled) "TLS ClientHello Fragmentation ON" else "TLS Fragmentation OFF"
    }

    fun setFirefoxProtocol(proto: String) {
        _firefoxProtocol.value = proto
        repository.setFirefoxProtocol(proto)
        _uiMessage.value = "Firefox transport set to ${proto.uppercase()}"
    }

    fun selectFirefoxServer(server: FirefoxServerItem) {
        _firefoxSelectedHost.value = server.hostname
        repository.setFirefoxServerHost(server.hostname)
        if (vpnManager.selectedCoreType.value == VpnCoreType.FIREFOX &&
            vpnManager.vpnState.value == VpnState.CONNECTED
        ) {
            viewModelScope.launch {
                vpnManager.disconnect()
                vpnManager.connect(buildFirefoxProfile())
            }
        }
    }

    fun refreshFirefoxServers() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().filesDir.absolutePath
            val list = FirefoxVpnService.fetchServers(dir, _firefoxRelayUrl.value)
            _firefoxServers.value = list
            _uiMessage.value = "Loaded ${list.size} Mozilla Fastly servers"
        }
    }

    private fun buildFirefoxProfile(): VpnProfile {
        val chosen = _firefoxServers.value.firstOrNull { it.hostname == _firefoxSelectedHost.value }
            ?: _firefoxServers.value.firstOrNull()
        val cfg = JSONObject().apply {
            put("host", chosen?.hostname ?: _firefoxSelectedHost.value)
            put("port", chosen?.port ?: 2499)
            put("protocol", _firefoxProtocol.value)
            put("fragment", _firefoxFragment.value)
            put("relayUrl", _firefoxRelayUrl.value)
        }.toString()
        return VpnProfile(
            id = "firefox_default",
            name = "Firefox VPN • ${chosen?.name ?: "Auto"}",
            coreType = VpnCoreType.FIREFOX,
            configContent = cfg
        )
    }
}