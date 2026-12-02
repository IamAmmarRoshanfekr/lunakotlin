package com.luna.vpn.data

import android.content.Context

class FirefoxPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "luna_firefox_speed_prefs",
        Context.MODE_PRIVATE
    )

    fun getSmartBypass(): Boolean = prefs.getBoolean("smart_bypass", true)

    fun setSmartBypass(enabled: Boolean) {
        prefs.edit().putBoolean("smart_bypass", enabled).apply()
    }

    fun getCleanIp(): String = prefs.getString("clean_ip", "") ?: ""

    fun setCleanIp(ip: String) {
        prefs.edit().putString("clean_ip", ip.trim()).apply()
    }

    fun getCleanIpMs(): Int = prefs.getInt("clean_ip_ms", -1)

    fun setCleanIpMs(ms: Int) {
        prefs.edit().putInt("clean_ip_ms", ms).apply()
    }
}