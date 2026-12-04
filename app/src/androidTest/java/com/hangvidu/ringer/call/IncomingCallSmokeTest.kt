package com.hangvidu.ringer.call

import android.Manifest
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hangvidu.ringer.model.CallPayload
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Rings a test call on a real phone or emulator and checks the call screen and
 * phone-call service start and stop. Run: ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class IncomingCallSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    @Before
    fun grantNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
    }

    @After
    fun stopRinging() {
        IncomingCallService.stopRinging(context)
    }

    @Test
    fun testCallShowsCallScreenAndStops() {
        IncomingCallService.startRinging(context, CallPayload.testCall(), launchActivityNow = true)

        assertNotNull(
            "Call screen did not appear",
            device.wait(Until.findObject(By.text("Answer")), TIMEOUT_MS),
        )
        assertNotNull(ActiveCallState.activeCall.value)

        IncomingCallService.stopRinging(context)

        assertTrue(
            "Call screen did not close",
            device.wait(Until.gone(By.text("Answer")), TIMEOUT_MS),
        )
        assertNull(ActiveCallState.activeCall.value)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
