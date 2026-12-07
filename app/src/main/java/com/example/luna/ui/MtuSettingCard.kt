package com.luna.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.data.MtuPrefs
import com.luna.vpn.ui.theme.*

private data class MtuPreset(val mtu: Int, val tag: String, val isBest: Boolean = false)

@Composable
fun MtuSettingCard(
    coreLabel: String,
    currentMtu: Int,
    isConnected: Boolean,
    onMtuChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var mtuText by remember(currentMtu) { mutableStateOf(currentMtu.toString()) }
    val parsed = mtuText.toIntOrNull()
    val isValid = parsed != null && parsed in MtuPrefs.MIN_MTU..MtuPrefs.MAX_MTU

    val presets = remember(coreLabel) {
        when {
            coreLabel.contains("WireGuard", ignoreCase = true) -> listOf(
                MtuPreset(1280, "Irancell", isBest = true),
                MtuPreset(1320, "Mobile"),
                MtuPreset(1380, "WiFi"),
                MtuPreset(1420, "Fiber")
            )
            (coreLabel.contains("Lantern", ignoreCase = true) || coreLabel.contains("Crystal", ignoreCase = true)) -> listOf(
                MtuPreset(9000, "Best", isBest = true),
                MtuPreset(1500, "Standard"),
                MtuPreset(1420, "WiFi"),
                MtuPreset(1280, "LTE Safe")
            )
            else -> listOf(
                MtuPreset(1500, "Best", isBest = true),
                MtuPreset(9000, "Max"),
                MtuPreset(1420, "WiFi"),
                MtuPreset(1280, "Irancell")
            )
        }
    }

    fun applyMtu(value: Int? = null) {
        val raw = value ?: mtuText.toIntOrNull() ?: currentMtu
        val clamped = MtuPrefs.clamp(raw)
        mtuText = clamped.toString()
        onMtuChanged(clamped)
        focusManager.clearFocus()
    }

    Column(
        modifier = modifier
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    tint = LunaCyan,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "$coreLabel MTU",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (isConnected) "Reconnect to apply new MTU"
                        else "Tap a preset or enter ${MtuPrefs.MIN_MTU} - ${MtuPrefs.MAX_MTU}",
                        color = if (isConnected) LunaAmber else LunaTextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(LunaGlassElevated)
                    .border(1.dp, LunaCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "$currentMtu B",
                    color = LunaCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Per-VPN Best Selectable Preset Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                val selected = currentMtu == preset.mtu
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) LunaAccent else LunaGlassElevated)
                        .border(
                            1.dp,
                            when {
                                selected -> LunaAccent
                                preset.isBest -> LunaCyan.copy(alpha = 0.6f)
                                else -> LunaBorder
                            },
                            RoundedCornerShape(12.dp)
                        )
                        .clickable { applyMtu(preset.mtu) }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                ) {
                    Text(
                        text = preset.mtu.toString(),
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = preset.tag,
                        color = when {
                            selected -> Color.White.copy(alpha = 0.9f)
                            preset.isBest -> LunaCyan
                            else -> LunaTextMuted
                        },
                        fontSize = 10.sp,
                        fontWeight = if (preset.isBest) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        // Custom Number Box (1280 - 9000)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = mtuText,
                onValueChange = { txt ->
                    val digits = txt.filter { it.isDigit() }.take(4)
                    mtuText = digits
                    val num = digits.toIntOrNull()
                    if (num != null && num in MtuPrefs.MIN_MTU..MtuPrefs.MAX_MTU) {
                        onMtuChanged(num)
                    }
                },
                label = { Text("Custom (${MtuPrefs.MIN_MTU} - ${MtuPrefs.MAX_MTU})", fontSize = 11.sp) },
                isError = mtuText.isNotEmpty() && !isValid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { applyMtu() }),
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = LunaCyan,
                    unfocusedBorderColor = LunaBorder,
                    errorBorderColor = Color(0xFFFF5252),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = LunaCyan,
                    unfocusedLabelColor = LunaTextMuted
                )
            )

            Button(
                onClick = { applyMtu() },
                enabled = isValid,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LunaAccent),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }

        if (mtuText.isNotEmpty() && !isValid) {
            Text(
                text = "Enter a number between ${MtuPrefs.MIN_MTU} and ${MtuPrefs.MAX_MTU}",
                color = Color(0xFFFF6B6B),
                fontSize = 11.sp
            )
        }
    }
}