package com.hangvidu.ringer.model

import android.content.Intent

object CallPayloadIntent {
    private const val EXTRA_TYPE = "com.hangvidu.ringer.extra.TYPE"
    private const val EXTRA_TITLE = "com.hangvidu.ringer.extra.TITLE"
    private const val EXTRA_BODY = "com.hangvidu.ringer.extra.BODY"
    private const val EXTRA_ROOM_ID = "com.hangvidu.ringer.extra.ROOM_ID"
    private const val EXTRA_CALL_INVITE_ID = "com.hangvidu.ringer.extra.CALL_INVITE_ID"
    private const val EXTRA_JOIN_ROOM_ID = "com.hangvidu.ringer.extra.JOIN_ROOM_ID"
    private const val EXTRA_CALLER_ID = "com.hangvidu.ringer.extra.CALLER_ID"
    private const val EXTRA_CALLER_NAME = "com.hangvidu.ringer.extra.CALLER_NAME"
    private const val EXTRA_TARGET_USER_ID = "com.hangvidu.ringer.extra.TARGET_USER_ID"
    private const val EXTRA_NOTIFICATION_ID = "com.hangvidu.ringer.extra.NOTIFICATION_ID"
    private const val EXTRA_TIMESTAMP = "com.hangvidu.ringer.extra.TIMESTAMP"
    private const val EXTRA_AUDIO_ONLY = "com.hangvidu.ringer.extra.AUDIO_ONLY"

    fun writeToIntent(intent: Intent, payload: CallPayload): Intent = intent.apply {
        putExtra(EXTRA_TYPE, payload.type.wireValue)
        putExtra(EXTRA_TITLE, payload.title)
        putExtra(EXTRA_BODY, payload.body)
        putExtra(EXTRA_ROOM_ID, payload.roomId)
        putExtra(EXTRA_CALL_INVITE_ID, payload.callInviteId)
        putExtra(EXTRA_JOIN_ROOM_ID, payload.joinRoomId)
        putExtra(EXTRA_CALLER_ID, payload.callerId)
        putExtra(EXTRA_CALLER_NAME, payload.callerName)
        putExtra(EXTRA_TARGET_USER_ID, payload.targetUserId)
        putExtra(EXTRA_NOTIFICATION_ID, payload.notificationId)
        putExtra(EXTRA_TIMESTAMP, payload.timestamp)
        putExtra(EXTRA_AUDIO_ONLY, payload.audioOnly)
    }

    fun readFromIntent(intent: Intent?): CallPayload? {
        if (intent == null) return null
        val type = PushMessageType.fromWireValue(intent.getStringExtra(EXTRA_TYPE)) ?: return null
        return CallPayload(
            type = type,
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            body = intent.getStringExtra(EXTRA_BODY).orEmpty(),
            roomId = intent.getStringExtra(EXTRA_ROOM_ID).orEmpty(),
            callInviteId = intent.getStringExtra(EXTRA_CALL_INVITE_ID)?.takeIf { it.isNotBlank() },
            joinRoomId = intent.getStringExtra(EXTRA_JOIN_ROOM_ID)?.takeIf { it.isNotBlank() },
            callerId = intent.getStringExtra(EXTRA_CALLER_ID).orEmpty(),
            callerName = intent.getStringExtra(EXTRA_CALLER_NAME).orEmpty(),
            targetUserId = intent.getStringExtra(EXTRA_TARGET_USER_ID).orEmpty(),
            notificationId = intent.getStringExtra(EXTRA_NOTIFICATION_ID).orEmpty(),
            timestamp = intent.getStringExtra(EXTRA_TIMESTAMP).orEmpty(),
            audioOnly = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false),
        )
    }
}
