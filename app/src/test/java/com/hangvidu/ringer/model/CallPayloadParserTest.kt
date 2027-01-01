package com.hangvidu.ringer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPayloadParserTest {

    @Test
    fun parsesIncomingCallWithAllFields() {
        val data = mapOf(
            "type" to "incoming_call",
            "title" to "Incoming call from Alice",
            "body" to "Tap to answer",
            "roomId" to "room-42",
            "callInviteId" to "invite-99",
            "joinRoomId" to "join-42",
            "callerId" to "uid-alice",
            "callerName" to "Alice",
            "targetUserId" to "uid-bob",
            "notificationId" to "notif-123",
            "timestamp" to "1733090000000",
        )

        val payload = CallPayloadParser.parse(data)

        assertNotNull(payload)
        payload!!
        assertEquals(PushMessageType.INCOMING_CALL, payload.type)
        assertEquals("Incoming call from Alice", payload.title)
        assertEquals("Tap to answer", payload.body)
        assertEquals("room-42", payload.roomId)
        assertEquals("invite-99", payload.callInviteId)
        assertEquals("join-42", payload.joinRoomId)
        assertEquals("uid-alice", payload.callerId)
        assertEquals("Alice", payload.callerName)
        assertEquals("uid-bob", payload.targetUserId)
        assertEquals("notif-123", payload.notificationId)
        assertEquals("1733090000000", payload.timestamp)
        assertEquals("Alice", payload.displayCallerName)
        assertFalse(payload.audioOnly)
    }

    @Test
    fun parsesMissedCallWithBlankOptionalFieldsNormalizedToNull() {
        val data = mapOf(
            "type" to "missed_call",
            "title" to "Missed call from Bob",
            "body" to "Tap to call back",
            "roomId" to "room-7",
            "callInviteId" to "   ",
            "joinRoomId" to "",
            "callerId" to "uid-bob",
            "callerName" to "",
            "targetUserId" to "uid-alice",
            "notificationId" to "notif-456",
            "timestamp" to "1733090010000",
        )

        val payload = CallPayloadParser.parse(data)

        assertNotNull(payload)
        payload!!
        assertEquals(PushMessageType.MISSED_CALL, payload.type)
        assertNull(payload.callInviteId)
        assertNull(payload.joinRoomId)
        assertEquals("Bob", payload.displayCallerName)
    }

    @Test
    fun parsesStopRingingAliases() {
        for (wireType in listOf("call_answered", "call_declined")) {
            val payload = CallPayloadParser.parse(mapOf("type" to wireType, "roomId" to "room-9"))
            assertNotNull("Expected $wireType to parse", payload)
            assertEquals(PushMessageType.STOP_RINGING, payload!!.type)
        }
    }

    @Test
    fun returnsNullForUnknownOrMissingType() {
        assertNull(CallPayloadParser.parse(emptyMap()))
        assertNull(CallPayloadParser.parse(mapOf("type" to "chat_message")))
    }

    @Test
    fun fallsBackToSensibleDefaultsWhenTitleBodyAndCallerNameBlank() {
        val payload = CallPayloadParser.parse(
            mapOf(
                "type" to "incoming_call",
                "roomId" to "room-1",
            )
        )!!

        assertEquals("Unknown caller", payload.displayCallerName)
        assertEquals("Incoming call from Unknown caller", payload.notificationTitle)
        assertEquals("Tap to answer", payload.notificationBody)
    }

    @Test
    fun matchesCallUsesInviteIdThenRoomIdAndRejectsUncorrelatedStops() {
        val active = CallPayloadParser.parse(
            mapOf("type" to "incoming_call", "roomId" to "room-b", "callInviteId" to "inv-2")
        )!!
        val sameInvite = CallPayloadParser.parse(
            mapOf("type" to "call_answered", "roomId" to "room-b", "callInviteId" to "inv-2")
        )!!
        val olderInviteSameRoom = CallPayloadParser.parse(
            mapOf("type" to "call_answered", "roomId" to "room-b", "callInviteId" to "inv-1")
        )!!
        val sameRoomNoInvite = CallPayloadParser.parse(
            mapOf("type" to "call_answered", "roomId" to "room-b")
        )!!
        val otherRoomNoInvite = CallPayloadParser.parse(
            mapOf("type" to "call_answered", "roomId" to "room-a")
        )!!
        val uncorrelated = CallPayloadParser.parse(
            mapOf("type" to "call_answered")
        )!!

        assertTrue(active.matchesCall(sameInvite))
        assertFalse(active.matchesCall(olderInviteSameRoom))
        assertTrue(active.matchesCall(sameRoomNoInvite))
        assertFalse(active.matchesCall(otherRoomNoInvite))
        assertFalse(active.matchesCall(uncorrelated))
    }

    @Test
    fun onlyLocalTestCallsAreTestCalls() {
        assertTrue(CallPayload.testCall().isTestCall)

        val pushed = CallPayloadParser.parse(
            mapOf("type" to "incoming_call", "roomId" to "room-1", "notificationId" to "notif-1"),
        )
        assertFalse(pushed!!.isTestCall)
    }

    @Test
    fun parsesOptionalAudioOnlyFlag() {
        for (truthy in listOf("true", " true ", "TRUE")) {
            val payload = CallPayloadParser.parse(
                mapOf("type" to "incoming_call", "roomId" to "room-1", "audioOnly" to truthy),
            )!!
            assertTrue("Expected audioOnly=$truthy to parse as true", payload.audioOnly)
        }

        for (falsy in listOf("false", "", "   ", "1")) {
            val payload = CallPayloadParser.parse(
                mapOf("type" to "incoming_call", "roomId" to "room-1", "audioOnly" to falsy),
            )!!
            assertFalse("Expected audioOnly=$falsy to parse as false", payload.audioOnly)
        }

        val omitted = CallPayloadParser.parse(
            mapOf("type" to "incoming_call", "roomId" to "room-1"),
        )!!
        assertFalse(omitted.audioOnly)
    }
}
