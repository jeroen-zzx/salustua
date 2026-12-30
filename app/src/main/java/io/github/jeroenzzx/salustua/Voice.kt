package io.github.jeroenzzx.salustua

import android.speech.tts.UtteranceProgressListener
import android.os.Looper
import android.os.Handler
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.content.Context
import android.media.AudioAttributes
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Speaks through the voice of the phone, which only starts when there is something to say. */
class Voice(private val context: Context) {
    private var speech: TextToSpeech? = null
    private var ready = false
    private var closed = false
    private val waiting = mutableListOf<String>()

    private var saying = 0
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(sound)
        .setOnAudioFocusChangeListener { }.build()

    private fun said() {
        saying = (saying - 1).coerceAtLeast(0)
        if (saying == 0) audio.abandonAudioFocusRequest(focus)
    }

    fun say(text: String) {
        if (closed) return
        if (ready) {
            // Music gets quieter for as long as it takes.
            audio.requestAudioFocus(focus)
            saying++
            Recorder.log("Says: $text")
            if (speech?.speak(text, TextToSpeech.QUEUE_ADD, null, "salustua") != TextToSpeech.SUCCESS) said()
            return
        }
        waiting += text
        if (speech == null) speech = TextToSpeech(context, ::started)
    }

    private fun started(status: Int) {
        if (status != TextToSpeech.SUCCESS) return Recorder.log("No voice: $status")
        if (closed) return
        speech?.language = Locale.getDefault()
        speech?.setAudioAttributes(sound)
        speech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit

            override fun onDone(id: String?) {
                main.post(::said)
            }

            @Deprecated("Still asked for by the class")
            override fun onError(id: String?) {
                main.post(::said)
            }

            override fun onStop(id: String?, interrupted: Boolean) {
                main.post(::said)
            }
        })
        ready = true
        waiting.forEach(::say)
        waiting.clear()
    }

    /** Two short pulses, as of an alarm, because others are held back while the screen is off. */
    fun buzz() = context.getSystemService(Vibrator::class.java).vibrate(
        VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1),
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
    )

    fun close() {
        closed = true
        speech?.shutdown()
        audio.abandonAudioFocusRequest(focus)
        speech = null
    }
}
