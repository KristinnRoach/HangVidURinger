package com.hangvidu.ringer.net

import com.hangvidu.ringer.model.CallPayload
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object HangViduUrlBuilder {
    const val BASE_URL = "https://hangvidu.com/"

    fun buildPairRingerUrl(sessionId: String): String {
        val trimmed = sessionId.trim()
        require(trimmed.isNotEmpty()) { "sessionId must not be blank" }
        return buildUrl(listOf("pairRinger" to trimmed))
    }

    fun buildAcceptCallUrl(payload: CallPayload): String {
        val params = mutableListOf<Pair<String, String>>()
        params += "call" to "1"
        addIfNotBlank(params, "conversationId", payload.roomId)
        addIfNotBlank(params, "callInviteId", payload.callInviteId)
        addIfNotBlank(params, "joinRoomId", payload.joinRoomId)
        addIfNotBlank(params, "callerId", payload.callerId)
        addIfNotBlank(params, "callerName", payload.callerName)
        addIfNotBlank(params, "timestamp", payload.timestamp)
        params += "accept" to "1"
        return buildUrl(params)
    }

    fun buildMissedCallUrl(payload: CallPayload): String {
        return when {
            payload.roomId.isNotBlank() -> buildUrl(listOf("conversationId" to payload.roomId.trim()))
            payload.callerId.isNotBlank() -> buildUrl(listOf("contact" to payload.callerId.trim()))
            else -> BASE_URL
        }
    }

    private fun addIfNotBlank(
        params: MutableList<Pair<String, String>>,
        key: String,
        value: String?,
    ) {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            params += key to trimmed
        }
    }

    private fun buildUrl(params: List<Pair<String, String>>): String {
        if (params.isEmpty()) return BASE_URL
        val query = params.joinToString("&") { (k, v) ->
            "${encodeQueryComponent(k)}=${encodeQueryComponent(v)}"
        }
        return "$BASE_URL?$query"
    }

    private fun encodeQueryComponent(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
    }
}
