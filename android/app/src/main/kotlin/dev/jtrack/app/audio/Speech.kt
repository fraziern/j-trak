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
    private val tts: TextToSpeech =
        TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
        }

    init {
        tts.language = Locale.US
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
