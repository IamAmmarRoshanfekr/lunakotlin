package com.luna.vpn.ui
import androidx.compose.runtime.mutableIntStateOf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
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
    data object Lantern : LunaRoute
    data object WireGuard : LunaRoute

    data object Firefox : LunaRoute

    data object CleanIpScanner : LunaRoute
    data class Upcoming(val item: CoreTileItem) : LunaRoute


}

@Composable
fun LunaScreen(
    viewModel: LunaViewModel,
    onRequestConnect: () -> Unit,
    onPickConfigFile: () -> Unit
) {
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
    var showAddDialog by remember { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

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

    // Strict root closed-beta gate: blocks Hub and EVERY core page unless Approved
    if (authState !is AuthUiState.Approved) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(LunaBgTop, LunaBgBottom, Color(0xFF090B14))))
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
                    onClearError = { viewModel.clearAuthError() }
                )
            }
        }
        return
    }

    val approvedUser = (authState as AuthUiState.Approved).user

    BackHandler(enabled = currentRoute != LunaRoute.Hub) { currentRoute = LunaRoute.Hub }

    val bg = when (currentRoute) {
        LunaRoute.Lantern -> Brush.verticalGradient(listOf(Color(0xFF061A1E), Color(0xFF0A1420), Color(0xFF070A12)))
        LunaRoute.WireGuard -> Brush.verticalGradient(listOf(Color(0xFF1A0A12), Color(0xFF120C1E), Color(0xFF090B14)))
        LunaRoute.Firefox -> Brush.verticalGradient(listOf(Color(0xFF1E0F24), Color(0xFF140B1A), Color(0xFF070A12)))
        LunaRoute.CleanIpScanner -> Brush.verticalGradient(listOf(Color(0xFF051824), Color(0xFF0A1424), Color(0xFF070A12)))
        else -> Brush.verticalGradient(listOf(LunaBgTop, LunaBgBottom, Color(0xFF090B14)))

    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        Box(Modifier.fillMaxSize().background(bg).padding(padding)) {
            when (val route = currentRoute) {
                LunaRoute.Hub -> LunaHubPage(
                    selectedCore = selectedCore,
                    vpnState = vpnState,
                    stats = stats,
                    isCoreAvailable = { viewModel.vpnManager.isCoreAvailable(it) },
                    onOpenCore = { item ->
                        when (item.coreType) {
                            VpnCoreType.LANTERN -> { viewModel.selectCore(VpnCoreType.LANTERN); currentRoute = LunaRoute.Lantern }
                            VpnCoreType.WIREGUARD -> { viewModel.selectCore(VpnCoreType.WIREGUARD); currentRoute = LunaRoute.WireGuard }
                            VpnCoreType.FIREFOX -> { viewModel.selectCore(VpnCoreType.FIREFOX); currentRoute = LunaRoute.Firefox }
                            null -> if (item.id == "scanner") currentRoute = LunaRoute.CleanIpScanner else currentRoute = LunaRoute.Upcoming(item)
                        }
                    },
                    onQuickDisconnect = onRequestConnect,
                    approvedUser = approvedUser,
                    onOpenAccount = { showAccountDialog = true }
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
                    onToggleConnect = { viewModel.selectCore(VpnCoreType.LANTERN); onRequestConnect() },
                    onToggleSmartRouting = { viewModel.toggleIranSmartRouting(it) },
                    onTestFastest = { viewModel.testAndSwitchFastestLantern() },
                    onSelectLocation = { viewModel.selectLanternLocation(it) },
                    onRefreshServers = { viewModel.refreshLanternFreeServers() }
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
                    onToggleConnect = { viewModel.selectCore(VpnCoreType.FIREFOX); onRequestConnect() },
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
                    onToggleConnect = { viewModel.selectCore(VpnCoreType.WIREGUARD); onRequestConnect() },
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
private fun LunaHubPage(
    selectedCore: VpnCoreType,
    vpnState: VpnState,
    stats: TrafficStats,
    isCoreAvailable: (VpnCoreType) -> Boolean,
    onOpenCore: (CoreTileItem) -> Unit,
    onQuickDisconnect: () -> Unit,
    approvedUser: BetaUser? = null,
    onOpenAccount: () -> Unit = {}
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LunaGlass)
                    .border(1.dp, LunaCyan.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFF7B61FF), Color(0xFF00D6B9)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.NightlightRound, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text("LUNA VPN", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = Color.White)
            }
            if (approvedUser != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(LunaGlass)
                        .border(1.dp, LunaGreen.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .clickable { onOpenAccount() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.VerifiedUser, null, tint = LunaGreen, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "${approvedUser.activeDevices}/${approvedUser.maxDevices}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            } else {
                Text("Multi-Core Hub", fontSize = 12.sp, color = LunaTextMuted)
            }
        }

        Spacer(Modifier.height(16.dp))

        if (vpnState == VpnState.CONNECTED || vpnState == VpnState.CONNECTING) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LunaGreen.copy(alpha = 0.14f)).border(1.dp, LunaGreen.copy(alpha = 0.45f), RoundedCornerShape(20.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Shield, null, tint = LunaGreen, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("${selectedCore.displayName} • ${vpnState.name}", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 14.sp)
                    Text("↓ ${formatBytesShort(stats.rxBytes)}   ↑ ${formatBytesShort(stats.txBytes)}", color = LunaGreen, fontSize = 12.sp)
                }
                TextButton(onClick = onQuickDisconnect) { Text("Disconnect", color = LunaRed, fontWeight = FontWeight.SemiBold) }
            }
            Spacer(Modifier.height(16.dp))
        }

        Text("Choose a VPN Core", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
        Text("Tap any engine to open its dedicated VPN screen", fontSize = 13.sp, color = LunaTextMuted)
        Spacer(Modifier.height(14.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(lunaCoreCatalog) { item ->
                val ready = item.enabled && (item.id == "scanner" || (item.coreType != null && isCoreAvailable(item.coreType)))
                val isRunning = item.enabled && item.coreType == selectedCore && vpnState == VpnState.CONNECTED
                val cardBg = if (item.enabled) LunaGlass else LunaGlass.copy(alpha = 0.42f)
                val cardBorder = when {
                    isRunning -> LunaGreen
                    item.enabled -> LunaBorder
                    else -> LunaBorder.copy(alpha = 0.45f)
                }
                val iconTint = if (item.enabled) item.accentColor else LunaTextMuted.copy(alpha = 0.6f)
                val iconBg = if (item.enabled) item.accentColor.copy(alpha = 0.18f) else LunaTextMuted.copy(alpha = 0.10f)
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardBg)
                        .border(if (isRunning) 1.5.dp else 1.dp, cardBorder, RoundedCornerShape(22.dp))
                        .then(if (item.enabled) Modifier.clickable { onOpenCore(item) } else Modifier)
                        .padding(16.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(iconBg), contentAlignment = Alignment.Center) {
                            Icon(item.icon, null, tint = iconTint, modifier = Modifier.size(22.dp))
                        }
                        Text(
                            text = when { !item.enabled -> "DISABLED"; isRunning -> "ACTIVE"; ready -> "OPEN"; else -> "SETUP" },
                            fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            color = when { !item.enabled -> LunaTextMuted.copy(alpha = 0.7f); isRunning -> LunaGreen; ready -> item.accentColor; else -> LunaTextMuted }
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(item.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (item.enabled) Color.White else Color.White.copy(alpha = 0.5f))
                    Spacer(Modifier.height(3.dp))
                    Text(item.subtitle, fontSize = 12.sp, color = if (item.enabled) LunaTextMuted else LunaTextMuted.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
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

    val lanternTeal = Color(0xFF00D6B9)
    val lanternGold = Color(0xFFFFCA58)
    val selectedLocation = remember(locations, selectedLocationId) {
        locations.firstOrNull { it.id == selectedLocationId } ?: locations.first()
    }
    val autoLocation = locations.firstOrNull { it.isAuto }
    val countryLocations = locations.filterNot { it.isAuto }

    val pulse by rememberInfiniteTransition(label = "p").animateFloat(
        initialValue = 1f,
        targetValue = if (vpnState == VpnState.CONNECTING || vpnState == VpnState.CONNECTED) 1.12f else 1.02f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "s"
    )
    val statusColor = when (vpnState) {
        VpnState.CONNECTED -> lanternTeal
        VpnState.CONNECTING, VpnState.DISCONNECTING -> lanternGold
        VpnState.ERROR -> LunaRed
        VpnState.DISCONNECTED -> Color(0xFF6E8696)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF10242B))) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Crystal", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
                    Text(
                        if (hasRadiance) "Iran Optimized • LocalDNS + Smart Route" else "Rebuild lantern-core.aar",
                        fontSize = 11.sp, color = if (hasRadiance) lanternTeal else lanternGold
                    )
                }
                IconButton(onClick = onRefreshServers, enabled = !isRefreshing, modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF10242B))) {
                    if (isRefreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = lanternTeal)
                    else Icon(Icons.Default.Refresh, "Refresh", tint = lanternTeal)
                }
            }
        }

        item {
            val isConnecting = vpnState == VpnState.CONNECTING
            val isDisconnecting = vpnState == VpnState.DISCONNECTING
            val isConnected = vpnState == VpnState.CONNECTED
            val isError = vpnState == VpnState.ERROR

            val heroTitle = when (vpnState) {
                VpnState.CONNECTED -> "Protected by Crystal"
                VpnState.CONNECTING -> "Connecting..."
                VpnState.DISCONNECTING -> "Disconnecting..."
                VpnState.ERROR -> "Connection Failed"
                VpnState.DISCONNECTED -> "Tap to Connect"
            }
            val buttonLabel = when (vpnState) {
                VpnState.CONNECTED -> "DISCONNECT"
                VpnState.CONNECTING -> "CANCEL"
                VpnState.DISCONNECTING -> "STOPPING..."
                VpnState.ERROR -> "RETRY"
                VpnState.DISCONNECTED -> "CONNECT"
            }
            val heroSubtitle = when {
                isConnected && !activeServerName.isNullOrBlank() -> "Active: $activeServerName"
                isConnecting -> "Verifying access & finding fastest route..."
                isDisconnecting -> "Closing secure tunnel..."
                isError -> "Tap Retry or pick another server"
                else -> "Selected: ${selectedLocation.title}"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xFF0C1C23))
                    .border(1.5.dp, statusColor.copy(alpha = if (isConnected || isError) 0.7f else 0.35f), RoundedCornerShape(26.dp))
                    .padding(vertical = 22.dp, horizontal = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(134.dp)
                        .scale(if (isConnecting || isConnected) pulse else 1f)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = if (isConnected) 0.22f else 0.12f))
                        .border(2.5.dp, statusColor, CircleShape)
                        .clickable(enabled = hasRadiance && !isDisconnecting) { onToggleConnect() }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        when (vpnState) {
                            VpnState.CONNECTING, VpnState.DISCONNECTING -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(36.dp),
                                    strokeWidth = 3.dp,
                                    color = statusColor
                                )
                            }
                            VpnState.CONNECTED -> {
                                Icon(Icons.Default.Shield, null, tint = statusColor, modifier = Modifier.size(40.dp))
                            }
                            VpnState.ERROR -> {
                                Icon(Icons.Default.Refresh, null, tint = statusColor, modifier = Modifier.size(40.dp))
                            }
                            VpnState.DISCONNECTED -> {
                                Icon(Icons.Default.PowerSettingsNew, null, tint = Color.White, modifier = Modifier.size(40.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = buttonLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (vpnState == VpnState.DISCONNECTED) Color.White else statusColor
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(heroTitle, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
                Spacer(Modifier.height(4.dp))
                Text(heroSubtitle, fontSize = 12.sp, color = if (isConnected) lanternTeal else Color(0xFF91B6C2))

                if (isConnected) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF08141A))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        Text("↓ ${formatBytesShort(stats.rxBytes)}", color = lanternTeal, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text("↑ ${formatBytesShort(stats.txBytes)}", color = lanternGold, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }

                if (!coreError.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LunaRed.copy(alpha = 0.14f))
                            .border(1.dp, LunaRed.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ErrorOutline, null, tint = LunaRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = coreError,
                            color = LunaRed,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF0E1D24))
                    .border(1.dp, if (iranSmartRouting) lanternTeal.copy(alpha = 0.5f) else Color(0xFF1E3742), RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AltRoute, null, tint = lanternTeal, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Iran Smart Routing", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                    Text(
                        if (iranSmartRouting) "Bypass .ir sites & banking apps directly (Faster)" else "100% Full Tunnel (All traffic via VPN)",
                        fontSize = 11.sp, color = Color(0xFF91B6C2)
                    )
                }
                Switch(
                    checked = iranSmartRouting,
                    onCheckedChange = onToggleSmartRouting,
                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF061A1E), checkedTrackColor = lanternTeal)
                )
            }
        }

        item {
            val ctx = LocalContext.current
            var lanternMtu by remember { mutableIntStateOf(MtuPrefs.getLanternMtu(ctx)) }
            MtuSettingCard(
                coreLabel = "Crystal",
                currentMtu = lanternMtu,
                isConnected = vpnState == VpnState.CONNECTED || vpnState == VpnState.CONNECTING,
                onMtuChanged = { newMtu ->
                    lanternMtu = newMtu
                    MtuPrefs.setLanternMtu(ctx, newMtu)
                }
            )
        }
        item {
            val isVpnBusy = vpnState == VpnState.CONNECTED || vpnState == VpnState.CONNECTING || vpnState == VpnState.DISCONNECTING
            val btnAccent = if (isVpnBusy) lanternGold else lanternTeal
            Button(
                onClick = onTestFastest,
                enabled = !isBenchmarking && hasRadiance,
                colors = ButtonDefaults.buttonColors(
                    containerColor = btnAccent.copy(alpha = if (isVpnBusy) 0.14f else 0.2f),
                    contentColor = btnAccent
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).border(1.dp, btnAccent.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            ) {
                if (isBenchmarking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = lanternTeal)
                    Spacer(Modifier.width(10.dp))
                    Text("Testing Server Pings...", fontWeight = FontWeight.SemiBold)
                } else if (isVpnBusy) {
                    Icon(Icons.Default.Warning, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Disconnect VPN to Ping Servers", fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(Icons.Default.Speed, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Test Ping & Auto-Switch Fastest", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (autoLocation != null) {
            item {
                val isSelected = autoLocation.id == selectedLocationId
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(if (isSelected) lanternTeal.copy(alpha = 0.16f) else Color(0xFF0E1D24))
                        .border(if (isSelected) 1.5.dp else 1.dp, if (isSelected) lanternTeal else Color(0xFF1E3742), RoundedCornerShape(20.dp))
                        .clickable { onSelectLocation(autoLocation) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(autoLocation.flag, fontSize = 26.sp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(autoLocation.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                        Text(autoLocation.subtitle, fontSize = 12.sp, color = Color(0xFF91B6C2))
                    }
                    Icon(if (isSelected) Icons.Default.CheckCircle else Icons.Default.ChevronRight, null, tint = if (isSelected) lanternTeal else Color(0xFF5D7B87))
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Countries & Free Servers", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                Text("${countryLocations.size} locations", fontSize = 12.sp, color = Color(0xFF7FA3B0))
            }
        }

        items(countryLocations, key = { it.id }) { loc ->
            val isSelected = loc.id == selectedLocationId
            val pingColor = when {
                loc.pingMs == null -> Color(0xFF7FA3B0)
                loc.pingMs < 250 -> LunaGreen
                loc.pingMs < 600 -> lanternGold
                else -> LunaRed
            }
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(if (isSelected) lanternTeal.copy(alpha = 0.14f) else Color(0xFF0C1A21))
                    .border(if (isSelected) 1.5.dp else 1.dp, if (isSelected) lanternTeal else Color(0xFF1A303B), RoundedCornerShape(18.dp))
                    .clickable { onSelectLocation(loc) }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(loc.flag, fontSize = 24.sp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(loc.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                        if (loc.isLiveNode) {
                            Spacer(Modifier.width(8.dp))
                            Text("LIVE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = lanternTeal)
                        }
                    }
                    Text(loc.subtitle, fontSize = 12.sp, color = Color(0xFF7FA3B0), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (loc.pingMs != null) {
                    Text("${loc.pingMs} ms", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pingColor, modifier = Modifier.padding(end = 10.dp))
                }
                Icon(
                    if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    null, tint = if (isSelected) lanternTeal else Color(0xFF3E5A66), modifier = Modifier.size(20.dp)
                )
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
                    Text("Paste / URL")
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
                    FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Paste Config") })
                    FilterChip(selected = tab == 1, onClick = { tab = 1 }, leadingIcon = { Icon(Icons.Default.Link, null, Modifier.size(16.dp)) }, label = { Text("From URL") })
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Profile Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (tab == 0) {
                    OutlinedTextField(value = configText, onValueChange = { configText = it }, label = { Text("Paste [Interface] / [Peer] .conf") }, minLines = 5, maxLines = 8, modifier = Modifier.fillMaxWidth())
                } else {
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("https://example.com/wg0.conf") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(enabled = !isLoading, onClick = { if (tab == 0) onAddManual(name, configText) else onImportUrl(name, url) }) {
                Text(if (isLoading) "Fetching..." else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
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