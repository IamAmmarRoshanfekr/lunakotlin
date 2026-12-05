package com.luna.vpn.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.core.FirefoxAccountItem
import com.luna.vpn.core.FirefoxServerItem
import com.luna.vpn.core.FirefoxSessionInfo
import com.luna.vpn.core.TrafficStats
import com.luna.vpn.core.VpnState
import androidx.compose.ui.platform.LocalContext
import com.luna.vpn.core.FirefoxVpnService
import com.luna.vpn.data.MtuPrefs
import com.luna.vpn.ui.theme.*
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
    LaunchedEffect(Unit) { onLoad() }

    val foxOrange = Color(0xFFFF7139)
    val foxViolet = Color(0xFF9059FF)
    val statusColor = when (vpnState) {
        VpnState.CONNECTED -> LunaGreen
        VpnState.CONNECTING -> foxOrange
        VpnState.ERROR -> LunaRed
        else -> foxViolet
    }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var relayInput by remember(relayUrl) { mutableStateOf(relayUrl) }
    var captchaAnswer by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var showRelayBox by remember { mutableStateOf(relayUrl.isNotBlank()) }

    val captchaBitmap = remember(captchaImageDataUri) {
        decodeCaptchaBitmap(captchaImageDataUri)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(LunaGlass)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Firefox VPN", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
                    Text("Mozilla Fastly • 50GB Free Tier", fontSize = 11.sp, color = foxOrange)
                }
                if (session.loggedIn) {
                    IconButton(onClick = onRefreshServers) {
                        Icon(Icons.Default.Refresh, "Refresh servers", tint = Color.White)
                    }
                    IconButton(onClick = { FirefoxVpnService.clearPending2FA(); onShowAddAccount(!showAddAccount) }) {
                        Icon(Icons.Default.PersonAdd, "Add account", tint = foxOrange)
                    }
                }
            }
        }

        if (!hasCore) {
            item {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(LunaAmber.copy(alpha = 0.14f))
                        .border(1.dp, LunaAmber.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        "Place luna-core.aar in app/libs/ and rebuild to activate Firefox VPN.",
                        color = LunaAmber,
                        fontSize = 13.sp
                    )
                }
            }
        }

        if (!session.loggedIn || showAddAccount) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(LunaGlass)
                        .border(1.dp, foxOrange.copy(alpha = 0.4f), RoundedCornerShape(24.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (session.loggedIn) "Add Another Mozilla Account" else "Sign in with Mozilla Account",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        if (session.loggedIn) {
                            TextButton(onClick = { onShowAddAccount(false) }) {
                                Text("Close", color = LunaTextMuted)
                            }
                        }
                    }

                    if (captchaBitmap != null) {
                        Text("Mozilla Security Check", fontWeight = FontWeight.SemiBold, color = foxOrange, fontSize = 14.sp)
                        Image(
                            bitmap = captchaBitmap.asImageBitmap(),
                            contentDescription = "CAPTCHA",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(92.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                        )
                        OutlinedTextField(
                            value = captchaAnswer,
                            onValueChange = { captchaAnswer = it },
                            label = { Text("Type the letters above") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !authBusy && captchaAnswer.isNotBlank(),
                            onClick = {
                                val ans = captchaAnswer
                                captchaAnswer = ""
                                onSubmitCaptcha(ans)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = foxOrange),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(if (authBusy) "Verifying CAPTCHA…" else "Submit Security Check", fontWeight = FontWeight.Bold)
                        }
                    } else if (session.needs2FA) {
                        OutlinedTextField(
                            value = otpCode,
                            onValueChange = { otpCode = it },
                            label = { Text("6-digit Mozilla Verification Code") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !authBusy && otpCode.isNotBlank(),
                            onClick = { onVerifyCode(otpCode) },
                            colors = ButtonDefaults.buttonColors(containerColor = foxOrange),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(if (authBusy) "Verifying…" else "Verify & Activate 50GB Tier", fontWeight = FontWeight.Bold)
                        }
                TextButton(
                    onClick = { FirefoxVpnService.clearPending2FA() },
                    enabled = !authBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Back to Email & Password")
                }
                    } else {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Mozilla Email") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(onClick = { showRelayBox = !showRelayBox }) {
                            Text(
                                if (showRelayBox) "Hide Iran Auth Relay" else "Optional: Iran Auth Relay URL",
                                color = LunaTextMuted,
                                fontSize = 12.sp
                            )
                        }
                        if (showRelayBox) {
                            OutlinedTextField(
                                value = relayInput,
                                onValueChange = { relayInput = it },
                                label = { Text("Cloudflare Worker Relay URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Button(
                            enabled = !authBusy && hasCore && email.isNotBlank() && password.isNotBlank(),
                            onClick = { onLogin(email.trim(), password, relayInput.trim()) },
                            colors = ButtonDefaults.buttonColors(containerColor = foxOrange),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(if (authBusy) "Signing in & solving Fastly check…" else "Sign In", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (session.loggedIn) {
            // Power Orb + Quota Card
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                        .background(LunaGlass)
                        .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(26.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.size(112.dp).clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(statusColor.copy(alpha = 0.35f), statusColor.copy(alpha = 0.1f))
                                )
                            )
                            .border(2.5.dp, statusColor, CircleShape)
                            .clickable { onToggleConnect() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PowerSettingsNew,
                            "Toggle Firefox VPN",
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        when (vpnState) {
                            VpnState.CONNECTED -> "CONNECTED"
                            VpnState.CONNECTING -> statusMsg.ifBlank { "CONNECTING…" }
                            VpnState.ERROR -> "ERROR"
                            else -> "TAP TO CONNECT"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                    Text(session.email, fontSize = 12.sp, color = LunaTextMuted)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Text("↓ ${formatFoxBytes(stats.rxBytes)}", color = LunaCyan, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("↑ ${formatFoxBytes(stats.txBytes)}", color = LunaGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    if (session.quotaLimit > 0L) {
                        Spacer(Modifier.height(14.dp))
                        val used = (session.quotaLimit - session.quotaRemaining).coerceAtLeast(0L)
                        val progress = (used.toFloat() / session.quotaLimit.toFloat()).coerceIn(0f, 1f)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Monthly Quota", fontSize = 11.sp, color = LunaTextMuted)
                            Text(
                                "${formatFoxBytes(session.quotaRemaining)} left / ${formatFoxBytes(session.quotaLimit)}",
                                fontSize = 11.sp,
                                color = foxOrange,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { 1f - progress },
                            color = foxOrange,
                            trackColor = Color.White.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))
                        )
                    }
                    if (!coreError.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(coreError, fontSize = 12.sp, color = LunaRed)
                    }
                }
            }

            // Accounts & Quota Section
            if (accounts.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(LunaGlass)
                            .border(1.dp, LunaBorder, RoundedCornerShape(20.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Mozilla Accounts (${accounts.size})",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRefreshQuota) {
                                Text("Sync Quota", color = foxOrange, fontSize = 12.sp)
                            }
                            TextButton(onClick = { FirefoxVpnService.clearPending2FA(); onShowAddAccount(true) }) {
                                Text("+ Add", color = LunaCyan, fontSize = 12.sp)
                            }
                        }
                        accounts.forEach { acc ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (acc.isActive) foxOrange.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f))
                                    .border(
                                        1.dp,
                                        if (acc.isActive) foxOrange.copy(alpha = 0.6f) else Color.Transparent,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable { if (!acc.isActive) onSwitchAccount(acc.email) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        acc.email,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = if (acc.isActive) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val quotaText = when {
                                        acc.quotaUnlimited -> "Unlimited"
                                        acc.quotaLimit > 0L -> "${formatFoxBytes(acc.quotaRemaining)} / ${formatFoxBytes(acc.quotaLimit)} left"
                                        else -> "Tap Sync Quota"
                                    }
                                    Text(quotaText, color = LunaTextMuted, fontSize = 11.sp)
                                }
                                if (acc.isActive) {
                                    Text("ACTIVE", color = LunaGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { onRemoveAccount(acc.email) }) {
                                    Icon(Icons.Default.DeleteOutline, "Remove", tint = LunaTextMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Iran Speed Overhaul Card (Smart Bypass + Fastly Clean Edge IP + Live 4x Pool Stats)
            item {
                val activeSrv = servers.firstOrNull { it.hostname == selectedHost }
                IranSpeedOptimizationCard(
                    serverHost = selectedHost.ifBlank { "p.m1.fastly-masque.net" },
                    serverPort = activeSrv?.port ?: 2499,
                    fragment = fragmentEnabled
                )
            }

            // Firefox Adjustable MTU Card
            item {
                val ctx = LocalContext.current
                var firefoxMtu by remember { mutableIntStateOf(MtuPrefs.getFirefoxMtu(ctx)) }
                MtuSettingCard(
                    coreLabel = "Firefox VPN",
                    currentMtu = firefoxMtu,
                    isConnected = vpnState == VpnState.CONNECTED || vpnState == VpnState.CONNECTING,
                    onMtuChanged = { newMtu ->
                        firefoxMtu = newMtu
                        MtuPrefs.setFirefoxMtu(ctx, newMtu)
                    }
                )
            }

            // Iran Anti-DPI & Protocol Card
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(LunaGlass)
                        .border(1.dp, LunaBorder, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Iran Anti-DPI Fragmentation", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                            Text("Splits TLS ClientHello SNI + Firefox uTLS", fontSize = 11.sp, color = LunaTextMuted)
                        }
                        Switch(checked = fragmentEnabled, onCheckedChange = onToggleFragment)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = protocol == "h2",
                            onClick = { onSelectProtocol("h2") },
                            label = { Text("HTTP/2 (4x Pool)") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = protocol == "h3",
                            onClick = { onSelectProtocol("h3") },
                            label = { Text("HTTP/3 (QUIC)") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Servers Header + Ping Button
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Mozilla Fastly Servers (${servers.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        enabled = !isPinging && servers.isNotEmpty(),
                        onClick = onPingServers,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        if (isPinging) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pinging…", fontSize = 12.sp)
                        } else {
                            Icon(Icons.Default.Speed, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Ping All", fontSize = 12.sp)
                        }
                    }
                }
            }

            items(servers, key = { "${it.code}_${it.hostname}" }) { srv ->
                val isSelected = srv.hostname == selectedHost
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(if (isSelected) foxOrange.copy(alpha = 0.16f) else LunaGlass)
                        .border(1.dp, if (isSelected) foxOrange else LunaBorder, RoundedCornerShape(18.dp))
                        .clickable { onSelectServer(srv) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = countryCodeToFlag(srv.code),
                        fontSize = 22.sp,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(srv.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                        Text(
                            "${srv.city} • ${srv.hostname}",
                            fontSize = 11.sp,
                            color = LunaTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (srv.pingMs > 0) {
                        val pingColor = when {
                            srv.pingMs < 150 -> LunaGreen
                            srv.pingMs < 350 -> LunaAmber
                            else -> LunaRed
                        }
                        Text(
                            "${srv.pingMs} ms",
                            color = pingColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, null, tint = foxOrange, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

private fun decodeCaptchaBitmap(dataUri: String): android.graphics.Bitmap? {
    if (dataUri.isBlank()) return null
    return try {
        val base64Part = dataUri.substringAfter(",", dataUri)
        val bytes = Base64.decode(base64Part, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
        null
    }
}

private fun countryCodeToFlag(code: String): String {
    val cc = code.trim().uppercase(Locale.US)
    if (cc.length != 2 || cc[0] !in 'A'..'Z' || cc[1] !in 'A'..'Z') return "🌐"
    val first = Character.codePointAt(cc, 0) - 0x41 + 0x1F1E6
    val second = Character.codePointAt(cc, 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

private fun formatFoxBytes(bytes: Long): String {
    if (bytes < 1024) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1fK", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1fM", mb)
    return String.format(Locale.US, "%.1fG", mb / 1024.0)
}