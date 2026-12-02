package com.hangvidu.ringer.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCredentialGeneratorTest {

    @Test
    fun generates32CharLowercaseHexDeviceId() {
        val id1 = DeviceCredentialGenerator.generateDeviceId()
        val id2 = DeviceCredentialGenerator.generateDeviceId()

        assertEquals(32, id1.length)
        assertTrue(Regex("^[a-f0-9]{32}$").matches(id1))
        assertNotEquals(id1, id2)
    }

    @Test
    fun generates43CharUnpaddedBase64UrlDeviceSecret() {
        val secret1 = DeviceCredentialGenerator.generateDeviceSecret()
        val secret2 = DeviceCredentialGenerator.generateDeviceSecret()

        assertEquals(43, secret1.length)
        assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(secret1))
        assertNotEquals(secret1, secret2)
    }

    @Test
    fun computesStandardLowercaseSha256Hex() {
        // Known SHA-256("abc")
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DeviceCredentialGenerator.sha256Hex("abc"),
        )
    }
}
