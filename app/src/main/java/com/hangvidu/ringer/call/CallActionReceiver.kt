package com.hangvidu.ringer.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hangvidu.ringer.auth.TokenSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_DECLINE_CALL) {
            // goAsync keeps the process alive until the decline reaches HangVidU.
            val pending = goAsync()
            declineCall(context) { pending.finish() }
        }
    }

    companion object {
        const val ACTION_DECLINE_CALL = "com.hangvidu.ringer.action.DECLINE_CALL"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Stops ringing now, then tells HangVidU so the caller stops ringing too. */
        fun declineCall(context: Context, onDone: () -> Unit = {}) {
            val appContext = context.applicationContext
            val payload = ActiveCallState.activeCall.value
            IncomingCallService.stopRinging(appContext)
            if (payload == null) {
                onDone()
                return
            }
            scope.launch {
                try {
                    TokenSyncManager.declineCall(appContext, payload)
                } finally {
                    onDone()
                }
            }
        }
    }
}
