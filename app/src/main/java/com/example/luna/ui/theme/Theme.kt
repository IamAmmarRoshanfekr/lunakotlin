package com.luna.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val LunaBgTop = Color(0xFF0A0D18)
val LunaBgBottom = Color(0xFF121629)
val LunaGlass = Color(0xFF171D34)
val LunaGlassElevated = Color(0xFF1F2745)
val LunaBorder = Color(0xFF2B355C)

val LunaAccent = Color(0xFF7B61FF)
val LunaCyan = Color(0xFF38E8FF)
val LunaGreen = Color(0xFF2EE59D)
val LunaAmber = Color(0xFFFFB547)
val LunaRed = Color(0xFFFF5C7A)
val LunaTextMuted = Color(0xFF9AA4C4)

private val LunaColorScheme = darkColorScheme(
    primary = LunaAccent,
    secondary = LunaCyan,
    background = LunaBgTop,
    surface = LunaGlass,
    surfaceVariant = LunaGlassElevated,
    onPrimary = Color.White,
    onBackground = Color(0xFFF3F6FF),
    onSurface = Color(0xFFF3F6FF),
    error = LunaRed
)

@Composable
fun LunaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LunaColorScheme,
        content = content
    )
}