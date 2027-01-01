package com.hangvidu.ringer.net

import com.hangvidu.ringer.model.CallPayload
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object HangViduUrlBuilder {
    const val BASE_URL = "https://hangvidu.com/"

    // Tells HangVidU this browser is on a phone with the Ringer, so it skips its own
    // call dialog/ringtone and the backend skips call Web Push to it.
    private val RINGER_MARKER = "ringer" to "1"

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
        if (payload.audioOnly) {
            params += "audioOnly" to "1"
        }
        params += "accept" to "1"
        params += RINGER_MARKER
        return buildUrl(params)
    }

    fun buildMissedCallUrl(payload: CallPayload): String {
        val target = when {
            payload.roomId.isNotBlank() -> listOf("conversationId" to payload.roomId.trim())
            payload.callerId.isNotBlank() -> listOf("contact" to payload.callerId.trim())
            else -> emptyList()
        }
        return buildUrl(target + RINGER_MARKER)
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
