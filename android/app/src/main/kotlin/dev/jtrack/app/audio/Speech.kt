package dev.jtrack.app.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import dev.jtrack.app.pipeline.GameSpeech
import java.util.Locale

/** Spoken cues through the device's TextToSpeech. Anything said before the engine is ready, or without one, is dropped. */
class Speech(
    context: Context,
) : GameSpeech {
    @Volatile private var ready = false
    private lateinit var tts: TextToSpeech

    init {
        tts =
            TextToSpeech(context.applicationContext) { status ->
                // The language can only be set once the engine is up; with no English voice the app stays silent.
                val lang = if (status == TextToSpeech.SUCCESS) tts.setLanguage(Locale.US) else TextToSpeech.ERROR
                ready = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED && lang != TextToSpeech.ERROR
            }
    }

    /** Says [text] now, cutting off what is still being said (a late "3" is worse than none). */
    override fun say(text: String) {
        if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
    }

    fun shutdown() {
        ready = false
        tts.stop()
        tts.shutdown()
    }
}
