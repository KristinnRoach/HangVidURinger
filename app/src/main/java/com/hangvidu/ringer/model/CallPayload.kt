package com.hangvidu.ringer.model

enum class PushMessageType(val wireValue: String) {
    INCOMING_CALL("incoming_call"),
    MISSED_CALL("missed_call"),
    STOP_RINGING("stop_ringing");

    companion object {
        // Sent by HangVidU when the call was answered or declined on another device.
        private val STOP_RINGING_ALIASES = setOf("call_answered", "call_declined")

        fun fromWireValue(value: String?): PushMessageType? {
            val normalized = value?.trim()?.lowercase() ?: return null
            if (normalized in STOP_RINGING_ALIASES) {
                return STOP_RINGING
            }
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}

data class CallPayload(
    val type: PushMessageType,
    val title: String,
    val body: String,
    val roomId: String,
    val callInviteId: String?,
    val joinRoomId: String?,
    val callerId: String,
    val callerName: String,
    val targetUserId: String,
    val notificationId: String,
    val timestamp: String,
    val audioOnly: Boolean = false,
) {
    val displayCallerName: String
        get() = callerName.trim().ifEmpty {
            extractCallerFromTitle(title) ?: "Unknown caller"
        }

    val notificationTitle: String
        get() = title.trim().ifEmpty {
            when (type) {
                PushMessageType.INCOMING_CALL -> "Incoming call from $displayCallerName"
                PushMessageType.MISSED_CALL -> "Missed call from $displayCallerName"
                PushMessageType.STOP_RINGING -> "Call ended"
            }
        }

    val notificationBody: String
        get() = body.trim().ifEmpty {
            when (type) {
                PushMessageType.INCOMING_CALL -> "Tap to answer"
                PushMessageType.MISSED_CALL -> "Tap to call back"
                PushMessageType.STOP_RINGING -> ""
            }
        }

    /** A test call started on this phone; it must never reach HangVidU. */
    val isTestCall: Boolean
        get() = notificationId.startsWith(TEST_CALL_ID_PREFIX)

    fun matchesCall(other: CallPayload): Boolean {
        if (callInviteId != null && other.callInviteId != null) {
            return callInviteId == other.callInviteId
        }
        if (roomId.isNotBlank() && other.roomId.isNotBlank()) {
            return roomId == other.roomId
        }
        return false
    }

    companion object {
        private const val TEST_CALL_ID_PREFIX = "local-test-"

        fun testCall(nowMs: Long = System.currentTimeMillis()): CallPayload = CallPayload(
            type = PushMessageType.INCOMING_CALL,
            title = "Incoming call from HangVidU Test",
            body = "Tap to answer",
            roomId = "test-room-123",
            callInviteId = "test-invite-456",
            joinRoomId = "test-room-123",
            callerId = "test-caller",
            callerName = "HangVidU Test",
            targetUserId = "",
            notificationId = "$TEST_CALL_ID_PREFIX$nowMs",
            timestamp = nowMs.toString(),
        )

        private val TITLE_PREFIXES = listOf(
            "Incoming call from ",
            "Missed call from ",
        )

        private fun extractCallerFromTitle(title: String): String? {
            val trimmed = title.trim()
            for (prefix in TITLE_PREFIXES) {
                if (trimmed.startsWith(prefix, ignoreCase = true)) {
                    val remainder = trimmed.substring(prefix.length).trim()
                    if (remainder.isNotEmpty()) return remainder
                }
            }
            return null
        }
    }
}

object CallPayloadParser {
    fun parse(data: Map<String, String>): CallPayload? {
        val type = PushMessageType.fromWireValue(data["type"]) ?: return null
        return CallPayload(
            type = type,
            title = data["title"].orEmpty().trim(),
            body = data["body"].orEmpty().trim(),
            roomId = data["roomId"].orEmpty().trim(),
            callInviteId = data["callInviteId"]?.trim()?.takeIf { it.isNotEmpty() },
            joinRoomId = data["joinRoomId"]?.trim()?.takeIf { it.isNotEmpty() },
            callerId = data["callerId"].orEmpty().trim(),
            callerName = data["callerName"].orEmpty().trim(),
            targetUserId = data["targetUserId"].orEmpty().trim(),
            notificationId = data["notificationId"].orEmpty().trim(),
            timestamp = data["timestamp"].orEmpty().trim(),
            audioOnly = data["audioOnly"]?.trim().equals("true", ignoreCase = true),
        )
    }
}
