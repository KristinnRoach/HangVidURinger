package com.hangvidu.ringer.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_DECLINE_CALL) {
            IncomingCallService.stopRinging(context.applicationContext)
        }
    }

    companion object {
        const val ACTION_DECLINE_CALL = "com.hangvidu.ringer.action.DECLINE_CALL"
    }
}
