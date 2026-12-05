package com.luna.vpn.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.core.FirefoxVpnService
import com.luna.vpn.core.VpnState
import com.luna.vpn.data.CleanIpEntry
import com.luna.vpn.data.CleanIpVault
import com.luna.vpn.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

private data class ScannedCleanIp(
    val ip: String,
    val latencyMs: Long,
    val colo: String,
    val provider: String,
    val source: String
)

private data class ScanUiStatus(
    val running: Boolean = false,
    val provider: String = "cloudflare",
    val sourceInfo: String = "",
    val total: Long = 0,
    val scanned: Long = 0,
    val cleanCount: Long = 0,
    val elapsedSec: Long = 0,
    val etaSec: Long = 0,
    val error: String = "",
    val results: List<ScannedCleanIp> = emptyList()
)

@Composable
fun CleanIpScannerPage(
    vpnState: VpnState,
    onDisconnectVpn: () -> Unit,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vault = remember { CleanIpVault(context) }

    var provider by remember { mutableStateOf("cloudflare") }
    var targetCount by remember { mutableIntStateOf(300) }
    var customCountText by remember { mutableStateOf("300") }
    var maxLatencyMs by remember { mutableIntStateOf(1500) }
    var fetchCommunityRepos by remember { mutableStateOf(true) }
    var useFragment by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(ScanUiStatus()) }
    var vaultEntries by remember { mutableStateOf(vault.loadVault()) }
    var activeCfIp by remember { mutableStateOf(vault.getActiveIp("CLOUDFLARE")) }
    var activeFastlyIp by remember { mutableStateOf(vault.getActiveIp("FASTLY")) }

    val workers = 24
    val countPresets = listOf(50, 150, 300, 500, 1000)

    val estMinSec = remember(targetCount) {
        ceil((targetCount.toDouble() / workers) * 0.9).toInt().coerceAtLeast(3)
    }
    val estMaxSec = remember(targetCount) {
        ceil((targetCount.toDouble() / workers) * 1.7).toInt().coerceAtLeast(estMinSec + 3)
    }

    LaunchedEffect(status.running) {
        while (status.running) {
            val snap = withContext(Dispatchers.IO) { readNativeScanStatus() }
            status = snap
            if (!snap.running) break
            delay(400)
        }
    }

    LaunchedEffect(Unit) {
        status = withContext(Dispatchers.IO) { readNativeScanStatus() }
    }

    fun startScan() {
        val safeCount = (customCountText.toIntOrNull() ?: targetCount).coerceIn(10, 3000)
        targetCount = safeCount
        customCountText = safeCount.toString()

        scope.launch {
            val err = withContext(Dispatchers.IO) {
                startNativeCleanScan(
                    provider = provider,
                    targetCount = safeCount.toLong(),
                    maxLatencyMs = maxLatencyMs.toLong(),
                    workers = workers.toLong(),
                    useFragment = useFragment,
                    fetchRepos = fetchCommunityRepos
                )
            }
            if (err != null) {
                onMessage("Scan error: $err")
            } else {
                status = status.copy(
                    running = true,
                    provider = provider,
                    total = safeCount.toLong(),
                    scanned = 0,
                    cleanCount = 0,
                    elapsedSec = 0,
                    etaSec = estMaxSec.toLong(),
                    sourceInfo = if (provider == "cloudflare" && fetchCommunityRepos)
                        "Fetching live Cloudflare repos..." else "Preparing IP ranges...",
                    error = "",
                    results = emptyList()
                )
            }
        }
    }

    fun stopScan() {
        scope.launch {
            withContext(Dispatchers.IO) { stopNativeCleanScan() }
            status = withContext(Dispatchers.IO) { readNativeScanStatus() }
        }
    }

    fun applyAndSave(ip: String, prov: String, latencyMs: Int, colo: String) {
        val provKey = prov.uppercase()
        vaultEntries = vault.saveEntry(
            CleanIpEntry(
                ip = ip,
                provider = provKey,
                latencyMs = latencyMs,
                colo = colo
            )
        )
        vault.setActiveIp(provKey, ip, latencyMs)
        if (provKey == "FASTLY") {
            activeFastlyIp = ip
            FirefoxVpnService.setCleanIpLive(ip)
            onMessage("Applied $ip ($latencyMs ms) to Firefox VPN & Vault")
        } else {
            activeCfIp = ip
            onMessage("Saved $ip ($latencyMs ms, $colo) as active Cloudflare Clean IP")
        }
    }

    fun copyIp(ip: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Clean IP", ip))
        onMessage("Copied $ip")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(LunaBgTop, LunaBgBottom)))
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 14.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Clean IP Scanner",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Ping-only • Live community repos • No download test",
                            color = LunaTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Warn if VPN is connected while scanning
            if (vpnState == VpnState.CONNECTED || vpnState == VpnState.CONNECTING) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(LunaAmber.copy(alpha = 0.14f))
                            .border(1.dp, LunaAmber.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Warning, null, tint = LunaAmber, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Disconnect VPN before scanning for real Iran clean IPs.",
                            color = LunaAmber,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDisconnectVpn) {
                            Text("Disconnect", color = LunaRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Provider Switch
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf(
                        "cloudflare" to "Cloudflare (cp.cloudflare.com)",
                        "fastly" to "Fastly (Firefox VPN)"
                    ).forEach { (id, label) ->
                        val selected = provider == id
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) LunaAccent else LunaGlass)
                                .border(1.dp, if (selected) LunaAccent else LunaBorder, RoundedCornerShape(14.dp))
                                .clickable(enabled = !status.running) {
                                    provider = id
                                    useFragment = (id == "fastly")
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else LunaTextMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Scan Config & ETA Card
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(LunaGlass)
                        .border(1.dp, LunaBorder, RoundedCornerShape(20.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("IPs to Scan", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Est. ${formatDuration(estMinSec)}–${formatDuration(estMaxSec)} • Ping Only",
                            color = LunaCyan,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        countPresets.forEach { preset ->
                            val selected = targetCount == preset
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) LunaAccent else LunaGlassElevated)
                                    .border(1.dp, if (selected) LunaAccent else LunaBorder, RoundedCornerShape(10.dp))
                                    .clickable(enabled = !status.running) {
                                        targetCount = preset
                                        customCountText = preset.toString()
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = preset.toString(),
                                    color = if (selected) Color.White else LunaTextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customCountText,
                            onValueChange = { txt ->
                                val clean = txt.filter { it.isDigit() }.take(4)
                                customCountText = clean
                                clean.toIntOrNull()?.let { n ->
                                    if (n in 10..3000) targetCount = n
                                }
                            },
                            enabled = !status.running,
                            label = { Text("Custom IPs (10–3000)", fontSize = 11.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = LunaCyan,
                                unfocusedBorderColor = LunaBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedLabelColor = LunaCyan,
                                unfocusedLabelColor = LunaTextMuted
                            )
                        )
                        OutlinedTextField(
                            value = maxLatencyMs.toString(),
                            onValueChange = { txt ->
                                txt.filter { it.isDigit() }.take(4).toIntOrNull()?.let {
                                    maxLatencyMs = it.coerceIn(200, 5000)
                                }
                            },
                            enabled = !status.running,
                            label = { Text("Max Ping (ms)", fontSize = 11.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = LunaCyan,
                                unfocusedBorderColor = LunaBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedLabelColor = LunaCyan,
                                unfocusedLabelColor = LunaTextMuted
                            )
                        )
                    }

                    if (provider == "cloudflare") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Fetch Live Community Repos", color = Color.White, fontSize = 13.sp)
                                Text("vfarid, ircfspace, CFScanner + CF CIDRs", color = LunaTextMuted, fontSize = 11.sp)
                            }
                            Switch(
                                checked = fetchCommunityRepos,
                                onCheckedChange = { fetchCommunityRepos = it },
                                enabled = !status.running
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("TLS ClientHello Fragmentation", color = Color.White, fontSize = 13.sp)
                            Text(
                                if (provider == "cloudflare") "Recommended OFF for Cloudflare"
                                else "Recommended ON for Fastly in Iran",
                                color = LunaTextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = useFragment,
                            onCheckedChange = { useFragment = it },
                            enabled = !status.running
                        )
                    }

                    Button(
                        onClick = { if (status.running) stopScan() else startScan() },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (status.running) LunaRed else LunaGreen,
                            contentColor = Color(0xFF07111A)
                        )
                    ) {
                        Icon(if (status.running) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (status.running) "Stop Scan" else "Start Ping Scan ($targetCount IPs)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Live Progress & ETA
            if (status.running || status.scanned > 0 || status.sourceInfo.isNotBlank()) {
                item {
                    val progress = if (status.total > 0)
                        (status.scanned.toFloat() / status.total.toFloat()).coerceIn(0f, 1f)
                    else 0f

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(LunaGlassElevated)
                            .border(1.dp, LunaBorder, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Scanned ${status.scanned} / ${status.total}  •  Clean: ${status.cleanCount}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = if (status.running) "~${formatDuration(status.etaSec.toInt())} left"
                                else "Done in ${formatDuration(status.elapsedSec.toInt())}",
                                color = if (status.running) LunaCyan else LunaGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            color = if (status.cleanCount > 0) LunaGreen else LunaCyan,
                            trackColor = LunaBgTop
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(status.sourceInfo.ifBlank { "Ready" }, color = LunaTextMuted, fontSize = 11.sp)
                            if (status.running) {
                                Text(
                                    "Elapsed ${formatDuration(status.elapsedSec.toInt())}",
                                    color = LunaTextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        if (status.error.isNotBlank()) {
                            Text(status.error, color = LunaRed, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Live Scan Results
            items(status.results, key = { "scan_${it.provider}_${it.ip}" }) { entry ->
                val pingColor = when {
                    entry.latencyMs <= 350 -> LunaGreen
                    entry.latencyMs <= 800 -> LunaCyan
                    else -> LunaAmber
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LunaGlass)
                        .border(1.dp, LunaBorder, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = entry.ip,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(LunaGlassElevated)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(entry.colo, color = LunaCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            }
                        }
                        Text(
                            text = "Ping: ${entry.latencyMs} ms  •  ${entry.source}",
                            color = pingColor,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { copyIp(entry.ip) }) {
                            Icon(Icons.Default.ContentCopy, "Copy", tint = LunaTextMuted, modifier = Modifier.size(18.dp))
                        }
                        Button(
                            onClick = { applyAndSave(entry.ip, entry.provider, entry.latencyMs.toInt(), entry.colo) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = LunaAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Use", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Saved Vault Section
            if (vaultEntries.isNotEmpty()) {
                item {
                    Text(
                        text = "Saved Clean IP Vault (${vaultEntries.size})",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(vaultEntries, key = { "vault_${it.provider}_${it.ip}" }) { v ->
                    val isActive = (v.provider == "FASTLY" && v.ip == activeFastlyIp) ||
                        (v.provider == "CLOUDFLARE" && v.ip == activeCfIp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isActive) LunaAccent.copy(alpha = 0.14f) else LunaGlass)
                            .border(1.dp, if (isActive) LunaAccent else LunaBorder, RoundedCornerShape(14.dp))
                            .clickable { applyAndSave(v.ip, v.provider, v.latencyMs, v.colo) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${v.ip}  (${v.provider})",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "${if (v.latencyMs > 0) "${v.latencyMs} ms" else "Saved"}${if (v.colo.isNotBlank()) " • ${v.colo}" else ""}",
                                color = if (isActive) LunaGreen else LunaTextMuted,
                                fontSize = 11.sp
                            )
                        }
                        if (isActive) {
                            Text("ACTIVE", color = LunaGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { vaultEntries = vault.removeEntry(v.ip, v.provider) }) {
                            Icon(Icons.Default.DeleteOutline, "Remove", tint = LunaTextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun formatDuration(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"
}

private fun startNativeCleanScan(
    provider: String,
    targetCount: Long,
    maxLatencyMs: Long,
    workers: Long,
    useFragment: Boolean,
    fetchRepos: Boolean
): String? {
    return try {
        val cls = Class.forName("firefoxbridge.Firefoxbridge")
        val m = cls.getMethod(
            "startCleanScan",
            String::class.java,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType
        )
        m.invoke(null, provider, targetCount, maxLatencyMs, workers, useFragment, fetchRepos)
        null
    } catch (e: Throwable) {
        (e.cause ?: e).message ?: "Native scanner call failed (rebuild luna-core.aar)"
    }
}

private fun stopNativeCleanScan() {
    runCatching {
        val cls = Class.forName("firefoxbridge.Firefoxbridge")
        cls.getMethod("stopCleanScan").invoke(null)
    }
}

private fun readNativeScanStatus(): ScanUiStatus {
    return try {
        val cls = Class.forName("firefoxbridge.Firefoxbridge")
        val raw = cls.getMethod("getCleanScanStatus").invoke(null) as? String ?: return ScanUiStatus()
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("results") ?: JSONArray()
        val list = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val it = arr.getJSONObject(i)
                add(
                    ScannedCleanIp(
                        ip = it.optString("ip"),
                        latencyMs = it.optLong("latencyMs"),
                        colo = it.optString("colo", "CF"),
                        provider = it.optString("provider", "cloudflare"),
                        source = it.optString("source", "")
                    )
                )
            }
        }
        ScanUiStatus(
            running = obj.optBoolean("running", false),
            provider = obj.optString("provider", "cloudflare"),
            sourceInfo = obj.optString("sourceInfo", ""),
            total = obj.optLong("total", 0),
            scanned = obj.optLong("scanned", 0),
            cleanCount = obj.optLong("cleanCount", 0),
            elapsedSec = obj.optLong("elapsedSec", 0),
            etaSec = obj.optLong("etaSec", 0),
            error = obj.optString("error", ""),
            results = list
        )
    } catch (_: Throwable) {
        ScanUiStatus()
    }
}