package com.hangvidu.ringer.auth

import android.content.Context

enum class PairingStage {
    UNPAIRED,
    PENDING,
    CONNECTED,
}

data class StoredPairing(
    val stage: PairingStage,
    val deviceId: String?,
    val deviceSecret: String?,
    val accountLabel: String?,
    val fcmToken: String?,
    val tokenId: String?,
    val lastSyncedAtMs: Long,
    val lastError: String?,
) {
    val hasCredentials: Boolean
        get() = !deviceId.isNullOrBlank() && !deviceSecret.isNullOrBlank()

    val isConnected: Boolean
        get() = stage == PairingStage.CONNECTED && hasCredentials

    val isPending: Boolean
        get() = stage == PairingStage.PENDING && hasCredentials
}

class TokenSyncStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    fun read(): StoredPairing {
        val deviceId = prefs.getString(KEY_DEVICE_ID, null)
        val deviceSecret = prefs.getString(KEY_DEVICE_SECRET, null)
        val lastSyncedAtMs = prefs.getLong(KEY_LAST_SYNCED_AT_MS, 0L)
        val hasCreds = !deviceId.isNullOrBlank() && !deviceSecret.isNullOrBlank()

        // Defaulting isConfirmed to (lastSyncedAtMs > 0L) preserves confirmed state when upgrading from v0.2.0.
        val isConfirmed = prefs.getBoolean(KEY_IS_CONFIRMED, lastSyncedAtMs > 0L)
        val stage = when {
            !hasCreds -> PairingStage.UNPAIRED
            isConfirmed -> PairingStage.CONNECTED
            else -> PairingStage.PENDING
        }

        return StoredPairing(
            stage = stage,
            deviceId = deviceId,
            deviceSecret = deviceSecret,
            accountLabel = prefs.getString(KEY_ACCOUNT_LABEL, null),
            fcmToken = prefs.getString(KEY_FCM_TOKEN, null),
            tokenId = prefs.getString(KEY_TOKEN_ID, null),
            lastSyncedAtMs = lastSyncedAtMs,
            lastError = prefs.getString(KEY_LAST_ERROR, null),
        )
    }

    fun savePendingPairing(
        deviceId: String,
        deviceSecret: String,
        fcmToken: String,
    ) {
        prefs.edit()
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_DEVICE_SECRET, deviceSecret)
            .putBoolean(KEY_IS_CONFIRMED, false)
            .putString(KEY_FCM_TOKEN, fcmToken)
            .remove(KEY_ACCOUNT_LABEL)
            .remove(KEY_TOKEN_ID)
            .putLong(KEY_LAST_SYNCED_AT_MS, 0L)
            .remove(KEY_LAST_ERROR)
            .apply()
    }

    fun saveConnectedSync(
        fcmToken: String,
        tokenId: String?,
        accountLabel: String?,
        syncedAtMs: Long,
    ) {
        prefs.edit()
            .putBoolean(KEY_IS_CONFIRMED, true)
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
        private const val KEY_IS_CONFIRMED = "is_confirmed"
        private const val KEY_ACCOUNT_LABEL = "account_label"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_TOKEN_ID = "token_id"
        private const val KEY_LAST_SYNCED_AT_MS = "last_synced_at_ms"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
