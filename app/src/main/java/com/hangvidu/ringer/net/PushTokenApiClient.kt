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

    fun registerNativePushToken(
        firebaseIdToken: String,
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
            firebaseIdToken = firebaseIdToken,
            jsonBody = gson.toJson(payload),
        ) { bodyJson ->
            val tokenId = bodyJson?.get("tokenId")
                ?.takeIf { !it.isJsonNull }
                ?.asString
            PushTokenApiResult.RegisterSuccess(tokenId = tokenId)
        }
    }

    fun removeNativePushToken(
        firebaseIdToken: String,
        fcmToken: String,
    ): PushTokenApiResult {
        val payload = mapOf("token" to fcmToken)
        return executePost(
            endpoint = "removeNativePushToken",
            firebaseIdToken = firebaseIdToken,
            jsonBody = gson.toJson(payload),
        ) {
            PushTokenApiResult.RemoveSuccess
        }
    }

    private fun executePost(
        endpoint: String,
        firebaseIdToken: String,
        jsonBody: String,
        onSuccess: (JsonObject?) -> PushTokenApiResult,
    ): PushTokenApiResult {
        val request = Request.Builder()
            .url("$normalizedBaseUrl/$endpoint")
            .header("Authorization", "Bearer $firebaseIdToken")
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val parsedJson = parseJsonObjectOrNull(rawBody)

                if (!response.isSuccessful) {
                    val errorDetail = extractErrorMessage(parsedJson)
                        ?: rawBody.take(200).ifBlank { "HTTP ${response.code}" }
                    return PushTokenApiResult.Error(
                        message = "Request failed (${response.code}): $errorDetail",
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
            errorElem.isJsonObject -> errorElem.asJsonObject.get("message")?.asString
            else -> null
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://europe-west1-vidu-aae11.cloudfunctions.net"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
