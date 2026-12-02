package com.hangvidu.ringer.ui

enum class OnboardingStep {
    NOTIFICATIONS,
    FULL_SCREEN_INTENT,
    BATTERY_OPTIMIZATION,
    CONNECT,
    CONNECTED,
}

data class PermissionSnapshot(
    val notificationsGranted: Boolean,
    val fullScreenIntentGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val batteryStepSkipped: Boolean = false,
)

object OnboardingStepResolver {
    fun resolveCurrentStep(
        isConnected: Boolean,
        permissions: PermissionSnapshot,
    ): OnboardingStep {
        if (isConnected) return OnboardingStep.CONNECTED
        return when {
            !permissions.notificationsGranted -> OnboardingStep.NOTIFICATIONS
            !permissions.fullScreenIntentGranted -> OnboardingStep.FULL_SCREEN_INTENT
            !permissions.batteryOptimizationIgnored && !permissions.batteryStepSkipped ->
                OnboardingStep.BATTERY_OPTIMIZATION
            else -> OnboardingStep.CONNECT
        }
    }

    fun buildPlannedSteps(permissions: PermissionSnapshot): List<OnboardingStep> {
        val steps = mutableListOf<OnboardingStep>()
        if (!permissions.notificationsGranted) {
            steps += OnboardingStep.NOTIFICATIONS
        }
        if (!permissions.fullScreenIntentGranted) {
            steps += OnboardingStep.FULL_SCREEN_INTENT
        }
        if (!permissions.batteryOptimizationIgnored && !permissions.batteryStepSkipped) {
            steps += OnboardingStep.BATTERY_OPTIMIZATION
        }
        steps += OnboardingStep.CONNECT
        return steps
    }

    fun stepNumber(step: OnboardingStep, plannedSteps: List<OnboardingStep>): Pair<Int, Int>? {
        if (step == OnboardingStep.CONNECTED) return null
        val total = plannedSteps.size
        if (total <= 1) return null
        val index = plannedSteps.indexOf(step)
        if (index < 0) return null
        return (index + 1) to total
    }
}
