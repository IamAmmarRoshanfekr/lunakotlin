package com.luna.vpn.auth

import android.content.Context
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface AuthApiResult {
    data class Success(val token: String?, val user: BetaUser) : AuthApiResult
    data class DeviceLimit(
        val email: String,
        val maxDevices: Int,
        val replaceToken: String,
        val devices: List<RegisteredDevice>,
        val message: String
    ) : AuthApiResult
    data class Unauthorized(val code: String, val message: String) : AuthApiResult
    data class Failure(val message: String) : AuthApiResult
}

sealed interface ConnectCheckResult {
    data class Allowed(val activeDevices: Int, val maxDevices: Int) : ConnectCheckResult
    data class Denied(val status: String, val code: String, val message: String) : ConnectCheckResult
    data class Unauthorized(val code: String, val message: String) : ConnectCheckResult
    data class NetworkError(val message: String) : ConnectCheckResult
}

class LunaAuthApi(context: Context) {
    private val appContext = context.applicationContext
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    // Filters Iranian DNS sinkhole IPs (10.10.34.x) and falls back to Cloudflare DoH
    private val iranSafeDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val sysIps = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull().orEmpty()
                .filterNot { isPoisonedIp(it) }
            if (sysIps.isNotEmpty()) return sysIps

            val dohIps = resolveViaDoh(hostname)
            if (dohIps.isNotEmpty()) return dohIps

            // Final fallback: system lookup if DoH was blocked too
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private val client = OkHttpClient.Builder()
        .dns(iranSafeDns)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private fun isPoisonedIp(addr: InetAddress): Boolean {
        val ip4 = addr as? Inet4Address ?: return false
        val b = ip4.address
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        return (b0 == 10 && b1 == 10 && b2 == 34) || b0 == 0 || b0 == 127
    }

    private fun resolveViaDoh(hostname: String): List<InetAddress> {
        val encoded = URLEncoder.encode(hostname, "UTF-8")
        for (resolverIp in listOf("1.1.1.1", "1.0.0.1")) {
            val req = Request.Builder()
                .url("https://$resolverIp/dns-query?name=$encoded&type=A")
                .header("Accept", "application/dns-json")
                .build()
            val found = runCatching {
                dohClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList<InetAddress>()
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val answers = root.optJSONArray("Answer") ?: return@use emptyList<InetAddress>()
                    buildList {
                        for (i in 0 until answers.length()) {
                            val item = answers.optJSONObject(i) ?: continue
                            if (item.optInt("type") == 1) {
                                val data = item.optString("data").trim()
                                if (data.isNotEmpty()) {
                                    val inet = InetAddress.getByName(data)
                                    if (!isPoisonedIp(inet)) add(inet)
                                }
                            }
                        }
                    }
                }
            }.getOrNull().orEmpty()
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private fun baseUrl(): String = LunaAuthConfig.BASE_URL.trimEnd('/')

    private fun isConfigured(): Boolean {
        val url = baseUrl()
        return url.startsWith("https://") && !url.contains("YOUR-SUBDOMAIN", ignoreCase = true)
    }

    fun register(email: String, password: String, deviceId: String, deviceName: String): AuthApiResult {
        if (!isConfigured()) return AuthApiResult.Failure("Auth server URL is not configured yet.")
        val payload = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
            put("deviceId", deviceId)
            put("deviceName", deviceName)
        }
        return executeAuthPost("/auth/register", payload)
    }

    fun login(email: String, password: String, deviceId: String, deviceName: String): AuthApiResult {
        if (!isConfigured()) return AuthApiResult.Failure("Auth server URL is not configured yet.")
        val payload = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
            put("deviceId", deviceId)
            put("deviceName", deviceName)
        }
        return executeAuthPost("/auth/login", payload)
    }

    fun replaceDevice(replaceToken: String, revokeDeviceId: String, password: String): AuthApiResult {
        if (!isConfigured()) return AuthApiResult.Failure("Auth server URL is not configured yet.")
        val payload = JSONObject().apply {
            put("replaceToken", replaceToken)
            put("revokeDeviceId", revokeDeviceId)
            put("password", password)
        }
        return executeAuthPost("/auth/devices/replace", payload)
    }

    fun getMe(token: String): AuthApiResult {
        if (!isConfigured()) return AuthApiResult.Failure("Auth server URL is not configured yet.")
        val req = Request.Builder()
            .url("${baseUrl()}/auth/me")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return executeAuthRequest(req)
    }

    fun connectCheck(token: String): ConnectCheckResult {
        if (!isConfigured()) return ConnectCheckResult.NetworkError("Auth server URL is not configured yet.")
        val req = Request.Builder()
            .url("${baseUrl()}/auth/connect-check")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(jsonMedia))
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
                when (resp.code) {
                    200 -> ConnectCheckResult.Allowed(
                        activeDevices = obj.optInt("activeDevices", 1),
                        maxDevices = obj.optInt("maxDevices", 2)
                    )
                    401 -> ConnectCheckResult.Unauthorized(
                        code = obj.optString("code", "UNAUTHORIZED"),
                        message = obj.optString("error", "Session expired. Please sign in again.")
                    )
                    403 -> ConnectCheckResult.Denied(
                        status = obj.optString("status", "pending"),
                        code = obj.optString("code", "NOT_APPROVED"),
                        message = obj.optString("error", "Account is not approved for VPN access.")
                    )
                    else -> ConnectCheckResult.NetworkError(
                        obj.optString("error", "Server error (${resp.code}). Please retry.")
                    )
                }
            }
        } catch (e: IOException) {
            ConnectCheckResult.NetworkError("Cannot reach beta server. Check your connection.")
        } catch (e: Throwable) {
            ConnectCheckResult.NetworkError(e.message ?: "Approval verification failed.")
        }
    }

    fun logout(token: String) {
        if (!isConfigured()) return
        val req = Request.Builder()
            .url("${baseUrl()}/auth/logout")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(jsonMedia))
            .build()
        runCatching { client.newCall(req).execute().close() }
    }

    private fun executeAuthPost(path: String, payload: JSONObject): AuthApiResult {
        val req = Request.Builder()
            .url("${baseUrl()}$path")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()
        return executeAuthRequest(req)
    }

    private fun executeAuthRequest(req: Request): AuthApiResult {
        return try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
                when (resp.code) {
                    200, 201 -> {
                        val userObj = obj.optJSONObject("user")
                            ?: return AuthApiResult.Failure("Unexpected server response.")
                        val token = obj.optString("token").takeIf { it.isNotBlank() }
                        AuthApiResult.Success(token = token, user = parseUser(userObj))
                    }
                    409 -> {
                        if (obj.optString("code") == "DEVICE_LIMIT_REACHED") {
                            AuthApiResult.DeviceLimit(
                                email = obj.optString("email"),
                                maxDevices = obj.optInt("maxDevices", 2),
                                replaceToken = obj.optString("replaceToken"),
                                devices = parseDevices(obj.optJSONArray("devices")),
                                message = obj.optString("error", "Maximum devices reached.")
                            )
                        } else {
                            AuthApiResult.Failure(obj.optString("error", "Account conflict."))
                        }
                    }
                    401 -> AuthApiResult.Unauthorized(
                        code = obj.optString("code", "UNAUTHORIZED"),
                        message = obj.optString("error", "Authentication failed.")
                    )
                    else -> AuthApiResult.Failure(
                        obj.optString("error", "Request failed (HTTP ${resp.code}).")
                    )
                }
            }
        } catch (e: IOException) {
            AuthApiResult.Failure("Cannot reach auth server. Check your internet connection.")
        } catch (e: Throwable) {
            AuthApiResult.Failure(e.message ?: "Unexpected network error.")
        }
    }

    private fun parseUser(o: JSONObject): BetaUser {
        return BetaUser(
            id = o.optString("id"),
            email = o.optString("email"),
            status = o.optString("status", "pending"),
            maxDevices = o.optInt("maxDevices", 2),
            activeDevices = o.optInt("activeDevices", 1),
            devices = parseDevices(o.optJSONArray("devices"))
        )
    }

    private fun parseDevices(arr: JSONArray?): List<RegisteredDevice> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                add(
                    RegisteredDevice(
                        id = d.optString("id"),
                        deviceName = d.optString("deviceName", "Android Device"),
                        lastSeenAt = d.optString("lastSeenAt", ""),
                        isCurrent = d.optBoolean("isCurrent", false)
                    )
                )
            }
        }
    }
}