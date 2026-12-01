package com.luna.vpn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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

private data class CoreTileItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val description: String,
    val icon: ImageVector,
    val accentColor: Color,
    val coreType: VpnCoreType? = null
)

private val lunaCoreCatalog = listOf(
    CoreTileItem(
        id = "lantern",
        name = "Lantern",
        subtitle = "Auto & Free Countries",
        description = "Censorship-resistant Radiance Go engine with smart Auto routing and global free servers.",
        icon = Icons.Default.Lightbulb,
        accentColor = Color(0xFF00D6B9),
        coreType = VpnCoreType.LANTERN
    ),
    CoreTileItem(
        id = "wg",
        name = "WireGuard",
        subtitle = "Fast .conf UDP Tunnel",
        description = "Modern high-speed encrypted UDP VPN. Import .conf files or paste configs directly.",
        icon = Icons.Default.Bolt,
        accentColor = Color(0xFFE53955),
        coreType = VpnCoreType.WIREGUARD
    ),
    CoreTileItem("warp", "WARP", "Cloudflare", "Fast Cloudflare WireGuard edge network.", Icons.Default.Layers, Color(0xFFFF8A2B)),
    CoreTileItem("psiphon", "Psiphon", "Obfuscated", "Multi-protocol SSH/VPN circumvention.", Icons.Default.Security, Color(0xFFFF5252)),
    CoreTileItem("tor", "Tor", "Onion Net", "Multi-hop anonymous Onion routing.", Icons.Default.Public, Color(0xFF9C5BFF)),
    CoreTileItem("singbox", "Sing-Box", "Universal", "All-in-one proxy platform (VLESS, Hysteria2, TUIC).", Icons.Default.Hub, Color(0xFF38BDF8)),
    CoreTileItem("xray", "Xray", "VLESS / REALITY", "Advanced anti-DPI XTLS REALITY core.", Icons.Default.Router, Color(0xFF6366F1)),
    CoreTileItem("masque", "MASQUE", "HTTP/3 QUIC", "Next-gen HTTP/3 proxying over QUIC.", Icons.Default.Dns, Color(0xFF3B82F6))
)

private sealed interface LunaRoute {
    data object Hub : LunaRoute
    data object Lantern : LunaRoute
    data object WireGuard : LunaRoute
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
    val selectedLanternLocationId by viewModel.selectedLanternLocationId.collectAsStateWithLifecycle()
    val isRefreshingLantern by viewModel.isRefreshingLantern.collectAsStateWithLifecycle()

    var currentRoute by remember { mutableStateOf<LunaRoute>(LunaRoute.Hub) }
    var showAddDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = currentRoute != LunaRoute.Hub) {
        currentRoute = LunaRoute.Hub
    }

    LaunchedEffect(uiMessage) {
        uiMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUiMessage()
        }
    }

    val backgroundBrush = when (currentRoute) {
        LunaRoute.Lantern -> Brush.verticalGradient(
            listOf(Color(0xFF061A1E), Color(0xFF0A1420), Color(0xFF070A12))
        )
        LunaRoute.WireGuard -> Brush.verticalGradient(
            listOf(Color(0xFF1A0A12), Color(0xFF120C1E), Color(0xFF090B14))
        )
        else -> Brush.verticalGradient(
            listOf(LunaBgTop, LunaBgBottom, Color(0xFF090B14))
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundBrush)
                .padding(padding)
        ) {
            when (val route = currentRoute) {
                LunaRoute.Hub -> LunaHubPage(
                    selectedCore = selectedCore,
                    vpnState = vpnState,
                    stats = stats,
                    isCoreAvailable = { viewModel.vpnManager.isCoreAvailable(it) },
                    onOpenCore = { item ->
                        when (item.coreType) {
                            VpnCoreType.LANTERN -> {
                                viewModel.selectCore(VpnCoreType.LANTERN)
                                currentRoute = LunaRoute.Lantern
                            }
                            VpnCoreType.WIREGUARD -> {
                                viewModel.selectCore(VpnCoreType.WIREGUARD)
                                currentRoute = LunaRoute.WireGuard
                            }
                            null -> currentRoute = LunaRoute.Upcoming(item)
                        }
                    },
                    onQuickDisconnect = onRequestConnect
                )

                LunaRoute.Lantern -> LanternVpnPage(
                    vpnState = if (selectedCore == VpnCoreType.LANTERN) vpnState else VpnState.DISCONNECTED,
                    coreError = if (selectedCore == VpnCoreType.LANTERN) coreError else null,
                    hasRadiance = viewModel.hasLanternRadianceCore(),
                    locations = lanternLocations,
                    selectedLocationId = selectedLanternLocationId,
                    isRefreshing = isRefreshingLantern,
                    onBack = { currentRoute = LunaRoute.Hub },
                    onToggleConnect = {
                        viewModel.selectCore(VpnCoreType.LANTERN)
                        onRequestConnect()
                    },
                    onSelectLocation = { viewModel.selectLanternLocation(it) },
                    onRefreshServers = { viewModel.refreshLanternFreeServers() }
                )

                LunaRoute.WireGuard -> WireGuardVpnPage(
                    vpnState = if (selectedCore == VpnCoreType.WIREGUARD) vpnState else VpnState.DISCONNECTED,
                    stats = if (selectedCore == VpnCoreType.WIREGUARD) stats else TrafficStats(),
                    coreError = if (selectedCore == VpnCoreType.WIREGUARD) coreError else null,
                    profiles = profiles.filter { it.coreType == VpnCoreType.WIREGUARD },
                    selectedProfileId = selectedProfileId,
                    onBack = { currentRoute = LunaRoute.Hub },
                    onToggleConnect = {
                        viewModel.selectCore(VpnCoreType.WIREGUARD)
                        onRequestConnect()
                    },
                    onSelectProfile = { viewModel.selectProfile(it) },
                    onDeleteProfile = { viewModel.deleteProfile(it) },
                    onImportFile = onPickConfigFile,
                    onAddManualOrUrl = { showAddDialog = true }
                )

                is LunaRoute.Upcoming -> UpcomingCorePage(
                    item = route.item,
                    onBack = { currentRoute = LunaRoute.Hub }
                )
            }
        }
    }

    if (showAddDialog) {
        AddConfigDialog(
            coreType = VpnCoreType.WIREGUARD,
            isLoading = isFetchingUrl,
            onDismiss = { showAddDialog = false },
            onAddManual = { name, conf ->
                viewModel.addManualProfile(name, VpnCoreType.WIREGUARD, conf)
                showAddDialog = false
            },
            onImportUrl = { name, url ->
                viewModel.importProfileFromUrl(name, VpnCoreType.WIREGUARD, url)
                showAddDialog = false
            }
        )
    }
}

/* =========================== HUB PAGE =========================== */

@Composable
private fun LunaHubPage(
    selectedCore: VpnCoreType,
    vpnState: VpnState,
    stats: TrafficStats,
    isCoreAvailable: (VpnCoreType) -> Boolean,
    onOpenCore: (CoreTileItem) -> Unit,
    onQuickDisconnect: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LunaGlass)
                    .border(1.dp, LunaBorder, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.NightlightRound, null, tint = LunaCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("LUNA VPN", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
            }
            Text(
                text = "Multi-Core Hub",
                fontSize = 12.sp,
                color = LunaTextMuted
            )
        }

        Spacer(Modifier.height(16.dp))

        // Active tunnel status card
        if (vpnState == VpnState.CONNECTED || vpnState == VpnState.CONNECTING) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(LunaGreen.copy(alpha = 0.14f))
                    .border(1.dp, LunaGreen.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Shield, null, tint = LunaGreen, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${selectedCore.displayName} • ${vpnState.name}",
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "↓ ${formatBytesShort(stats.rxBytes)}   ↑ ${formatBytesShort(stats.txBytes)}",
                        color = LunaGreen,
                        fontSize = 12.sp
                    )
                }
                TextButton(onClick = onQuickDisconnect) {
                    Text("Disconnect", color = LunaRed, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Text(
            text = "Choose a VPN Core",
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            color = Color.White
        )
        Text(
            text = "Tap any engine to open its dedicated VPN screen",
            fontSize = 13.sp,
            color = LunaTextMuted
        )

        Spacer(Modifier.height(14.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(lunaCoreCatalog) { item ->
                val ready = item.coreType != null && isCoreAvailable(item.coreType)
                val isRunning = item.coreType == selectedCore && vpnState == VpnState.CONNECTED
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(LunaGlass)
                        .border(
                            width = if (isRunning) 1.5.dp else 1.dp,
                            color = if (isRunning) LunaGreen else LunaBorder,
                            shape = RoundedCornerShape(22.dp)
                        )
                        .clickable { onOpenCore(item) }
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(item.accentColor.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(item.icon, null, tint = item.accentColor, modifier = Modifier.size(22.dp))
                        }
                        Text(
                            text = when {
                                isRunning -> "ACTIVE"
                                ready -> "OPEN"
                                item.coreType != null -> "SETUP"
                                else -> "SOON"
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                isRunning -> LunaGreen
                                ready -> item.accentColor
                                else -> LunaTextMuted
                            }
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(item.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = item.subtitle,
                        fontSize = 12.sp,
                        color = LunaTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/* =========================== REDESIGNED LANTERN PAGE =========================== */

@Composable
private fun LanternVpnPage(
    vpnState: VpnState,
    coreError: String?,
    hasRadiance: Boolean,
    locations: List<LanternLocationItem>,
    selectedLocationId: String,
    isRefreshing: Boolean,
    onBack: () -> Unit,
    onToggleConnect: () -> Unit,
    onSelectLocation: (LanternLocationItem) -> Unit,
    onRefreshServers: () -> Unit
) {
    val lanternTeal = Color(0xFF00D6B9)
    val lanternGold = Color(0xFFFFCA58)

    val selectedLocation = remember(locations, selectedLocationId) {
        locations.firstOrNull { it.id == selectedLocationId } ?: locations.first()
    }
    val autoLocation = locations.firstOrNull { it.isAuto }
    val countryLocations = locations.filterNot { it.isAuto }

    val pulseTransition = rememberInfiniteTransition(label = "lanternPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (vpnState == VpnState.CONNECTING || vpnState == VpnState.CONNECTED) 1.12f else 1.02f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "pulse"
    )

    val statusColor = when (vpnState) {
        VpnState.CONNECTED -> lanternTeal
        VpnState.CONNECTING, VpnState.DISCONNECTING -> lanternGold
        VpnState.ERROR -> LunaRed
        VpnState.DISCONNECTED -> Color(0xFF6E8696)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top App Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10242B))
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Lantern", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
                    Text(
                        text = if (hasRadiance) "Radiance Free Core Ready" else "Old AAR detected — rebuild needed",
                        fontSize = 11.sp,
                        color = if (hasRadiance) lanternTeal else lanternGold
                    )
                }
                IconButton(
                    onClick = onRefreshServers,
                    enabled = !isRefreshing,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10242B))
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = lanternTeal
                        )
                    } else {
                        Icon(Icons.Default.Refresh, "Refresh Free Servers", tint = lanternTeal)
                    }
                }
            }
        }

        // Rebuild warning banner if AAR is still old tun2socks-only
        if (!hasRadiance) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(lanternGold.copy(alpha = 0.14f))
                        .border(1.dp, lanternGold.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Default.Warning, null, tint = lanternGold, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Your current lantern-core.aar only has tun2socks (no Radiance engine). Rebuild & replace app/libs/lantern-core.aar so free servers can connect.",
                        fontSize = 12.sp,
                        color = Color(0xFFFFE7B3)
                    )
                }
            }
        }

        // Hero Glowing Power Orb
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFF0D2028))
                    .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
                    .padding(vertical = 28.dp, horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(156.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(statusColor.copy(alpha = 0.14f))
                    )
                    Box(
                        modifier = Modifier
                            .size(124.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(statusColor.copy(alpha = 0.38f), Color(0xFF08161C))
                                )
                            )
                            .border(2.5.dp, statusColor, CircleShape)
                            .clickable { onToggleConnect() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PowerSettingsNew,
                            contentDescription = "Connect Lantern",
                            tint = Color.White,
                            modifier = Modifier.size(50.dp)
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    text = when (vpnState) {
                        VpnState.CONNECTED -> "Protected by Lantern"
                        VpnState.CONNECTING -> "Finding Free Route..."
                        VpnState.DISCONNECTING -> "Disconnecting..."
                        VpnState.ERROR -> "Connection Failed"
                        VpnState.DISCONNECTED -> "Tap to Connect"
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = Color.White
                )

                Spacer(Modifier.height(6.dp))

                Text(
                    text = "${selectedLocation.flag}  ${selectedLocation.title}",
                    fontSize = 13.sp,
                    color = lanternTeal,
                    fontWeight = FontWeight.Medium
                )

                if (!coreError.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = coreError,
                        fontSize = 12.sp,
                        color = LunaRed
                    )
                }
            }
        }

        // Auto Fastest Card
        if (autoLocation != null) {
            item {
                val isSelected = autoLocation.id == selectedLocationId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (isSelected) lanternTeal.copy(alpha = 0.16f) else Color(0xFF0E1D24)
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) lanternTeal else Color(0xFF1E3742),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .clickable { onSelectLocation(autoLocation) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(autoLocation.flag, fontSize = 26.sp)
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = autoLocation.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                        Text(
                            text = autoLocation.subtitle,
                            fontSize = 12.sp,
                            color = Color(0xFF91B6C2)
                        )
                    }
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, null, tint = lanternTeal, modifier = Modifier.size(22.dp))
                    } else {
                        Icon(Icons.Default.ChevronRight, null, tint = Color(0xFF5D7B87))
                    }
                }
            }
        }

        // Countries Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Countries & Free Servers",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = Color.White
                )
                Text(
                    text = "${countryLocations.size} locations",
                    fontSize = 12.sp,
                    color = Color(0xFF7FA3B0)
                )
            }
        }

        // Country List
        items(countryLocations, key = { it.id }) { loc ->
            val isSelected = loc.id == selectedLocationId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isSelected) lanternTeal.copy(alpha = 0.14f) else Color(0xFF0C1A21))
                    .border(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) lanternTeal else Color(0xFF1A303B),
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable { onSelectLocation(loc) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(loc.flag, fontSize = 24.sp)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = loc.title,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = Color.White
                        )
                        if (loc.isLiveNode) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "LIVE",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = lanternTeal
                            )
                        }
                    }
                    Text(
                        text = loc.subtitle,
                        fontSize = 12.sp,
                        color = Color(0xFF7FA3B0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isSelected) {
                    Icon(Icons.Default.CheckCircle, null, tint = lanternTeal, modifier = Modifier.size(22.dp))
                } else {
                    Icon(Icons.Default.RadioButtonUnchecked, null, tint = Color(0xFF3E5A66), modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/* =========================== DEDICATED WIREGUARD PAGE =========================== */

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
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(LunaGlass)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("WireGuard", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
                    Text("Fast UDP Tunnel (.conf)", fontSize = 11.sp, color = LunaTextMuted)
                }
                IconButton(onClick = onImportFile) {
                    Icon(Icons.Default.UploadFile, "Import .conf", tint = LunaCyan)
                }
                IconButton(onClick = onAddManualOrUrl) {
                    Icon(Icons.Default.Add, "Add Config", tint = Color.White)
                }
            }
        }

        // Power + Stats Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(LunaGlass)
                    .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(26.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.2f))
                        .border(2.5.dp, statusColor, CircleShape)
                        .clickable { onToggleConnect() },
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onImportFile,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .conf")
                }
                Button(
                    onClick = onAddManualOrUrl,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste / URL")
                }
            }
        }

        item {
            Text(
                text = "WireGuard Profiles (${profiles.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = Color.White
            )
        }

        if (profiles.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LunaGlass)
                        .border(1.dp, LunaBorder, RoundedCornerShape(18.dp))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No .conf files yet. Tap \"Import .conf\" above.",
                        color = LunaTextMuted,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            items(profiles, key = { it.id }) { profile ->
                val selected = profile.id == selectedProfileId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (selected) wgRed.copy(alpha = 0.16f) else LunaGlass)
                        .border(
                            1.dp,
                            if (selected) wgRed else LunaBorder,
                            RoundedCornerShape(18.dp)
                        )
                        .clickable { onSelectProfile(profile) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                        Text(
                            text = profile.sourceUrl ?: "Local .conf profile",
                            fontSize = 12.sp,
                            color = LunaTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onDeleteProfile(profile) }) {
                        Icon(Icons.Default.Delete, "Delete", tint = LunaTextMuted)
                    }
                }
            }
        }
    }
}

/* =========================== UPCOMING CORE PAGE =========================== */

@Composable
private fun UpcomingCorePage(
    item: CoreTileItem,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(LunaGlass)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
        }
        Spacer(Modifier.height(40.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(LunaGlass)
                .border(1.dp, item.accentColor.copy(alpha = 0.4f), RoundedCornerShape(26.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(item.accentColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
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

/* =========================== ADD CONFIG DIALOG =========================== */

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
                    FilterChip(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        leadingIcon = { Icon(Icons.Default.Link, null, Modifier.size(16.dp)) },
                        label = { Text("From URL") }
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (tab == 0) {
                    OutlinedTextField(
                        value = configText,
                        onValueChange = { configText = it },
                        label = { Text("Paste [Interface] / [Peer] .conf") },
                        minLines = 5,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("https://example.com/wg0.conf") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isLoading,
                onClick = {
                    if (tab == 0) onAddManual(name, configText)
                    else onImportUrl(name, url)
                }
            ) {
                Text(if (isLoading) "Fetching..." else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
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