package com.hangvidu.ringer.auth

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object DeviceCredentialGenerator {
    private const val DEVICE_ID_BYTES = 16
    private const val DEVICE_SECRET_BYTES = 32
    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private val secureRandom = SecureRandom()

    fun generateDeviceId(): String {
        val bytes = ByteArray(DEVICE_ID_BYTES)
        secureRandom.nextBytes(bytes)
        return toLowerHex(bytes)
    }

    fun generateDeviceSecret(): String {
        val bytes = ByteArray(DEVICE_SECRET_BYTES)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
        return toLowerHex(digest)
    }

    private fun toLowerHex(bytes: ByteArray): String {
        val result = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            result[i * 2] = HEX_CHARS[v ushr 4]
            result[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(result)
    }
}
