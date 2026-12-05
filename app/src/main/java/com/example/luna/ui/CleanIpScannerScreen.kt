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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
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
import com.luna.vpn.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

data class ScannedCleanIp(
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
fun CleanIpScannerScreen(
    onBack: () -> Unit,
    onApplyCleanIp: ((provider: String, ip: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var provider by remember { mutableStateOf("cloudflare") }
    var targetCount by remember { mutableIntStateOf(300) }
    var customCountText by remember { mutableStateOf("300") }
    var maxLatencyMs by remember { mutableIntStateOf(1500) }
    var fetchCommunityRepos by remember { mutableStateOf(true) }
    var useFragment by remember { mutableStateOf(false) } // OFF for Cloudflare, auto-ON for Fastly
    var status by remember { mutableStateOf(ScanUiStatus()) }
    var bannerMsg by remember { mutableStateOf<String?>(null) }

    val workers = 24
    val countPresets = listOf(50, 150, 300, 500, 1000)

    // Pre-scan estimated time range (ping-only, 24 concurrent workers, ~1.0s–1.8s avg probe)
    val estMinSec = remember(targetCount) {
        ceil((targetCount.toDouble() / workers) * 0.9).toInt().coerceAtLeast(3)
    }
    val estMaxSec = remember(targetCount) {
        ceil((targetCount.toDouble() / workers) * 1.7).toInt().coerceAtLeast(estMinSec + 3)
    }

    // Live polling loop while scan is running
    LaunchedEffect(status.running) {
        while (status.running) {
            val snap = withContext(Dispatchers.IO) { readNativeScanStatus() }
            status = snap
            if (!snap.running) break
            delay(400)
        }
    }

    // Initial check on screen open
    LaunchedEffect(Unit) {
        status = withContext(Dispatchers.IO) { readNativeScanStatus() }
    }

    fun startScan() {
        val safeCount = (customCountText.toIntOrNull() ?: targetCount).coerceIn(10, 3000)
        targetCount = safeCount
        customCountText = safeCount.toString()
        bannerMsg = null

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
                bannerMsg = "Scan error: $err"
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
                        "Fetching fresh Cloudflare repos..." else "Preparing IP ranges...",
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

    fun saveAndApplyIp(entry: ScannedCleanIp) {
        // Persist in Shared Clean IP Vault prefs so Lantern / Firefox / future cores can read it
        val vaultPrefs = context.getSharedPreferences("luna_clean_ip_vault", Context.MODE_PRIVATE)
        val listKey = if (entry.provider == "fastly") "fastly_ips" else "cloudflare_ips"
        val activeKey = if (entry.provider == "fastly") "active_fastly_ip" else "active_cloudflare_ip"
        val existing = runCatching {
            val arr = JSONArray(vaultPrefs.getString(listKey, "[]") ?: "[]")
            MutableList(arr.length()) { arr.getString(it) }
        }.getOrDefault(mutableListOf())
        existing.remove(entry.ip)
        existing.add(0, entry.ip)
        val trimmed = existing.take(30)
        val outArr = JSONArray()
        trimmed.forEach { outArr.put(it) }
        vaultPrefs.edit()
            .putString(listKey, outArr.toString())
            .putString(activeKey, entry.ip)
            .apply()

        onApplyCleanIp?.invoke(entry.provider, entry.ip)
        bannerMsg = "Saved ${entry.ip} (${entry.latencyMs} ms, ${entry.colo}) to Luna Vault"
    }

    fun copyIp(ip: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Clean IP", ip))
        bannerMsg = "Copied $ip"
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
            contentPadding = PaddingValues(top = 16.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Clean IP Scanner",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Ping-only • Fresh community repos • No download test",
                            color = LunaTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Provider Switch (Cloudflare / Fastly)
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
                                .border(
                                    1.dp,
                                    if (selected) LunaAccent else LunaBorder,
                                    RoundedCornerShape(14.dp)
                                )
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

            // IP Count & Estimated Scan Time Card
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
                        Text(
                            text = "IPs to Scan",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Est. ${formatDuration(estMinSec)}–${formatDuration(estMaxSec)} • Ping Only",
                            color = LunaCyan,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Preset chips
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
                                    .border(
                                        1.dp,
                                        if (selected) LunaAccent else LunaBorder,
                                        RoundedCornerShape(10.dp)
                                    )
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

                    // Custom IP Count + Max Ping Filter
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

                    // Toggles
                    if (provider == "cloudflare") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Fetch Live Community Repos", color = Color.White, fontSize = 13.sp)
                                Text(
                                    "vfarid, ircfspace, CFScanner + official CF CIDRs",
                                    color = LunaTextMuted,
                                    fontSize = 11.sp
                                )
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

                    // Start / Stop Button
                    Button(
                        onClick = { if (status.running) stopScan() else startScan() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (status.running) LunaRed else LunaGreen,
                            contentColor = Color(0xFF07111A)
                        )
                    ) {
                        Icon(
                            imageVector = if (status.running) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (status.running) "Stop Scan" else "Start Ping Scan ($targetCount IPs)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Live Progress & ETA Card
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Scanned ${status.scanned} / ${status.total}  •  Clean: ${status.cleanCount}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = if (status.running)
                                    "~${formatDuration(status.etaSec.toInt())} left"
                                else "Done in ${formatDuration(status.elapsedSec.toInt())}",
                                color = if (status.running) LunaCyan else LunaGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (status.cleanCount > 0) LunaGreen else LunaCyan,
                            trackColor = LunaBgTop
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = status.sourceInfo.ifBlank { "Ready" },
                                color = LunaTextMuted,
                                fontSize = 11.sp
                            )
                            if (status.running) {
                                Text(
                                    text = "Elapsed ${formatDuration(status.elapsedSec.toInt())}",
                                    color = LunaTextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        if (status.error.isNotBlank()) {
                            Text(
                                text = status.error,
                                color = LunaRed,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            if (bannerMsg != null) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LunaGreen.copy(alpha = 0.14f))
                            .border(1.dp, LunaGreen.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(text = bannerMsg!!, color = LunaGreen, fontSize = 12.sp)
                    }
                }
            }

            // Clean IP Results (Sorted by Lowest Ping)
            items(status.results, key = { it.ip }) { entry ->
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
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
                                Text(
                                    text = entry.colo,
                                    color = LunaCyan,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        Text(
                            text = "Ping: ${entry.latencyMs} ms  •  ${entry.source}",
                            color = pingColor,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = { copyIp(entry.ip) }) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy",
                                tint = LunaTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Button(
                            onClick = { saveAndApplyIp(entry) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = LunaAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Use", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
    } catch (e: Exception) {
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
    } catch (_: Exception) {
        ScanUiStatus()
    }
}