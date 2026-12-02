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
import java.util.concurrent.TimeUnit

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
    fun startNativePushPairingSendsExpectedRequestWithoutAuthHeaderAndParsesSession() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"sessionId":"sess_base64url_123","expiresAt":1700000300000}""")
        )

        val result = client.startNativePushPairing(
            fcmToken = "fcm-token-xyz",
            deviceId = "0123456789abcdef0123456789abcdef",
            deviceSecretHash = "a".repeat(64),
            deviceInfo = DeviceInfo(
                model = "Google Pixel 9",
                osVersion = "Android 15 (API 35)",
                appVersion = "0.3.0",
            ),
        )

        assertEquals(
            PushTokenApiResult.StartPairingSuccess(
                sessionId = "sess_base64url_123",
                expiresAt = 1700000300000L,
            ),
            result,
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/startNativePushPairing", recorded.path)
        assertNull(recorded.getHeader("Authorization"))
        assertTrue(recorded.getHeader("Content-Type").orEmpty().startsWith("application/json"))

        val body = JsonParser.parseString(recorded.body.readUtf8()).asJsonObject
        assertEquals("fcm-token-xyz", body.get("token").asString)
        assertEquals("android", body.get("platform").asString)
        assertEquals("0123456789abcdef0123456789abcdef", body.get("deviceId").asString)
        assertEquals("a".repeat(64), body.get("deviceSecretHash").asString)
        val deviceInfo = body.getAsJsonObject("deviceInfo")
        assertEquals("Google Pixel 9", deviceInfo.get("model").asString)
        assertEquals("Android 15 (API 35)", deviceInfo.get("osVersion").asString)
        assertEquals("0.3.0", deviceInfo.get("appVersion").asString)
    }

    @Test
    fun startNativePushPairingReturnsErrorWhenSessionIdMissing() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"expiresAt":1700000300000}""")
        )

        val result = client.startNativePushPairing(
            fcmToken = "fcm-token-xyz",
            deviceId = "0123456789abcdef0123456789abcdef",
            deviceSecretHash = "a".repeat(64),
            deviceInfo = DeviceInfo("Pixel", "15", "0.3.0"),
        )

        assertTrue(result is PushTokenApiResult.Error)
    }

    @Test
    fun registerNativePushTokenUsesDeviceAuthHeaderAndParsesAccountLabel() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"tokenId":"tok_456","accountLabel":"Mom"}""")
        )

        val result = client.registerNativePushToken(
            deviceId = "dev_abc",
            deviceSecret = "sec_xyz",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo(
                model = "Google Pixel 9",
                osVersion = "Android 15 (API 35)",
                appVersion = "0.3.0",
            ),
        )

        assertEquals(
            PushTokenApiResult.RegisterSuccess(tokenId = "tok_456", accountLabel = "Mom"),
            result,
        )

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
    fun registerNativePushTokenHandlesNullAccountLabel() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"tokenId":"tok_456","accountLabel":null}""")
        )

        val result = client.registerNativePushToken(
            deviceId = "dev_abc",
            deviceSecret = "sec_xyz",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo("Pixel", "15", "0.3.0"),
        )

        assertEquals(
            PushTokenApiResult.RegisterSuccess(tokenId = "tok_456", accountLabel = null),
            result,
        )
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
    fun returns401ErrorWhenDeviceCredentialIsUnconfirmedOrRevoked() {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":"Unauthorized: Invalid device credential"}""")
        )

        val result = client.registerNativePushToken(
            deviceId = "dev_abc",
            deviceSecret = "bad_sec",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo("Pixel", "15", "0.3.0"),
        )

        assertTrue(result is PushTokenApiResult.Error)
        val error = result as PushTokenApiResult.Error
        assertEquals(401, error.httpStatus)
        assertEquals("Unauthorized: Invalid device credential", error.message)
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

    @Test
    fun declineCallUsesDeviceAuthAndSendsCallIdentity() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"declined":true}"""))

        assertEquals(
            PushTokenApiResult.DeclineSuccess,
            client.declineCall("dev_abc", "sec_xyz", "room-1", "uid-caller", "invite-1"),
        )
        val request = server.takeRequest()
        assertEquals("/declineNativeCall", request.path)
        assertEquals("Device dev_abc.sec_xyz", request.getHeader("Authorization"))
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals("room-1", body.get("roomId").asString)
        assertEquals("uid-caller", body.get("callerId").asString)
        assertEquals("invite-1", body.get("callInviteId").asString)
    }

    @Test
    fun declineCallRespectsBoundedCallTimeout() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeadersDelay(2, TimeUnit.SECONDS)
                .setBody("""{"success":true}""")
        )
        val boundedClient = PushTokenApiClient(
            baseUrl = server.url("/").toString(),
            declineCallTimeoutMs = 200L,
        )

        val result = boundedClient.declineCall("dev_abc", "sec_xyz", "room-1", "uid-caller", null)

        assertTrue(result is PushTokenApiResult.Error)
    }
}
