package com.hangvidu.ringer.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

object CallNotificationChannels {
    const val CHANNEL_INCOMING_CALL = "hangvidu_incoming_calls_v1"
    const val CHANNEL_MISSED_CALL = "hangvidu_missed_calls_v1"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        // Incoming calls play a looping ringtone directly via CallRinger in IncomingCallService,
        // so the channel itself is silent to avoid overlapping audio or premature cutoffs.
        val incomingChannel = NotificationChannel(
            CHANNEL_INCOMING_CALL,
            "Incoming calls",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Full-screen incoming call alerts for HangVidU"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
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
