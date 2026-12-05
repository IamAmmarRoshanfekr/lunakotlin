package com.luna.vpn.data

import android.content.Context

object MtuPrefs {
    private const val PREFS_NAME = "luna_mtu_prefs"

    const val MIN_MTU = 1280
    const val MAX_MTU = 1500

    const val DEFAULT_LANTERN_MTU = 1500
    const val DEFAULT_WIREGUARD_MTU = 1280
    const val DEFAULT_FIREFOX_MTU = 1500

    private const val KEY_LANTERN = "lantern_mtu"
    private const val KEY_WIREGUARD = "wireguard_mtu"
    private const val KEY_FIREFOX = "firefox_mtu"

    fun clamp(value: Int): Int = value.coerceIn(MIN_MTU, MAX_MTU)

    fun getLanternMtu(context: Context): Int =
        clamp(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_LANTERN, DEFAULT_LANTERN_MTU)
        )

    fun setLanternMtu(context: Context, mtu: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LANTERN, clamp(mtu))
            .apply()
    }

    fun getWireGuardMtu(context: Context): Int =
        clamp(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_WIREGUARD, DEFAULT_WIREGUARD_MTU)
        )

    fun setWireGuardMtu(context: Context, mtu: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_WIREGUARD, clamp(mtu))
            .apply()
    }

    fun getFirefoxMtu(context: Context): Int =
        clamp(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_FIREFOX, DEFAULT_FIREFOX_MTU)
        )

    fun setFirefoxMtu(context: Context, mtu: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_FIREFOX, clamp(mtu))
            .apply()
    }

    /**
     * Replaces an existing MTU = ... line under [Interface], or inserts one right below [Interface].
     */
    fun applyWireGuardMtu(rawConfig: String, mtu: Int): String {
        val safeMtu = clamp(mtu)
        val lines = rawConfig.replace("\r\n", "\n").split("\n").toMutableList()
        var inInterface = false
        var interfaceLineIdx = -1
        var replaced = false

        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                if (inInterface) interfaceLineIdx = i
                continue
            }
            if (inInterface && trimmed.startsWith("MTU", ignoreCase = true) && trimmed.contains("=")) {
                lines[i] = "MTU = $safeMtu"
                replaced = true
                break
            }
        }

        if (!replaced && interfaceLineIdx >= 0) {
            lines.add(interfaceLineIdx + 1, "MTU = $safeMtu")
        }
        return lines.joinToString("\n")
    }
}