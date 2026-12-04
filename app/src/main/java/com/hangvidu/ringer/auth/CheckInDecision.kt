package com.hangvidu.ringer.auth

import com.hangvidu.ringer.net.PushTokenApiResult

enum class CheckInAction { OK, RETRY, WARN, NOTHING }

/** What the daily check-in does with one token sync result. */
object CheckInDecision {
    const val MAX_ATTEMPTS = 5

    /** [attempt] is WorkManager's runAttemptCount (0 on the first try). */
    fun decide(result: PushTokenApiResult, wasConnected: Boolean, attempt: Int): CheckInAction {
        if (result !is PushTokenApiResult.Error) return CheckInAction.OK
        val status = result.httpStatus
        val transient = status == null || status == 408 || status == 429 || status >= 500
        return when {
            // Revoked; a pending pairing that gets 401 just isn't confirmed yet.
            status == 401 -> if (wasConnected) CheckInAction.WARN else CheckInAction.NOTHING
            transient && attempt + 1 < MAX_ATTEMPTS -> CheckInAction.RETRY
            // No HTTP answer: the phone's network, not HangVidU. Try again tomorrow.
            status == null -> CheckInAction.NOTHING
            else -> CheckInAction.WARN
        }
    }
}
