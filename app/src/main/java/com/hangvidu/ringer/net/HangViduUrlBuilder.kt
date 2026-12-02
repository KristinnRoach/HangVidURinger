package com.hangvidu.ringer.net

import com.hangvidu.ringer.model.CallPayload
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object HangViduUrlBuilder {
    const val BASE_URL = "https://hangvidu.com/"
    const val PAIR_RINGER_URL = "https://hangvidu.com/?pairRinger=1"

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

object PairingDeepLinkParser {
    const val SCHEME = "hangviduringer"
    const val HOST = "pair"

    /**
     * Extracts the pairing code from a `hangviduringer://pair?code=<rawCode>` URI.
     */
    fun extractCodeFromDeepLink(uriString: String?): String? {
        val trimmed = uriString?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }

        if (!SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        if (!HOST.equals(uri.host, ignoreCase = true)) return null

        val rawQuery = uri.rawQuery ?: return null
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = decodeQueryComponent(pair.substring(0, idx))
            if (key == "code") {
                val value = decodeQueryComponent(pair.substring(idx + 1)).trim()
                if (value.isNotEmpty()) return value
            }
        }
        return null
    }

    /**
     * Accepts either a raw pairing code pasted by the user or a full `hangviduringer://pair?code=...` link.
     */
    fun normalizePastedInput(input: String?): String? {
        val trimmed = input?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("$SCHEME://", ignoreCase = true)) {
            return extractCodeFromDeepLink(trimmed)
        }
        return trimmed
    }

    private fun decodeQueryComponent(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}
