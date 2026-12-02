package com.hangvidu.ringer.call

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.hangvidu.ringer.R
import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.model.CallPayloadIntent

class IncomingCallService : Service() {
    private lateinit var callRinger: CallRinger
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null

    private val safetyTimeoutRunnable = Runnable {
        Log.i(TAG, "Safety timeout (${RING_TIMEOUT_MS}ms) reached; stopping incoming call ringer")
        stopRingingAndSelf()
    }

    override fun onCreate() {
        super.onCreate()
        CallNotificationChannels.ensureCreated(this)
        callRinger = CallRinger(
            context = this,
            onCallAudioStarted = {
                Log.i(TAG, "Call audio started; stopping ringer")
                stopRingingAndSelf()
            },
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START_RINGING) {
            val payload = CallPayloadIntent.readFromIntent(intent)
            if (payload != null) {
                val launchActivityNow = intent.getBooleanExtra(EXTRA_LAUNCH_ACTIVITY_NOW, false)
                handleStartRinging(payload, launchActivityNow)
                return START_NOT_STICKY
            }
            Log.w(TAG, "ACTION_START_RINGING received without valid CallPayload")
        }
        stopRingingAndSelf()
        return START_NOT_STICKY
    }

    private fun handleStartRinging(payload: CallPayload, launchActivityNow: Boolean) {
        CallNotificationChannels.ensureCreated(this)

        val notification = buildIncomingCallNotification(payload)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        } else {
            0
        }

        ActiveCallState.setRinging(payload)

        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID_INCOMING_CALL,
                notification,
                serviceType,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to promote IncomingCallService to foreground", e)
            stopRingingAndSelf()
            return
        }

        acquireWakeLock()
        callRinger.start()

        mainHandler.removeCallbacks(safetyTimeoutRunnable)
        mainHandler.postDelayed(safetyTimeoutRunnable, RING_TIMEOUT_MS)

        if (launchActivityNow) {
            val activityIntent = IncomingCallActivity.createIntent(
                context = this,
                payload = payload,
                autoAnswer = false,
            )
            try {
                startActivity(activityIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Could not directly launch IncomingCallActivity", e)
            }
        }
    }

    private fun buildIncomingCallNotification(payload: CallPayload): Notification {
        val fullScreenIntent = IncomingCallActivity.createIntent(
            context = this,
            payload = payload,
            autoAnswer = false,
        )
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_FULL_SCREEN,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // Answer uses an Activity PendingIntent directly to comply with Android 12+ notification trampoline rules.
        val answerIntent = IncomingCallActivity.createIntent(
            context = this,
            payload = payload,
            autoAnswer = true,
        )
        val answerPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_ANSWER,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = Intent(this, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_DECLINE_CALL
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            this,
            REQUEST_CODE_DECLINE,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val callerPerson = Person.Builder()
            .setName(payload.displayCallerName)
            .setImportant(true)
            .build()

        return NotificationCompat.Builder(this, CallNotificationChannels.CHANNEL_INCOMING_CALL)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(payload.notificationTitle)
            .setContentText(payload.notificationBody)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setDeleteIntent(declinePendingIntent)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    callerPerson,
                    declinePendingIntent,
                    answerPendingIntent,
                )
            )
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .build()
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "HangVidURinger:IncomingCallWakeLock",
        ).apply {
            setReferenceCounted(false)
            acquire(RING_TIMEOUT_MS + 5_000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing wake lock", e)
        } finally {
            wakeLock = null
        }
    }

    private fun stopRingingAndSelf() {
        mainHandler.removeCallbacks(safetyTimeoutRunnable)
        if (::callRinger.isInitialized) {
            callRinger.stop()
        }
        releaseWakeLock()
        ActiveCallState.clear()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID_INCOMING_CALL)
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(safetyTimeoutRunnable)
        if (::callRinger.isInitialized) {
            callRinger.stop()
        }
        releaseWakeLock()
        ActiveCallState.clear()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "IncomingCallService"
        const val NOTIFICATION_ID_INCOMING_CALL = 1001
        const val RING_TIMEOUT_MS = 40_000L

        private const val ACTION_START_RINGING = "com.hangvidu.ringer.action.START_RINGING"
        private const val EXTRA_LAUNCH_ACTIVITY_NOW = "com.hangvidu.ringer.extra.LAUNCH_ACTIVITY_NOW"

        private const val REQUEST_CODE_FULL_SCREEN = 2001
        private const val REQUEST_CODE_ANSWER = 2002
        private const val REQUEST_CODE_DECLINE = 2003

        private val mainHandler = Handler(Looper.getMainLooper())

        fun startRinging(
            context: Context,
            payload: CallPayload,
            launchActivityNow: Boolean = false,
        ) {
            val intent = Intent(context, IncomingCallService::class.java).apply {
                action = ACTION_START_RINGING
                putExtra(EXTRA_LAUNCH_ACTIVITY_NOW, launchActivityNow)
            }
            CallPayloadIntent.writeToIntent(intent, payload)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopRinging(context: Context, matchingCall: CallPayload? = null) {
            val appContext = context.applicationContext
            if (Looper.myLooper() == Looper.getMainLooper()) {
                stopRingingOnMain(appContext, matchingCall)
            } else {
                mainHandler.post { stopRingingOnMain(appContext, matchingCall) }
            }
        }

        private fun stopRingingOnMain(appContext: Context, matchingCall: CallPayload?) {
            if (matchingCall != null) {
                val active = ActiveCallState.activeCall.value
                if (active == null || !active.matchesCall(matchingCall)) {
                    Log.i(TAG, "Ignoring stop-ringing for non-active call (room=${matchingCall.roomId})")
                    return
                }
            }
            ActiveCallState.clear()
            appContext.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID_INCOMING_CALL)
            appContext.stopService(Intent(appContext, IncomingCallService::class.java))
        }
    }
}
