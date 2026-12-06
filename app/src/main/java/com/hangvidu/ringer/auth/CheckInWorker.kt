package com.hangvidu.ringer.auth

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hangvidu.ringer.R
import com.hangvidu.ringer.call.CallNotificationChannels
import com.hangvidu.ringer.ui.MainActivity
import java.util.concurrent.TimeUnit

/**
 * Daily token sync, so a phone that is never opened still notices when HangVidU
 * stops accepting it, and tells the user once instead of silently not ringing.
 */
class CheckInWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!FirebaseConfig.isConfigured(applicationContext)) return Result.success()
        val epoch = currentWarningEpoch()
        val stored = TokenSyncStore(applicationContext).read()
        if (!stored.hasCredentials) return Result.success()

        val result = TokenSyncManager.syncCurrentToken(applicationContext)
        return when (CheckInDecision.decide(result, stored.isConnected, runAttemptCount)) {
            CheckInAction.RETRY -> Result.retry()
            CheckInAction.WARN -> {
                postWarning(applicationContext, epoch)
                Result.success()
            }
            CheckInAction.OK, CheckInAction.NOTHING -> Result.success()
        }
    }

    companion object {
        private const val WORK_NAME = "daily_check_in"
        private const val NOTIFICATION_ID = 1002
        private const val PREFS_NAME = "hangvidu_ringer_check_in"
        private const val KEY_WARNING_POSTED = "warning_posted"

        private val warningLock = Any()
        private var warningEpoch = 0L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CheckInWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun currentWarningEpoch(): Long = synchronized(warningLock) { warningEpoch }

        /** Posts the "stopped working" notification once per breakage. */
        fun postWarning(context: Context, expectedEpoch: Long) {
            synchronized(warningLock) {
                // Skip if a sync succeeded, pairing restarted, or the user disconnected in the meantime.
                if (warningEpoch != expectedEpoch) return
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (prefs.getBoolean(KEY_WARNING_POSTED, false)) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    return
                }
                val manager = NotificationManagerCompat.from(context)
                if (!manager.areNotificationsEnabled()) return
                CallNotificationChannels.ensureCreated(context)
                val channel = context.getSystemService(NotificationManager::class.java)
                    ?.getNotificationChannel(CallNotificationChannels.CHANNEL_MISSED_CALL)
                if (channel?.importance == NotificationManager.IMPORTANCE_NONE) return
                val openApp = PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = NotificationCompat.Builder(context, CallNotificationChannels.CHANNEL_MISSED_CALL)
                    .setSmallIcon(R.drawable.ic_call_missed)
                    .setContentTitle("HangVidU Ringer stopped working")
                    .setContentText("Open the app to reconnect.")
                    .setAutoCancel(true)
                    .setContentIntent(openApp)
                    .build()
                manager.notify(NOTIFICATION_ID, notification)
                prefs.edit().putBoolean(KEY_WARNING_POSTED, true).apply()
            }
        }

        fun clearWarning(context: Context) {
            synchronized(warningLock) {
                warningEpoch++
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().remove(KEY_WARNING_POSTED).apply()
            }
        }
    }
}
