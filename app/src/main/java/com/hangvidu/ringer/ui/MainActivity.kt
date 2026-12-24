package com.hangvidu.ringer.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.PackageManagerCompat
import androidx.core.content.UnusedAppRestrictionsConstants
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.hangvidu.ringer.BuildConfig
import com.hangvidu.ringer.R
import com.hangvidu.ringer.auth.FirebaseConfig
import com.hangvidu.ringer.auth.SyncStatus
import com.hangvidu.ringer.auth.TokenSyncManager
import com.hangvidu.ringer.auth.TokenSyncState
import com.hangvidu.ringer.call.ActiveCallState
import com.hangvidu.ringer.call.IncomingCallService
import com.hangvidu.ringer.databinding.ActivityMainBinding
import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.net.HangViduUrlBuilder
import com.hangvidu.ringer.net.PushTokenApiResult
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private var delayedTestTimer: CountDownTimer? = null
    private var batteryStepSkipped = false
    private var hasRequestedNotificationOnce = false
    private var plannedSteps: List<OnboardingStep> = emptyList()
    private var currentStep: OnboardingStep = OnboardingStep.CONNECT
    private var transientFeedback: Pair<String, Boolean>? = null
    private var unusedAppPausingOn = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        renderScreen()
    }

    // Android's docs require startActivityForResult for this settings page; onResume refreshes the state.
    private val unusedAppSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.versionText.text = "v${BuildConfig.VERSION_NAME}"

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainScrollView) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        plannedSteps = OnboardingStepResolver.buildPlannedSteps(readPermissionSnapshot())

        setupListeners()
        observeState()
        renderScreen()
    }

    override fun onResume() {
        super.onResume()
        renderScreen()
        refreshUnusedAppPausing()

        // Discover connected status (promoting pending -> connected) or refresh token on reopen.
        val status = TokenSyncManager.state.value.status
        val isBusy = status == SyncStatus.STARTING_PAIRING ||
            status == SyncStatus.CHECKING_PAIRING ||
            status == SyncStatus.SYNCING

        if (!isBusy &&
            FirebaseConfig.isConfigured(this) &&
            TokenSyncManager.hasCredentials(this)
        ) {
            lifecycleScope.launch {
                TokenSyncManager.syncCurrentToken(applicationContext)
            }
        }
    }

    override fun onDestroy() {
        delayedTestTimer?.cancel()
        delayedTestTimer = null
        super.onDestroy()
    }

    private fun setupListeners() {
        binding.primaryActionButton.setOnClickListener { handlePrimaryAction() }
        binding.secondaryActionButton.setOnClickListener { handleSecondaryAction() }

        binding.footerTestRingButton.setOnClickListener { showTestRingtoneOptions() }
        binding.footerRefreshButton.setOnClickListener {
            transientFeedback = null
            lifecycleScope.launch {
                TokenSyncManager.syncCurrentToken(applicationContext)
            }
        }
        binding.footerDisconnectButton.setOnClickListener { confirmDisconnect() }
        binding.stopRingButton.setOnClickListener {
            cancelDelayedTest()
            IncomingCallService.stopRinging(applicationContext)
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    TokenSyncManager.state.collect {
                        renderScreen()
                    }
                }
                launch {
                    ActiveCallState.activeCall.collect { activeCall ->
                        binding.stopRingButton.visibility =
                            if (activeCall != null) View.VISIBLE else View.GONE
                    }
                }
            }
        }
    }

    private fun renderScreen() {
        val firebaseReady = FirebaseConfig.isConfigured(this)
        binding.firebaseMissingCard.visibility = if (firebaseReady) View.GONE else View.VISIBLE

        val syncState = TokenSyncManager.state.value
        val perms = readPermissionSnapshot()
        val isBusy = syncState.status == SyncStatus.STARTING_PAIRING ||
            syncState.status == SyncStatus.CHECKING_PAIRING ||
            syncState.status == SyncStatus.SYNCING

        if (!syncState.isConnected && plannedSteps.isEmpty()) {
            plannedSteps = OnboardingStepResolver.buildPlannedSteps(perms)
        }

        currentStep = OnboardingStepResolver.resolveCurrentStep(
            isConnected = syncState.isConnected,
            permissions = perms,
        )

        val stepProgress = OnboardingStepResolver.stepNumber(currentStep, plannedSteps)
        if (stepProgress != null) {
            binding.stepIndicatorText.visibility = View.VISIBLE
            binding.stepIndicatorText.text = "Step ${stepProgress.first} of ${stepProgress.second}"
        } else {
            binding.stepIndicatorText.visibility = View.GONE
        }

        when (currentStep) {
            OnboardingStep.NOTIFICATIONS -> {
                setBadge(R.drawable.ic_notifications, R.color.brand_primary)
                binding.stepTitleText.text = "Allow call alerts"
                binding.stepBodyText.text =
                    "Allow notifications so this phone can alert you when someone calls on HangVidU."
                binding.primaryActionButton.text = "Allow"
                binding.primaryActionButton.isEnabled = true
                binding.secondaryActionButton.visibility = View.GONE
                showFeedback(null)
            }

            OnboardingStep.FULL_SCREEN_INTENT -> {
                setBadge(R.drawable.ic_call, R.color.brand_primary)
                binding.stepTitleText.text = "Ring on lock screen"
                binding.stepBodyText.text =
                    "Turn on full-screen alerts on the next screen so incoming calls wake up your phone, then come back here."
                binding.primaryActionButton.text = "Turn On"
                binding.primaryActionButton.isEnabled = true
                binding.secondaryActionButton.visibility = View.GONE
                showFeedback(null)
            }

            OnboardingStep.BATTERY_OPTIMIZATION -> {
                setBadge(R.drawable.ic_battery_bolt, R.color.brand_primary)
                binding.stepTitleText.text = "Keep calls ringing on time"
                binding.stepBodyText.text =
                    "On the next popup, tap Allow. This uses almost no battery and prevents missed calls."
                binding.primaryActionButton.text = "Continue"
                binding.primaryActionButton.isEnabled = true
                binding.secondaryActionButton.visibility = View.VISIBLE
                binding.secondaryActionButton.text = "Skip for now"
                showFeedback(null)
            }

            OnboardingStep.CONNECT -> {
                setBadge(R.drawable.ic_call, R.color.brand_primary)
                binding.stepTitleText.text = "Connect to HangVidU"
                binding.stepBodyText.text =
                    "Tap below to open HangVidU, then tap Connect. Once HangVidU says Connected, you're all done!"
                binding.primaryActionButton.text = when (syncState.status) {
                    SyncStatus.STARTING_PAIRING -> "Opening HangVidU…"
                    SyncStatus.CHECKING_PAIRING -> "Checking connection…"
                    else -> "Connect to HangVidU"
                }
                binding.primaryActionButton.isEnabled = firebaseReady && !isBusy
                binding.secondaryActionButton.visibility = View.GONE
                renderUnpairedFeedback(syncState)
            }

            OnboardingStep.CONNECTED -> {
                renderConnectedState(syncState, perms, isBusy)
            }
        }

        val isConnected = currentStep == OnboardingStep.CONNECTED
        binding.footerTestRingButton.visibility = if (isConnected) View.GONE else View.VISIBLE
        binding.footerRefreshButton.visibility =
            if (isConnected && syncState.status == SyncStatus.ERROR) View.VISIBLE else View.GONE
        binding.footerDisconnectButton.visibility = if (isConnected) View.VISIBLE else View.GONE
        binding.footerDisconnectButton.isEnabled = !isBusy
        binding.footerRefreshButton.isEnabled = firebaseReady && !isBusy
    }

    private fun renderUnpairedFeedback(syncState: TokenSyncState) {
        when {
            syncState.status == SyncStatus.STARTING_PAIRING -> {
                showFeedback("Opening HangVidU…", isError = false)
            }

            syncState.status == SyncStatus.CHECKING_PAIRING -> {
                showFeedback("Checking connection…", isError = false)
            }

            !syncState.errorMessage.isNullOrBlank() -> {
                showFeedback(syncState.errorMessage, isError = true)
            }

            transientFeedback != null -> {
                val (msg, isErr) = transientFeedback!!
                showFeedback(msg, isError = isErr)
            }

            else -> showFeedback(null)
        }
    }

    private fun renderConnectedState(
        syncState: TokenSyncState,
        perms: PermissionSnapshot,
        isBusy: Boolean,
    ) {
        val missingRequiredPerm = !perms.notificationsGranted || !perms.fullScreenIntentGranted
        val accountLabel = syncState.accountLabel?.trim().orEmpty()

        if (missingRequiredPerm) {
            setBadge(R.drawable.ic_notifications, R.color.brand_primary)
        } else {
            setBadge(R.drawable.ic_check_circle, R.color.call_answer_green)
        }

        binding.stepTitleText.text = if (accountLabel.isNotEmpty()) {
            "Connected as $accountLabel"
        } else {
            "Connected to HangVidU"
        }

        binding.stepBodyText.text = when {
            !perms.notificationsGranted ->
                "Notifications are turned off. Allow notifications so this phone can ring for incoming calls."

            !perms.fullScreenIntentGranted ->
                "Lock-screen alerts are turned off. Turn them on so incoming calls wake up your phone."

            unusedAppPausingOn ->
                "All set! This phone will ring when someone calls you on HangVidU.\n\n" +
                    "Optional: if nobody calls for a few months, Android may pause this app. " +
                    "To keep it ringing, tap below and turn off \"${unusedAppPausingSwitchLabel()}\"."

            else ->
                "All set! This phone will ring when someone calls you on HangVidU."
        }

        binding.primaryActionButton.isEnabled = true
        when {
            missingRequiredPerm -> {
                binding.primaryActionButton.text = if (!perms.notificationsGranted) {
                    "Allow notifications"
                } else {
                    "Turn on lock-screen alerts"
                }
                binding.secondaryActionButton.visibility = View.VISIBLE
                binding.secondaryActionButton.text = "Test ringtone"
            }

            unusedAppPausingOn -> {
                binding.primaryActionButton.text = "Test Ringtone"
                binding.secondaryActionButton.visibility = View.VISIBLE
                binding.secondaryActionButton.text = "Keep ringing after quiet months"
            }

            else -> {
                binding.primaryActionButton.text = "Test Ringtone"
                binding.secondaryActionButton.visibility = View.GONE
            }
        }

        when {
            isBusy -> showFeedback("Checking connection…", isError = false)
            syncState.status == SyncStatus.ERROR ->
                showFeedback(syncState.errorMessage ?: "Connection check failed.", isError = true)
            else -> showFeedback(null)
        }
    }

    private fun setBadge(iconRes: Int, colorRes: Int) {
        binding.stepIconView.setImageResource(iconRes)
        binding.stepIconBadge.setCardBackgroundColor(ContextCompat.getColor(this, colorRes))
    }

    private fun showFeedback(message: String?, isError: Boolean = false) {
        if (message.isNullOrBlank()) {
            binding.feedbackText.visibility = View.GONE
            return
        }
        binding.feedbackText.visibility = View.VISIBLE
        binding.feedbackText.text = message
        val colorRes = if (isError) R.color.status_error_fg else R.color.brand_primary
        binding.feedbackText.setTextColor(ContextCompat.getColor(this, colorRes))
    }

    private fun handlePrimaryAction() {
        transientFeedback = null
        when (currentStep) {
            OnboardingStep.NOTIFICATIONS -> requestOrOpenNotificationSettings()
            OnboardingStep.FULL_SCREEN_INTENT -> openFullScreenIntentSettings()
            OnboardingStep.BATTERY_OPTIMIZATION -> requestBatteryOptimizationExemption()
            OnboardingStep.CONNECT -> startOneWayPairing()
            OnboardingStep.CONNECTED -> {
                val perms = readPermissionSnapshot()
                when {
                    !perms.notificationsGranted -> requestOrOpenNotificationSettings()
                    !perms.fullScreenIntentGranted -> openFullScreenIntentSettings()
                    else -> showTestRingtoneOptions()
                }
            }
        }
    }

    private fun handleSecondaryAction() {
        when (currentStep) {
            OnboardingStep.BATTERY_OPTIMIZATION -> {
                batteryStepSkipped = true
                renderScreen()
            }

            OnboardingStep.CONNECTED -> {
                val perms = readPermissionSnapshot()
                val missingRequiredPerm = !perms.notificationsGranted || !perms.fullScreenIntentGranted
                if (!missingRequiredPerm && unusedAppPausingOn) {
                    openUnusedAppPausingSettings()
                } else {
                    showTestRingtoneOptions()
                }
            }

            else -> Unit
        }
    }

    // On Android 12+, Android pauses apps unused for months and a paused app gets no call pushes.
    // On Android 11 and older it only removes runtime permissions, which the Ringer has none of there.
    private fun refreshUnusedAppPausing() {
        val status = PackageManagerCompat.getUnusedAppRestrictionsStatus(this)
        status.addListener(
            {
                val isOn = runCatching { status.get() }.getOrNull() ==
                    UnusedAppRestrictionsConstants.API_31
                if (isOn != unusedAppPausingOn) {
                    unusedAppPausingOn = isOn
                    renderScreen()
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    private fun openUnusedAppPausingSettings() {
        try {
            unusedAppSettingsLauncher.launch(
                IntentCompat.createManageUnusedAppRestrictionsIntent(this, packageName),
            )
        } catch (e: ActivityNotFoundException) {
            showFeedback("Could not open settings on this phone.", isError = true)
        }
    }

    private fun unusedAppPausingSwitchLabel(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            "Pause app activity if unused"
        } else {
            "Remove permissions and free up space"
        }

    private fun startOneWayPairing() {
        transientFeedback = null
        lifecycleScope.launch {
            when (val result = TokenSyncManager.startPairing(applicationContext)) {
                is PushTokenApiResult.StartPairingSuccess -> {
                    val pairUrl = HangViduUrlBuilder.buildPairRingerUrl(result.sessionId)
                    val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(pairUrl))
                    try {
                        startActivity(viewIntent)
                    } catch (_: ActivityNotFoundException) {
                        transientFeedback = "No browser found to open hangvidu.com." to true
                        renderScreen()
                    }
                }

                is PushTokenApiResult.Error -> {
                    transientFeedback = result.message to true
                    renderScreen()
                }

                else -> Unit
            }
        }
    }

    private fun confirmDisconnect() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Disconnect this phone?")
            .setMessage("This phone will stop ringing for HangVidU calls until you connect it again.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Disconnect") { _, _ -> disconnectPhone() }
            .show()
    }

    private fun disconnectPhone() {
        binding.footerDisconnectButton.isEnabled = false
        lifecycleScope.launch {
            val warning = TokenSyncManager.disconnect(applicationContext)
            plannedSteps = OnboardingStepResolver.buildPlannedSteps(readPermissionSnapshot())
            transientFeedback = if (warning != null) {
                warning to true
            } else {
                "Disconnected. Tap Connect to HangVidU anytime to reconnect." to false
            }
            renderScreen()
        }
    }

    private fun readPermissionSnapshot(): PermissionSnapshot {
        val notificationManager = getSystemService(NotificationManager::class.java)
        val fullScreenGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager?.canUseFullScreenIntent() == true
        } else {
            true
        }
        val powerManager = getSystemService(PowerManager::class.java)
        val batteryIgnored = powerManager?.isIgnoringBatteryOptimizations(packageName) == true

        return PermissionSnapshot(
            notificationsGranted = isNotificationPermissionGranted(),
            fullScreenIntentGranted = fullScreenGranted,
            batteryOptimizationIgnored = batteryIgnored,
            batteryStepSkipped = batteryStepSkipped,
        )
    }

    private fun isNotificationPermissionGranted(): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(this).areNotificationsEnabled()
    }

    private fun requestOrOpenNotificationSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED &&
            !hasRequestedNotificationOnce
        ) {
            hasRequestedNotificationOnce = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        startActivity(intent)
    }

    private fun openFullScreenIntentSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.fromParts("package", packageName, null)
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
            )
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun showTestRingtoneOptions() {
        if (delayedTestTimer != null) {
            cancelDelayedTest()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Test ringtone")
            .setItems(arrayOf("Ring right now", "Ring in 5 seconds (lock phone to test)")) { _, which ->
                if (which == 0) {
                    triggerLocalTestCall(launchActivityNow = true)
                } else {
                    startDelayedTestCountdown()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startDelayedTestCountdown() {
        cancelDelayedTest()
        binding.testRingStatusText.visibility = View.VISIBLE
        binding.footerTestRingButton.text = "Cancel 5s test"

        delayedTestTimer = object : CountDownTimer(5_000L, 1_000L) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = ((millisUntilFinished + 999L) / 1_000L).coerceAtLeast(1L)
                binding.testRingStatusText.text =
                    "Ringing in ${seconds}s — lock your screen now…"
            }

            override fun onFinish() {
                delayedTestTimer = null
                binding.footerTestRingButton.text = "Test ringtone"
                binding.testRingStatusText.visibility = View.GONE
                triggerLocalTestCall(launchActivityNow = false)
            }
        }.start()
    }

    private fun cancelDelayedTest() {
        delayedTestTimer?.cancel()
        delayedTestTimer = null
        binding.footerTestRingButton.text = "Test ringtone"
        binding.testRingStatusText.visibility = View.GONE
    }

    private fun triggerLocalTestCall(launchActivityNow: Boolean) {
        try {
            IncomingCallService.startRinging(
                context = applicationContext,
                payload = CallPayload.testCall(),
                launchActivityNow = launchActivityNow,
            )
        } catch (e: Exception) {
            binding.testRingStatusText.visibility = View.VISIBLE
            binding.testRingStatusText.text =
                "Could not start ringtone: ${e.message}."
        }
    }
}
