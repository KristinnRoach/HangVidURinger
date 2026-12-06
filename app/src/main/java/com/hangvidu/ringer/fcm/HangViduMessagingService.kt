package com.hangvidu.ringer.fcm

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.hangvidu.ringer.R
import com.hangvidu.ringer.auth.CheckInWorker
import com.hangvidu.ringer.auth.FirebaseConfig
import com.hangvidu.ringer.auth.TokenSyncManager
import com.hangvidu.ringer.auth.TokenSyncStore
import com.hangvidu.ringer.call.CallNotificationChannels
import com.hangvidu.ringer.call.IncomingCallService
import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.model.CallPayloadParser
import com.hangvidu.ringer.model.PushMessageType
import com.hangvidu.ringer.net.HangViduUrlBuilder
import com.hangvidu.ringer.net.PushTokenApiResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HangViduMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.i(TAG, "FCM token refreshed")
        if (!FirebaseConfig.isConfigured(applicationContext)) return
        if (!TokenSyncManager.hasCredentials(applicationContext)) return

        serviceScope.launch {
            val epoch = CheckInWorker.currentWarningEpoch()
            val wasConnected = TokenSyncStore(applicationContext).read().isConnected
            val result = TokenSyncManager.syncCurrentToken(
                context = applicationContext,
                explicitFcmToken = token,
            )
            if (wasConnected && result is PushTokenApiResult.Error && result.httpStatus == 401) {
                CheckInWorker.postWarning(applicationContext, epoch)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val payload = CallPayloadParser.parse(message.data)
        if (payload == null) {
            Log.d(TAG, "Ignoring non-call FCM data payload: keys=${message.data.keys}")
            return
        }

        // Allow both connected and pending devices so a parent who finished pairing in
        // HangVidU without ever reopening the Ringer app still hears their very first call.
        if (!TokenSyncManager.hasCredentials(applicationContext)) {
            Log.i(TAG, "Ignoring FCM push while device has no saved pairing credentials")
            return
        }

        when (payload.type) {
            PushMessageType.INCOMING_CALL -> {
                Log.i(TAG, "Received incoming_call from ${payload.displayCallerName} (room=${payload.roomId})")
                try {
                    IncomingCallService.startRinging(applicationContext, payload)
                } catch (e: Exception) {
                    // Android can refuse to start the ringing service from the background
                    // (ForegroundServiceStartNotAllowedException); still tell the user someone is calling.
                    Log.e(TAG, "Could not start ringing; showing a plain call notification", e)
                    postCallNotification(
                        payload = payload,
                        text = "Tap to answer",
                        url = HangViduUrlBuilder.buildAcceptCallUrl(payload),
                        category = NotificationCompat.CATEGORY_CALL,
                        timeoutMs = IncomingCallService.RING_TIMEOUT_MS,
                    )
                }
            }

            PushMessageType.MISSED_CALL -> {
                Log.i(TAG, "Received missed_call from ${payload.displayCallerName} (room=${payload.roomId})")
                IncomingCallService.stopRinging(applicationContext, matchingCall = payload)
                postCallNotification(
                    payload = payload,
                    text = payload.notificationBody,
                    url = HangViduUrlBuilder.buildMissedCallUrl(payload),
                    category = NotificationCompat.CATEGORY_MISSED_CALL,
                )
            }

            PushMessageType.STOP_RINGING -> {
                Log.i(TAG, "Received stop-ringing signal (room=${payload.roomId})")
                IncomingCallService.stopRinging(applicationContext, matchingCall = payload)
            }
        }
    }

    private fun postCallNotification(
        payload: CallPayload,
        text: String,
        url: String,
        category: String,
        timeoutMs: Long? = null,
    ) {
        CallNotificationChannels.ensureCreated(applicationContext)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted; cannot show call notification")
            return
        }

        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val notifId = missedCallNotificationId(payload)
        val contentPendingIntent = PendingIntent.getActivity(
            applicationContext,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(
            applicationContext,
            CallNotificationChannels.CHANNEL_MISSED_CALL,
        )
            .setSmallIcon(R.drawable.ic_call_missed)
            .setContentTitle(payload.notificationTitle)
            .setContentText(text)
            .setCategory(category)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .apply { timeoutMs?.let { setTimeoutAfter(it) } }
            .build()

        NotificationManagerCompat.from(applicationContext).notify(notifId, notification)
    }

    private fun missedCallNotificationId(payload: CallPayload): Int {
        val key = payload.notificationId.ifBlank {
            "${payload.roomId}:${payload.callerId}:${payload.timestamp}"
        }
        val positiveHash = key.hashCode() and 0x7fffffff
        return MISSED_CALL_ID_BASE + (positiveHash % 10_000)
    }

    companion object {
        private const val TAG = "HangViduMessagingSvc"
        private const val MISSED_CALL_ID_BASE = 2000
    }
}
