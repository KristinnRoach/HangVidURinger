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
    data class StartPairingSuccess(
        val sessionId: String,
        val expiresAt: Long,
    ) : PushTokenApiResult()

    data class RegisterSuccess(
        val tokenId: String?,
        val accountLabel: String?,
    ) : PushTokenApiResult()

    data object RemoveSuccess : PushTokenApiResult()
    data object DeclineSuccess : PushTokenApiResult()
    data class Error(val message: String, val httpStatus: Int? = null) : PushTokenApiResult()
}

class PushTokenApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val gson: Gson = Gson(),
    private val declineCallTimeoutMs: Long = DEFAULT_DECLINE_CALL_TIMEOUT_MS,
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')

    fun startNativePushPairing(
        fcmToken: String,
        deviceId: String,
        deviceSecretHash: String,
        deviceInfo: DeviceInfo,
    ): PushTokenApiResult {
        val payload = mapOf(
            "token" to fcmToken,
            "platform" to "android",
            "deviceId" to deviceId,
            "deviceSecretHash" to deviceSecretHash,
            "deviceInfo" to mapOf(
                "model" to deviceInfo.model,
                "osVersion" to deviceInfo.osVersion,
                "appVersion" to deviceInfo.appVersion,
            ),
        )
        return executePost(
            endpoint = "startNativePushPairing",
            authorizationHeader = null,
            jsonBody = gson.toJson(payload),
        ) { bodyJson ->
            val sessionId = bodyJson?.getStringOrNull("sessionId")
            val expiresAt = bodyJson?.getLongOrNull("expiresAt") ?: 0L
            if (sessionId.isNullOrBlank()) {
                PushTokenApiResult.Error("Server did not return a pairing session.")
            } else {
                PushTokenApiResult.StartPairingSuccess(
                    sessionId = sessionId,
                    expiresAt = expiresAt,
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
            PushTokenApiResult.RegisterSuccess(
                tokenId = bodyJson?.getStringOrNull("tokenId"),
                accountLabel = bodyJson?.getStringOrNull("accountLabel"),
            )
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

    /** Declines the incoming call on HangVidU so the caller stops ringing. */
    fun declineCall(
        deviceId: String,
        deviceSecret: String,
        roomId: String,
        callerId: String,
        callInviteId: String?,
    ): PushTokenApiResult {
        val payload = buildMap {
            put("roomId", roomId)
            put("callerId", callerId)
            if (!callInviteId.isNullOrBlank()) put("callInviteId", callInviteId)
        }
        return executePost(
            endpoint = "declineNativeCall",
            authorizationHeader = deviceAuthHeader(deviceId, deviceSecret),
            jsonBody = gson.toJson(payload),
            callTimeoutMs = declineCallTimeoutMs,
        ) {
            PushTokenApiResult.DeclineSuccess
        }
    }

    private fun executePost(
        endpoint: String,
        authorizationHeader: String?,
        jsonBody: String,
        callTimeoutMs: Long? = null,
        onSuccess: (JsonObject?) -> PushTokenApiResult,
    ): PushTokenApiResult {
        val requestBuilder = Request.Builder()
            .url("$normalizedBaseUrl/$endpoint")
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))

        if (!authorizationHeader.isNullOrBlank()) {
            requestBuilder.header("Authorization", authorizationHeader)
        }

        val client = if (callTimeoutMs != null) {
            httpClient.newBuilder()
                .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            httpClient
        }

        return try {
            client.newCall(requestBuilder.build()).execute().use { response ->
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

    private fun JsonObject.getLongOrNull(key: String): Long? {
        val elem = get(key) ?: return null
        if (elem.isJsonNull || !elem.isJsonPrimitive) return null
        return try {
            elem.asLong
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://europe-west1-vidu-aae11.cloudfunctions.net"
        // Keep decline requests safely under Android's ~10s BroadcastReceiver.goAsync() window.
        const val DEFAULT_DECLINE_CALL_TIMEOUT_MS = 8_000L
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
