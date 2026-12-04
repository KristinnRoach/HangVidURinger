package com.hangvidu.ringer.call

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hangvidu.ringer.databinding.ActivityIncomingCallBinding
import com.hangvidu.ringer.model.CallPayload
import com.hangvidu.ringer.model.CallPayloadIntent
import com.hangvidu.ringer.net.HangViduUrlBuilder
import kotlinx.coroutines.launch

class IncomingCallActivity : AppCompatActivity() {
    private lateinit var binding: ActivityIncomingCallBinding
    private var callPayload: CallPayload? = null
    private var hasHandledAction = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindow()
        // The call screen is always dark, so keep system bar icons light even in light mode.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        binding = ActivityIncomingCallBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        handleIntent(intent)
        if (isFinishing) return

        binding.answerButton.setOnClickListener { answerCall() }
        binding.declineButton.setOnClickListener { declineCall() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ActiveCallState.activeCall.collect { active ->
                    if (active != null) {
                        callPayload = active
                        renderPayload(active)
                    } else if (!hasHandledAction) {
                        finish()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val autoAnswer = intent?.getBooleanExtra(EXTRA_AUTO_ANSWER, false) == true
        val payload = CallPayloadIntent.readFromIntent(intent) ?: ActiveCallState.activeCall.value
        if (payload == null) {
            finish()
            return
        }

        if (!autoAnswer && ActiveCallState.activeCall.value == null) {
            finish()
            return
        }

        callPayload = payload
        renderPayload(payload)

        if (autoAnswer) {
            answerCall()
        }
    }

    private fun renderPayload(payload: CallPayload) {
        binding.callerNameText.text = payload.displayCallerName
        binding.callSubtitleText.text = payload.notificationBody
    }

    private fun answerCall() {
        if (hasHandledAction) return
        hasHandledAction = true

        val payload = callPayload
        IncomingCallService.stopRinging(applicationContext)

        if (payload == null) {
            finish()
            return
        }

        // A test call has no real HangVidU call to open.
        if (payload.isTestCall) {
            Toast.makeText(this, "Test call works. Real calls open in HangVidU.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val acceptUrl = HangViduUrlBuilder.buildAcceptCallUrl(payload)
        val keyguardManager = getSystemService(KeyguardManager::class.java)

        if (keyguardManager != null && keyguardManager.isKeyguardLocked) {
            keyguardManager.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        openHangViduUrl(acceptUrl)
                        finish()
                    }

                    override fun onDismissCancelled() {
                        finish()
                    }

                    override fun onDismissError() {
                        openHangViduUrl(acceptUrl)
                        finish()
                    }
                },
            )
        } else {
            openHangViduUrl(acceptUrl)
            finish()
        }
    }

    private fun declineCall() {
        if (hasHandledAction) return
        hasHandledAction = true
        CallActionReceiver.declineCall(this)
        finish()
    }

    private fun openHangViduUrl(url: String) {
        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(viewIntent)
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "No browser/PWA available to open $url", e)
            Toast.makeText(this, "No browser installed to open HangVidU.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        private const val TAG = "IncomingCallActivity"
        const val EXTRA_AUTO_ANSWER = "com.hangvidu.ringer.extra.AUTO_ANSWER"

        fun createIntent(
            context: Context,
            payload: CallPayload,
            autoAnswer: Boolean,
        ): Intent {
            val intent = Intent(context, IncomingCallActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(EXTRA_AUTO_ANSWER, autoAnswer)
            }
            return CallPayloadIntent.writeToIntent(intent, payload)
        }
    }
}
