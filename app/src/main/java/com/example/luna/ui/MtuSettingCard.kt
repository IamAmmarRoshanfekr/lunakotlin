package com.luna.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.vpn.data.MtuPrefs
import com.luna.vpn.ui.theme.*

@Composable
fun MtuSettingCard(
    coreLabel: String,
    currentMtu: Int,
    isConnected: Boolean,
    onMtuChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val presets = listOf(1280, 1360, 1420, 1500)
    var customInput by remember(currentMtu) { mutableStateOf(currentMtu.toString()) }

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
                        else "Lower MTU (1280–1360) helps on Iranian LTE/5G",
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

        // Quick Preset Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                val selected = currentMtu == preset
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) LunaAccent else LunaGlassElevated)
                        .border(
                            1.dp,
                            if (selected) LunaAccent else LunaBorder,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            customInput = preset.toString()
                            onMtuChanged(preset)
                        }
                        .padding(vertical = 8.dp)
                ) {
                    Text(
                        text = preset.toString(),
                        color = if (selected) Color.White else LunaTextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Custom MTU input (1280..1500)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = customInput,
                onValueChange = { txt ->
                    customInput = txt.filter { it.isDigit() }.take(4)
                },
                label = { Text("Custom (${MtuPrefs.MIN_MTU}–${MtuPrefs.MAX_MTU})", fontSize = 11.sp) },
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

            Button(
                onClick = {
                    val parsed = customInput.toIntOrNull() ?: currentMtu
                    val clamped = MtuPrefs.clamp(parsed)
                    customInput = clamped.toString()
                    onMtuChanged(clamped)
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LunaAccent),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text("Set", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}