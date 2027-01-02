package dev.jtrack.app.audio

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.jtrack.app.pipeline.GameSounds
import dev.jtrack.core.game.ArcadePopup
import dev.jtrack.core.game.WavSound
import dev.jtrack.core.game.parseWav
import dev.jtrack.core.game.toneFrequencyHz
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The game's sounds, made as short sine tones (no sound files): a hit's pitch rises with its score as on the web
 * (440 Hz at the edge to 880 Hz at the center), the Start countdown ticks, the last seconds beep
 * and the end of a round falls two notes. The last-seconds beeps and the end notes fade from the start like the web's
 * (a ping, not a held tone). Each is played from a one-shot [AudioTrack].
 */
class Tones(
    assets: AssetManager? = null,
) : GameSounds {
    private val main = Handler(Looper.getMainLooper())

    // Rendered once, so playing one on the camera thread costs nothing.
    private val hits = Array(MAX_SCORE + 1) { sine(toneFrequencyHz(it.toDouble()), HIT_SEC, HIT_VOLUME) }
    private val tickTone = sine(TICK_HZ, TICK_SEC, TICK_VOLUME)
    private val finalTickTone = sine(TICK_FINAL_HZ, TICK_SEC, TICK_VOLUME)
    private val beepTone = ping(BEEP_HZ, BEEP_SEC, BEEP_VOLUME)

    // The start of a round rises (two notes up) and its end falls, so they are told apart without looking.
    private val startTone = sine(START_LOW_HZ, START_NOTE_SEC, BEEP_VOLUME) + sine(START_HIGH_HZ, START_NOTE_SEC * 2, BEEP_VOLUME)
    private val endTone = ping(END_HIGH_HZ, END_NOTE_SEC, BEEP_VOLUME) + ping(END_LOW_HZ, END_NOTE_SEC * 2, BEEP_VOLUME)

    // The sound pack (shared/sounds), decoded once; a missing or unreadable file is a silent popup.
    private val pack: Map<String, WavSound> =
        listOf("tosses", "2x", "4x", "groove", "misses")
            .mapNotNull { name ->
                val bytes = assets?.let { readAsset(it, "sounds/$name.wav") } ?: return@mapNotNull null
                parseWav(bytes)?.let { name to it }
            }.toMap()

    override fun popup(popup: ArcadePopup) = packSound(popup.sound)

    override fun miss() = packSound("misses")

    private fun packSound(name: String) {
        pack[name]?.let { play(it.samples, it.sampleRate) }
    }

    override fun hit(score: Int) = play(hits[score.coerceIn(0, MAX_SCORE)])

    override fun tick(final: Boolean) = play(if (final) finalTickTone else tickTone)

    override fun countdownBeep() = play(beepTone)

    override fun end() = play(endTone)

    override fun start() = play(startTone)

    override fun placed() = play(finalTickTone)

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

    /**
     * A tone that fades from the start, as the web's blip (`src/ui/audioFeedback.ts`): up in 10 ms, then down
     * exponentially to [PING_END_GAIN] of its peak at the end, so most of a long one is a quiet tail.
     */
    private fun ping(
        hz: Double,
        sec: Double,
        volume: Double,
    ): ShortArray {
        val n = (SAMPLE_RATE * sec).toInt()
        return ShortArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val attack = min(1.0, t / PING_ATTACK_SEC)
            val decay = PING_END_GAIN.pow(t / sec)
            (sin(2 * PI * hz * t) * volume * attack * decay * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** Plays one tone; a sound that cannot be played (no audio output, too many tracks) is dropped, never fatal. */
    private fun play(
        samples: ShortArray,
        sampleRate: Int = SAMPLE_RATE,
    ) {
        try {
            val track = newTrack(samples, sampleRate)
            track.write(samples, 0, samples.size)
            track.play()
            main.postDelayed({ track.release() }, (samples.size * MS_PER_SEC / sampleRate).toLong() + RELEASE_SLACK_MS)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "tone not played", e)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "tone not played", e)
        }
    }

    private fun newTrack(
        samples: ShortArray,
        sampleRate: Int,
    ): AudioTrack =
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
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            ).setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

    private fun readAsset(
        assets: AssetManager,
        path: String,
    ): ByteArray? =
        try {
            assets.open(path).use { it.readBytes() }
        } catch (e: java.io.IOException) {
            Log.w(TAG, "sound $path not loaded", e)
            null
        }

    private companion object {
        const val TAG = "jtrak"
        const val SAMPLE_RATE = 44100
        const val MAX_SCORE = 100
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
        const val START_LOW_HZ = 660.0
        const val START_HIGH_HZ = 990.0
        const val START_NOTE_SEC = 0.15
        const val END_HIGH_HZ = 880.0
        const val END_LOW_HZ = 440.0
        const val END_NOTE_SEC = 0.4
        const val BEEP_VOLUME = 0.4
        const val PING_ATTACK_SEC = 0.01

        /** The web's blip goes from 0.25 to 0.0001. */
        const val PING_END_GAIN = 0.0004
    }
}
