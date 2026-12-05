package com.luna.vpn.data

import android.content.Context
import com.luna.vpn.core.VpnCoreType
import com.luna.vpn.core.VpnProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

class ProfileRepository(context: Context) {

    private val prefs = context.getSharedPreferences("luna_profiles", Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun isIranSmartRoutingEnabled(): Boolean =
        prefs.getBoolean("iran_smart_routing", true)

    fun setIranSmartRoutingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("iran_smart_routing", enabled).apply()
    }

    // Firefox VPN preferences
    fun getFirefoxServerHost(): String =
        prefs.getString("firefox_server_host", "p.m1.fastly-masque.net") ?: "p.m1.fastly-masque.net"

    fun setFirefoxServerHost(host: String) {
        prefs.edit().putString("firefox_server_host", host.trim()).apply()
    }

    fun isFirefoxFragmentEnabled(): Boolean =
        prefs.getBoolean("firefox_fragment", true)

    fun setFirefoxFragmentEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("firefox_fragment", enabled).apply()
    }

    fun getFirefoxProtocol(): String =
        prefs.getString("firefox_protocol", "h2") ?: "h2"

    fun setFirefoxProtocol(proto: String) {
        prefs.edit().putString("firefox_protocol", proto.trim()).apply()
    }

    fun getFirefoxRelayUrl(): String =
        prefs.getString("firefox_relay_url", "") ?: ""

    fun setFirefoxRelayUrl(url: String) {
        prefs.edit().putString("firefox_relay_url", url.trim()).apply()
    }

    fun loadProfiles(): List<VpnProfile> {
        val raw = prefs.getString("profiles_json", null)
        if (raw.isNullOrBlank()) {
            val defaultLantern = VpnProfile(
                id = UUID.randomUUID().toString(),
                name = "Lantern Free (Auto)",
                coreType = VpnCoreType.LANTERN,
                configContent = "auto"
            )
            saveProfiles(listOf(defaultLantern))
            return listOf(defaultLantern)
        }
        val array = JSONArray(raw)
        val result = mutableListOf<VpnProfile>()
        var migrated = false
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val core = runCatching {
                VpnCoreType.valueOf(obj.getString("coreType"))
            }.getOrDefault(VpnCoreType.WIREGUARD)
            var name = obj.getString("name")
            var content = obj.getString("configContent")
            if (core == VpnCoreType.LANTERN && content.trim() == "proxy=127.0.0.1:8787") {
                name = "Lantern Free (Auto)"
                content = "auto"
                migrated = true
            }
            result.add(
                VpnProfile(
                    id = obj.getString("id"),
                    name = name,
                    coreType = core,
                    configContent = content,
                    sourceUrl = obj.optString("sourceUrl").takeIf { it.isNotBlank() }
                )
            )
        }
        if (migrated) saveProfiles(result)
        return result
    }

    fun saveProfiles(profiles: List<VpnProfile>) {
        val array = JSONArray()
        profiles.forEach { p ->
            val obj = JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("coreType", p.coreType.name)
                put("configContent", p.configContent)
                put("sourceUrl", p.sourceUrl ?: "")
            }
            array.put(obj)
        }
        prefs.edit().putString("profiles_json", array.toString()).apply()
    }

    suspend fun fetchConfigFromUrl(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url.trim()).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: failed to fetch config")
            }
            response.body?.string()?.trim()
                ?: throw IllegalStateException("Empty response from URL")
        }
    }
}