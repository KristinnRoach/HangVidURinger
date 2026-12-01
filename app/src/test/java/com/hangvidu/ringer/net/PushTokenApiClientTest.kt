package com.hangvidu.ringer.net

import com.google.gson.JsonParser
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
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
    fun registerNativePushTokenSendsExpectedRequestAndParsesTokenId() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"tokenId":"tok_123"}""")
        )

        val result = client.registerNativePushToken(
            firebaseIdToken = "id-token-abc",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo(
                model = "Google Pixel 9",
                osVersion = "Android 15 (API 35)",
                appVersion = "0.1.0",
            ),
        )

        assertEquals(PushTokenApiResult.RegisterSuccess(tokenId = "tok_123"), result)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/registerNativePushToken", recorded.path)
        assertEquals("Bearer id-token-abc", recorded.getHeader("Authorization"))
        assertTrue(recorded.getHeader("Content-Type").orEmpty().startsWith("application/json"))

        val body = JsonParser.parseString(recorded.body.readUtf8()).asJsonObject
        assertEquals("fcm-token-xyz", body.get("token").asString)
        assertEquals("android", body.get("platform").asString)
        val deviceInfo = body.getAsJsonObject("deviceInfo")
        assertEquals("Google Pixel 9", deviceInfo.get("model").asString)
        assertEquals("Android 15 (API 35)", deviceInfo.get("osVersion").asString)
        assertEquals("0.1.0", deviceInfo.get("appVersion").asString)
    }

    @Test
    fun removeNativePushTokenSendsExpectedRequest() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true}""")
        )

        val result = client.removeNativePushToken(
            firebaseIdToken = "id-token-abc",
            fcmToken = "fcm-token-xyz",
        )

        assertEquals(PushTokenApiResult.RemoveSuccess, result)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/removeNativePushToken", recorded.path)
        assertEquals("Bearer id-token-abc", recorded.getHeader("Authorization"))

        val body = JsonParser.parseString(recorded.body.readUtf8()).asJsonObject
        assertEquals("fcm-token-xyz", body.get("token").asString)
    }

    @Test
    fun returnsErrorOnHttpFailure() {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":"Unauthorized"}""")
        )

        val result = client.registerNativePushToken(
            firebaseIdToken = "bad-token",
            fcmToken = "fcm-token-xyz",
            deviceInfo = DeviceInfo("Pixel", "15", "0.1.0"),
        )

        assertTrue(result is PushTokenApiResult.Error)
        val error = result as PushTokenApiResult.Error
        assertEquals(401, error.httpStatus)
        assertTrue(error.message.contains("Unauthorized"))
    }

    @Test
    fun returnsErrorWhenServerReturnsSuccessFalse() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":false,"error":"Invalid token"}""")
        )

        val result = client.removeNativePushToken(
            firebaseIdToken = "id-token-abc",
            fcmToken = "fcm-token-xyz",
        )

        assertTrue(result is PushTokenApiResult.Error)
        assertEquals("Invalid token", (result as PushTokenApiResult.Error).message)
    }
}
