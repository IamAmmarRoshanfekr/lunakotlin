package com.luna.vpn.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.core.FirefoxAccountItem
import com.luna.vpn.core.FirefoxServerItem
import com.luna.vpn.core.FirefoxSessionInfo
import com.luna.vpn.core.FirefoxVpnService
import com.luna.vpn.core.TrafficStats
import com.luna.vpn.core.VpnState
import com.luna.vpn.data.MtuPrefs
import com.luna.vpn.ui.theme.LocalLunaPalette
import com.luna.vpn.ui.theme.LocalLunaStrings
import com.luna.vpn.ui.theme.LunaLanguage
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun FirefoxVpnPage(
    vpnState: VpnState,
    stats: TrafficStats,
    coreError: String?,
    statusMsg: String,
    hasCore: Boolean,
    session: FirefoxSessionInfo,
    accounts: List<FirefoxAccountItem>,
    showAddAccount: Boolean,
    captchaImageDataUri: String,
    servers: List<FirefoxServerItem>,
    selectedHost: String,
    isPinging: Boolean,
    fragmentEnabled: Boolean,
    protocol: String,
    relayUrl: String,
    authBusy: Boolean,
    onLoad: () -> Unit,
    onBack: () -> Unit,
    onToggleConnect: () -> Unit,
    onLogin: (String, String, String) -> Unit,
    onSubmitCaptcha: (String) -> Unit,
    onVerifyCode: (String) -> Unit,
    onShowAddAccount: (Boolean) -> Unit,
    onSwitchAccount: (String) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onRefreshQuota: () -> Unit,
    onToggleFragment: (Boolean) -> Unit,
    onSelectProtocol: (String) -> Unit,
    onSelectServer: (FirefoxServerItem) -> Unit,
    onPingServers: () -> Unit,
    onRefreshServers: () -> Unit
) {
    // Prevent login-card flash while IO session read completes on cold launch
    var sessionCheckSettled by remember { mutableStateOf(session.loggedIn) }
    LaunchedEffect(Unit) {
        onLoad()
        delay(350L)
        sessionCheckSettled = true
    }
    LaunchedEffect(session.loggedIn) {
        if (session.loggedIn) sessionCheckSettled = true
    }

    val ctx = LocalContext.current
    val palette = LocalLunaPalette.current
    val ls = LocalLunaStrings.current
    val accent = palette.linaAccent
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var linaMtu by remember { mutableIntStateOf(MtuPrefs.getFirefoxMtu(ctx)) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var customRelay by remember(relayUrl) { mutableStateOf(relayUrl) }
    var captchaInput by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }

    val isConnected = vpnState == VpnState.CONNECTED
    val isConnecting = vpnState == VpnState.CONNECTING
    val isDisconnecting = vpnState == VpnState.DISCONNECTING
    val selectedServer = servers.firstOrNull { it.hostname == selectedHost } ?: servers.firstOrNull()
    val protoLabel = if (protocol.equals("h3", ignoreCase = true)) "H3 QUIC" else "H2 4x"

    val canToggle = hasCore && !isDisconnecting && (session.loggedIn || isConnected || isConnecting)
    val activeSubtitle = when {
        !hasCore -> ls.linaNoCore
        !session.loggedIn && !sessionCheckSettled -> ls.linaRestoringSession
        !session.loggedIn -> ls.linaSignInUnlock
        statusMsg.isNotBlank() -> statusMsg
        selectedServer != null -> "${countryCodeToFlag(selectedServer.code)} ${selectedServer.name} \u00B7 ${selectedServer.city}"
        else -> if (ls.lang == LunaLanguage.FARSI) "\u062A\u0648\u0646\u0644 \u067E\u0631\u0633\u0631\u0639\u062A HTTP/2 \u0648 HTTP/3" else "Fastly Edge HTTP/2 & HTTP/3 Tunnel"
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.textPrimary,
        unfocusedTextColor = palette.textPrimary,
        focusedBorderColor = accent,
        unfocusedBorderColor = palette.border,
        focusedLabelColor = accent,
        unfocusedLabelColor = palette.textMuted,
        cursorColor = accent
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LunaAtmosphereCanvas(
            accentColor = accent,
            secondaryColor = Color(0xFFFB7185),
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
            // Kinetic Solar Turbine Power Centerpiece
            item(key = "lina_turbine") {
                LinaPowerTurbine(
                    vpnState = vpnState,
                    accentColor = accent,
                    protocolBadge = protoLabel,
                    stats = stats,
                    activeSubtitle = activeSubtitle,
                    errorText = coreError,
                    enabled = canToggle,
                    onToggle = onToggleConnect
                )
            }

            // Fuel-Gauge 50 GB Quota & Account Ribbon (when signed in)
            if (session.loggedIn) {
                item(key = "lina_quota_accounts") {
                    LunaGlassCard(cornerRadius = 22.dp, contentPadding = PaddingValues(15.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ls.linaAccountQuota,
                                    color = accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.2.sp
                                )
                                Text(
                                    text = session.email.ifBlank { ls.signedIn },
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(palette.surfaceElevated)
                                        .border(1.dp, palette.border, CircleShape)
                                        .clickable(onClick = onRefreshQuota),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Refresh, "Refresh Quota", tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.16f))
                                        .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
                                        .clickable {
                                            FirefoxVpnService.clearPending2FA()
                                            onShowAddAccount(!showAddAccount)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (showAddAccount) Icons.Default.Close else Icons.Default.Add,
                                        contentDescription = "Add Account",
                                        tint = accent,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        val ratio = if (session.quotaUnlimited) {
                            1f
                        } else if (session.quotaLimit > 0L) {
                            (session.quotaRemaining.toFloat() / session.quotaLimit.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val quotaText = when {
                            session.quotaUnlimited -> ls.unlimited
                            session.quotaLimit > 0L -> "${formatFoxBytes(session.quotaRemaining)} / ${formatFoxBytes(session.quotaLimit)}"
                            else -> ls.tapRefreshToCheck
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(ls.monthlyBandwidth, color = palette.textMuted, fontSize = 11.sp)
                            Text(
                                text = quotaText,
                                color = if (ratio > 0.2f || session.quotaUnlimited) palette.green else palette.red,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = if (ratio > 0.2f || session.quotaUnlimited) accent else palette.red,
                            trackColor = palette.surfaceElevated
                        )

                        if (accounts.size > 1) {
                            Spacer(Modifier.height(12.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(accounts, key = { it.email }) { acct ->
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (acct.isActive) accent.copy(alpha = 0.16f) else palette.surfaceElevated)
                                            .border(1.dp, if (acct.isActive) accent else palette.border, RoundedCornerShape(14.dp))
                                            .clickable { if (!acct.isActive) onSwitchAccount(acct.email) }
                                            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = acct.email.substringBefore("@"),
                                            color = if (acct.isActive) accent else palette.textPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Remove",
                                            tint = palette.textMuted,
                                            modifier = Modifier.size(14.dp).clickable { onRemoveAccount(acct.email) }
                                        )
                                    }
                                }
                            }
                        } else if (accounts.size == 1) {
                            Spacer(Modifier.height(4.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { onRemoveAccount(accounts.first().email) }) {
                                    Text(ls.signOut, color = palette.red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            // Sign-In / CAPTCHA / 2FA Card (only shown AFTER session check settles — zero flash!)
            if ((sessionCheckSettled && !session.loggedIn) || showAddAccount || session.needs2FA || captchaImageDataUri.isNotBlank()) {
                item(key = "lina_auth_card") {
                    LunaGlassCard(
                        cornerRadius = 22.dp,
                        accentBorder = accent,
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Lock, null, tint = accent, modifier = Modifier.size(18.dp))
                            Text(
                                text = when {
                                    captchaImageDataUri.isNotBlank() -> ls.securityCaptcha
                                    session.needs2FA -> ls.emailVerificationCode
                                    session.loggedIn -> ls.addAnotherAccount
                                    else -> ls.signInToLina
                                },
                                color = palette.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Spacer(Modifier.height(12.dp))

                        when {
                            captchaImageDataUri.isNotBlank() -> {
                                val bmp = remember(captchaImageDataUri) { decodeCaptchaBitmap(captchaImageDataUri) }
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = "CAPTCHA",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(14.dp)).background(Color.White)
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                OutlinedTextField(
                                    value = captchaInput,
                                    onValueChange = { captchaInput = it },
                                    label = { Text(ls.captchaTextLabel) },
                                    singleLine = true,
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { onSubmitCaptcha(captchaInput.trim()); captchaInput = "" },
                                    enabled = !authBusy && captchaInput.isNotBlank(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text(if (authBusy) ls.verifying else ls.submitCaptcha, fontWeight = FontWeight.Bold)
                                }
                            }

                            session.needs2FA -> {
                                Text(ls.checkInboxCode, color = palette.textSecondary, fontSize = 12.sp)
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = otpCode,
                                    onValueChange = { otpCode = it },
                                    label = { Text(ls.sixDigitCode) },
                                    singleLine = true,
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            FirefoxVpnService.clearPending2FA()
                                            onLoad()
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f).height(46.dp)
                                    ) {
                                        Text(ls.cancel, color = palette.textSecondary)
                                    }
                                    Button(
                                        onClick = { onVerifyCode(otpCode.trim()); otpCode = "" },
                                        enabled = !authBusy && otpCode.isNotBlank(),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                                        modifier = Modifier.weight(1.4f).height(46.dp)
                                    ) {
                                        Text(if (authBusy) ls.checking else ls.verifyCode, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            else -> {
                                OutlinedTextField(
                                    value = email,
                                    onValueChange = { email = it },
                                    label = { Text(ls.accountEmail) },
                                    singleLine = true,
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text(ls.passwordLabel) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = customRelay,
                                    onValueChange = { customRelay = it },
                                    label = { Text(ls.optionalRelayUrl) },
                                    singleLine = true,
                                    colors = textFieldColors,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = { onLogin(email.trim(), password, customRelay.trim()) },
                                    enabled = !authBusy && email.isNotBlank() && password.isNotBlank(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    if (authBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                        Spacer(Modifier.width(8.dp))
                                        Text(ls.signingIn, fontWeight = FontWeight.Bold)
                                    } else {
                                        Text(ls.signInBtn, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Segmented Transport & Anti-DPI Card
            item(key = "lina_transport") {
                LunaGlassCard(cornerRadius = 22.dp, contentPadding = PaddingValues(15.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Shield, null, tint = accent, modifier = Modifier.size(18.dp))
                        Text(ls.transportAntiDpi, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(15.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isH2 = protocol.equals("h2", ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (isH2) accent else Color.Transparent)
                                .clickable { onSelectProtocol("h2") }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("HTTP/2 \u00B7 4x Pool", color = if (isH2) Color.White else palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (!isH2) accent else Color.Transparent)
                                .clickable { onSelectProtocol("h3") }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("HTTP/3 \u00B7 QUIC", color = if (!isH2) Color.White else palette.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(ls.linaTlsFragTitle, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(ls.linaFragHint, color = palette.textMuted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = fragmentEnabled,
                            onCheckedChange = onToggleFragment,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = accent,
                                uncheckedThumbColor = palette.textMuted,
                                uncheckedTrackColor = palette.surfaceElevated,
                                uncheckedBorderColor = palette.border
                            )
                        )
                    }
                }
            }

            // Iran Speed Optimization Card
            item(key = "lina_iran_speed") {
                IranSpeedOptimizationCard(
                    serverHost = selectedServer?.hostname ?: "p.m1.fastly-masque.net",
                    serverPort = selectedServer?.port ?: 2499,
                    fragment = fragmentEnabled
                )
            }

            // Theme-aware MTU Card
            item(key = "lina_mtu") {
                MtuSettingCard(
                    coreLabel = localizedEngineName("firefox", ls),
                    currentMtu = linaMtu,
                    isConnected = isConnected,
                    onMtuChanged = { newMtu ->
                        linaMtu = newMtu
                        MtuPrefs.setFirefoxMtu(ctx, newMtu)
                    }
                )
            }

            // Fastly Edge Servers Header + Ping All
            item(key = "lina_servers_header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(ls.fastlyEdgeNodes, color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.3.sp)
                        Text("${servers.size} ${ls.globalLocationsWord}", color = palette.textMuted, fontSize = 11.sp)
                    }
                    Button(
                        onClick = onPingServers,
                        enabled = !isPinging && servers.isNotEmpty(),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent.copy(alpha = 0.16f),
                            contentColor = accent,
                            disabledContainerColor = palette.surfaceElevated,
                            disabledContentColor = palette.textMuted
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        if (isPinging) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = accent)
                            Spacer(Modifier.width(6.dp))
                            Text(ls.pinging, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Speed, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(ls.pingAll, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            items(servers, key = { it.hostname }) { srv ->
                val selected = srv.hostname == selectedHost
                val pingColor = when {
                    srv.pingMs <= 0 -> palette.textMuted
                    srv.pingMs < 180 -> palette.green
                    srv.pingMs < 380 -> palette.amber
                    else -> palette.red
                }

                LunaGlassCard(
                    cornerRadius = 20.dp,
                    accentBorder = if (selected) accent else null,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    onClick = { onSelectServer(srv) }
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (selected) accent.copy(alpha = 0.18f) else palette.surfaceElevated)
                                .border(1.dp, if (selected) accent.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = countryCodeToFlag(srv.code), fontSize = 19.sp)
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text("${srv.name} \u00B7 ${srv.city}", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${srv.hostname}:${srv.port}", color = palette.textMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        if (srv.pingMs > 0) {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(pingColor.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("${srv.pingMs} ms", color = pingColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            }
                        }

                        if (selected) {
                            Box(modifier = Modifier.size(22.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }

        LunaEngineTopBar(
            engineId = "firefox",
            title = localizedEngineName("firefox", ls),
            subtitle = if (ls.lang == LunaLanguage.FARSI) "\u0633\u0631\u0648\u0631\u0647\u0627\u06CC Fastly \u00B7 $protoLabel" else "Fastly Edge \u00B7 $protoLabel",
            accentColor = accent,
            onBack = onBack,
            actions = {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceElevated)
                        .border(1.dp, palette.border, CircleShape)
                        .clickable(onClick = onRefreshServers),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Refresh, "Refresh Servers", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

private fun decodeCaptchaBitmap(dataUri: String) = try {
    val clean = dataUri.substringAfter("base64,", dataUri)
    val bytes = Base64.decode(clean, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
} catch (_: Throwable) {
    null
}

private fun countryCodeToFlag(code: String): String {
    val c = code.trim().uppercase(Locale.US)
    if (c.length != 2 || !c[0].isLetter() || !c[1].isLetter()) return "\uD83C\uDF10"
    val first = Character.toChars(0x1F1E6 + (c[0] - 'A'))
    val second = Character.toChars(0x1F1E6 + (c[1] - 'A'))
    return String(first) + String(second)
}

private fun formatFoxBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}