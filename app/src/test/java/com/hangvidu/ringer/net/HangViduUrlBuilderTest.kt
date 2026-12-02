package com.hangvidu.ringer.net

import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.model.PushMessageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HangViduUrlBuilderTest {

    @Test
    fun buildsAcceptCallUrlWithAllParamsAndEncodesSpaces() {
        val payload = CallPayload(
            type = PushMessageType.INCOMING_CALL,
            title = "Incoming call from Alice Smith",
            body = "Tap to answer",
            roomId = "room-42",
            callInviteId = "invite-99",
            joinRoomId = "join-42",
            callerId = "uid-alice",
            callerName = "Alice Smith",
            targetUserId = "uid-bob",
            notificationId = "notif-1",
            timestamp = "1733090000000",
        )

        val url = HangViduUrlBuilder.buildAcceptCallUrl(payload)

        assertEquals(
            "https://hangvidu.com/?call=1" +
                "&conversationId=room-42" +
                "&callInviteId=invite-99" +
                "&joinRoomId=join-42" +
                "&callerId=uid-alice" +
                "&callerName=Alice%20Smith" +
                "&timestamp=1733090000000" +
                "&accept=1",
            url,
        )
    }

    @Test
    fun omitsEmptyOptionalParamsInAcceptCallUrl() {
        val payload = CallPayload(
            type = PushMessageType.INCOMING_CALL,
            title = "",
            body = "",
            roomId = "room-1",
            callInviteId = null,
            joinRoomId = "",
            callerId = "uid-1",
            callerName = "",
            targetUserId = "",
            notificationId = "",
            timestamp = "",
        )

        val url = HangViduUrlBuilder.buildAcceptCallUrl(payload)

        assertEquals(
            "https://hangvidu.com/?call=1&conversationId=room-1&callerId=uid-1&accept=1",
            url,
        )
    }

    @Test
    fun buildsMissedCallUrlWithRoomIdFirst() {
        val payload = CallPayload(
            type = PushMessageType.MISSED_CALL,
            title = "Missed call from Alice",
            body = "Tap to call back",
            roomId = "room-7",
            callInviteId = null,
            joinRoomId = null,
            callerId = "uid-alice",
            callerName = "Alice",
            targetUserId = "uid-bob",
            notificationId = "notif-2",
            timestamp = "1733090010000",
        )

        assertEquals(
            "https://hangvidu.com/?conversationId=room-7",
            HangViduUrlBuilder.buildMissedCallUrl(payload),
        )
    }

    @Test
    fun fallsBackToContactWhenMissedCallRoomIdIsEmpty() {
        val payload = CallPayload(
            type = PushMessageType.MISSED_CALL,
            title = "Missed call from Alice",
            body = "Tap to call back",
            roomId = "",
            callInviteId = null,
            joinRoomId = null,
            callerId = "uid-alice",
            callerName = "Alice",
            targetUserId = "uid-bob",
            notificationId = "notif-3",
            timestamp = "1733090020000",
        )

        assertEquals(
            "https://hangvidu.com/?contact=uid-alice",
            HangViduUrlBuilder.buildMissedCallUrl(payload),
        )
    }

    @Test
    fun fallsBackToBaseUrlWhenMissedCallHasNeitherRoomNorCaller() {
        val payload = CallPayload(
            type = PushMessageType.MISSED_CALL,
            title = "",
            body = "",
            roomId = "",
            callInviteId = null,
            joinRoomId = null,
            callerId = "",
            callerName = "",
            targetUserId = "",
            notificationId = "",
            timestamp = "",
        )

        assertEquals(
            "https://hangvidu.com/",
            HangViduUrlBuilder.buildMissedCallUrl(payload),
        )
    }

    @Test
    fun extractsPairingCodeFromValidDeepLink() {
        assertEquals(
            "abc_123-XYZ",
            PairingDeepLinkParser.extractCodeFromDeepLink("hangviduringer://pair?code=abc_123-XYZ"),
        )
        assertEquals(
            "encoded+code",
            PairingDeepLinkParser.extractCodeFromDeepLink(
                "HANGVIDURINGER://PAIR?foo=bar&code=encoded%2Bcode"
            ),
        )
    }

    @Test
    fun rejectsInvalidOrBlankPairingDeepLinks() {
        assertNull(PairingDeepLinkParser.extractCodeFromDeepLink(null))
        assertNull(PairingDeepLinkParser.extractCodeFromDeepLink("https://hangvidu.com/?code=123"))
        assertNull(PairingDeepLinkParser.extractCodeFromDeepLink("hangviduringer://other?code=123"))
        assertNull(PairingDeepLinkParser.extractCodeFromDeepLink("hangviduringer://pair?code="))
        assertNull(PairingDeepLinkParser.extractCodeFromDeepLink("hangviduringer://pair"))
    }

    @Test
    fun normalizesPastedCodeOrFullPairingLink() {
        assertEquals("raw-code-123", PairingDeepLinkParser.normalizePastedInput("  raw-code-123  "))
        assertEquals(
            "link-code-456",
            PairingDeepLinkParser.normalizePastedInput("hangviduringer://pair?code=link-code-456"),
        )
        assertNull(PairingDeepLinkParser.normalizePastedInput("   "))
    }
}
