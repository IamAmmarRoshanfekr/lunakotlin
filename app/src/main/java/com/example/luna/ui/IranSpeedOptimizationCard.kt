package com.luna.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.core.FirefoxVpnService
import com.luna.vpn.data.FirefoxPrefs
import com.luna.vpn.ui.theme.LocalLunaPalette
import com.luna.vpn.ui.theme.LocalLunaStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
}

@Composable
fun IranSpeedOptimizationCard(
    serverHost: String = "p.m1.fastly-masque.net",
    serverPort: Int = 2499,
    fragment: Boolean = true
) {
    val context = LocalContext.current
    val palette = LocalLunaPalette.current
    val ls = LocalLunaStrings.current
    val accent = palette.linaAccent
    val prefs = remember { FirefoxPrefs(context) }

    var smartBypass by remember { mutableStateOf(prefs.getSmartBypass()) }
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

    LunaGlassCard(
        cornerRadius = 22.dp,
        contentPadding = PaddingValues(15.dp)
    ) {
        if (isFastActive) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.green.copy(alpha = if (palette.isLight) 0.12f else 0.15f))
                    .border(1.dp, palette.green.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "${poolActive}x H2 Pool \u00B7 $dnsCacheHits DNS Cached \u00B7 $bypassedFlows IR Direct",
                    color = palette.green,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Column {
                    Text(
                        text = ls.iranSmartBypassTitle,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = ls.iranSmartBypassSub,
                        color = palette.textMuted,
                        fontSize = 11.sp
                    )
                }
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
                    checkedTrackColor = accent,
                    uncheckedThumbColor = palette.textMuted,
                    uncheckedTrackColor = palette.surfaceElevated,
                    uncheckedBorderColor = palette.border
                )
            )
        }
    }
}