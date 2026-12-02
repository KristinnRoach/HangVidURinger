package com.hangvidu.ringer.auth

import android.content.Context
import android.os.Build
import android.util.Log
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
    UNPAIRED,
    PAIRING,
    SYNCING,
    CONNECTED,
    ERROR,
}

data class TokenSyncState(
    val status: SyncStatus = SyncStatus.UNPAIRED,
    val isPaired: Boolean = false,
    val accountLabel: String? = null,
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

    fun isPaired(context: Context): Boolean = TokenSyncStore(context).read().isPaired

    fun loadPersistedState(context: Context) {
        val stored = TokenSyncStore(context).read()
        val status = when {
            !stored.isPaired -> SyncStatus.UNPAIRED
            !stored.lastError.isNullOrBlank() -> SyncStatus.ERROR
            else -> SyncStatus.CONNECTED
        }
        _state.value = TokenSyncState(
            status = status,
            isPaired = stored.isPaired,
            accountLabel = stored.accountLabel,
            fcmToken = stored.fcmToken,
            tokenId = stored.tokenId,
            lastSyncedAtMs = stored.lastSyncedAtMs,
            errorMessage = stored.lastError,
        )
    }

    suspend fun completePairing(
        context: Context,
        rawCode: String,
    ): PushTokenApiResult = withContext(Dispatchers.IO) {
        if (!FirebaseConfig.isConfigured(context)) {
            val err = "This build is missing Firebase push setup (google-services.json)."
            _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = err)
            return@withContext PushTokenApiResult.Error(err)
        }

        val trimmedCode = rawCode.trim()
        if (trimmedCode.isEmpty()) {
            val err = "Pairing code was empty."
            _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = err)
            return@withContext PushTokenApiResult.Error(err)
        }

        val store = TokenSyncStore(context)
        val previous = store.read()
        _state.value = _state.value.copy(status = SyncStatus.PAIRING, errorMessage = null)

        try {
            val fcmToken = FirebaseMessaging.getInstance().token.await()
            if (fcmToken.isBlank()) {
                val err = "Could not get a push token from Google Play Services."
                _state.value = _state.value.copy(
                    status = if (previous.isPaired) SyncStatus.ERROR else SyncStatus.UNPAIRED,
                    isPaired = previous.isPaired,
                    errorMessage = err,
                )
                return@withContext PushTokenApiResult.Error(err)
            }

            when (val result = apiClient.completeNativePushPairing(trimmedCode, fcmToken, buildDeviceInfo())) {
                is PushTokenApiResult.PairingSuccess -> {
                    val now = System.currentTimeMillis()
                    store.savePairing(
                        deviceId = result.deviceId,
                        deviceSecret = result.deviceSecret,
                        accountLabel = result.accountLabel,
                        fcmToken = fcmToken,
                        tokenId = result.tokenId,
                        syncedAtMs = now,
                    )
                    _state.value = TokenSyncState(
                        status = SyncStatus.CONNECTED,
                        isPaired = true,
                        accountLabel = result.accountLabel,
                        fcmToken = fcmToken,
                        tokenId = result.tokenId,
                        lastSyncedAtMs = now,
                        errorMessage = null,
                    )
                    Log.i(TAG, "Paired device ${result.deviceId} (account=${result.accountLabel})")
                    result
                }

                is PushTokenApiResult.Error -> {
                    val message = friendlyPairingError(result)
                    _state.value = _state.value.copy(
                        status = if (previous.isPaired) SyncStatus.ERROR else SyncStatus.UNPAIRED,
                        isPaired = previous.isPaired,
                        errorMessage = message,
                    )
                    Log.w(TAG, "Pairing failed: ${result.message} (status=${result.httpStatus})")
                    PushTokenApiResult.Error(message, result.httpStatus)
                }

                else -> result
            }
        } catch (e: Exception) {
            val message = e.message ?: "Could not finish connecting."
            _state.value = _state.value.copy(
                status = if (previous.isPaired) SyncStatus.ERROR else SyncStatus.UNPAIRED,
                isPaired = previous.isPaired,
                errorMessage = message,
            )
            Log.w(TAG, "Pairing threw exception", e)
            PushTokenApiResult.Error(message)
        }
    }

    suspend fun syncCurrentToken(
        context: Context,
        explicitFcmToken: String? = null,
    ): PushTokenApiResult = withContext(Dispatchers.IO) {
        if (!FirebaseConfig.isConfigured(context)) {
            return@withContext PushTokenApiResult.Error("Firebase push setup missing.")
        }

        val store = TokenSyncStore(context)
        val stored = store.read()
        if (!stored.isPaired) {
            _state.value = TokenSyncState(status = SyncStatus.UNPAIRED, isPaired = false)
            return@withContext PushTokenApiResult.Error("Phone is not connected yet.")
        }

        val deviceId = stored.deviceId!!
        val deviceSecret = stored.deviceSecret!!
        _state.value = _state.value.copy(status = SyncStatus.SYNCING, errorMessage = null)

        try {
            val fcmToken = explicitFcmToken?.takeIf { it.isNotBlank() }
                ?: FirebaseMessaging.getInstance().token.await()

            if (fcmToken.isBlank()) {
                val err = "Push token was empty."
                store.saveError(null, err)
                _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = err)
                return@withContext PushTokenApiResult.Error(err)
            }

            when (
                val result = apiClient.registerNativePushToken(
                    deviceId = deviceId,
                    deviceSecret = deviceSecret,
                    fcmToken = fcmToken,
                    deviceInfo = buildDeviceInfo(),
                )
            ) {
                is PushTokenApiResult.RegisterSuccess -> {
                    val now = System.currentTimeMillis()
                    store.saveSyncSuccess(fcmToken, result.tokenId, now)
                    _state.value = TokenSyncState(
                        status = SyncStatus.CONNECTED,
                        isPaired = true,
                        accountLabel = stored.accountLabel,
                        fcmToken = fcmToken,
                        tokenId = result.tokenId,
                        lastSyncedAtMs = now,
                        errorMessage = null,
                    )
                    Log.i(TAG, "Synced native push token (tokenId=${result.tokenId})")
                    result
                }

                is PushTokenApiResult.Error -> {
                    if (result.httpStatus == 401) {
                        Log.w(TAG, "Device credential revoked (401); clearing local pairing state")
                        store.clear()
                        _state.value = TokenSyncState(
                            status = SyncStatus.UNPAIRED,
                            isPaired = false,
                            errorMessage = "This phone was disconnected. Tap Connect to HangVidU to reconnect.",
                        )
                    } else {
                        store.saveError(fcmToken, result.message)
                        _state.value = _state.value.copy(
                            status = SyncStatus.ERROR,
                            fcmToken = fcmToken,
                            errorMessage = result.message,
                        )
                        Log.w(TAG, "Failed to sync push token: ${result.message}")
                    }
                    result
                }

                else -> result
            }
        } catch (e: Exception) {
            val message = e.message ?: "Could not refresh connection."
            store.saveError(explicitFcmToken, message)
            _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = message)
            Log.w(TAG, "Token sync threw exception", e)
            PushTokenApiResult.Error(message)
        }
    }

    /**
     * Unregisters this phone on HangVidU and always clears local pairing state so the user can re-pair.
     * Returns an optional note if the network call failed.
     */
    suspend fun disconnect(context: Context): String? = withContext(Dispatchers.IO) {
        val store = TokenSyncStore(context)
        val stored = store.read()
        var warning: String? = null

        if (stored.isPaired && FirebaseConfig.isConfigured(context)) {
            val fcmToken = try {
                FirebaseMessaging.getInstance().token.await()
            } catch (_: Exception) {
                stored.fcmToken
            }
            val result = apiClient.removeNativePushToken(
                deviceId = stored.deviceId!!,
                deviceSecret = stored.deviceSecret!!,
                fcmToken = fcmToken,
            )
            if (result is PushTokenApiResult.Error && result.httpStatus != 401) {
                warning = "Disconnected on this phone, but could not reach HangVidU (${result.message})."
                Log.w(TAG, warning)
            }
        }

        store.clear()
        _state.value = TokenSyncState(status = SyncStatus.UNPAIRED, isPaired = false)
        warning
    }

    private fun buildDeviceInfo(): DeviceInfo = DeviceInfo(
        model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        appVersion = BuildConfig.VERSION_NAME,
    )

    private fun friendlyPairingError(error: PushTokenApiResult.Error): String {
        return when (error.httpStatus) {
            400, 404, 410 -> "That pairing code expired or was already used. Tap Connect to HangVidU for a fresh one."
            else -> error.message
        }
    }
}
