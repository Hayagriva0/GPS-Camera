package com.example.ui.camera

import android.content.Context
import android.media.AudioManager
import android.media.MediaActionSound
import android.media.ToneGenerator
import android.util.Log

private const val TAG = "ShutterFeedbackPlayer"

/**
 * Plays subtle native camera shutter audio feedback without requiring extra permissions.
 * Respects device Silent/Vibrate ringer mode and releases resources cleanly on dispose.
 */
class ShutterFeedbackPlayer(context: Context) {

    private val audioManager = context.applicationContext
        .getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val mediaActionSound: MediaActionSound? = runCatching {
        MediaActionSound().apply {
            load(MediaActionSound.SHUTTER_CLICK)
        }
    }.onFailure {
        Log.w(TAG, "MediaActionSound unavailable; will use subtle fallback tone", it)
    }.getOrNull()

    fun playShutterClick() {
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            return
        }

        val playedNative = mediaActionSound?.let { sound ->
            runCatching {
                sound.play(MediaActionSound.SHUTTER_CLICK)
                true
            }.getOrDefault(false)
        } ?: false

        if (!playedNative) {
            runCatching {
                val tone = ToneGenerator(AudioManager.STREAM_SYSTEM, 28)
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 28)
                tone.release()
            }
        }
    }

    fun release() {
        runCatching { mediaActionSound?.release() }
    }
}
