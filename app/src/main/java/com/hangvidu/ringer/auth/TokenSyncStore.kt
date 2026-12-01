package com.hangvidu.ringer.auth

import android.content.Context

data class StoredTokenSync(
    val fcmToken: String?,
    val tokenId: String?,
    val lastSyncedAtMs: Long,
    val lastError: String?,
)

class TokenSyncStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    fun read(): StoredTokenSync = StoredTokenSync(
        fcmToken = prefs.getString(KEY_FCM_TOKEN, null),
        tokenId = prefs.getString(KEY_TOKEN_ID, null),
        lastSyncedAtMs = prefs.getLong(KEY_LAST_SYNCED_AT_MS, 0L),
        lastError = prefs.getString(KEY_LAST_ERROR, null),
    )

    fun saveSuccess(fcmToken: String, tokenId: String?, syncedAtMs: Long) {
        prefs.edit()
            .putString(KEY_FCM_TOKEN, fcmToken)
            .putString(KEY_TOKEN_ID, tokenId)
            .putLong(KEY_LAST_SYNCED_AT_MS, syncedAtMs)
            .remove(KEY_LAST_ERROR)
            .apply()
    }

    fun saveError(fcmToken: String?, errorMessage: String) {
        prefs.edit()
            .apply {
                if (!fcmToken.isNullOrBlank()) {
                    putString(KEY_FCM_TOKEN, fcmToken)
                }
                putString(KEY_LAST_ERROR, errorMessage)
            }
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "hangvidu_ringer_token_sync"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_TOKEN_ID = "token_id"
        private const val KEY_LAST_SYNCED_AT_MS = "last_synced_at_ms"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
