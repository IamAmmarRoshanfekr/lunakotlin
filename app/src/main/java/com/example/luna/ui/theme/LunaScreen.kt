package com.luna.vpn.ui
import com.luna.vpn.ui.UrsaVpnPage
import com.luna.vpn.ui.UrsaPolarGold
import androidx.compose.runtime.mutableIntStateOf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luna.vpn.core.TrafficStats
import com.luna.vpn.core.VpnCoreType
import com.luna.vpn.core.VpnProfile
import com.luna.vpn.core.VpnState
import com.luna.vpn.ui.theme.*
import androidx.compose.ui.platform.LocalContext
import com.luna.vpn.data.MtuPrefs
import com.luna.vpn.auth.AuthUiState
import com.luna.vpn.auth.BetaUser
import kotlinx.coroutines.delay

private data class CoreTileItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val description: String,
    val icon: ImageVector,
    val accentColor: Color,
    val coreType: VpnCoreType? = null,
    val enabled: Boolean = true
)

private val lunaCoreCatalog = listOf(
    CoreTileItem("lantern", "Crystal", "Auto & Free Countries", "Iran-optimized core with LocalDNS, Smart Routing, and free servers.", Icons.Default.Lightbulb, Color(0xFF00D6B9), VpnCoreType.LANTERN, enabled = true),
    CoreTileItem("firefox", "Lina", "Fastly HTTP/2 & HTTP/3", "High-speed Fastly HTTP/2 & HTTP/3 tunnel with Iran TLS fragmentation.", Icons.Default.Public, Color(0xFFFF7139), VpnCoreType.FIREFOX, enabled = true),
    CoreTileItem("invoker", "Invoker", "Coming Soon", "Next-generation multi-transport VPN core. Currently disabled.", Icons.Default.AutoAwesome, Color(0xFF9B6BFF), null, enabled = false),
    CoreTileItem("wg", "WireGuard", "Temporarily Disabled", "High-speed encrypted UDP VPN. Temporarily disabled.", Icons.Default.Bolt, Color(0xFFE53955), VpnCoreType.WIREGUARD, enabled = false),
    CoreTileItem("scanner", "Clean IP Scanner", "Temporarily Disabled", "Scan Iran-clean Cloudflare & Fastly edge IPs. Temporarily disabled.", Icons.Default.Radar, Color(0xFF00C2FF), null, enabled = false),
)
private sealed interface LunaRoute {
    data object Hub : LunaRoute
    data object Invoker : LunaRoute
    data object Account : LunaRoute
    data object Settings : LunaRoute
    data object Lantern : LunaRoute
    data object WireGuard : LunaRoute
    data object Firefox : LunaRoute
    data object Ursa : LunaRoute
    data object CleanIpScanner : LunaRoute
    data class Upcoming(val item: CoreTileItem) : LunaRoute
}

@Composable
fun LunaScreen(
    viewModel: LunaViewModel,
    onRequestConnect: () -> Unit,
    onPickConfigFile: () -> Unit,
    themeMode: LunaThemeMode = LunaThemeMode.DARK,
    onSelectTheme: (LunaThemeMode) -> Unit = {},
    language: LunaLanguage = LunaLanguage.ENGLISH,
    onSelectLanguage: (LunaLanguage) -> Unit = {},
    openCoreRequest: VpnCoreType? = null,
    onConsumeOpenCore: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val palette = LocalLunaPalette.current
    val ls = LocalLunaStrings.current

    val selectedCore by viewModel.vpnManager.selectedCoreType.collectAsStateWithLifecycle()
    val vpnState by viewModel.vpnManager.vpnState.collectAsStateWithLifecycle()
    val stats by viewModel.vpnManager.trafficStats.collectAsStateWithLifecycle()
    val coreError by viewModel.vpnManager.errorMessage.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val selectedProfileId by viewModel.selectedProfileId.collectAsStateWithLifecycle()
    val uiMessage by viewModel.uiMessage.collectAsStateWithLifecycle()
    val isFetchingUrl by viewModel.isFetchingUrl.collectAsStateWithLifecycle()
    val lanternLocations by viewModel.lanternLocations.collectAsStateWithLifecycle()
    val selectedLanternId by viewModel.selectedLanternLocationId.collectAsStateWithLifecycle()
    val isRefreshingLantern by viewModel.isRefreshingLantern.collectAsStateWithLifecycle()
    val isBenchmarking by viewModel.isBenchmarking.collectAsStateWithLifecycle()
    val iranSmartRouting by viewModel.iranSmartRouting.collectAsStateWithLifecycle()
    val activeLanternServer by viewModel.activeLanternServer.collectAsStateWithLifecycle()

    val firefoxSession by viewModel.firefoxSession.collectAsStateWithLifecycle()
    val ursaSession by viewModel.ursaSession.collectAsStateWithLifecycle()
    val ursaAccounts by viewModel.ursaAccounts.collectAsStateWithLifecycle()
    val ursaServers by viewModel.ursaServers.collectAsStateWithLifecycle()
    val ursaSelectedHost by viewModel.ursaSelectedHost.collectAsStateWithLifecycle()
    val ursaSmartBypass by viewModel.ursaSmartBypass.collectAsStateWithLifecycle()
    val ursaFragment by viewModel.ursaFragment.collectAsStateWithLifecycle()
    val ursaRelayUrl by viewModel.ursaRelayUrl.collectAsStateWithLifecycle()
    val ursaAuthBusy by viewModel.ursaAuthBusy.collectAsStateWithLifecycle()
    val ursaStatusMsg by viewModel.ursaStatusMsg.collectAsStateWithLifecycle()
    val isPingingUrsa by viewModel.isPingingUrsa.collectAsStateWithLifecycle()
        val showAddUrsaAccount by viewModel.showAddUrsaAccount.collectAsStateWithLifecycle()
    val ursaAntiDpiMode by viewModel.ursaAntiDpiMode.collectAsStateWithLifecycle()
    val ursaScanSummary by viewModel.ursaScanSummary.collectAsStateWithLifecycle()
    val firefoxServers by viewModel.firefoxServers.collectAsStateWithLifecycle()
    val firefoxSelectedHost by viewModel.firefoxSelectedHost.collectAsStateWithLifecycle()
    val firefoxFragment by viewModel.firefoxFragment.collectAsStateWithLifecycle()
    val firefoxProtocol by viewModel.firefoxProtocol.collectAsStateWithLifecycle()
    val firefoxRelayUrl by viewModel.firefoxRelayUrl.collectAsStateWithLifecycle()
    val firefoxAuthBusy by viewModel.firefoxAuthBusy.collectAsStateWithLifecycle()
    val firefoxStatusMsg by viewModel.firefoxStatusMsg.collectAsStateWithLifecycle()
    val firefoxCaptchaImage by viewModel.firefoxCaptchaImage.collectAsStateWithLifecycle()
    val firefoxAccounts by viewModel.firefoxAccounts.collectAsStateWithLifecycle()
    val isPingingFirefox by viewModel.isPingingFirefox.collectAsStateWithLifecycle()
    val showAddFirefoxAccount by viewModel.showAddFirefoxAccount.collectAsStateWithLifecycle()

    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val authBusy by viewModel.authBusy.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()

    var currentRoute by remember { mutableStateOf<LunaRoute>(LunaRoute.Hub) }
    var lastCore by remember { mutableStateOf(LunaUiPrefs.getLastCore(ctx)) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(selectedCore, vpnState) {
        if (selectedCore == VpnCoreType.LANTERN || selectedCore == VpnCoreType.FIREFOX || selectedCore == VpnCoreType.URSA) {
            if (vpnState == VpnState.CONNECTING || vpnState == VpnState.CONNECTED) {
                lastCore = selectedCore
                LunaUiPrefs.setLastCore(ctx, selectedCore)
            }
        }
    }

    LaunchedEffect(authState) {
        if (authState !is AuthUiState.Approved) {
            currentRoute = LunaRoute.Hub
            showAccountDialog = false
        }
    }

    LaunchedEffect(uiMessage) {
        uiMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUiMessage()
        }
    }

    var splashMinDone by remember { mutableStateOf(openCoreRequest != null) }
    LaunchedEffect(openCoreRequest, authState) {
        if (openCoreRequest != null) {
            splashMinDone = true
            if (authState is AuthUiState.Approved) {
                currentRoute = when (openCoreRequest) {
                    VpnCoreType.LANTERN -> LunaRoute.Lantern
                    VpnCoreType.FIREFOX -> LunaRoute.Firefox
                    VpnCoreType.URSA -> LunaRoute.Ursa
                    VpnCoreType.WIREGUARD -> LunaRoute.WireGuard
                }
                onConsumeOpenCore()
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(1150L)
        splashMinDone = true
    }
    if (!splashMinDone || authState is AuthUiState.Checking) {
        LunaLoadingSplashPage()
        return
    }

    // Strict root closed-beta gate: blocks Hub and EVERY core page unless Approved
    if (authState !is AuthUiState.Approved) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(palette.background)
                    .padding(padding)
            ) {
                BetaAuthGateHost(
                    authState = authState,
                    isBusy = authBusy,
                    errorMessage = authError,
                    onLogin = { e, p -> viewModel.betaLogin(e, p) },
                    onRegister = { e, p -> viewModel.betaRegister(e, p) },
                    onRefreshStatus = { viewModel.refreshBetaStatus(silent = false) },
                    onReplaceDevice = { tok, oldId, pass -> viewModel.replaceBetaDevice(tok, oldId, pass) },
                    onSignOut = { viewModel.betaSignOut() },
                    onClearError = { viewModel.clearAuthError() },
                    language = language,
                    onSelectLanguage = onSelectLanguage
                )
            }
        }
        return
    }

    val approvedUser = (authState as AuthUiState.Approved).user
    val showBottomDock = currentRoute == LunaRoute.Hub ||
        currentRoute == LunaRoute.Invoker ||
        currentRoute == LunaRoute.Account ||
        currentRoute == LunaRoute.Settings

    val activeDockTab = when (currentRoute) {
        LunaRoute.Invoker -> LunaDockTab.INVOKER
        LunaRoute.Account -> LunaDockTab.ACCOUNT
        LunaRoute.Settings -> LunaDockTab.SETTINGS
        else -> LunaDockTab.HOME
    }

    val launcherEngines = remember(palette, ls) {
        listOf(
            LauncherEngineItem("lantern", localizedEngineName("lantern", ls), ls.subLowLatency, palette.crystalAccent, VpnCoreType.LANTERN, enabled = true),
            LauncherEngineItem("firefox", localizedEngineName("firefox", ls), ls.subHighSpeed, palette.linaAccent, VpnCoreType.FIREFOX, enabled = true),
            LauncherEngineItem("ursa", localizedEngineName("ursa", ls), if (ls.lang == LunaLanguage.FARSI) "\u0636\u062F \u0641\u06CC\u0644\u062A\u0631" else "Anti-DPI", UrsaPolarGold, VpnCoreType.URSA, enabled = true),
            LauncherEngineItem("invoker", localizedEngineName("invoker", ls), ls.subSoon, palette.invokerAccent, null, enabled = false),
            LauncherEngineItem("wg", localizedEngineName("wg", ls), ls.subDisabled, Color(0xFFE53955), VpnCoreType.WIREGUARD, enabled = false),
            LauncherEngineItem("scanner", localizedEngineName("scanner", ls), ls.subDisabled, Color(0xFF00C2FF), null, enabled = false)
        )
    }

    BackHandler(enabled = currentRoute != LunaRoute.Hub) { currentRoute = LunaRoute.Hub }

    val usesEdgeToEdgeChrome = showBottomDock ||
        currentRoute == LunaRoute.Lantern ||
        currentRoute == LunaRoute.Firefox ||
        currentRoute == LunaRoute.Ursa

    val bg = when (currentRoute) {
        LunaRoute.Hub, LunaRoute.Invoker, LunaRoute.Account, LunaRoute.Settings, LunaRoute.Lantern, LunaRoute.Firefox, LunaRoute.Ursa ->
            Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd))
        LunaRoute.WireGuard -> Brush.verticalGradient(listOf(Color(0xFF1A0A12), Color(0xFF120C1E), Color(0xFF090B14)))
        LunaRoute.CleanIpScanner -> Brush.verticalGradient(listOf(Color(0xFF051824), Color(0xFF0A1424), Color(0xFF070A12)))
        else -> Brush.verticalGradient(listOf(palette.background, palette.backgroundEnd))
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = if (showBottomDock) 92.dp else 12.dp)
            )
        }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
        ) {
            AnimatedContent(
                targetState = currentRoute,
                transitionSpec = {
                    fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
                },
                label = "luna_route_transition",
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (usesEdgeToEdgeChrome) Modifier else Modifier.systemBarsPadding())
            ) { route ->
                when (route) {
                    LunaRoute.Hub -> LunaRedesignedHomePage(
                        lastCore = lastCore,
                        selectedCore = selectedCore,
                        vpnState = vpnState,
                        stats = stats,
                        coreError = coreError,
                        engines = launcherEngines,
                        themeMode = themeMode,
                        iranSmartRouting = iranSmartRouting,
                        linaFragmentEnabled = firefoxFragment,
                        linaSession = firefoxSession,
                        onCycleTheme = { onSelectTheme(themeMode.next()) },
                        onQuickConnectHero = { core ->
                            lastCore = core
                            LunaUiPrefs.setLastCore(ctx, core)
                            viewModel.selectCore(core)
                            onRequestConnect()
                        },
                        onOpenEngine = { item ->
                            if (item.enabled) {
                                when (item.coreType) {
                                    VpnCoreType.LANTERN -> {
                                        if (vpnState != VpnState.CONNECTED && vpnState != VpnState.CONNECTING) {
                                            lastCore = VpnCoreType.LANTERN
                                            LunaUiPrefs.setLastCore(ctx, VpnCoreType.LANTERN)
                                            viewModel.selectCore(VpnCoreType.LANTERN)
                                        }
                                        currentRoute = LunaRoute.Lantern
                                    }
                                    VpnCoreType.FIREFOX -> {
                                        if (vpnState != VpnState.CONNECTED && vpnState != VpnState.CONNECTING) {
                                            lastCore = VpnCoreType.FIREFOX
                                            LunaUiPrefs.setLastCore(ctx, VpnCoreType.FIREFOX)
                                            viewModel.selectCore(VpnCoreType.FIREFOX)
                                        }
                                        currentRoute = LunaRoute.Firefox
                                    }
                                    VpnCoreType.URSA -> {
                                        if (vpnState != VpnState.CONNECTED && vpnState != VpnState.CONNECTING) {
                                            lastCore = VpnCoreType.URSA
                                            LunaUiPrefs.setLastCore(ctx, VpnCoreType.URSA)
                                            viewModel.selectCore(VpnCoreType.URSA)
                                        }
                                        currentRoute = LunaRoute.Ursa
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    )

                    LunaRoute.Invoker -> LunaInvokerPage()

                    LunaRoute.Account -> LunaAccountPage(
                        approvedUser = approvedUser,
                        vpnState = vpnState,
                        selectedCore = selectedCore,
                        onRefreshStatus = { viewModel.refreshBetaStatus(silent = false) },
                        onSignOut = { viewModel.betaSignOut() }
                    )

                    LunaRoute.Settings -> LunaSettingsPage(
                        themeMode = themeMode,
                        language = language,
                        onSelectLanguage = onSelectLanguage,
                        onSelectTheme = onSelectTheme,
                        iranSmartRouting = iranSmartRouting,
                        onToggleSmartRouting = { viewModel.toggleIranSmartRouting(it) },
                        linaFragmentEnabled = firefoxFragment,
                        onToggleLinaFragment = { viewModel.toggleFirefoxFragment(it) },
                        approvedUser = approvedUser,
                        onOpenAccount = { currentRoute = LunaRoute.Account }
                    )

                    LunaRoute.Lantern -> LanternVpnPage(
                        vpnState = if (selectedCore == VpnCoreType.LANTERN) vpnState else VpnState.DISCONNECTED,
                        stats = if (selectedCore == VpnCoreType.LANTERN) stats else TrafficStats(),
                        coreError = if (selectedCore == VpnCoreType.LANTERN) coreError else null,
                        activeServerName = activeLanternServer,
                        hasRadiance = viewModel.hasLanternRadianceCore(),
                        iranSmartRouting = iranSmartRouting,
                        locations = lanternLocations,
                        selectedLocationId = selectedLanternId,
                        isRefreshing = isRefreshingLantern,
                        isBenchmarking = isBenchmarking,
                        onPrewarm = { viewModel.prewarmLantern() },
                        onBack = { currentRoute = LunaRoute.Hub },
                        onToggleConnect = {
                            lastCore = VpnCoreType.LANTERN
                            LunaUiPrefs.setLastCore(ctx, VpnCoreType.LANTERN)
                            viewModel.setPendingToggleCore(VpnCoreType.LANTERN)
                            onRequestConnect()
                        },
                        onToggleSmartRouting = { viewModel.toggleIranSmartRouting(it) },
                        onTestFastest = { viewModel.testAndSwitchFastestLantern() },
                        onSelectLocation = { viewModel.selectLanternLocation(it) },
                        onRefreshServers = { viewModel.refreshLanternFreeServers() }
                    )

                    LunaRoute.Ursa -> UrsaVpnPage(
                        vpnState = if (selectedCore == VpnCoreType.URSA) vpnState else VpnState.DISCONNECTED,
                        stats = if (selectedCore == VpnCoreType.URSA) stats else TrafficStats(),
                        coreError = if (selectedCore == VpnCoreType.URSA) coreError else null,
                        statusMsg = ursaStatusMsg,
                        hasCore = viewModel.vpnManager.isCoreAvailable(VpnCoreType.URSA),
                        session = ursaSession,
                        accounts = ursaAccounts,
                        showAddAccount = showAddUrsaAccount,
                        servers = ursaServers,
                        selectedHost = ursaSelectedHost,
                        isPinging = isPingingUrsa,
                        smartBypass = ursaSmartBypass,
                        fragmentEnabled = ursaFragment,
                        relayUrl = ursaRelayUrl,
                        authBusy = ursaAuthBusy,
                        onLoad = { viewModel.loadUrsaState() },
                        onBack = { currentRoute = LunaRoute.Hub },
                        onToggleConnect = {
                            lastCore = VpnCoreType.URSA
                            LunaUiPrefs.setLastCore(ctx, VpnCoreType.URSA)
                            viewModel.setPendingToggleCore(VpnCoreType.URSA)
                            onRequestConnect()
                        },
                        onLogin = { e, p, r -> viewModel.ursaLogin(e, p, r) },
                        onShowAddAccount = { viewModel.ursaShowAddAccount(it) },
                        onSwitchAccount = { viewModel.ursaSwitchAccount(it) },
                        onRemoveAccount = { viewModel.ursaRemoveAccount(it) },
                        onLogout = { viewModel.ursaLogout() },
                        onRefreshQuota = { viewModel.ursaRefreshQuota() },
                        onToggleSmartBypass = { viewModel.toggleUrsaSmartBypass(it) },
                        onToggleFragment = { viewModel.toggleUrsaFragment(it) },
                        onSelectServer = { viewModel.selectUrsaServer(it) },
                        onPingAll = { viewModel.pingUrsaServers() },
                        onAutoFastest = { viewModel.autoSelectFastestUrsa() },
                        onRefreshServers = { viewModel.refreshUrsaServers() },
                                                activeOtherCore = if (selectedCore != VpnCoreType.URSA && vpnState == VpnState.CONNECTED) selectedCore else null,
                        antiDpiMode = ursaAntiDpiMode,
                        scanSummary = ursaScanSummary,
                        onSelectAntiDpiMode = { viewModel.setUrsaAntiDpiMode(it) }
                    )

                    LunaRoute.Firefox -> FirefoxVpnPage(
                        vpnState = if (selectedCore == VpnCoreType.FIREFOX) vpnState else VpnState.DISCONNECTED,
                        stats = if (selectedCore == VpnCoreType.FIREFOX) stats else TrafficStats(),
                        coreError = if (selectedCore == VpnCoreType.FIREFOX) coreError else null,
                        statusMsg = firefoxStatusMsg,
                        hasCore = viewModel.vpnManager.isCoreAvailable(VpnCoreType.FIREFOX),
                        session = firefoxSession,
                        accounts = firefoxAccounts,
                        showAddAccount = showAddFirefoxAccount,
                        captchaImageDataUri = firefoxCaptchaImage,
                        servers = firefoxServers,
                        selectedHost = firefoxSelectedHost,
                        isPinging = isPingingFirefox,
                        fragmentEnabled = firefoxFragment,
                        protocol = firefoxProtocol,
                        relayUrl = firefoxRelayUrl,
                        authBusy = firefoxAuthBusy,
                        onLoad = { viewModel.loadFirefoxState() },
                        onBack = { currentRoute = LunaRoute.Hub },
                        onToggleConnect = {
                            lastCore = VpnCoreType.FIREFOX
                            LunaUiPrefs.setLastCore(ctx, VpnCoreType.FIREFOX)
                            viewModel.setPendingToggleCore(VpnCoreType.FIREFOX)
                            onRequestConnect()
                        },
                        onLogin = { e, p, r -> viewModel.firefoxLogin(e, p, r) },
                        onSubmitCaptcha = { viewModel.firefoxSubmitCaptcha(it) },
                        onVerifyCode = { viewModel.firefoxVerifyCode(it) },
                        onShowAddAccount = { viewModel.setShowAddFirefoxAccount(it) },
                        onSwitchAccount = { viewModel.firefoxSwitchAccount(it) },
                        onRemoveAccount = { viewModel.firefoxRemoveAccount(it) },
                        onRefreshQuota = { viewModel.firefoxRefreshQuota() },
                        onToggleFragment = { viewModel.toggleFirefoxFragment(it) },
                        onSelectProtocol = { viewModel.setFirefoxProtocol(it) },
                        onSelectServer = { viewModel.selectFirefoxServer(it) },
                        onPingServers = { viewModel.firefoxPingServers() },
                        onRefreshServers = { viewModel.refreshFirefoxServers() }
                    )

                    LunaRoute.WireGuard -> WireGuardVpnPage(
                        vpnState = if (selectedCore == VpnCoreType.WIREGUARD) vpnState else VpnState.DISCONNECTED,
                        stats = if (selectedCore == VpnCoreType.WIREGUARD) stats else TrafficStats(),
                        coreError = if (selectedCore == VpnCoreType.WIREGUARD) coreError else null,
                        profiles = profiles.filter { it.coreType == VpnCoreType.WIREGUARD },
                        selectedProfileId = selectedProfileId,
                        onBack = { currentRoute = LunaRoute.Hub },
                        onToggleConnect = { viewModel.setPendingToggleCore(VpnCoreType.WIREGUARD); onRequestConnect() },
                        onSelectProfile = { viewModel.selectProfile(it) },
                        onDeleteProfile = { viewModel.deleteProfile(it) },
                        onImportFile = onPickConfigFile,
                        onAddManualOrUrl = { showAddDialog = true }
                    )

                    LunaRoute.CleanIpScanner -> CleanIpScannerPage(
                        vpnState = vpnState,
                        onDisconnectVpn = onRequestConnect,
                        onBack = { currentRoute = LunaRoute.Hub },
                        onMessage = { viewModel.showMessage(it) }
                    )

                    is LunaRoute.Upcoming -> UpcomingCorePage(route.item) { currentRoute = LunaRoute.Hub }
                }
            }

            if (showBottomDock) {
                LunaFloatingBottomDock(
                    activeTab = activeDockTab,
                    onSelectTab = { tab ->
                        currentRoute = when (tab) {
                            LunaDockTab.HOME -> LunaRoute.Hub
                            LunaDockTab.INVOKER -> LunaRoute.Invoker
                            LunaDockTab.ACCOUNT -> LunaRoute.Account
                            LunaDockTab.SETTINGS -> LunaRoute.Settings
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
    if (showAccountDialog) {
        BetaAccountDialog(
            user = approvedUser,
            onDismiss = { showAccountDialog = false },
            onSignOut = { viewModel.betaSignOut() }
        )
    }

    if (showAddDialog) {
        AddConfigDialog(
            coreType = VpnCoreType.WIREGUARD,
            isLoading = isFetchingUrl,
            onDismiss = { showAddDialog = false },
            onAddManual = { name, conf -> viewModel.addManualProfile(name, VpnCoreType.WIREGUARD, conf); showAddDialog = false },
            onImportUrl = { name, url -> viewModel.importProfileFromUrl(name, VpnCoreType.WIREGUARD, url); showAddDialog = false }
        )
    }
}
@Composable
private fun LanternVpnPage(
    vpnState: VpnState,
    stats: TrafficStats,
    coreError: String?,
    activeServerName: String?,
    hasRadiance: Boolean,
    iranSmartRouting: Boolean,
    locations: List<LanternLocationItem>,
    selectedLocationId: String,
    isRefreshing: Boolean,
    isBenchmarking: Boolean,
    onPrewarm: () -> Unit,
    onBack: () -> Unit,
    onToggleConnect: () -> Unit,
    onToggleSmartRouting: (Boolean) -> Unit,
    onTestFastest: () -> Unit,
    onSelectLocation: (LanternLocationItem) -> Unit,
    onRefreshServers: () -> Unit
) {
    LaunchedEffect(Unit) { onPrewarm() }

    val ctx = LocalContext.current
    val palette = LocalLunaPalette.current
    val ls = LocalLunaStrings.current
    val accent = palette.crystalAccent
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var crystalMtu by remember { mutableIntStateOf(MtuPrefs.getLanternMtu(ctx)) }

    val isConnected = vpnState == VpnState.CONNECTED
    val isConnecting = vpnState == VpnState.CONNECTING
    val isDisconnecting = vpnState == VpnState.DISCONNECTING
    val isBusy = isConnected || isConnecting || isDisconnecting

    val selectedLoc = locations.firstOrNull { it.id == selectedLocationId }
    val autoLocation = locations.firstOrNull { it.isAuto }
    val countryLocations = locations.filter { !it.isAuto }

    val activeSubtitle = when {
        !hasRadiance -> ls.crystalNoCore
        isConnected && !activeServerName.isNullOrBlank() -> "${ls.crystalNodePrefix} $activeServerName"
        selectedLoc != null -> "${selectedLoc.flag} ${selectedLoc.title} \u00B7 ${selectedLoc.subtitle}"
        else -> ls.crystalAutoNodeSub
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LunaAtmosphereCanvas(
            accentColor = accent,
            secondaryColor = Color(0xFF38BDF8),
            isConnected = isConnected,
            isConnecting = isConnecting
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topInset + 88.dp,
                bottom = bottomInset + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Faceted Crystalline Prism Power Centerpiece
            item(key = "crystal_prism") {
                CrystalPowerPrism(
                    vpnState = vpnState,
                    accentColor = accent,
                    stats = stats,
                    activeSubtitle = activeSubtitle,
                    errorText = coreError,
                    enabled = hasRadiance && !isDisconnecting,
                    onToggle = onToggleConnect
                )
            }

            // 2-Column Tactile Bento Controls: Smart Routing + Fastest Benchmark
            item(key = "crystal_bento") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Left Bento Tile: Iran Smart Routing
                    LunaGlassCard(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 22.dp,
                        accentBorder = if (iranSmartRouting) accent else null,
                        contentPadding = PaddingValues(14.dp),
                        onClick = { onToggleSmartRouting(!iranSmartRouting) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(accent.copy(alpha = if (iranSmartRouting) 0.22f else 0.10f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Public, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (iranSmartRouting) palette.green.copy(alpha = 0.16f) else palette.surfaceElevated)
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (iranSmartRouting) ls.statusOn else ls.statusOff,
                                    color = if (iranSmartRouting) palette.green else palette.textMuted,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(ls.iranRoutingTitle, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(ls.iranRoutingSub, color = palette.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    // Right Bento Tile: Benchmark & Pick Fastest
                    LunaGlassCard(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 22.dp,
                        accentBorder = if (isBenchmarking) accent else null,
                        contentPadding = PaddingValues(14.dp),
                        onClick = { if (!isBenchmarking && !isBusy && hasRadiance) onTestFastest() }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isBenchmarking) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = accent)
                                } else {
                                    Icon(Icons.Default.Speed, null, tint = accent, modifier = Modifier.size(18.dp))
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isBusy) palette.amber.copy(alpha = 0.15f) else accent.copy(alpha = 0.15f))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (isBenchmarking) ls.statusScan else if (isBusy) ls.statusIdle else ls.statusRun,
                                    color = if (isBusy) palette.amber else accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(ls.autoFastestTitle, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (isBusy) ls.stopVpnFirst else ls.probeBestNode,
                            color = if (isBusy) palette.amber else palette.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Theme-aware MTU Card
            item(key = "crystal_mtu") {
                MtuSettingCard(
                    coreLabel = localizedEngineName("lantern", ls),
                    currentMtu = crystalMtu,
                    isConnected = isConnected,
                    onMtuChanged = { newMtu ->
                        crystalMtu = newMtu
                        MtuPrefs.setLanternMtu(ctx, newMtu)
                    }
                )
            }

            // Server Locations Header
            item(key = "crystal_servers_header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ls.crystalLocations,
                        color = palette.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.3.sp
                    )
                    Text(
                        text = if (isRefreshing) ls.refreshing else "${countryLocations.size} ${ls.serversWord}",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (autoLocation != null) {
                item(key = "crystal_auto_${autoLocation.id}") {
                    CrystalServerTile(
                        loc = autoLocation,
                        selected = autoLocation.id == selectedLocationId,
                        accent = accent,
                        onClick = { onSelectLocation(autoLocation) }
                    )
                }
            }

            items(countryLocations, key = { it.id }) { loc ->
                CrystalServerTile(
                    loc = loc,
                    selected = loc.id == selectedLocationId,
                    accent = accent,
                    onClick = { onSelectLocation(loc) }
                )
            }
        }

        LunaEngineTopBar(
            engineId = "lantern",
            title = localizedEngineName("lantern", ls),
            subtitle = ls.crystalTopSub,
            accentColor = accent,
            onBack = onBack,
            actions = {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.border, CircleShape)
                        .clickable(enabled = !isRefreshing, onClick = onRefreshServers),
                    contentAlignment = Alignment.Center
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = accent)
                    } else {
                        Icon(Icons.Default.Refresh, "Refresh Servers", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun CrystalServerTile(
    loc: LanternLocationItem,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val palette = LocalLunaPalette.current
    val ls = LocalLunaStrings.current
    val pingColor = when {
        loc.pingMs == null || loc.pingMs <= 0 -> palette.textMuted
        loc.pingMs < 220 -> palette.green
        loc.pingMs < 480 -> palette.amber
        else -> palette.red
    }

    LunaGlassCard(
        cornerRadius = 20.dp,
        accentBorder = if (selected) accent else null,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (selected) accent.copy(alpha = 0.18f) else palette.surfaceElevated)
                    .border(1.dp, if (selected) accent.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(text = loc.flag, fontSize = 19.sp)
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(loc.title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(loc.subtitle, color = palette.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (loc.pingMs != null && loc.pingMs > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(pingColor.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${loc.pingMs} ms",
                        color = pingColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    )
                }
            }

            if (selected) {
                Box(
                    modifier = Modifier.size(22.dp).clip(CircleShape).background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}
@Composable
private fun WireGuardVpnPage(
    vpnState: VpnState,
    stats: TrafficStats,
    coreError: String?,
    profiles: List<VpnProfile>,
    selectedProfileId: String?,
    onBack: () -> Unit,
    onToggleConnect: () -> Unit,
    onSelectProfile: (VpnProfile) -> Unit,
    onDeleteProfile: (VpnProfile) -> Unit,
    onImportFile: () -> Unit,
    onAddManualOrUrl: () -> Unit
) {
    val wgRed = Color(0xFFE53955)
    val statusColor = when (vpnState) {
        VpnState.CONNECTED -> LunaGreen
        VpnState.CONNECTING, VpnState.DISCONNECTING -> LunaAmber
        VpnState.ERROR -> LunaRed
        VpnState.DISCONNECTED -> wgRed
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp).clip(CircleShape).background(LunaGlass)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("WireGuard", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
                    Text("Fast UDP Tunnel (.conf)", fontSize = 11.sp, color = LunaTextMuted)
                }
                IconButton(onClick = onImportFile) { Icon(Icons.Default.UploadFile, "Import .conf", tint = LunaCyan) }
                IconButton(onClick = onAddManualOrUrl) { Icon(Icons.Default.Add, "Add Config", tint = Color.White) }
            }
        }

        item {
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(LunaGlass)
                    .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(26.dp)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(110.dp).clip(CircleShape).background(statusColor.copy(alpha = 0.2f))
                        .border(2.5.dp, statusColor, CircleShape).clickable { onToggleConnect() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Bolt, "Toggle WireGuard", tint = Color.White, modifier = Modifier.size(48.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(vpnState.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Text("↓ ${formatBytesShort(stats.rxBytes)}", color = LunaCyan, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("↑ ${formatBytesShort(stats.txBytes)}", color = LunaGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                if (!coreError.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(coreError, fontSize = 12.sp, color = LunaRed)
                }
            }
        }

        item {
            val ctx = LocalContext.current
            var wgMtu by remember { mutableIntStateOf(MtuPrefs.getWireGuardMtu(ctx)) }
            MtuSettingCard(
                coreLabel = "WireGuard",
                currentMtu = wgMtu,
                isConnected = vpnState == VpnState.CONNECTED || vpnState == VpnState.CONNECTING,
                onMtuChanged = { newMtu ->
                    wgMtu = newMtu
                    MtuPrefs.setWireGuardMtu(ctx, newMtu)
                }
            )
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onImportFile, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .conf")
                }
                Button(onClick = onAddManualOrUrl, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (LocalLunaStrings.current.lang == LunaLanguage.FARSI) "\u062C\u0627\u06CC\u200C\u06AF\u0630\u0627\u0631\u06CC / \u0644\u06CC\u0646\u06A9" else "Paste / URL")
                }
            }
        }

        item { Text("WireGuard Profiles (${profiles.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White) }

        if (profiles.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LunaGlass).border(1.dp, LunaBorder, RoundedCornerShape(18.dp)).padding(24.dp),
                    contentAlignment = Alignment.Center
                ) { Text("No .conf files yet. Tap \"Import .conf\" above.", color = LunaTextMuted, fontSize = 13.sp) }
            }
        } else {
            items(profiles, key = { it.id }) { profile ->
                val selected = profile.id == selectedProfileId
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(if (selected) wgRed.copy(alpha = 0.16f) else LunaGlass)
                        .border(1.dp, if (selected) wgRed else LunaBorder, RoundedCornerShape(18.dp))
                        .clickable { onSelectProfile(profile) }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(profile.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                        Text(profile.sourceUrl ?: "Local .conf profile", fontSize = 12.sp, color = LunaTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onDeleteProfile(profile) }) { Icon(Icons.Default.Delete, "Delete", tint = LunaTextMuted) }
                }
            }
        }
    }
}

@Composable
private fun UpcomingCorePage(item: CoreTileItem, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp).clip(CircleShape).background(LunaGlass)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
        }
        Spacer(Modifier.height(40.dp))
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(LunaGlass)
                .border(1.dp, item.accentColor.copy(alpha = 0.4f), RoundedCornerShape(26.dp)).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(item.accentColor.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                Icon(item.icon, null, tint = item.accentColor, modifier = Modifier.size(36.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(item.name, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(item.subtitle, fontSize = 13.sp, color = item.accentColor, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            Text(item.description, fontSize = 13.sp, color = LunaTextMuted)
            Spacer(Modifier.height(20.dp))
            Text("Core Integration Coming Soon", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LunaAmber)
        }
    }
}

@Composable
private fun AddConfigDialog(
    coreType: VpnCoreType,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onAddManual: (String, String) -> Unit,
    onImportUrl: (String, String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var configText by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LunaGlassElevated,
        title = { Text("Add ${coreType.displayName} Config", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text(if (LocalLunaStrings.current.lang == LunaLanguage.FARSI) "\u0645\u062A\u0646 \u06A9\u0627\u0646\u0641\u06CC\u06AF" else "Paste Config") })
                    FilterChip(selected = tab == 1, onClick = { tab = 1 }, leadingIcon = { Icon(Icons.Default.Link, null, Modifier.size(16.dp)) }, label = { Text(if (LocalLunaStrings.current.lang == LunaLanguage.FARSI) "\u0627\u0632 \u0644\u06CC\u0646\u06A9" else "From URL") })
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(if (LocalLunaStrings.current.lang == LunaLanguage.FARSI) "\u0646\u0627\u0645 \u067E\u0631\u0648\u0641\u0627\u06CC\u0644" else "Profile Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (tab == 0) {
                    OutlinedTextField(value = configText, onValueChange = { configText = it }, label = { Text("Paste [Interface] / [Peer] .conf") }, minLines = 5, maxLines = 8, modifier = Modifier.fillMaxWidth())
                } else {
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("https://example.com/wg0.conf") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(enabled = !isLoading, onClick = { if (tab == 0) onAddManual(name, configText) else onImportUrl(name, url) }) {
                Text(if (isLoading) (if (LocalLunaStrings.current.lang == LunaLanguage.FARSI) "\u062F\u0631 \u062D\u0627\u0644 \u062F\u0631\u06CC\u0627\u0641\u062A\u2026" else "Fetching\u2026") else (if (LocalLunaStrings.current.lang == LunaLanguage.FARSI) "\u0630\u062E\u06CC\u0631\u0647" else "Save"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(LocalLunaStrings.current.cancel) } }
    )
}

private fun formatBytesShort(bytes: Long): String {
    if (bytes < 1024) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1fK", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1fM", mb)
    return String.format("%.1fG", mb / 1024.0)
}