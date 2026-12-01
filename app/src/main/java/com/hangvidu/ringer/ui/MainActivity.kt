package com.hangvidu.ringer.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.firebase.auth.FirebaseAuth
import com.hangvidu.ringer.R
import com.hangvidu.ringer.auth.FirebaseConfig
import com.hangvidu.ringer.auth.GoogleSignInHelper
import com.hangvidu.ringer.auth.GoogleSignInResult
import com.hangvidu.ringer.auth.SyncStatus
import com.hangvidu.ringer.auth.TokenSyncManager
import com.hangvidu.ringer.auth.TokenSyncState
import com.hangvidu.ringer.call.ActiveCallState
import com.hangvidu.ringer.call.IncomingCallService
import com.hangvidu.ringer.databinding.ActivityMainBinding
import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.model.PushMessageType
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.DateFormat
import java.util.Date

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private var authStateListener: FirebaseAuth.AuthStateListener? = null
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
        refreshFirebaseAndAuthUi()
        refreshPermissionsChecklist()

        // Automatically sync FCM token on app start when already signed in.
        if (FirebaseConfig.isConfigured(this) &&
            FirebaseAuth.getInstance().currentUser != null &&
            !hasTriggeredInitialSync
        ) {
            hasTriggeredInitialSync = true
            lifecycleScope.launch {
                TokenSyncManager.syncCurrentToken(applicationContext)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (FirebaseConfig.isConfigured(this)) {
            val listener = FirebaseAuth.AuthStateListener {
                refreshFirebaseAndAuthUi()
            }
            authStateListener = listener
            FirebaseAuth.getInstance().addAuthStateListener(listener)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshFirebaseAndAuthUi()
        refreshPermissionsChecklist()
    }

    override fun onStop() {
        super.onStop()
        authStateListener?.let { listener ->
            if (FirebaseConfig.isConfigured(this)) {
                FirebaseAuth.getInstance().removeAuthStateListener(listener)
            }
        }
        authStateListener = null
    }

    override fun onDestroy() {
        delayedTestTimer?.cancel()
        delayedTestTimer = null
        super.onDestroy()
    }

    private fun setupListeners() {
        binding.emailSignInButton.setOnClickListener { signInWithEmail() }
        binding.googleSignInButton.setOnClickListener { signInWithGoogle() }
        binding.resyncTokenButton.setOnClickListener {
            showAuthFeedback(null)
            lifecycleScope.launch {
                TokenSyncManager.syncCurrentToken(applicationContext)
            }
        }
        binding.signOutButton.setOnClickListener { signOut() }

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
                        renderTokenSyncState(syncState)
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

    private fun refreshFirebaseAndAuthUi() {
        val firebaseReady = FirebaseConfig.isConfigured(this)
        binding.firebaseMissingCard.visibility = if (firebaseReady) View.GONE else View.VISIBLE

        if (!firebaseReady) {
            binding.signedOutContainer.visibility = View.VISIBLE
            binding.signedInContainer.visibility = View.GONE
            binding.emailSignInButton.isEnabled = false
            binding.googleSignInButton.isEnabled = false
            return
        }

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            binding.signedOutContainer.visibility = View.VISIBLE
            binding.signedInContainer.visibility = View.GONE
            binding.emailSignInButton.isEnabled = true
            binding.googleSignInButton.isEnabled = true
        } else {
            binding.signedOutContainer.visibility = View.GONE
            binding.signedInContainer.visibility = View.VISIBLE
            val label = user.email?.takeIf { it.isNotBlank() }
                ?: user.displayName?.takeIf { it.isNotBlank() }
                ?: user.uid
            binding.signedInAccountText.text = label
            renderTokenSyncState(TokenSyncManager.state.value)
        }
    }

    private fun renderTokenSyncState(state: TokenSyncState) {
        val tokenSuffix = state.fcmToken?.takeLast(8)?.let { " (…$it)" }.orEmpty()
        val timeText = if (state.lastSyncedAtMs > 0L) {
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(state.lastSyncedAtMs))
        } else {
            null
        }

        when (state.status) {
            SyncStatus.IDLE -> {
                binding.tokenSyncStatusText.text = "Push token not synced yet"
                binding.tokenSyncStatusText.setTextColor(
                    ContextCompat.getColor(this, R.color.status_warn_fg)
                )
            }

            SyncStatus.SYNCING -> {
                binding.tokenSyncStatusText.text = "Syncing FCM token with HangVidU…"
                binding.tokenSyncStatusText.setTextColor(
                    ContextCompat.getColor(this, R.color.brand_primary)
                )
            }

            SyncStatus.SYNCED -> {
                val syncedAt = timeText?.let { " at $it" }.orEmpty()
                binding.tokenSyncStatusText.text = "Registered for native calls$syncedAt$tokenSuffix"
                binding.tokenSyncStatusText.setTextColor(
                    ContextCompat.getColor(this, R.color.status_ok_fg)
                )
            }

            SyncStatus.ERROR -> {
                binding.tokenSyncStatusText.text =
                    "Sync error: ${state.errorMessage ?: "Unknown error"}"
                binding.tokenSyncStatusText.setTextColor(
                    ContextCompat.getColor(this, R.color.status_error_fg)
                )
            }
        }
        binding.resyncTokenButton.isEnabled = state.status != SyncStatus.SYNCING
    }

    private fun signInWithEmail() {
        val email = binding.emailInput.text?.toString()?.trim().orEmpty()
        val password = binding.passwordInput.text?.toString().orEmpty()
        if (email.isEmpty() || password.isEmpty()) {
            showAuthFeedback("Enter both email and password.", isError = true)
            return
        }

        setAuthButtonsEnabled(false)
        showAuthFeedback("Signing in…", isError = false)

        lifecycleScope.launch {
            try {
                FirebaseAuth.getInstance().signInWithEmailAndPassword(email, password).await()
                binding.passwordInput.text?.clear()
                showAuthFeedback(null)
                refreshFirebaseAndAuthUi()
                TokenSyncManager.syncCurrentToken(applicationContext)
            } catch (e: Exception) {
                showAuthFeedback(e.message ?: "Email sign-in failed.", isError = true)
                setAuthButtonsEnabled(true)
            }
        }
    }

    private fun signInWithGoogle() {
        setAuthButtonsEnabled(false)
        showAuthFeedback("Opening Google Sign-In…", isError = false)

        lifecycleScope.launch {
            when (val result = GoogleSignInHelper.signIn(this@MainActivity)) {
                GoogleSignInResult.Success -> {
                    showAuthFeedback(null)
                    refreshFirebaseAndAuthUi()
                    TokenSyncManager.syncCurrentToken(applicationContext)
                }

                GoogleSignInResult.Cancelled -> {
                    showAuthFeedback("Google Sign-In cancelled.", isError = false)
                    setAuthButtonsEnabled(true)
                }

                is GoogleSignInResult.Error -> {
                    showAuthFeedback(result.message, isError = true)
                    setAuthButtonsEnabled(true)
                }
            }
        }
    }

    private fun signOut() {
        binding.signOutButton.isEnabled = false
        binding.resyncTokenButton.isEnabled = false
        showAuthFeedback("Removing push token and signing out…", isError = false)

        lifecycleScope.launch {
            val warning = TokenSyncManager.signOutAndRemoveToken(applicationContext)
            binding.signOutButton.isEnabled = true
            binding.resyncTokenButton.isEnabled = true
            refreshFirebaseAndAuthUi()
            if (warning != null) {
                showAuthFeedback(warning, isError = true)
            } else {
                showAuthFeedback("Signed out and unregistered device.", isError = false)
            }
        }
    }

    private fun setAuthButtonsEnabled(enabled: Boolean) {
        binding.emailSignInButton.isEnabled = enabled
        binding.googleSignInButton.isEnabled = enabled
    }

    private fun showAuthFeedback(message: String?, isError: Boolean = false) {
        if (message.isNullOrBlank()) {
            binding.authFeedbackText.visibility = View.GONE
            return
        }
        binding.authFeedbackText.visibility = View.VISIBLE
        binding.authFeedbackText.text = message
        val colorRes = if (isError) R.color.status_error_fg else R.color.brand_primary
        binding.authFeedbackText.setTextColor(ContextCompat.getColor(this, colorRes))
    }

    private fun refreshPermissionsChecklist() {
        // 1. Notifications
        val notifGranted = isNotificationPermissionGranted()
        binding.notificationPermStatus.text = if (notifGranted) {
            "Granted"
        } else {
            "Required to show incoming and missed calls"
        }
        binding.notificationPermStatus.setTextColor(
            ContextCompat.getColor(this, if (notifGranted) R.color.status_ok_fg else R.color.status_warn_fg)
        )
        binding.notificationPermButton.text = if (notifGranted) "Settings" else "Grant"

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
            "Turn on so calls wake the lock screen"
        }
        binding.fullScreenPermStatus.setTextColor(
            ContextCompat.getColor(this, if (fullScreenGranted) R.color.status_ok_fg else R.color.status_warn_fg)
        )
        binding.fullScreenPermButton.text = if (fullScreenGranted) "Settings" else "Enable"

        // 3. Battery optimization exemption
        val powerManager = getSystemService(PowerManager::class.java)
        val batteryExempt = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
        binding.batteryPermStatus.text = if (batteryExempt) {
            "Unrestricted"
        } else {
            "Recommended so FCM rings immediately in Doze"
        }
        binding.batteryPermStatus.setTextColor(
            ContextCompat.getColor(this, if (batteryExempt) R.color.status_ok_fg else R.color.status_warn_fg)
        )
        binding.batteryPermButton.text = if (batteryExempt) "Settings" else "Allow"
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
                    "Ringing in ${seconds}s — lock your screen now to test lock-screen alerts…"
            }

            override fun onFinish() {
                delayedTestTimer = null
                binding.testRingDelayedButton.text = "Test in 5s (Lock phone to test lock screen)"
                binding.testRingStatusText.visibility = View.GONE
                triggerLocalTestCall(launchActivityNow = false)
            }
        }.start()
    }

    private fun cancelDelayedTest() {
        delayedTestTimer?.cancel()
        delayedTestTimer = null
        binding.testRingDelayedButton.text = "Test in 5s (Lock phone to test lock screen)"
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
                "Could not start ringer service: ${e.message}. Allow Notifications and Unrestricted Battery above."
        }
    }
}
