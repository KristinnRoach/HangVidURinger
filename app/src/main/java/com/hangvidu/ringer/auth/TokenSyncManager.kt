package com.hangvidu.ringer.auth

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.hangvidu.ringer.BuildConfig
import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.net.DeviceInfo
import com.hangvidu.ringer.net.PushTokenApiClient
import com.hangvidu.ringer.net.PushTokenApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

enum class SyncStatus {
    UNPAIRED,
    STARTING_PAIRING,
    CHECKING_PAIRING,
    SYNCING,
    CONNECTED,
    ERROR,
}

data class TokenSyncState(
    val status: SyncStatus = SyncStatus.UNPAIRED,
    val isConnected: Boolean = false,
    val accountLabel: String? = null,
    val errorMessage: String? = null,
)

object TokenSyncManager {
    private const val TAG = "TokenSyncManager"
    private val apiClient = PushTokenApiClient()

    private val _state = MutableStateFlow(TokenSyncState())
    val state: StateFlow<TokenSyncState> = _state.asStateFlow()

    fun hasCredentials(context: Context): Boolean = TokenSyncStore(context).read().hasCredentials

    fun loadPersistedState(context: Context) {
        val stored = TokenSyncStore(context).read()
        val status = when {
            !stored.isConnected -> SyncStatus.UNPAIRED
            !stored.lastError.isNullOrBlank() -> SyncStatus.ERROR
            else -> SyncStatus.CONNECTED
        }
        _state.value = TokenSyncState(
            status = status,
            isConnected = stored.isConnected,
            accountLabel = stored.accountLabel,
            errorMessage = if (stored.isConnected) stored.lastError else null,
        )
    }

    /**
     * Generates fresh device credentials, starts a 1-way pairing session on HangVidU,
     * and persists the credentials locally as pending before opening HangVidU in the browser.
     */
    suspend fun startPairing(context: Context): PushTokenApiResult = withContext(Dispatchers.IO) {
        if (!FirebaseConfig.isConfigured(context)) {
            val err = "This build is missing Firebase push setup (google-services.json)."
            _state.value = _state.value.copy(status = SyncStatus.UNPAIRED, errorMessage = err)
            return@withContext PushTokenApiResult.Error(err)
        }

        val store = TokenSyncStore(context)
        val previous = store.read()
        _state.value = _state.value.copy(
            status = SyncStatus.STARTING_PAIRING,
            errorMessage = null,
        )

        try {
            val fcmToken = FirebaseMessaging.getInstance().token.await()
            if (fcmToken.isBlank()) {
                val err = "Could not get a push token from Google Play Services."
                _state.value = _state.value.copy(
                    status = if (previous.isConnected) SyncStatus.ERROR else SyncStatus.UNPAIRED,
                    isConnected = previous.isConnected,
                    errorMessage = err,
                )
                return@withContext PushTokenApiResult.Error(err)
            }

            val deviceId = DeviceCredentialGenerator.generateDeviceId()
            val deviceSecret = DeviceCredentialGenerator.generateDeviceSecret()
            val deviceSecretHash = DeviceCredentialGenerator.sha256Hex(deviceSecret)

            when (
                val result = apiClient.startNativePushPairing(
                    fcmToken = fcmToken,
                    deviceId = deviceId,
                    deviceSecretHash = deviceSecretHash,
                    deviceInfo = buildDeviceInfo(),
                )
            ) {
                is PushTokenApiResult.StartPairingSuccess -> {
                    store.savePendingPairing(
                        deviceId = deviceId,
                        deviceSecret = deviceSecret,
                        fcmToken = fcmToken,
                    )
                    CheckInWorker.clearWarning(context)
                    _state.value = TokenSyncState(
                        status = SyncStatus.UNPAIRED,
                        isConnected = false,
                        errorMessage = null,
                    )
                    Log.i(TAG, "Started 1-way pairing session for device $deviceId")
                    result
                }

                is PushTokenApiResult.Error -> {
                    _state.value = _state.value.copy(
                        status = if (previous.isConnected) SyncStatus.ERROR else SyncStatus.UNPAIRED,
                        isConnected = previous.isConnected,
                        errorMessage = result.message,
                    )
                    Log.w(TAG, "startNativePushPairing failed: ${result.message} (status=${result.httpStatus})")
                    result
                }

                else -> result
            }
        } catch (e: CancellationException) {
            if (_state.value.status == SyncStatus.STARTING_PAIRING) {
                loadPersistedState(context)
            }
            throw e
        } catch (e: Exception) {
            val message = e.message ?: "Could not start connecting to HangVidU."
            _state.value = _state.value.copy(
                status = if (previous.isConnected) SyncStatus.ERROR else SyncStatus.UNPAIRED,
                isConnected = previous.isConnected,
                errorMessage = message,
            )
            Log.w(TAG, "startPairing threw exception", e)
            PushTokenApiResult.Error(message)
        }
    }

    /**
     * Refreshes FCM token registration for either a connected or pending device credential.
     * - 200 promotes `pending` -> `connected` and updates `accountLabel`.
     * - 401 clears local state if previously connected, or keeps UI not-connected if pending.
     */
    suspend fun syncCurrentToken(
        context: Context,
        explicitFcmToken: String? = null,
    ): PushTokenApiResult = withContext(Dispatchers.IO) {
        if (!FirebaseConfig.isConfigured(context)) {
            return@withContext PushTokenApiResult.Error("Firebase push setup missing.")
        }

        val store = TokenSyncStore(context)
        val stored = store.read()
        if (!stored.hasCredentials) {
            _state.value = TokenSyncState(status = SyncStatus.UNPAIRED, isConnected = false)
            return@withContext PushTokenApiResult.Error("Phone is not connected yet.")
        }

        val deviceId = stored.deviceId!!
        val deviceSecret = stored.deviceSecret!!
        val wasConnected = stored.isConnected
        val busyStatus = if (wasConnected) SyncStatus.SYNCING else SyncStatus.CHECKING_PAIRING

        _state.value = _state.value.copy(
            status = busyStatus,
            isConnected = wasConnected,
            errorMessage = null,
        )

        try {
            val fcmToken = explicitFcmToken?.takeIf { it.isNotBlank() }
                ?: FirebaseMessaging.getInstance().token.await()

            if (fcmToken.isBlank()) {
                val err = "Push token was empty."
                if (wasConnected) {
                    store.saveError(null, err)
                    _state.value = _state.value.copy(status = SyncStatus.ERROR, errorMessage = err)
                } else {
                    _state.value = TokenSyncState(status = SyncStatus.UNPAIRED, isConnected = false)
                }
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
                    if (store.read().deviceId != deviceId) {
                        Log.i(TAG, "Ignoring stale token sync success for replaced device $deviceId")
                        return@withContext result
                    }
                    val now = System.currentTimeMillis()
                    val resolvedLabel = result.accountLabel ?: stored.accountLabel
                    store.saveConnectedSync(
                        fcmToken = fcmToken,
                        tokenId = result.tokenId,
                        accountLabel = resolvedLabel,
                        syncedAtMs = now,
                    )
                    CheckInWorker.clearWarning(context)
                    _state.value = TokenSyncState(
                        status = SyncStatus.CONNECTED,
                        isConnected = true,
                        accountLabel = resolvedLabel,
                        errorMessage = null,
                    )
                    Log.i(TAG, "Synced native push token (tokenId=${result.tokenId}, account=$resolvedLabel)")
                    result
                }

                is PushTokenApiResult.Error -> {
                    if (store.read().deviceId != deviceId) {
                        Log.i(TAG, "Ignoring stale token sync error for replaced device $deviceId")
                        return@withContext result
                    }
                    if (result.httpStatus == 401) {
                        if (wasConnected) {
                            Log.w(TAG, "Connected device credential revoked (401); clearing local state")
                            store.clear()
                            _state.value = TokenSyncState(
                                status = SyncStatus.UNPAIRED,
                                isConnected = false,
                                errorMessage = "This phone was disconnected. Tap Connect to HangVidU to reconnect.",
                            )
                        } else {
                            Log.i(TAG, "Pending pairing not confirmed yet (401); staying not connected")
                            _state.value = TokenSyncState(
                                status = SyncStatus.UNPAIRED,
                                isConnected = false,
                                errorMessage = null,
                            )
                        }
                    } else if (wasConnected) {
                        store.saveError(fcmToken, result.message)
                        _state.value = _state.value.copy(
                            status = SyncStatus.ERROR,
                            isConnected = true,
                            errorMessage = result.message,
                        )
                        Log.w(TAG, "Failed to sync push token: ${result.message}")
                    } else {
                        _state.value = TokenSyncState(
                            status = SyncStatus.UNPAIRED,
                            isConnected = false,
                            errorMessage = null,
                        )
                        Log.w(TAG, "Could not check pending pairing: ${result.message}")
                    }
                    result
                }

                else -> result
            }
        } catch (e: CancellationException) {
            if (_state.value.status == busyStatus) {
                loadPersistedState(context)
            }
            throw e
        } catch (e: Exception) {
            val message = e.message ?: "Could not refresh connection."
            if (store.read().deviceId == deviceId) {
                if (wasConnected) {
                    store.saveError(explicitFcmToken, message)
                    _state.value = _state.value.copy(
                        status = SyncStatus.ERROR,
                        isConnected = true,
                        errorMessage = message,
                    )
                } else {
                    _state.value = TokenSyncState(status = SyncStatus.UNPAIRED, isConnected = false)
                }
            }
            Log.w(TAG, "Token sync threw exception", e)
            PushTokenApiResult.Error(message)
        }
    }

    /** Tells HangVidU this phone declined the call, so the caller stops ringing. */
    suspend fun declineCall(context: Context, payload: CallPayload) = withContext(Dispatchers.IO) {
        val stored = TokenSyncStore(context).read()
        if (payload.isTestCall ||
            !stored.hasCredentials ||
            payload.roomId.isBlank() ||
            payload.callerId.isBlank()
        ) {
            return@withContext
        }
        val result = apiClient.declineCall(
            deviceId = stored.deviceId!!,
            deviceSecret = stored.deviceSecret!!,
            roomId = payload.roomId,
            callerId = payload.callerId,
            callInviteId = payload.callInviteId,
        )
        if (result is PushTokenApiResult.Error) {
            Log.w(TAG, "Could not decline call on HangVidU: ${result.message}")
        }
    }

    /**
     * Unregisters this phone on HangVidU and always clears local credentials so the user can reconnect.
     */
    suspend fun disconnect(context: Context): String? = withContext(Dispatchers.IO) {
        val store = TokenSyncStore(context)
        val stored = store.read()
        var warning: String? = null

        if (stored.hasCredentials && FirebaseConfig.isConfigured(context)) {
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
        CheckInWorker.clearWarning(context)
        _state.value = TokenSyncState(status = SyncStatus.UNPAIRED, isConnected = false)
        warning
    }

    private fun buildDeviceInfo(): DeviceInfo = DeviceInfo(
        model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        appVersion = BuildConfig.VERSION_NAME,
    )
}
