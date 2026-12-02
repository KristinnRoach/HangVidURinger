package com.hangvidu.ringer.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import com.hangvidu.ringer.R

object CallNotificationChannels {
    private const val LEGACY_CHANNEL_INCOMING_CALL_V1 = "hangvidu_incoming_calls_v1"
    const val CHANNEL_INCOMING_CALL = "hangvidu_incoming_calls_v2"
    const val CHANNEL_MISSED_CALL = "hangvidu_missed_calls_v1"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        // Remove the old v1 channel that used setSound(null, null), which Samsung One UI
        // treats as silent and suppresses from heads-up / full-screen incoming call alerts.
        manager.deleteNotificationChannel(LEGACY_CHANNEL_INCOMING_CALL_V1)

        // Attach a tiny 100ms silent WAV with USAGE_NOTIFICATION so Android and Samsung One UI
        // treat this IMPORTANCE_HIGH call channel as interruptive (heads-up CallStyle banner
        // + full-screen lock-screen wake) without triggering RingtonePlayer audio-focus steals.
        val silentSoundUri = Uri.parse(
            "android.resource://${context.packageName}/${R.raw.call_channel_silence}"
        )
        val channelSoundAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val incomingChannel = NotificationChannel(
            CHANNEL_INCOMING_CALL,
            "Incoming calls",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Full-screen incoming call alerts for HangVidU"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(silentSoundUri, channelSoundAttrs)
            enableVibration(false)
            setBypassDnd(false)
        }

        val missedChannel = NotificationChannel(
            CHANNEL_MISSED_CALL,
            "Missed calls",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Missed call notifications for HangVidU"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(incomingChannel)
        manager.createNotificationChannel(missedChannel)
    }
}
