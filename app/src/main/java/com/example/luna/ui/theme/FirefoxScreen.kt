package com.luna.vpn.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.core.FirefoxServerItem
import com.luna.vpn.core.FirefoxSessionInfo
import com.luna.vpn.core.TrafficStats
import com.luna.vpn.core.VpnState
import com.luna.vpn.ui.theme.*

@Composable
fun FirefoxVpnPage(
    vpnState: VpnState,
    stats: TrafficStats,
    coreError: String?,
    statusMsg: String,
    hasCore: Boolean,
    session: FirefoxSessionInfo,
    servers: List<FirefoxServerItem>,
    selectedHost: String,
    fragmentEnabled: Boolean,
    protocol: String,
    relayUrl: String,
    authBusy: Boolean,
    onLoad: () -> Unit,
    onBack: () -> Unit,
    onToggleConnect: () -> Unit,
    onLogin: (String, String, String) -> Unit,
    onVerifyCode: (String) -> Unit,
    onLogout: () -> Unit,
    onToggleFragment: (Boolean) -> Unit,
    onSelectProtocol: (String) -> Unit,
    onSelectServer: (FirefoxServerItem) -> Unit,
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

    var email by remember { mutableStateOf(session.email) }
    var password by remember { mutableStateOf("") }
    var relayInput by remember(relayUrl) { mutableStateOf(relayUrl) }
    var otpCode by remember { mutableStateOf("") }
    var showRelayBox by remember { mutableStateOf(relayUrl.isNotBlank()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp).clip(CircleShape).background(LunaGlass)) {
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
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Default.Logout, "Sign out", tint = LunaTextMuted)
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
                    Text("Place firefox-core.aar in app/libs/ and rebuild to activate Firefox VPN.", color = LunaAmber, fontSize = 13.sp)
                }
            }
        }

        if (!session.loggedIn) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(LunaGlass).border(1.dp, foxOrange.copy(alpha = 0.4f), RoundedCornerShape(24.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        if (session.needs2FA) "Enter Mozilla Verification Code" else "Sign in with Mozilla Account",
                        fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color.White
                    )
                    Text(
                        if (session.needs2FA) "Check your email or authenticator app for the 6-digit code."
                        else "Uses Mozilla's free 50 GB/month Firefox IP Protection network.",
                        fontSize = 12.sp, color = LunaTextMuted
                    )

                    if (!session.needs2FA) {
                        OutlinedTextField(
                            value = email, onValueChange = { email = it },
                            label = { Text("Mozilla / Firefox Email") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { password = it },
                            label = { Text("Password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            Modifier.fillMaxWidth().clickable { showRelayBox = !showRelayBox }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Iran Auth Relay (if HTTP 451 geo-blocked)", fontSize = 12.sp, color = foxOrange, fontWeight = FontWeight.SemiBold)
                            Icon(if (showRelayBox) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = foxOrange)
                        }
                        if (showRelayBox) {
                            OutlinedTextField(
                                value = relayInput, onValueChange = { relayInput = it },
                                label = { Text("Worker URL or socks5:// proxy (optional)") },
                                placeholder = { Text("https://my-relay.workers.dev") },
                                singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Button(
                            enabled = !authBusy && hasCore,
                            onClick = { onLogin(email, password, relayInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = foxOrange),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(if (authBusy) "Signing in & solving Fastly check…" else "Sign In", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedTextField(
                            value = otpCode, onValueChange = { otpCode = it },
                            label = { Text("6-digit Code") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = !authBusy,
                            onClick = { onVerifyCode(otpCode) },
                            colors = ButtonDefaults.buttonColors(containerColor = foxOrange),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(if (authBusy) "Verifying…" else "Verify & Activate 50GB Tier", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            // Power Orb + Quota Card
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                        .background(LunaGlass).border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(26.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.size(112.dp).clip(CircleShape)
                            .background(Brush.radialGradient(listOf(statusColor.copy(alpha = 0.35f), statusColor.copy(alpha = 0.1f))))
                            .border(2.5.dp, statusColor, CircleShape)
                            .clickable { onToggleConnect() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, "Toggle Firefox VPN", tint = Color.White, modifier = Modifier.size(48.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        when (vpnState) {
                            VpnState.CONNECTED -> "CONNECTED"
                            VpnState.CONNECTING -> statusMsg.ifBlank { "CONNECTING…" }
                            VpnState.ERROR -> "ERROR"
                            else -> "TAP TO CONNECT"
                        },
                        fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White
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
                            Text("${formatFoxBytes(session.quotaRemaining)} left / ${formatFoxBytes(session.quotaLimit)}", fontSize = 11.sp, color = foxOrange, fontWeight = FontWeight.SemiBold)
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

            // Iran Anti-DPI & Protocol Card
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(LunaGlass).border(1.dp, LunaBorder, RoundedCornerShape(20.dp))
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
                            label = { Text("HTTP/2 (Best in Iran)") },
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

            // Servers List
            item {
                Text("Mozilla Fastly Servers (${servers.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
            }
            items(servers, key = { "${it.code}_${it.hostname}" }) { srv ->
                val isSelected = srv.hostname == selectedHost
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(if (isSelected) foxOrange.copy(alpha = 0.16f) else LunaGlass)
                        .border(1.dp, if (isSelected) foxOrange else LunaBorder, RoundedCornerShape(18.dp))
                        .clickable { onSelectServer(srv) }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(srv.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                        Text("${srv.city} • ${srv.hostname}", fontSize = 11.sp, color = LunaTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isSelected) {
                        Icon(Icons.Default.CheckCircle, null, tint = foxOrange, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

private fun formatFoxBytes(bytes: Long): String {
    if (bytes < 1024) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1fK", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1fM", mb)
    return String.format("%.1fG", mb / 1024.0)
}