package com.hangvidu.ringer.auth

import com.hangvidu.ringer.auth.CheckInAction.NOTHING
import com.hangvidu.ringer.auth.CheckInAction.OK
import com.hangvidu.ringer.auth.CheckInAction.RETRY
import com.hangvidu.ringer.auth.CheckInAction.WARN
import com.hangvidu.ringer.net.PushTokenApiResult
import org.junit.Assert.assertEquals
import org.junit.Test

class CheckInDecisionTest {
    private val lastAttempt = CheckInDecision.MAX_ATTEMPTS - 1

    private fun decide(status: Int?, wasConnected: Boolean = true, attempt: Int = 0) =
        CheckInDecision.decide(PushTokenApiResult.Error("x", status), wasConnected, attempt)

    @Test
    fun successIsOk() {
        val result = PushTokenApiResult.RegisterSuccess(tokenId = "t", accountLabel = null)
        assertEquals(OK, CheckInDecision.decide(result, wasConnected = true, attempt = 0))
    }

    @Test
    fun revokedConnectedPhoneWarns() {
        assertEquals(WARN, decide(401, wasConnected = true))
    }

    @Test
    fun unconfirmedPendingPairingNeverWarns() {
        assertEquals(NOTHING, decide(401, wasConnected = false))
        assertEquals(NOTHING, decide(400, wasConnected = false))
        assertEquals(NOTHING, decide(404, wasConnected = false))
        assertEquals(NOTHING, decide(503, wasConnected = false, attempt = lastAttempt))
        assertEquals(RETRY, decide(503, wasConnected = false, attempt = 0))
    }

    @Test
    fun nonRevocationErrorsDoNotWarn() {
        assertEquals(NOTHING, decide(404))
        assertEquals(NOTHING, decide(400))
        assertEquals(NOTHING, decide(503, attempt = lastAttempt))
        assertEquals(NOTHING, decide(429, attempt = lastAttempt))
        assertEquals(NOTHING, decide(408, attempt = lastAttempt))
        assertEquals(NOTHING, decide(null, attempt = lastAttempt))
    }

    @Test
    fun transientErrorsRetryUntilLastAttempt() {
        for (status in listOf(null, 408, 429, 500, 503)) {
            assertEquals("status $status", RETRY, decide(status, attempt = lastAttempt - 1))
        }
    }
}
