package com.hangvidu.ringer.net

import com.google.gson.JsonParser
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PushTokenApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: PushTokenApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = PushTokenApiClient(baseUrl = server.url("/").toString())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun completeNativePushPairingSendsExpectedRequestWithoutAuthHeaderAndParsesCredentials() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "success": true,
                      "deviceId": "0123456789abcdef0123456789abcdef",
                      "deviceSecret": "secret_base64url",
                      "tokenId": "tok_123",
                      "accountLabel": "Mom"
                    }
                    """.trimIndent()
                )
        )

        val result = client.completeNativePushPairing(
            code = "pair-code-xyz",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo(
                model = "Google Pixel 9",
                osVersion = "Android 15 (API 35)",
                appVersion = "0.2.0",
            ),
        )

        assertEquals(
            PushTokenApiResult.PairingSuccess(
                deviceId = "0123456789abcdef0123456789abcdef",
                deviceSecret = "secret_base64url",
                tokenId = "tok_123",
                accountLabel = "Mom",
            ),
            result,
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/completeNativePushPairing", recorded.path)
        assertNull(recorded.getHeader("Authorization"))
        assertTrue(recorded.getHeader("Content-Type").orEmpty().startsWith("application/json"))

        val body = JsonParser.parseString(recorded.body.readUtf8()).asJsonObject
        assertEquals("pair-code-xyz", body.get("code").asString)
        assertEquals("fcm-token-xyz", body.get("token").asString)
        assertEquals("android", body.get("platform").asString)
        val deviceInfo = body.getAsJsonObject("deviceInfo")
        assertEquals("Google Pixel 9", deviceInfo.get("model").asString)
        assertEquals("Android 15 (API 35)", deviceInfo.get("osVersion").asString)
        assertEquals("0.2.0", deviceInfo.get("appVersion").asString)
    }

    @Test
    fun completeNativePushPairingHandlesNullAccountLabel() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"success":true,"deviceId":"dev123","deviceSecret":"sec456","tokenId":"tok1","accountLabel":null}"""
                )
        )

        val result = client.completeNativePushPairing(
            code = "code-1",
            fcmToken = "fcm-1",
            deviceInfo = DeviceInfo("Pixel", "15", "0.2.0"),
        )

        assertEquals(
            PushTokenApiResult.PairingSuccess(
                deviceId = "dev123",
                deviceSecret = "sec456",
                tokenId = "tok1",
                accountLabel = null,
            ),
            result,
        )
    }

    @Test
    fun registerNativePushTokenUsesDeviceAuthHeaderAndParsesTokenId() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"tokenId":"tok_456"}""")
        )

        val result = client.registerNativePushToken(
            deviceId = "dev_abc",
            deviceSecret = "sec_xyz",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo(
                model = "Google Pixel 9",
                osVersion = "Android 15 (API 35)",
                appVersion = "0.2.0",
            ),
        )

        assertEquals(PushTokenApiResult.RegisterSuccess(tokenId = "tok_456"), result)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/registerNativePushToken", recorded.path)
        assertEquals("Device dev_abc.sec_xyz", recorded.getHeader("Authorization"))
        assertTrue(recorded.getHeader("Content-Type").orEmpty().startsWith("application/json"))

        val body = JsonParser.parseString(recorded.body.readUtf8()).asJsonObject
        assertEquals("fcm-token-xyz", body.get("token").asString)
        assertEquals("android", body.get("platform").asString)
    }

    @Test
    fun removeNativePushTokenUsesDeviceAuthHeaderAndAllowsOmittedToken() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true}"""))

        assertEquals(
            PushTokenApiResult.RemoveSuccess,
            client.removeNativePushToken("dev_abc", "sec_xyz", "fcm-token-xyz"),
        )
        val first = server.takeRequest()
        assertEquals("POST", first.method)
        assertEquals("/removeNativePushToken", first.path)
        assertEquals("Device dev_abc.sec_xyz", first.getHeader("Authorization"))
        assertEquals("fcm-token-xyz", JsonParser.parseString(first.body.readUtf8()).asJsonObject.get("token").asString)

        assertEquals(
            PushTokenApiResult.RemoveSuccess,
            client.removeNativePushToken("dev_abc", "sec_xyz", null),
        )
        val second = server.takeRequest()
        assertEquals("Device dev_abc.sec_xyz", second.getHeader("Authorization"))
        assertFalse(JsonParser.parseString(second.body.readUtf8()).asJsonObject.has("token"))
    }

    @Test
    fun returns401ErrorWhenDeviceCredentialIsRevoked() {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":"Device credential revoked"}""")
        )

        val result = client.registerNativePushToken(
            deviceId = "dev_abc",
            deviceSecret = "bad_sec",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo("Pixel", "15", "0.2.0"),
        )

        assertTrue(result is PushTokenApiResult.Error)
        val error = result as PushTokenApiResult.Error
        assertEquals(401, error.httpStatus)
        assertEquals("Device credential revoked", error.message)
    }

    @Test
    fun returnsErrorWhenServerReturnsSuccessFalse() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":false,"error":"Invalid token"}""")
        )

        val result = client.removeNativePushToken(
            deviceId = "dev_abc",
            deviceSecret = "sec_xyz",
            fcmToken = "fcm-token-xyz",
        )

        assertTrue(result is PushTokenApiResult.Error)
        assertEquals("Invalid token", (result as PushTokenApiResult.Error).message)
    }
}
