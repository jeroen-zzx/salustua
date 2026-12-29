package io.github.jeroenzzx.salustua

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

    fun say(text: String) {
        if (closed) return
        if (ready) {
            speech?.speak(text, TextToSpeech.QUEUE_ADD, null, "salustua")
            return
        }
        waiting += text
        if (speech == null) speech = TextToSpeech(context, ::started)
    }

    private fun started(status: Int) {
        if (status != TextToSpeech.SUCCESS) return Recorder.log("No voice: $status")
        if (closed) return
        speech?.language = Locale.getDefault()
        speech?.setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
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
        speech = null
    }
}
