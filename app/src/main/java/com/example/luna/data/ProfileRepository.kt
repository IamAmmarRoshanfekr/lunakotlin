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

    fun loadProfiles(): List<VpnProfile> {
        val raw = prefs.getString("profiles_json", null)
        if (raw.isNullOrBlank()) {
            // Default starter Lantern profile so you can test Lantern with one tap once AAR is built
            val defaultLantern = VpnProfile(
                id = UUID.randomUUID().toString(),
                name = "Lantern Default (Auto)",
                coreType = VpnCoreType.LANTERN,
                configContent = "proxy=127.0.0.1:8787"
            )
            saveProfiles(listOf(defaultLantern))
            return listOf(defaultLantern)
        }

        val array = JSONArray(raw)
        val result = mutableListOf<VpnProfile>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val core = runCatching {
                VpnCoreType.valueOf(obj.getString("coreType"))
            }.getOrDefault(VpnCoreType.WIREGUARD)

            result.add(
                VpnProfile(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    coreType = core,
                    configContent = obj.getString("configContent"),
                    sourceUrl = obj.optString("sourceUrl").takeIf { it.isNotBlank() }
                )
            )
        }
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