package com.luna.vpn.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CleanIpEntry(
    val ip: String,
    val provider: String, // "CLOUDFLARE", "FASTLY", "CUSTOM"
    val latencyMs: Int,
    val downloadMbps: Double = 0.0,
    val colo: String = "",
    val networkLabel: String = "",
    val testedAt: Long = System.currentTimeMillis()
)

class CleanIpVault(private val context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "luna_clean_ip_vault",
        Context.MODE_PRIVATE
    )
    private val firefoxPrefs = FirefoxPrefs(context)

    fun loadVault(): List<CleanIpEntry> {
        val raw = prefs.getString("vault_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        CleanIpEntry(
                            ip = o.optString("ip", ""),
                            provider = o.optString("provider", "CLOUDFLARE"),
                            latencyMs = o.optInt("latencyMs", -1),
                            downloadMbps = o.optDouble("downloadMbps", 0.0),
                            colo = o.optString("colo", ""),
                            networkLabel = o.optString("networkLabel", ""),
                            testedAt = o.optLong("testedAt", 0L)
                        )
                    )
                }
            }.filter { it.ip.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveEntry(entry: CleanIpEntry): List<CleanIpEntry> {
        val list = loadVault().filterNot { it.ip == entry.ip && it.provider == entry.provider }
        val updated = listOf(entry) + list
        persist(updated)
        return updated
    }

    fun removeEntry(ip: String, provider: String): List<CleanIpEntry> {
        val updated = loadVault().filterNot { it.ip == ip && it.provider == provider }
        persist(updated)
        return updated
    }

    fun getActiveIp(provider: String): String {
        return when (provider.uppercase()) {
            "FASTLY" -> firefoxPrefs.getCleanIp()
            else -> prefs.getString("active_${provider.uppercase()}_ip", "") ?: ""
        }
    }

    fun getActiveMs(provider: String): Int {
        return when (provider.uppercase()) {
            "FASTLY" -> firefoxPrefs.getCleanIpMs()
            else -> prefs.getInt("active_${provider.uppercase()}_ms", -1)
        }
    }

    fun setActiveIp(provider: String, ip: String, ms: Int = -1) {
        val clean = ip.trim()
        when (provider.uppercase()) {
            "FASTLY" -> {
                firefoxPrefs.setCleanIp(clean)
                firefoxPrefs.setCleanIpMs(ms)
            }
            else -> {
                prefs.edit()
                    .putString("active_${provider.uppercase()}_ip", clean)
                    .putInt("active_${provider.uppercase()}_ms", ms)
                    .apply()
            }
        }
    }

    private fun persist(list: List<CleanIpEntry>) {
        val arr = JSONArray()
        list.take(40).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("ip", e.ip)
                    put("provider", e.provider)
                    put("latencyMs", e.latencyMs)
                    put("downloadMbps", e.downloadMbps)
                    put("colo", e.colo)
                    put("networkLabel", e.networkLabel)
                    put("testedAt", e.testedAt)
                }
            )
        }
        prefs.edit().putString("vault_json", arr.toString()).apply()
    }
}