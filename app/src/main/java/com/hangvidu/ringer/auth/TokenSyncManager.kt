package com.hangvidu.ringer.auth

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import com.hangvidu.ringer.BuildConfig
import com.hangvidu.ringer.net.DeviceInfo
import com.hangvidu.ringer.net.PushTokenApiClient
import com.hangvidu.ringer.net.PushTokenApiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

enum class SyncStatus {
    IDLE,
    SYNCING,
    SYNCED,
    ERROR,
}

data class TokenSyncState(
    val status: SyncStatus = SyncStatus.IDLE,
    val fcmToken: String? = null,
    val tokenId: String? = null,
    val lastSyncedAtMs: Long = 0L,
    val errorMessage: String? = null,
)

object TokenSyncManager {
    private const val TAG = "TokenSyncManager"
    private val apiClient = PushTokenApiClient()

    private val _state = MutableStateFlow(TokenSyncState())
    val state: StateFlow<TokenSyncState> = _state.asStateFlow()

    fun loadPersistedState(context: Context) {
        val stored = TokenSyncStore(context).read()
        val status = when {
            !stored.lastError.isNullOrBlank() -> SyncStatus.ERROR
            stored.lastSyncedAtMs > 0L && !stored.fcmToken.isNullOrBlank() -> SyncStatus.SYNCED
            else -> SyncStatus.IDLE
        }
        _state.value = TokenSyncState(
            status = status,
            fcmToken = stored.fcmToken,
            tokenId = stored.tokenId,
            lastSyncedAtMs = stored.lastSyncedAtMs,
            errorMessage = stored.lastError,
        )
    }

    suspend fun syncCurrentToken(
        context: Context,
        explicitFcmToken: String? = null,
    ): PushTokenApiResult = withContext(Dispatchers.IO) {
        if (!FirebaseConfig.isConfigured(context)) {
            return@withContext PushTokenApiResult.Error("Firebase is not configured (missing google-services.json)")
        }

        val user = FirebaseAuth.getInstance().currentUser
            ?: return@withContext PushTokenApiResult.Error("Not signed in")

        val store = TokenSyncStore(context)
        _state.value = _state.value.copy(status = SyncStatus.SYNCING, errorMessage = null)

        try {
            val idToken = user.getIdToken(false).await().token
            if (idToken.isNullOrBlank()) {
                val err = "Could not obtain Firebase ID token"
                store.saveError(explicitFcmToken, err)
                _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = err)
                return@withContext PushTokenApiResult.Error(err)
            }

            val fcmToken = explicitFcmToken?.takeIf { it.isNotBlank() }
                ?: FirebaseMessaging.getInstance().token.await()

            if (fcmToken.isBlank()) {
                val err = "FCM token was empty"
                store.saveError(null, err)
                _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = err)
                return@withContext PushTokenApiResult.Error(err)
            }

            val deviceInfo = DeviceInfo(
                model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                appVersion = BuildConfig.VERSION_NAME,
            )

            when (val result = apiClient.registerNativePushToken(idToken, fcmToken, deviceInfo)) {
                is PushTokenApiResult.RegisterSuccess -> {
                    val now = System.currentTimeMillis()
                    store.saveSuccess(fcmToken, result.tokenId, now)
                    _state.value = TokenSyncState(
                        status = SyncStatus.SYNCED,
                        fcmToken = fcmToken,
                        tokenId = result.tokenId,
                        lastSyncedAtMs = now,
                        errorMessage = null,
                    )
                    Log.i(TAG, "Registered native push token (tokenId=${result.tokenId})")
                    result
                }

                is PushTokenApiResult.Error -> {
                    store.saveError(fcmToken, result.message)
                    _state.value = _state.value.copy(
                        status = SyncStatus.ERROR,
                        fcmToken = fcmToken,
                        errorMessage = result.message,
                    )
                    Log.w(TAG, "Failed to register push token: ${result.message}")
                    result
                }

                PushTokenApiResult.RemoveSuccess -> result
            }
        } catch (e: Exception) {
            val message = e.message ?: "Token sync failed"
            store.saveError(explicitFcmToken, message)
            _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = message)
            Log.w(TAG, "Token sync threw exception", e)
            PushTokenApiResult.Error(message)
        }
    }

    /**
     * Attempts to remove the registered FCM token on the HangVidU backend before signing out of Firebase Auth.
     * Returns an optional warning message if backend removal failed (sign-out still completes locally).
     */
    suspend fun signOutAndRemoveToken(context: Context): String? = withContext(Dispatchers.IO) {
        val store = TokenSyncStore(context)
        var warning: String? = null

        if (FirebaseConfig.isConfigured(context)) {
            val auth = FirebaseAuth.getInstance()
            val user = auth.currentUser
            if (user != null) {
                try {
                    val idToken = user.getIdToken(false).await().token
                    val fcmToken = try {
                        FirebaseMessaging.getInstance().token.await()
                    } catch (_: Exception) {
                        store.read().fcmToken
                    }

                    if (!idToken.isNullOrBlank() && !fcmToken.isNullOrBlank()) {
                        val result = apiClient.removeNativePushToken(idToken, fcmToken)
                        if (result is PushTokenApiResult.Error) {
                            warning = "Signed out locally, but token removal failed: ${result.message}"
                            Log.w(TAG, warning)
                        }
                    }
                } catch (e: Exception) {
                    warning = "Signed out locally, but token removal failed: ${e.message}"
                    Log.w(TAG, warning, e)
                }
            }
            auth.signOut()
        }

        store.clear()
        _state.value = TokenSyncState(status = SyncStatus.IDLE)
        warning
    }
}
