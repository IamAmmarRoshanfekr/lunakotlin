package com.luna.vpn.ui
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luna.vpn.core.VpnCoreType
import com.luna.vpn.core.VpnProfile
import com.luna.vpn.core.VpnState
import com.luna.vpn.ui.theme.*
import kotlinx.coroutines.launch

private enum class BottomTab(val label: String, val icon: ImageVector) {
    HUB("Hub", Icons.Default.GridView),
    PROFILES("Profiles", Icons.Default.Folder),
    CORES("Cores", Icons.Default.Tune)
}

private data class CoreTileItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentColor: Color,
    val coreType: VpnCoreType? = null // null = upcoming core
)

private val lunaCoreCatalog = listOf(
    CoreTileItem("wg", "WireGuard", "Fast UDP", Icons.Default.Bolt, Color(0xFFE53955), VpnCoreType.WIREGUARD),
    CoreTileItem("lantern", "Lantern", "Go Core", Icons.Default.Lightbulb, Color(0xFF00C2D1), VpnCoreType.LANTERN),
    CoreTileItem("warp", "WARP", "Cloudflare", Icons.Default.Layers, Color(0xFFFF8A2B)),
    CoreTileItem("psiphon", "Psiphon", "Obfuscated", Icons.Default.Security, Color(0xFFFF5252)),
    CoreTileItem("tor", "Tor", "Onion Net", Icons.Default.Public, Color(0xFF9C5BFF)),
    CoreTileItem("singbox", "Sing-Box", "Universal", Icons.Default.Hub, Color(0xFF38BDF8)),
    CoreTileItem("xray", "Xray", "VLESS/VMess", Icons.Default.Router, Color(0xFF6366F1)),
    CoreTileItem("masque", "MASQUE", "HTTP/3", Icons.Default.Dns, Color(0xFF3B82F6)),
    CoreTileItem("geph", "Geph", "Anti-DPI", Icons.Default.Cloud, Color(0xFF2DD4BF))
)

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

    var currentTab by remember { mutableStateOf(BottomTab.HUB) }
    var filterIndex by remember { mutableIntStateOf(0) } // 0 = All, 1 = Ready, 2 = Upcoming
    var showAddDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(uiMessage) {
        uiMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUiMessage()
        }
    }

    val activeProfile = remember(profiles, selectedProfileId) {
        profiles.firstOrNull { it.id == selectedProfileId }
    }

    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(LunaBgTop, LunaBgBottom, Color(0xFF090B14))
    )

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 84.dp)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundBrush)
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Lunar Status Bar
                LunaTopBar(
                    rxBytes = stats.rxBytes,
                    txBytes = stats.txBytes,
                    onPickFile = onPickConfigFile,
                    onAddClick = { showAddDialog = true }
                )

                // Tab Content
                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        BottomTab.HUB -> HubTabContent(
                            selectedCore = selectedCore,
                            activeProfile = activeProfile,
                            vpnState = vpnState,
                            coreError = coreError,
                            filterIndex = filterIndex,
                            onFilterChange = { filterIndex = it },
                            isCoreAvailable = { viewModel.vpnManager.isCoreAvailable(it) },
                            onRequestConnect = onRequestConnect,
                            onOpenProfiles = { currentTab = BottomTab.PROFILES },
                            onTileClick = { item ->
                                if (item.coreType != null) {
                                    viewModel.selectCore(item.coreType)
                                } else {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(
                                            "${item.name} core will be added next!"
                                        )
                                    }
                                }
                            }
                        )

                        BottomTab.PROFILES -> ProfilesTabContent(
                            selectedCore = selectedCore,
                            profiles = profiles.filter { it.coreType == selectedCore },
                            selectedProfileId = selectedProfileId,
                            onSelectCore = { viewModel.selectCore(it) },
                            onSelectProfile = { viewModel.selectProfile(it) },
                            onDeleteProfile = { viewModel.deleteProfile(it) },
                            onAddClick = { showAddDialog = true },
                            onImportFile = onPickConfigFile
                        )

                        BottomTab.CORES -> CoresStatusTabContent(
                            isCoreAvailable = { viewModel.vpnManager.isCoreAvailable(it) },
                            selectedCore = selectedCore,
                            onSelectCore = {
                                viewModel.selectCore(it)
                                currentTab = BottomTab.HUB
                            }
                        )
                    }
                }
            }

            // Floating Lunar Pill Dock at Bottom
            LunaFloatingDock(
                currentTab = currentTab,
                onTabSelected = { currentTab = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            )
        }
    }

    if (showAddDialog) {
        AddConfigDialog(
            coreType = selectedCore,
            isLoading = isFetchingUrl,
            onDismiss = { showAddDialog = false },
            onAddManual = { name, conf ->
                viewModel.addManualProfile(name, selectedCore, conf)
                showAddDialog = false
            },
            onImportUrl = { name, url ->
                viewModel.importProfileFromUrl(name, selectedCore, url)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun LunaTopBar(
    rxBytes: Long,
    txBytes: Long,
    onPickFile: () -> Unit,
    onAddClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Left: Luna Brand Pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(LunaGlass)
                .border(1.dp, LunaBorder, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Icon(
                imageVector = Icons.Default.NightlightRound,
                contentDescription = null,
                tint = LunaCyan,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "LUNA",
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                fontSize = 13.sp,
                color = Color.White
            )
        }

        // Right: Live Traffic Counters + Quick Import
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(LunaGlass)
                    .border(1.dp, LunaBorder, RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.ArrowDownward, null, tint = LunaCyan, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(2.dp))
                Text(formatBytesShort(rxBytes), fontSize = 11.sp, color = Color.White)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Default.ArrowUpward, null, tint = LunaAccent, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(2.dp))
                Text(formatBytesShort(txBytes), fontSize = 11.sp, color = Color.White)
            }

            IconButton(
                onClick = onPickFile,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(LunaGlass)
                    .border(1.dp, LunaBorder, CircleShape)
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = "Import .conf", tint = LunaCyan, modifier = Modifier.size(16.dp))
            }

            IconButton(
                onClick = onAddClick,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(LunaAccent.copy(alpha = 0.25f))
                    .border(1.dp, LunaAccent, CircleShape)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Config", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun HubTabContent(
    selectedCore: VpnCoreType,
    activeProfile: VpnProfile?,
    vpnState: VpnState,
    coreError: String?,
    filterIndex: Int,
    onFilterChange: (Int) -> Unit,
    isCoreAvailable: (VpnCoreType) -> Boolean,
    onRequestConnect: () -> Unit,
    onOpenProfiles: () -> Unit,
    onTileClick: (CoreTileItem) -> Unit
) {
    val activeCatalogItem = remember(selectedCore) {
        lunaCoreCatalog.firstOrNull { it.coreType == selectedCore } ?: lunaCoreCatalog.first()
    }

    val filteredCores = remember(filterIndex) {
        when (filterIndex) {
            1 -> lunaCoreCatalog.filter { it.coreType != null }
            2 -> lunaCoreCatalog.filter { it.coreType == null }
            else -> lunaCoreCatalog
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Hero Quick-Connect Glass Card
        item {
            ActiveCoreHeroCard(
                coreItem = activeCatalogItem,
                profileName = activeProfile?.name ?: "No profile selected",
                vpnState = vpnState,
                isAvailable = isCoreAvailable(selectedCore),
                errorText = coreError,
                onConnectClick = onRequestConnect,
                onManageConfigs = onOpenProfiles
            )
        }

        // 2. Section Header + Filter Pills
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "VPN Cores",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("All", "Active", "Soon").forEachIndexed { idx, label ->
                        val selected = filterIndex == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) LunaAccent else LunaGlass)
                                .border(
                                    1.dp,
                                    if (selected) LunaAccent else LunaBorder,
                                    RoundedCornerShape(50)
                                )
                                .clickable { onFilterChange(idx) }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (selected) Color.White else LunaTextMuted
                            )
                        }
                    }
                }
            }
        }

        // 3. Original 3-Column Bento Core Grid
        items(filteredCores.chunked(3)) { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowItems.forEach { item ->
                    val isSelected = item.coreType == selectedCore
                    val statusBadge = when {
                        item.coreType == null -> "Soon"
                        isCoreAvailable(item.coreType) -> if (isSelected) "Selected" else "Ready"
                        else -> "Add AAR"
                    }
                    CoreBentoTile(
                        item = item,
                        selected = isSelected,
                        statusText = statusBadge,
                        onClick = { onTileClick(item) },
                        modifier = Modifier.weight(1f)
                    )
                }
                // Fill empty slots on last row cleanly
                repeat(3 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ActiveCoreHeroCard(
    coreItem: CoreTileItem,
    profileName: String,
    vpnState: VpnState,
    isAvailable: Boolean,
    errorText: String?,
    onConnectClick: () -> Unit,
    onManageConfigs: () -> Unit
) {
    val stateColor by animateColorAsState(
        targetValue = when (vpnState) {
            VpnState.CONNECTED -> LunaGreen
            VpnState.CONNECTING, VpnState.DISCONNECTING -> LunaCyan
            VpnState.ERROR -> LunaRed
            VpnState.DISCONNECTED -> LunaAccent
        },
        label = "heroStateColor"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(LunaGlassElevated, LunaGlass)
                )
            )
            .border(
                width = 1.2.dp,
                color = stateColor.copy(alpha = if (vpnState == VpnState.CONNECTED) 0.85f else 0.4f),
                shape = RoundedCornerShape(26.dp)
            )
            .padding(18.dp)
    ) {
        // Top Row: Core Badge + Status Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(coreItem.accentColor.copy(alpha = 0.2f))
                        .border(1.dp, coreItem.accentColor.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                ) {
                    Icon(
                        imageVector = coreItem.icon,
                        contentDescription = null,
                        tint = coreItem.accentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = coreItem.name,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = profileName,
                        fontSize = 12.sp,
                        color = LunaTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Status Pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(stateColor.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(stateColor)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when (vpnState) {
                        VpnState.CONNECTED -> "On"
                        VpnState.CONNECTING -> "Connecting"
                        VpnState.DISCONNECTING -> "Stopping"
                        VpnState.ERROR -> "Error"
                        VpnState.DISCONNECTED -> "Off"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = stateColor
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Middle Row: Description + Big Glowing Power Ring
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 14.dp)) {
                Text(
                    text = when {
                        !isAvailable -> "Add lantern-core.aar in app/libs/ to activate this core."
                        vpnState == VpnState.CONNECTED -> "Tunnel is active and routing traffic securely."
                        else -> "Tap the power ring to connect via ${coreItem.name}."
                    },
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = LunaTextMuted
                )

                Spacer(Modifier.height(12.dp))

                // Quick Config Switcher Pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(LunaBgTop.copy(alpha = 0.65f))
                        .border(1.dp, LunaBorder, RoundedCornerShape(10.dp))
                        .clickable { onManageConfigs() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Folder, null, tint = LunaCyan, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Manage Configs", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Medium)
                }
            }

            // Glowing Power Button
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(stateColor.copy(alpha = 0.35f), LunaBgTop)
                            )
                        )
                        .border(2.5.dp, stateColor, CircleShape)
                        .clickable { onConnectClick() }
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = "Connect",
                        tint = if (vpnState == VpnState.CONNECTED) LunaGreen else Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (vpnState == VpnState.CONNECTED) "Disconnect" else "Connect",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = stateColor
                )
            }
        }

        if (!errorText.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(LunaRed.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Icon(Icons.Default.Warning, null, tint = LunaRed, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(errorText, color = LunaRed, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun CoreBentoTile(
    item: CoreTileItem,
    selected: Boolean,
    statusText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUpcoming = item.coreType == null
    val borderColor = if (selected) item.accentColor else LunaBorder.copy(alpha = 0.65f)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) LunaGlassElevated else LunaGlass.copy(alpha = 0.85f))
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(vertical = 14.dp, horizontal = 8.dp)
    ) {
        // Custom Tinted Squircle Emblem
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(
                    if (isUpcoming) item.accentColor.copy(alpha = 0.12f)
                    else item.accentColor.copy(alpha = 0.22f)
                )
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.name,
                tint = if (isUpcoming) item.accentColor.copy(alpha = 0.65f) else item.accentColor,
                modifier = Modifier.size(24.dp)
            )
        }

        Spacer(Modifier.height(9.dp))

        Text(
            text = item.name,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isUpcoming) Color.White.copy(alpha = 0.72f) else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(3.dp))

        Text(
            text = statusText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = when (statusText) {
                "Selected" -> LunaCyan
                "Ready" -> LunaGreen
                "Add AAR" -> LunaAmber
                else -> LunaTextMuted
            }
        )
    }
}

@Composable
private fun ProfilesTabContent(
    selectedCore: VpnCoreType,
    profiles: List<VpnProfile>,
    selectedProfileId: String?,
    onSelectCore: (VpnCoreType) -> Unit,
    onSelectProfile: (VpnProfile) -> Unit,
    onDeleteProfile: (VpnProfile) -> Unit,
    onAddClick: () -> Unit,
    onImportFile: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp)
    ) {
        // Core Filter Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VpnCoreType.entries.forEach { core ->
                FilterChip(
                    selected = core == selectedCore,
                    onClick = { onSelectCore(core) },
                    label = { Text(core.displayName) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LunaAccent,
                        selectedLabelColor = Color.White,
                        containerColor = LunaGlass
                    )
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Quick Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onAddClick,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Paste / URL", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onImportFile,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.FileOpen, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import File", fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(14.dp))

        if (profiles.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No ${selectedCore.displayName} profiles yet.",
                    color = LunaTextMuted,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val isSelected = profile.id == selectedProfileId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isSelected) LunaGlassElevated else LunaGlass)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) LunaCyan else LunaBorder,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { onSelectProfile(profile) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                            Text(
                                text = profile.sourceUrl ?: "Local config",
                                fontSize = 11.sp,
                                color = LunaTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onDeleteProfile(profile) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = LunaTextMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoresStatusTabContent(
    isCoreAvailable: (VpnCoreType) -> Boolean,
    selectedCore: VpnCoreType,
    onSelectCore: (VpnCoreType) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Installed Core Engines",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = Color.White
            )
        }

        items(VpnCoreType.entries) { core ->
            val available = isCoreAvailable(core)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(LunaGlass)
                    .border(
                        1.dp,
                        if (core == selectedCore) LunaCyan else LunaBorder,
                        RoundedCornerShape(18.dp)
                    )
                    .clickable { onSelectCore(core) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (available) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (available) LunaGreen else LunaAmber,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(core.displayName, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Text(
                        text = if (available) core.subtitle else "Drop lantern-core.aar into app/libs/",
                        fontSize = 12.sp,
                        color = LunaTextMuted
                    )
                }
                Text(
                    text = if (available) "READY" else "MISSING",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (available) LunaGreen else LunaAmber
                )
            }
        }
    }
}

@Composable
private fun LunaFloatingDock(
    currentTab: BottomTab,
    onTabSelected: (BottomTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(30.dp))
            .background(LunaGlassElevated.copy(alpha = 0.94f))
            .border(1.dp, LunaBorder, RoundedCornerShape(30.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BottomTab.entries.forEach { tab ->
            val selected = tab == currentTab
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(if (selected) LunaAccent.copy(alpha = 0.28f) else Color.Transparent)
                    .clickable { onTabSelected(tab) }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (selected) LunaCyan else LunaTextMuted,
                    modifier = Modifier.size(20.dp)
                )
                if (selected) {
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = tab.label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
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
                    FilterChip(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        label = { Text("Paste Config") }
                    )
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
                        label = {
                            Text(
                                if (coreType == VpnCoreType.WIREGUARD)
                                    "Paste [Interface] / [Peer] .conf"
                                else
                                    "Lantern proxy=127.0.0.1:8787"
                            )
                        },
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