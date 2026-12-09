package com.recoveredfitness.app.recording

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Main-thread playback for the foreground service. Speech uses an installed offline English voice. */
internal class WorkoutCuePlayback(private val context: Context) : AutoCloseable {
    private val handler = Handler(Looper.getMainLooper())
    private var speech: TextToSpeech? = null
    private var ready = false
    private var tone: ToneGenerator? = null

    fun prepareSpeech() {
        if (speech != null) return
        speech = TextToSpeech(context) { result ->
            handler.post {
                val engine = speech ?: return@post
                val voices = if (result == TextToSpeech.SUCCESS) engine.voices.orEmpty() else emptySet()
                val voice = voices.filter { it.locale.language == Locale.ENGLISH.language && !it.isNetworkConnectionRequired }
                    .maxByOrNull { it.quality }
                ready = voice != null && engine.setVoice(voice) == TextToSpeech.SUCCESS
                if (!ready) RecordingStateCenter.postNotice("Spoken cues need an installed offline English voice. Tone cues are still available.")
            }
        }
    }

    fun play(message: String, spoken: Boolean) {
        if (spoken) prepareSpeech()
        val played = spoken && ready && speech?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "workout-cue") == TextToSpeech.SUCCESS
        if (!played) runCatching {
            val player = tone ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).also { tone = it }
            player.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
        }
        runCatching { context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    fun pause() { speech?.stop(); tone?.stopTone() }

    override fun close() {
        speech?.shutdown()
        speech = null
        ready = false
        tone?.release()
        tone = null
    }
}
