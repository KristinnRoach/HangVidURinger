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
            // Only confirmed revocation (401) on a connected phone clears credentials and
            // offers a Reconnect flow when the user taps the notification.
            status == 401 -> if (wasConnected) CheckInAction.WARN else CheckInAction.NOTHING
            transient && attempt + 1 < MAX_ATTEMPTS -> CheckInAction.RETRY
            // Transient outages or non-401 errors keep the phone paired; try again tomorrow
            // instead of sending the user to look for a Reconnect button that isn't there.
            else -> CheckInAction.NOTHING
        }
    }
}
