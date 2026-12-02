package com.hangvidu.ringer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingStepResolverTest {

    @Test
    fun goesStraightToConnectWhenAllPermissionsAlreadyGranted() {
        val perms = PermissionSnapshot(
            notificationsGranted = true,
            fullScreenIntentGranted = true,
            batteryOptimizationIgnored = true,
        )

        assertEquals(
            OnboardingStep.CONNECT,
            OnboardingStepResolver.resolveCurrentStep(isConnected = false, permissions = perms),
        )
        val planned = OnboardingStepResolver.buildPlannedSteps(perms)
        assertEquals(listOf(OnboardingStep.CONNECT), planned)
        assertNull(OnboardingStepResolver.stepNumber(OnboardingStep.CONNECT, planned))
    }

    @Test
    fun walksOnlyMissingPermissionsOneAtATimeThenConnect() {
        val initial = PermissionSnapshot(
            notificationsGranted = true,
            fullScreenIntentGranted = true,
            batteryOptimizationIgnored = false,
        )
        val planned = OnboardingStepResolver.buildPlannedSteps(initial)
        assertEquals(listOf(OnboardingStep.BATTERY_OPTIMIZATION, OnboardingStep.CONNECT), planned)

        assertEquals(
            OnboardingStep.BATTERY_OPTIMIZATION,
            OnboardingStepResolver.resolveCurrentStep(isConnected = false, permissions = initial),
        )
        assertEquals(1 to 2, OnboardingStepResolver.stepNumber(OnboardingStep.BATTERY_OPTIMIZATION, planned))

        val afterBattery = initial.copy(batteryOptimizationIgnored = true)
        assertEquals(
            OnboardingStep.CONNECT,
            OnboardingStepResolver.resolveCurrentStep(isConnected = false, permissions = afterBattery),
        )
        assertEquals(2 to 2, OnboardingStepResolver.stepNumber(OnboardingStep.CONNECT, planned))
    }

    @Test
    fun skippingBatteryAdvancesToConnect() {
        val perms = PermissionSnapshot(
            notificationsGranted = true,
            fullScreenIntentGranted = true,
            batteryOptimizationIgnored = false,
            batteryStepSkipped = true,
        )

        assertEquals(
            OnboardingStep.CONNECT,
            OnboardingStepResolver.resolveCurrentStep(isConnected = false, permissions = perms),
        )
    }

    @Test
    fun ordersNotificationsBeforeFullScreenBeforeBattery() {
        val allMissing = PermissionSnapshot(
            notificationsGranted = false,
            fullScreenIntentGranted = false,
            batteryOptimizationIgnored = false,
        )
        assertEquals(
            listOf(
                OnboardingStep.NOTIFICATIONS,
                OnboardingStep.FULL_SCREEN_INTENT,
                OnboardingStep.BATTERY_OPTIMIZATION,
                OnboardingStep.CONNECT,
            ),
            OnboardingStepResolver.buildPlannedSteps(allMissing),
        )
        assertEquals(
            OnboardingStep.NOTIFICATIONS,
            OnboardingStepResolver.resolveCurrentStep(isConnected = false, permissions = allMissing),
        )
        assertEquals(
            OnboardingStep.FULL_SCREEN_INTENT,
            OnboardingStepResolver.resolveCurrentStep(
                isConnected = false,
                permissions = allMissing.copy(notificationsGranted = true),
            ),
        )
    }

    @Test
    fun returnsConnectedWhenAlreadyPaired() {
        val perms = PermissionSnapshot(
            notificationsGranted = false,
            fullScreenIntentGranted = false,
            batteryOptimizationIgnored = false,
        )
        assertEquals(
            OnboardingStep.CONNECTED,
            OnboardingStepResolver.resolveCurrentStep(isConnected = true, permissions = perms),
        )
    }
}
