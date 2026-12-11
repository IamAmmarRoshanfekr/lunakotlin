package com.luna.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.luna.vpn.ui.theme.LocalLunaPalette
import com.luna.vpn.ui.theme.LocalLunaStrings

private data class MtuPreset(val mtu: Int, val tag: String, val isBest: Boolean = false)

@Composable
fun MtuSettingCard(
    coreLabel: String,
    currentMtu: Int,
    isConnected: Boolean,
    onMtuChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLunaPalette.current
    val ls = LocalLunaStrings.current
    val focusManager = LocalFocusManager.current
    var mtuText by remember(currentMtu) { mutableStateOf(currentMtu.toString()) }
    val parsed = mtuText.toIntOrNull()
    val isValid = parsed != null && parsed in MtuPrefs.MIN_MTU..MtuPrefs.MAX_MTU

    val accent = when {
        coreLabel.contains("Lina", ignoreCase = true) || coreLabel.contains("Firefox", ignoreCase = true) -> palette.linaAccent
        coreLabel.contains("Crystal", ignoreCase = true) || coreLabel.contains("Lantern", ignoreCase = true) -> palette.crystalAccent
        else -> palette.accent
    }

    val presets = remember(coreLabel, ls) {
        when {
            coreLabel.contains("WireGuard", ignoreCase = true) -> listOf(
                MtuPreset(1280, "Irancell", isBest = true),
                MtuPreset(1320, "Mobile"),
                MtuPreset(1380, "WiFi"),
                MtuPreset(1420, "Fiber")
            )
            (coreLabel.contains("Lantern", ignoreCase = true) || coreLabel.contains("Crystal", ignoreCase = true)) -> listOf(
                MtuPreset(9000, ls.presetBest, isBest = true),
                MtuPreset(1500, ls.presetStandard),
                MtuPreset(1420, "WiFi"),
                MtuPreset(1280, "LTE Safe")
            )
            else -> listOf(
                MtuPreset(1500, ls.presetBest, isBest = true),
                MtuPreset(9000, ls.presetMax),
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

    LunaGlassCard(
        modifier = modifier,
        cornerRadius = 22.dp,
        contentPadding = PaddingValues(15.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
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
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Text(
                        text = "$coreLabel MTU",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isConnected) ls.mtuReconnectHint
                        else "${ls.mtuPresetHintPrefix} ${MtuPrefs.MIN_MTU}\u2013${MtuPrefs.MAX_MTU}",
                        color = if (isConnected) palette.amber else palette.textMuted,
                        fontSize = 11.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "$currentMtu B",
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                val selected = currentMtu == preset.mtu
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (selected) accent else palette.surfaceElevated)
                        .border(
                            1.dp,
                            when {
                                selected -> accent
                                preset.isBest -> accent.copy(alpha = 0.50f)
                                else -> palette.border
                            },
                            RoundedCornerShape(13.dp)
                        )
                        .clickable { applyMtu(preset.mtu) }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                ) {
                    Text(
                        text = preset.mtu.toString(),
                        color = if (selected) Color.White else palette.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = preset.tag,
                        color = when {
                            selected -> Color.White.copy(alpha = 0.92f)
                            preset.isBest -> accent
                            else -> palette.textMuted
                        },
                        fontSize = 10.sp,
                        fontWeight = if (preset.isBest) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = mtuText,
                onValueChange = { input ->
                    if (input.length <= 4 && input.all { it.isDigit() }) mtuText = input
                },
                singleLine = true,
                placeholder = { Text(ls.customMtuPlaceholder, color = palette.textMuted, fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (isValid) applyMtu() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    focusedBorderColor = accent,
                    unfocusedBorderColor = palette.border,
                    cursorColor = accent
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { applyMtu() },
                enabled = isValid && parsed != currentMtu,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = Color.White,
                    disabledContainerColor = palette.surfaceElevated,
                    disabledContentColor = palette.textMuted
                ),
                modifier = Modifier.height(52.dp)
            ) {
                Text(ls.applyBtn, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}