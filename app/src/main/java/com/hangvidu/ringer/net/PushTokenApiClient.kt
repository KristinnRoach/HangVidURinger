package com.hangvidu.ringer.net

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class DeviceInfo(
    val model: String,
    val osVersion: String,
    val appVersion: String,
)

sealed class PushTokenApiResult {
    data class PairingSuccess(
        val deviceId: String,
        val deviceSecret: String,
        val tokenId: String?,
        val accountLabel: String?,
    ) : PushTokenApiResult()

    data class RegisterSuccess(val tokenId: String?) : PushTokenApiResult()
    data object RemoveSuccess : PushTokenApiResult()
    data class Error(val message: String, val httpStatus: Int? = null) : PushTokenApiResult()
}

class PushTokenApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val gson: Gson = Gson(),
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')

    fun completeNativePushPairing(
        code: String,
        fcmToken: String,
        deviceInfo: DeviceInfo,
    ): PushTokenApiResult {
        val payload = mapOf(
            "code" to code,
            "token" to fcmToken,
            "platform" to "android",
            "deviceInfo" to mapOf(
                "model" to deviceInfo.model,
                "osVersion" to deviceInfo.osVersion,
                "appVersion" to deviceInfo.appVersion,
            ),
        )
        return executePost(
            endpoint = "completeNativePushPairing",
            authorizationHeader = null,
            jsonBody = gson.toJson(payload),
        ) { bodyJson ->
            val deviceId = bodyJson?.getStringOrNull("deviceId")
            val deviceSecret = bodyJson?.getStringOrNull("deviceSecret")
            if (deviceId.isNullOrBlank() || deviceSecret.isNullOrBlank()) {
                PushTokenApiResult.Error("Server did not return device credentials.")
            } else {
                PushTokenApiResult.PairingSuccess(
                    deviceId = deviceId,
                    deviceSecret = deviceSecret,
                    tokenId = bodyJson.getStringOrNull("tokenId"),
                    accountLabel = bodyJson.getStringOrNull("accountLabel"),
                )
            }
        }
    }

    fun registerNativePushToken(
        deviceId: String,
        deviceSecret: String,
        fcmToken: String,
        deviceInfo: DeviceInfo,
    ): PushTokenApiResult {
        val payload = mapOf(
            "token" to fcmToken,
            "platform" to "android",
            "deviceInfo" to mapOf(
                "model" to deviceInfo.model,
                "osVersion" to deviceInfo.osVersion,
                "appVersion" to deviceInfo.appVersion,
            ),
        )
        return executePost(
            endpoint = "registerNativePushToken",
            authorizationHeader = deviceAuthHeader(deviceId, deviceSecret),
            jsonBody = gson.toJson(payload),
        ) { bodyJson ->
            PushTokenApiResult.RegisterSuccess(tokenId = bodyJson?.getStringOrNull("tokenId"))
        }
    }

    fun removeNativePushToken(
        deviceId: String,
        deviceSecret: String,
        fcmToken: String?,
    ): PushTokenApiResult {
        val payload = if (!fcmToken.isNullOrBlank()) {
            mapOf("token" to fcmToken)
        } else {
            emptyMap()
        }
        return executePost(
            endpoint = "removeNativePushToken",
            authorizationHeader = deviceAuthHeader(deviceId, deviceSecret),
            jsonBody = gson.toJson(payload),
        ) {
            PushTokenApiResult.RemoveSuccess
        }
    }

    private fun executePost(
        endpoint: String,
        authorizationHeader: String?,
        jsonBody: String,
        onSuccess: (JsonObject?) -> PushTokenApiResult,
    ): PushTokenApiResult {
        val requestBuilder = Request.Builder()
            .url("$normalizedBaseUrl/$endpoint")
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))

        if (!authorizationHeader.isNullOrBlank()) {
            requestBuilder.header("Authorization", authorizationHeader)
        }

        return try {
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val parsedJson = parseJsonObjectOrNull(rawBody)

                if (!response.isSuccessful) {
                    val errorDetail = extractErrorMessage(parsedJson)
                        ?: rawBody.take(200).ifBlank { "HTTP ${response.code}" }
                    return PushTokenApiResult.Error(
                        message = errorDetail,
                        httpStatus = response.code,
                    )
                }

                val successField = parsedJson?.get("success")
                if (successField != null && !successField.isJsonNull && !successField.asBoolean) {
                    val errorDetail = extractErrorMessage(parsedJson) ?: "Server returned success=false"
                    return PushTokenApiResult.Error(
                        message = errorDetail,
                        httpStatus = response.code,
                    )
                }

                onSuccess(parsedJson)
            }
        } catch (e: IOException) {
            PushTokenApiResult.Error(message = e.message ?: "Network error")
        } catch (e: Exception) {
            PushTokenApiResult.Error(message = e.message ?: "Unexpected error")
        }
    }

    private fun parseJsonObjectOrNull(raw: String): JsonObject? {
        if (raw.isBlank()) return null
        return try {
            val element = JsonParser.parseString(raw)
            if (element.isJsonObject) element.asJsonObject else null
        } catch (_: Exception) {
            null
        }
    }

    private fun extractErrorMessage(json: JsonObject?): String? {
        if (json == null) return null
        val errorElem = json.get("error") ?: json.get("message") ?: return null
        return when {
            errorElem.isJsonPrimitive -> errorElem.asString
            errorElem.isJsonObject -> errorElem.asJsonObject.getStringOrNull("message")
            else -> null
        }
    }

    private fun JsonObject.getStringOrNull(key: String): String? {
        val elem = get(key) ?: return null
        if (elem.isJsonNull || !elem.isJsonPrimitive) return null
        return elem.asString.trim().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://europe-west1-vidu-aae11.cloudfunctions.net"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun deviceAuthHeader(deviceId: String, deviceSecret: String): String =
            "Device $deviceId.$deviceSecret"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
