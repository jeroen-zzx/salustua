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
    private var count = 0
    private val texts = HashMap<String?, String>()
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

    /** With [now] it takes the place of what was still to be said. */
    fun say(text: String, now: Boolean = false) {
        if (closed) return
        if (ready) return speak(text, now)
        if (now) waiting.clear()
        waiting += text
        if (speech == null) speech = TextToSpeech(context, ::started)
    }

    private fun speak(text: String, now: Boolean = false, again: Boolean = false) {
        if (closed) return
        // Music gets quieter for as long as it takes.
        audio.requestAudioFocus(focus)
        saying++
        Recorder.log("Says: $text")
        val id = (if (again) "again-" else "") + count++
        texts[id] = text
        if (speech?.speak(text, if (now) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) failed(id, "refused")
    }

    private fun finished(id: String?) {
        texts.remove(id)
        said()
    }

    /** Tries once more, with a voice that lives on the phone itself, since others need a connection. */
    private fun failed(id: String?, why: String) {
        val text = texts.remove(id)
        Recorder.log("Not said ($why, ${speech?.voice?.name}): $text")
        if (text != null && id?.startsWith("again-") == false) {
            useOwnVoice()
            speak(text, again = true)
        }
        said()
    }

    private fun useOwnVoice() {
        val language = Locale.getDefault().language
        val own = try {
            speech?.voices.orEmpty().filter {
                it.locale.language == language && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }.maxByOrNull { it.quality }
        } catch (e: Exception) {
            Recorder.log("Voices: $e")
            null
        }
        if (own != null) speech?.voice = own
    }

    private fun started(status: Int) {
        if (status != TextToSpeech.SUCCESS) return Recorder.log("No voice: $status")
        if (closed) return
        speech?.language = Locale.getDefault()
        if (speech?.voice?.isNetworkConnectionRequired == true) useOwnVoice()
        Recorder.log("Voice: ${speech?.voice?.name}")
        speech?.setAudioAttributes(sound)
        speech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit

            override fun onDone(id: String?) {
                main.post { finished(id) }
            }

            @Deprecated("Still asked for by the class")
            override fun onError(id: String?) {
                main.post { failed(id, "error") }
            }

            override fun onError(id: String?, code: Int) {
                main.post { failed(id, "error $code") }
            }

            override fun onStop(id: String?, interrupted: Boolean) {
                main.post { finished(id) }
            }
        })
        ready = true
        waiting.forEach { speak(it) }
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
