package com.luna.vpn.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import com.luna.vpn.core.VpnCoreType

val LunaBgTop = Color(0xFF0B0E17)
val LunaBgBottom = Color(0xFF131826)
val LunaGlass = Color(0xFF171D34)
val LunaGlassElevated = Color(0xFF1F2745)
val LunaBorder = Color(0xFF2B355C)

val LunaAccent = Color(0xFF7B61FF)
val LunaCyan = Color(0xFF06B6D4)
val LunaGreen = Color(0xFF2EE59D)
val LunaAmber = Color(0xFFF59E0B)
val LunaRed = Color(0xFFF43F5E)
val LunaTextMuted = Color(0xFF9AA4C4)

enum class LunaThemeMode(val label: String, val subtitle: String) {
    AMOLED("AMOLED", "Pure black"),
    DARK("Dark", "Lunar Navy"),
    LIGHT("Light", "Frosted Pearl");

    fun next(): LunaThemeMode = when (this) {
        AMOLED -> DARK
        DARK -> LIGHT
        LIGHT -> AMOLED
    }
}

@Immutable
data class LunaPalette(
    val mode: LunaThemeMode,
    val isLight: Boolean,
    val background: Color,
    val backgroundEnd: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val crystalAccent: Color,
    val linaAccent: Color,
    val invokerAccent: Color,
    val green: Color,
    val amber: Color,
    val red: Color
)

fun paletteFor(mode: LunaThemeMode): LunaPalette = when (mode) {
    LunaThemeMode.AMOLED -> LunaPalette(
        mode = mode, isLight = false,
        background = Color(0xFF000000), backgroundEnd = Color(0xFF050508),
        surface = Color(0xFF0A0A0D), surfaceElevated = Color(0xFF121217),
        glassSurface = Color(0xD90A0A0E), glassBorder = Color(0xFF23232C), border = Color(0xFF1F1F26),
        textPrimary = Color(0xFFFFFFFF), textSecondary = Color(0xFFC4C4CE), textMuted = Color(0xFF8A8A98),
        accent = Color(0xFF7B61FF), crystalAccent = Color(0xFF06B6D4), linaAccent = Color(0xFFF59E0B), invokerAccent = Color(0xFFF43F5E),
        green = Color(0xFF22C55E), amber = Color(0xFFF59E0B), red = Color(0xFFF43F5E)
    )
    LunaThemeMode.DARK -> LunaPalette(
        mode = mode, isLight = false,
        background = Color(0xFF0B0E17), backgroundEnd = Color(0xFF101627),
        surface = Color(0xFF131826), surfaceElevated = Color(0xFF1B2338),
        glassSurface = Color(0xD9131826), glassBorder = Color(0xFF2D3958), border = Color(0xFF25304C),
        textPrimary = Color(0xFFF3F6FF), textSecondary = Color(0xFFB8C2DF), textMuted = Color(0xFF8E9BBF),
        accent = Color(0xFF7B61FF), crystalAccent = Color(0xFF06B6D4), linaAccent = Color(0xFFF59E0B), invokerAccent = Color(0xFFF43F5E),
        green = Color(0xFF2EE59D), amber = Color(0xFFF59E0B), red = Color(0xFFF43F5E)
    )
    LunaThemeMode.LIGHT -> LunaPalette(
        mode = mode, isLight = true,
        background = Color(0xFFF4F6FA), backgroundEnd = Color(0xFFE9EEF7),
        surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFEEF2F8),
        glassSurface = Color(0xE6FFFFFF), glassBorder = Color(0xFFD6DFEC), border = Color(0xFFE2E8F0),
        textPrimary = Color(0xFF0F172A), textSecondary = Color(0xFF334155), textMuted = Color(0xFF64748B),
        accent = Color(0xFF5B45F5), crystalAccent = Color(0xFF0891B2), linaAccent = Color(0xFFD97706), invokerAccent = Color(0xFFE11D48),
        green = Color(0xFF16A34A), amber = Color(0xFFD97706), red = Color(0xFFDC2626)
    )
}

val LocalLunaPalette = staticCompositionLocalOf { paletteFor(LunaThemeMode.DARK) }

object LunaUiPrefs {
    private const val PREF_NAME = "luna_ui_prefs"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_LAST_CORE = "last_core"
    private const val KEY_AUTO_CONNECT = "auto_connect_startup"
    private const val KEY_LANGUAGE = "app_language"

    fun getThemeMode(context: Context): LunaThemeMode {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_THEME, LunaThemeMode.DARK.name)
        return runCatching { LunaThemeMode.valueOf(raw ?: "") }.getOrDefault(LunaThemeMode.DARK)
    }

    fun setThemeMode(context: Context, mode: LunaThemeMode) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_THEME, mode.name).apply()
    }

    fun getLanguage(context: Context): LunaLanguage {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, LunaLanguage.ENGLISH.name)
        return runCatching { LunaLanguage.valueOf(raw ?: "") }.getOrDefault(LunaLanguage.ENGLISH)
    }

    fun setLanguage(context: Context, language: LunaLanguage) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_LANGUAGE, language.name).apply()
    }

    fun getLastCore(context: Context): VpnCoreType {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_LAST_CORE, VpnCoreType.LANTERN.name)
        val parsed = runCatching { VpnCoreType.valueOf(raw ?: "") }.getOrDefault(VpnCoreType.LANTERN)
        return if (parsed == VpnCoreType.FIREFOX || parsed == VpnCoreType.LANTERN) parsed else VpnCoreType.LANTERN
    }

    fun setLastCore(context: Context, core: VpnCoreType) {
        if (core != VpnCoreType.LANTERN && core != VpnCoreType.FIREFOX) return
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_LAST_CORE, core.name).apply()
    }

    fun getAutoConnect(context: Context): Boolean =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CONNECT, false)

    fun setAutoConnect(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_CONNECT, enabled).apply()
    }
}

@Composable
fun LunaTheme(
    themeMode: LunaThemeMode = LunaThemeMode.DARK,
    language: LunaLanguage = LunaLanguage.ENGLISH,
    content: @Composable () -> Unit
) {
    val palette = paletteFor(themeMode)
    val strings = stringsFor(language)
    val layoutDir = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    val colorScheme = if (palette.isLight) {
        lightColorScheme(primary = palette.accent, secondary = palette.crystalAccent, background = palette.background, surface = palette.surface, surfaceVariant = palette.surfaceElevated, onPrimary = Color.White, onBackground = palette.textPrimary, onSurface = palette.textPrimary, error = palette.red)
    } else {
        darkColorScheme(primary = palette.accent, secondary = palette.crystalAccent, background = palette.background, surface = palette.surface, surfaceVariant = palette.surfaceElevated, onPrimary = Color.White, onBackground = palette.textPrimary, onSurface = palette.textPrimary, error = palette.red)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = palette.isLight
                controller.isAppearanceLightNavigationBars = palette.isLight
            }
        }
    }

    CompositionLocalProvider(
        LocalLunaPalette provides palette,
        LocalLunaStrings provides strings,
        LocalLayoutDirection provides layoutDir
    ) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}