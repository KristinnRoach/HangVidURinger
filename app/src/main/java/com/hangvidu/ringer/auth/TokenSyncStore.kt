package com.hangvidu.ringer.auth

import android.content.Context

data class StoredPairing(
    val deviceId: String?,
    val deviceSecret: String?,
    val accountLabel: String?,
    val fcmToken: String?,
    val tokenId: String?,
    val lastSyncedAtMs: Long,
    val lastError: String?,
) {
    val isPaired: Boolean
        get() = !deviceId.isNullOrBlank() && !deviceSecret.isNullOrBlank()
}

class TokenSyncStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    fun read(): StoredPairing = StoredPairing(
        deviceId = prefs.getString(KEY_DEVICE_ID, null),
        deviceSecret = prefs.getString(KEY_DEVICE_SECRET, null),
        accountLabel = prefs.getString(KEY_ACCOUNT_LABEL, null),
        fcmToken = prefs.getString(KEY_FCM_TOKEN, null),
        tokenId = prefs.getString(KEY_TOKEN_ID, null),
        lastSyncedAtMs = prefs.getLong(KEY_LAST_SYNCED_AT_MS, 0L),
        lastError = prefs.getString(KEY_LAST_ERROR, null),
    )

    fun savePairing(
        deviceId: String,
        deviceSecret: String,
        accountLabel: String?,
        fcmToken: String,
        tokenId: String?,
        syncedAtMs: Long,
    ) {
        prefs.edit()
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_DEVICE_SECRET, deviceSecret)
            .apply {
                if (accountLabel.isNullOrBlank()) {
                    remove(KEY_ACCOUNT_LABEL)
                } else {
                    putString(KEY_ACCOUNT_LABEL, accountLabel)
                }
            }
            .putString(KEY_FCM_TOKEN, fcmToken)
            .putString(KEY_TOKEN_ID, tokenId)
            .putLong(KEY_LAST_SYNCED_AT_MS, syncedAtMs)
            .remove(KEY_LAST_ERROR)
            .apply()
    }

    fun saveSyncSuccess(fcmToken: String, tokenId: String?, syncedAtMs: Long) {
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
        private const val PREFS_NAME = "hangvidu_ringer_pairing_v2"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_SECRET = "device_secret"
        private const val KEY_ACCOUNT_LABEL = "account_label"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_TOKEN_ID = "token_id"
        private const val KEY_LAST_SYNCED_AT_MS = "last_synced_at_ms"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
