package dev.jtrack.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import dev.jtrack.app.pipeline.GameSounds
import dev.jtrack.core.game.toneFrequencyHz
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * The game's sounds, made as short sine tones (no sound files): a hit's pitch rises with its score as on the web
 * (440 Hz at the edge to 880 Hz at the center), the Start countdown ticks, the last seconds beep
 * and the end of a round is a long beep. Each is played from a one-shot [AudioTrack].
 */
class Tones : GameSounds {
    private val main = Handler(Looper.getMainLooper())

    override fun hit(score: Int) = play(sine(toneFrequencyHz(score.toDouble()), HIT_SEC, HIT_VOLUME))

    override fun tick(final: Boolean) = play(sine(if (final) TICK_FINAL_HZ else TICK_HZ, TICK_SEC, TICK_VOLUME))

    override fun countdownBeep() = play(sine(BEEP_HZ, BEEP_SEC, BEEP_VOLUME))

    override fun end() = play(sine(BEEP_HZ, END_SEC, BEEP_VOLUME))

    private fun sine(
        hz: Double,
        sec: Double,
        volume: Double,
    ): ShortArray {
        val n = (SAMPLE_RATE * sec).toInt()
        return ShortArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val attack = min(1.0, t / ATTACK_SEC)
            val release = min(1.0, (sec - t) / RELEASE_SEC)
            (sin(2 * PI * hz * t) * volume * attack * release * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun play(samples: ShortArray) {
        val bytes = samples.size * 2
        val track =
            AudioTrack
                .Builder()
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                ).setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                ).setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        track.write(samples, 0, samples.size)
        track.play()
        main.postDelayed({ track.release() }, (samples.size * MS_PER_SEC / SAMPLE_RATE).toLong() + RELEASE_SLACK_MS)
    }

    private companion object {
        const val SAMPLE_RATE = 44100
        const val MS_PER_SEC = 1000L
        const val RELEASE_SLACK_MS = 200L
        const val ATTACK_SEC = 0.005
        const val RELEASE_SEC = 0.03
        const val HIT_SEC = 0.12
        const val HIT_VOLUME = 0.5
        const val TICK_SEC = 0.06
        const val TICK_HZ = 660.0
        const val TICK_FINAL_HZ = 1320.0
        const val TICK_VOLUME = 0.4
        const val BEEP_HZ = 1320.0
        const val BEEP_SEC = 0.9
        const val END_SEC = 1.8
        const val BEEP_VOLUME = 0.4
    }
}
