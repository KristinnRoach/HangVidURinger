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
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.hangvidu.ringer.R
import com.hangvidu.ringer.auth.FirebaseConfig
import com.hangvidu.ringer.auth.SyncStatus
import com.hangvidu.ringer.auth.TokenSyncManager
import com.hangvidu.ringer.auth.TokenSyncState
import com.hangvidu.ringer.call.ActiveCallState
import com.hangvidu.ringer.call.IncomingCallService
import com.hangvidu.ringer.databinding.ActivityMainBinding
import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.model.PushMessageType
import com.hangvidu.ringer.net.HangViduUrlBuilder
import com.hangvidu.ringer.net.PairingDeepLinkParser
import com.hangvidu.ringer.net.PushTokenApiResult
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private var delayedTestTimer: CountDownTimer? = null
    private var hasTriggeredInitialSync = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        refreshPermissionsChecklist()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainScrollView) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setupListeners()
        observeState()
        refreshFirebaseBanner()
        refreshPermissionsChecklist()

        val handledDeepLink = handlePairingIntentIfPresent(intent)

        // Automatically sync FCM token on app start when already paired (unless a new pairing link is running).
        if (!handledDeepLink &&
            FirebaseConfig.isConfigured(this) &&
            TokenSyncManager.isPaired(this) &&
            !hasTriggeredInitialSync
        ) {
            hasTriggeredInitialSync = true
            lifecycleScope.launch {
                TokenSyncManager.syncCurrentToken(applicationContext)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePairingIntentIfPresent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshFirebaseBanner()
        refreshPermissionsChecklist()
    }

    override fun onDestroy() {
        delayedTestTimer?.cancel()
        delayedTestTimer = null
        super.onDestroy()
    }

    private fun setupListeners() {
        binding.connectButton.setOnClickListener { openHangViduPairingPage() }
        binding.pasteCodeButton.setOnClickListener { showPastePairingCodeDialog() }
        binding.resyncTokenButton.setOnClickListener {
            showPairingFeedback(null)
            lifecycleScope.launch {
                TokenSyncManager.syncCurrentToken(applicationContext)
            }
        }
        binding.disconnectButton.setOnClickListener { disconnectPhone() }

        binding.notificationPermButton.setOnClickListener { requestOrOpenNotificationSettings() }
        binding.fullScreenPermButton.setOnClickListener { openFullScreenIntentSettings() }
        binding.batteryPermButton.setOnClickListener { requestBatteryOptimizationExemption() }

        binding.testRingNowButton.setOnClickListener {
            cancelDelayedTest()
            triggerLocalTestCall(launchActivityNow = true)
        }
        binding.testRingDelayedButton.setOnClickListener {
            if (delayedTestTimer != null) {
                cancelDelayedTest()
            } else {
                startDelayedTestCountdown()
            }
        }
        binding.stopRingButton.setOnClickListener {
            cancelDelayedTest()
            IncomingCallService.stopRinging(applicationContext)
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    TokenSyncManager.state.collect { syncState ->
                        renderConnectionState(syncState)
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

    private fun refreshFirebaseBanner() {
        val firebaseReady = FirebaseConfig.isConfigured(this)
        binding.firebaseMissingCard.visibility = if (firebaseReady) View.GONE else View.VISIBLE
        if (!firebaseReady) {
            binding.connectButton.isEnabled = false
            binding.pasteCodeButton.isEnabled = false
        } else {
            val status = TokenSyncManager.state.value.status
            val busy = status == SyncStatus.PAIRING || status == SyncStatus.SYNCING
            binding.connectButton.isEnabled = !busy
            binding.pasteCodeButton.isEnabled = !busy
        }
    }

    private fun renderConnectionState(state: TokenSyncState) {
        val firebaseReady = FirebaseConfig.isConfigured(this)
        val isBusy = state.status == SyncStatus.PAIRING || state.status == SyncStatus.SYNCING

        if (!state.isPaired) {
            binding.unpairedContainer.visibility = View.VISIBLE
            binding.pairedContainer.visibility = View.GONE
            binding.connectButton.isEnabled = firebaseReady && !isBusy
            binding.pasteCodeButton.isEnabled = firebaseReady && !isBusy

            when {
                state.status == SyncStatus.PAIRING -> {
                    showPairingFeedback("Connecting this phone to HangVidU…", isError = false)
                }

                !state.errorMessage.isNullOrBlank() -> {
                    showPairingFeedback(state.errorMessage, isError = true)
                }

                else -> {
                    showPairingFeedback(null)
                }
            }
            return
        }

        binding.unpairedContainer.visibility = View.GONE
        binding.pairedContainer.visibility = View.VISIBLE
        binding.resyncTokenButton.isEnabled = firebaseReady && !isBusy
        binding.disconnectButton.isEnabled = !isBusy

        val accountLabel = state.accountLabel?.trim().orEmpty()
        binding.connectedAccountText.text = if (accountLabel.isNotEmpty()) {
            "Connected as $accountLabel"
        } else {
            "Connected to HangVidU"
        }

        val timeText = if (state.lastSyncedAtMs > 0L) {
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(state.lastSyncedAtMs))
        } else {
            null
        }

        when (state.status) {
            SyncStatus.PAIRING, SyncStatus.SYNCING -> {
                binding.connectionStatusText.text = "Checking connection…"
                binding.connectionStatusText.setTextColor(
                    ContextCompat.getColor(this, R.color.brand_primary)
                )
                showPairingFeedback(null)
            }

            SyncStatus.CONNECTED -> {
                val syncedSuffix = timeText?.let { " (checked $it)" }.orEmpty()
                binding.connectionStatusText.text = "Ready for incoming calls$syncedSuffix"
                binding.connectionStatusText.setTextColor(
                    ContextCompat.getColor(this, R.color.status_ok_fg)
                )
                showPairingFeedback(null)
            }

            SyncStatus.ERROR -> {
                binding.connectionStatusText.text =
                    "Connection check failed: ${state.errorMessage ?: "Try Refresh Connection"}"
                binding.connectionStatusText.setTextColor(
                    ContextCompat.getColor(this, R.color.status_error_fg)
                )
                showPairingFeedback(null)
            }

            SyncStatus.UNPAIRED -> Unit
        }
    }

    private fun openHangViduPairingPage() {
        showPairingFeedback(null)
        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(HangViduUrlBuilder.PAIR_RINGER_URL))
        try {
            startActivity(viewIntent)
        } catch (_: ActivityNotFoundException) {
            showPairingFeedback("No browser found to open hangvidu.com.", isError = true)
        }
    }

    private fun showPastePairingCodeDialog() {
        val input = EditText(this).apply {
            hint = "Paste code from HangVidU"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            isSingleLine = true
        }
        val horizontalMargin = (20 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(this).apply {
            setPadding(horizontalMargin, horizontalMargin / 2, horizontalMargin, 0)
            addView(input)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Paste pairing code")
            .setMessage("Copy the code shown in HangVidU and paste it here.")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Connect") { _, _ ->
                val normalized = PairingDeepLinkParser.normalizePastedInput(input.text?.toString())
                if (normalized.isNullOrBlank()) {
                    showPairingFeedback("Please enter the pairing code from HangVidU.", isError = true)
                } else {
                    submitPairingCode(normalized)
                }
            }
            .show()
    }

    private fun handlePairingIntentIfPresent(intent: Intent?): Boolean {
        val rawUri = intent?.dataString ?: return false
        val code = PairingDeepLinkParser.extractCodeFromDeepLink(rawUri) ?: return false
        // Clear data so screen rotation or activity recreation never re-submits a one-time code.
        intent.data = null
        submitPairingCode(code)
        return true
    }

    private fun submitPairingCode(code: String) {
        hasTriggeredInitialSync = true
        lifecycleScope.launch {
            when (val result = TokenSyncManager.completePairing(applicationContext, code)) {
                is PushTokenApiResult.PairingSuccess -> {
                    val label = result.accountLabel?.takeIf { it.isNotBlank() }
                    val msg = if (label != null) {
                        "Connected as $label!"
                    } else {
                        "Connected to HangVidU!"
                    }
                    showPairingFeedback(msg, isError = false)
                }

                is PushTokenApiResult.Error -> {
                    showPairingFeedback(result.message, isError = true)
                }

                else -> Unit
            }
        }
    }

    private fun disconnectPhone() {
        binding.disconnectButton.isEnabled = false
        binding.resyncTokenButton.isEnabled = false
        showPairingFeedback("Disconnecting…", isError = false)

        lifecycleScope.launch {
            val warning = TokenSyncManager.disconnect(applicationContext)
            if (warning != null) {
                showPairingFeedback(warning, isError = true)
            } else {
                showPairingFeedback("Disconnected. Tap Connect to HangVidU anytime to reconnect.", isError = false)
            }
        }
    }

    private fun showPairingFeedback(message: String?, isError: Boolean = false) {
        if (message.isNullOrBlank()) {
            binding.pairingFeedbackText.visibility = View.GONE
            return
        }
        binding.pairingFeedbackText.visibility = View.VISIBLE
        binding.pairingFeedbackText.text = message
        val colorRes = if (isError) R.color.status_error_fg else R.color.brand_primary
        binding.pairingFeedbackText.setTextColor(ContextCompat.getColor(this, colorRes))
    }

    private fun refreshPermissionsChecklist() {
        // 1. Notifications
        val notifGranted = isNotificationPermissionGranted()
        binding.notificationPermStatus.text = if (notifGranted) {
            "Allowed"
        } else {
            "Needed to show incoming calls"
        }
        binding.notificationPermStatus.setTextColor(
            ContextCompat.getColor(this, if (notifGranted) R.color.status_ok_fg else R.color.status_warn_fg)
        )
        binding.notificationPermButton.text = if (notifGranted) "Done" else "Allow"

        // 2. Full-screen intent (Android 14+)
        val notificationManager = getSystemService(NotificationManager::class.java)
        val fullScreenGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager?.canUseFullScreenIntent() == true
        } else {
            true
        }
        binding.fullScreenPermStatus.text = if (fullScreenGranted) {
            "Allowed"
        } else {
            "Turn on so calls wake up your phone"
        }
        binding.fullScreenPermStatus.setTextColor(
            ContextCompat.getColor(this, if (fullScreenGranted) R.color.status_ok_fg else R.color.status_warn_fg)
        )
        binding.fullScreenPermButton.text = if (fullScreenGranted) "Done" else "Turn On"

        // 3. Battery optimization exemption
        val powerManager = getSystemService(PowerManager::class.java)
        val batteryExempt = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
        binding.batteryPermStatus.text = if (batteryExempt) {
            "Allowed"
        } else {
            "Recommended so calls ring right away"
        }
        binding.batteryPermStatus.setTextColor(
            ContextCompat.getColor(this, if (batteryExempt) R.color.status_ok_fg else R.color.status_warn_fg)
        )
        binding.batteryPermButton.text = if (batteryExempt) "Done" else "Allow"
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
            ) != PackageManager.PERMISSION_GRANTED
        ) {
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
        val powerManager = getSystemService(PowerManager::class.java)
        val isExempt = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
        val intent = if (!isExempt) {
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
        } else {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun startDelayedTestCountdown() {
        cancelDelayedTest()
        binding.testRingStatusText.visibility = View.VISIBLE
        binding.testRingDelayedButton.text = "Cancel 5s Test"

        delayedTestTimer = object : CountDownTimer(5_000L, 1_000L) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = ((millisUntilFinished + 999L) / 1_000L).coerceAtLeast(1L)
                binding.testRingStatusText.text =
                    "Ringing in ${seconds}s — lock your screen now…"
            }

            override fun onFinish() {
                delayedTestTimer = null
                binding.testRingDelayedButton.text = "Test on Lock Screen (5s delay)"
                binding.testRingStatusText.visibility = View.GONE
                triggerLocalTestCall(launchActivityNow = false)
            }
        }.start()
    }

    private fun cancelDelayedTest() {
        delayedTestTimer?.cancel()
        delayedTestTimer = null
        binding.testRingDelayedButton.text = "Test on Lock Screen (5s delay)"
        binding.testRingStatusText.visibility = View.GONE
    }

    private fun triggerLocalTestCall(launchActivityNow: Boolean) {
        val samplePayload = CallPayload(
            type = PushMessageType.INCOMING_CALL,
            title = "Incoming call from HangVidU Test",
            body = "Tap to answer",
            roomId = "test-room-123",
            callInviteId = "test-invite-456",
            joinRoomId = "test-room-123",
            callerId = "test-caller",
            callerName = "HangVidU Test",
            targetUserId = "",
            notificationId = "local-test-${System.currentTimeMillis()}",
            timestamp = System.currentTimeMillis().toString(),
        )
        try {
            IncomingCallService.startRinging(
                context = applicationContext,
                payload = samplePayload,
                launchActivityNow = launchActivityNow,
            )
        } catch (e: Exception) {
            binding.testRingStatusText.visibility = View.VISIBLE
            binding.testRingStatusText.text =
                "Could not start ringtone: ${e.message}. Allow Notifications and Background Battery above."
        }
    }
}
