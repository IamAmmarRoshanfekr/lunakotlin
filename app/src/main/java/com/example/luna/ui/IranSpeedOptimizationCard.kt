package com.luna.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.core.FirefoxVpnService
import com.luna.vpn.data.FirefoxPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private object FirefoxSpeedBridge {
    private fun bridgeClass(): Class<*>? = try {
        Class.forName("firefoxbridge.Firefoxbridge")
    } catch (_: Throwable) {
        null
    }

    fun isFastRunning(): Boolean = try {
        (bridgeClass()?.getMethod("isFastRunning")?.invoke(null) as? Boolean) ?: false
    } catch (_: Throwable) {
        false
    }

    fun getFastStatsJSON(): String = try {
        (bridgeClass()?.getMethod("getFastStatsJSON")?.invoke(null) as? String) ?: "{}"
    } catch (_: Throwable) {
        "{}"
    }

    fun scanFastlyCleanIPJSON(
        dataDir: String,
        serverHost: String,
        serverPort: Long,
        fragment: Boolean
    ): String {
        val cls = bridgeClass() ?: error("luna-core.aar not loaded")
        val method = cls.getMethod(
            "scanFastlyCleanIPJSON",
            String::class.java,
            String::class.java,
            Long::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType
        )
        return (method.invoke(null, dataDir, serverHost, serverPort, fragment) as? String) ?: "[]"
    }
}

@Composable
fun IranSpeedOptimizationCard(
    serverHost: String = "p.m1.fastly-masque.net",
    serverPort: Int = 2499,
    fragment: Boolean = true
) {
    val context = LocalContext.current
    val prefs = remember { FirefoxPrefs(context) }
    val scope = rememberCoroutineScope()

    var smartBypass by remember { mutableStateOf(prefs.getSmartBypass()) }
    var cleanIp by remember { mutableStateOf(prefs.getCleanIp()) }
    var cleanIpMs by remember { mutableIntStateOf(prefs.getCleanIpMs()) }
    var isScanning by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf("") }
    var showEditDialog by remember { mutableStateOf(false) }
    var draftIp by remember(cleanIp) { mutableStateOf(cleanIp) }

    var isFastActive by remember { mutableStateOf(false) }
    var poolActive by remember { mutableIntStateOf(0) }
    var dnsCacheHits by remember { mutableLongStateOf(0L) }
    var bypassedFlows by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        while (true) {
            val running = withContext(Dispatchers.IO) { FirefoxSpeedBridge.isFastRunning() }
            isFastActive = running
            if (running) {
                try {
                    val raw = withContext(Dispatchers.IO) { FirefoxSpeedBridge.getFastStatsJSON() }
                    val obj = JSONObject(raw)
                    poolActive = obj.optInt("poolActive", 0)
                    dnsCacheHits = obj.optLong("dnsCacheHits", 0L)
                    bypassedFlows = obj.optLong("bypassedFlows", 0L)
                } catch (_: Exception) {}
            } else {
                poolActive = 0
            }
            delay(2000L)
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF181126).copy(alpha = 0.88f),
        border = BorderStroke(1.dp, Color(0xFFFF7139).copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isFastActive) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF2EE59D).copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${poolActive}x H2 Pool · $dnsCacheHits DNS Cached · $bypassedFlows IR Direct",
                        color = Color(0xFF2EE59D),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Iran Smart Bypass (.ir Direct)",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Routes Iranian sites & banks directly — saves 50 GB quota",
                        color = Color(0xFFA7A1BE),
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = smartBypass,
                    onCheckedChange = { enabled ->
                        smartBypass = enabled
                        prefs.setSmartBypass(enabled)
                        FirefoxVpnService.setSmartBypassLive(enabled)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Color(0xFF2EE59D)
                    )
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.08f))
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Fastly Clean Edge IP",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = cleanIp.ifBlank { "Auto DNS (Default)" },
                            color = if (cleanIp.isBlank()) Color(0xFFA7A1BE) else Color(0xFF2EE59D),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (cleanIp.isNotBlank() && cleanIpMs > 0) {
                        val badgeColor = when {
                            cleanIpMs < 150 -> Color(0xFF2EE59D)
                            cleanIpMs < 350 -> Color(0xFFFFB74D)
                            else -> Color(0xFFFF5252)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = badgeColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "$cleanIpMs ms",
                                color = badgeColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (scanMessage.isNotBlank()) {
                    Text(
                        text = scanMessage,
                        color = Color(0xFFFFB74D),
                        fontSize = 12.sp
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            if (isScanning) return@Button
                            isScanning = true
                            scanMessage = "Probing Fastly MASQUE edge IPs..."
                            scope.launch {
                                try {
                                    val raw = withContext(Dispatchers.IO) {
                                        FirefoxSpeedBridge.scanFastlyCleanIPJSON(
                                            context.filesDir.absolutePath,
                                            serverHost.ifBlank { "p.m1.fastly-masque.net" },
                                            serverPort.takeIf { it > 0 }?.toLong() ?: 2499L,
                                            fragment
                                        )
                                    }
                                    val arr = JSONArray(raw)
                                    if (arr.length() > 0) {
                                        val best = arr.getJSONObject(0)
                                        val ip = best.getString("ip")
                                        val ms = best.getInt("ms")
                                        cleanIp = ip
                                        cleanIpMs = ms
                                        prefs.setCleanIp(ip)
                                        prefs.setCleanIpMs(ms)
                                        FirefoxVpnService.setCleanIpLive(ip)
                                        scanMessage = "Fastest edge: $ip ($ms ms). Reconnect to apply."
                                    } else {
                                        scanMessage = "No clean IP responded — keeping Auto DNS."
                                    }
                                } catch (e: Exception) {
                                    scanMessage = "Scan error: ${e.message}"
                                } finally {
                                    isScanning = false
                                }
                            }
                        },
                        enabled = !isScanning,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF7139)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Scanning...", fontSize = 13.sp)
                        } else {
                            Text("Scan Clean IP", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OutlinedButton(
                        onClick = { showEditDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                    ) {
                        Text("Custom", color = Color.White, fontSize = 13.sp)
                    }

                    if (cleanIp.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                cleanIp = ""
                                cleanIpMs = -1
                                prefs.setCleanIp("")
                                prefs.setCleanIpMs(-1)
                                FirefoxVpnService.setCleanIpLive("")
                                scanMessage = "Reset to Auto DNS."
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.5f))
                        ) {
                            Text("Auto", color = Color(0xFFFF8A80), fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            containerColor = Color(0xFF1A1329),
            title = { Text("Custom Fastly Edge IP", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = draftIp,
                    onValueChange = { draftIp = it },
                    label = { Text("IPv4 (e.g. 23.235.42.8)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = draftIp.trim()
                    cleanIp = trimmed
                    cleanIpMs = -1
                    prefs.setCleanIp(trimmed)
                    prefs.setCleanIpMs(-1)
                    FirefoxVpnService.setCleanIpLive(trimmed)
                    scanMessage = if (trimmed.isBlank()) "Reset to Auto DNS." else "Saved custom IP: $trimmed"
                    showEditDialog = false
                }) {
                    Text("Save", color = Color(0xFFFF7139))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) {
                    Text("Cancel", color = Color(0xFFA7A1BE))
                }
            }
        )
    }
}