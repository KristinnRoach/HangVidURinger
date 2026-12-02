package com.hangvidu.ringer.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

class CallRinger(
    private val context: Context,
    private val onCallAudioStarted: () -> Unit = {},
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var fallbackRingtone: Ringtone? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var modeChangedListener: Any? = null
    private var isRinging = false
    private var ringingSessionId = 0
    private var externalInterruptFired = false

    private val ringtoneAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val legacyModePollRunnable = object : Runnable {
        override fun run() {
            if (!isRinging) return
            val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
            if (isActiveCallAudioMode(mode)) {
                Log.i(TAG, "Detected active call audio mode ($mode); stopping ringer")
                notifyCallAudioStarted()
                return
            }
            mainHandler.postDelayed(this, MODE_POLL_INTERVAL_MS)
        }
    }

    @Synchronized
    fun start() {
        ringingSessionId++
        externalInterruptFired = false
        if (isRinging) return
        isRinging = true

        startCallAudioModeMonitoring()

        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) {
            Log.i(TAG, "Device is in silent mode; skipping audio and vibration")
            return
        }

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            requestAudioFocus()
            startRingtoneAudio()
        }

        startVibration()
    }

    @Synchronized
    fun stop() {
        isRinging = false
        ringingSessionId++
        stopCallAudioModeMonitoring()

        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping MediaPlayer", e)
        } finally {
            mediaPlayer = null
        }

        try {
            fallbackRingtone?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping fallback Ringtone", e)
        } finally {
            fallbackRingtone = null
        }

        stopVibration()
        abandonAudioFocus()
    }

    private fun notifyCallAudioStarted() {
        val sessionId = synchronized(this) {
            if (!isRinging || externalInterruptFired) return
            externalInterruptFired = true
            ringingSessionId
        }
        val dispatch = {
            val stillCurrent = synchronized(this) { isRinging && ringingSessionId == sessionId }
            if (stillCurrent) {
                onCallAudioStarted()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatch()
        } else {
            mainHandler.post(dispatch)
        }
    }

    private fun startCallAudioModeMonitoring() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { mode ->
                if (isActiveCallAudioMode(mode)) {
                    Log.i(TAG, "Audio mode changed to active call ($mode); stopping ringer")
                    notifyCallAudioStarted()
                }
            }
            modeChangedListener = listener
            try {
                manager.addOnModeChangedListener(context.mainExecutor, listener)
            } catch (e: Exception) {
                Log.w(TAG, "Could not register OnModeChangedListener; falling back to poll", e)
                modeChangedListener = null
                mainHandler.postDelayed(legacyModePollRunnable, MODE_POLL_INTERVAL_MS)
            }
        } else {
            mainHandler.postDelayed(legacyModePollRunnable, MODE_POLL_INTERVAL_MS)
        }
    }

    private fun stopCallAudioModeMonitoring() {
        mainHandler.removeCallbacks(legacyModePollRunnable)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = modeChangedListener as? AudioManager.OnModeChangedListener
            if (listener != null) {
                try {
                    audioManager?.removeOnModeChangedListener(listener)
                } catch (e: Exception) {
                    Log.w(TAG, "Error removing OnModeChangedListener", e)
                }
            }
            modeChangedListener = null
        }
    }

    private fun isActiveCallAudioMode(mode: Int): Boolean {
        return mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_IN_CALL
    }

    private fun startRingtoneAudio() {
        val ringtoneUri = resolveRingtoneUri() ?: run {
            Log.w(TAG, "No default ringtone URI found")
            return
        }

        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(ringtoneAudioAttributes)
                setDataSource(context, ringtoneUri)
                isLooping = true
                prepare()
                start()
            }
            mediaPlayer = player
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer failed for $ringtoneUri; falling back to Ringtone API", e)
            try {
                val ringtone = RingtoneManager.getRingtone(context, ringtoneUri)?.apply {
                    audioAttributes = ringtoneAudioAttributes
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                    play()
                }
                fallbackRingtone = ringtone
            } catch (fallbackError: Exception) {
                Log.e(TAG, "Fallback Ringtone playback failed", fallbackError)
            }
        }
    }

    private fun resolveRingtoneUri(): Uri? {
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(ringtoneAudioAttributes)
            .setWillPauseWhenDucked(false)
            .build()
        audioFocusRequest = request
        manager.requestAudioFocus(request)
    }

    private fun abandonAudioFocus() {
        val request = audioFocusRequest ?: return
        audioManager?.abandonAudioFocusRequest(request)
        audioFocusRequest = null
    }

    @Suppress("DEPRECATION")
    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        val vibrator = getVibrator() ?: return
        if (!vibrator.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(VIBRATION_PATTERN_MS, 0)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_RINGTONE)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else {
                vibrator.vibrate(effect, ringtoneAudioAttributes)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start vibration", e)
        }
    }

    private fun stopVibration() {
        try {
            getVibrator()?.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop vibration", e)
        }
    }

    companion object {
        private const val TAG = "CallRinger"
        private const val MODE_POLL_INTERVAL_MS = 400L
        private val VIBRATION_PATTERN_MS = longArrayOf(0L, 800L, 600L)
    }
}
