package dev.jtrack.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import dev.jtrack.app.pipeline.GameMetronome
import dev.jtrack.core.game.beatPulse
import dev.jtrack.core.game.clampBpm
import dev.jtrack.core.game.periodSec
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The Beat mode metronome (port of `src/ui/metronome.ts`). One low-latency streaming [AudioTrack] is fed by a thread
 * that lays each tick at an exact sample position, so the ticks are even whatever else the phone is doing (a timer
 * would wobble with the load). Port details: the tick is a 60 ms 1 kHz sine; while the throw rate is on tempo
 * ([onTempo]) each tick gets a soft tail.
 *
 * The visual pulse follows when a tick is *heard*: the track's [AudioTimestamp] maps a frame to the clock, so the
 * output latency is included. If the track cannot be made (or reports no timestamp within [STAMP_WAIT_NS]) the pulse
 * still follows the beats, from the clock alone; it is then not matched to the sound.
 *
 * Takes no audio focus: ticks and hit tones are short, and a player can juggle to music (SPEC N8).
 */
class BeatMetronome : GameMetronome {
    @Volatile override var onTempo = false

    @Volatile override var tailEnabled = true

    @Volatile private var bpm = DEFAULT
    private var thread: Thread? = null
    private var track: AudioTrack? = null

    /** The track's frames at which the newest ticks start. Written by the audio thread, read by [pulse]. */
    private val beatFrames = LongArray(KEPT_BEATS)

    @Volatile private var beatCount = 0
    private val stamp = AudioTimestamp()
    private var stampAtMs = 0L
    private var stampOk = false

    /** Fallback clock: when the first beat is due on [SystemClock.elapsedRealtimeNanos]. */
    @Volatile private var clockStartNs = 0L

    @Volatile override var running = false
        private set

    @Volatile override var audible = false
        private set

    override fun start(bpm: Double) {
        stop()
        this.bpm = clampBpm(bpm)
        onTempo = false
        beatCount = 0
        clockStartNs = SystemClock.elapsedRealtimeNanos() + FIRST_BEAT_NS
        running = true
        val t =
            try {
                newTrack()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "metronome has no sound", e)
                null
            } catch (e: UnsupportedOperationException) {
                Log.w(TAG, "metronome has no sound", e)
                null
            }
        track = t
        if (t != null) {
            stampOk = false
            stampAtMs = 0
            audible = true
            thread = Thread({ feed(t) }, "beat-metronome").also { it.start() }
        }
    }

    override fun stop() {
        running = false
        onTempo = false
        val feeder = thread
        thread = null
        feeder?.join(JOIN_MS)
        audible = false
        track?.let {
            runCatching { it.stop() }
            it.release()
        }
        track = null
    }

    override fun setBpm(bpm: Double) {
        this.bpm = clampBpm(bpm)
    }

    /** 0..1: how strongly to pulse now, from the last tick that has been heard (0 when not running). */
    override fun pulse(): Double {
        if (!running) return 0.0
        val t = track
        if (t == null || !audible) return clockPulse()
        updateStamp(t)
        if (stampOk) return heardSecSince()?.let(::beatPulse) ?: 0.0 // no tick has been heard yet
        // Bluetooth can take a moment to start: a clock pulse now would come before the first tick, and then again with it.
        val sinceStartNs = SystemClock.elapsedRealtimeNanos() - (clockStartNs - FIRST_BEAT_NS)
        return if (sinceStartNs < STAMP_WAIT_NS) 0.0 else clockPulse()
    }

    private fun updateStamp(t: AudioTrack) {
        val now = SystemClock.elapsedRealtime()
        if (now - stampAtMs >= STAMP_EVERY_MS) {
            stampAtMs = now
            stampOk = t.getTimestamp(stamp)
        }
    }

    /** Seconds since the newest tick that has started to sound, by the track's timestamp; null if none has. */
    private fun heardSecSince(): Double? {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val newest = beatCount
        for (i in newest - 1 downTo maxOf(0, newest - KEPT_BEATS)) {
            val frame = beatFrames[i % KEPT_BEATS]
            val heardNs = stamp.nanoTime + (frame - stamp.framePosition) * NS_PER_SEC / RATE
            // The timestamp is older than now: a beat can be later than it, so count from the clock's own frames.
            if (heardNs <= nowNs) return (nowNs - heardNs) / NS_PER_SEC
        }
        return null
    }

    private fun clockPulse(): Double {
        val sinceNs = SystemClock.elapsedRealtimeNanos() - clockStartNs
        if (sinceNs < 0) return 0.0
        val period = periodSec(bpm)
        return beatPulse((sinceNs / NS_PER_SEC) % period)
    }

    private fun newTrack(): AudioTrack {
        val minBytes = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBytes > 0) { "no audio output" }
        return AudioTrack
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
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            ).setBufferSizeInBytes(maxOf(minBytes, CHUNK * 2 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
    }

    /** A tick still sounding: [data] started at stream frame [startFrame]. */
    private class Voice(
        val startFrame: Long,
        val data: ShortArray,
    )

    private fun feed(t: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        try {
            val voices = ArrayList<Voice>()
            val chunk = ShortArray(CHUNK)
            val mix = IntArray(CHUNK)
            var frame = 0L
            var nextBeat = (RATE * FIRST_BEAT_NS / NS_PER_SEC).toLong()
            var played = false
            while (running) {
                val end = frame + CHUNK
                while (nextBeat < end) {
                    voices += Voice(nextBeat, tick)
                    if (onTempo && tailEnabled) voices += Voice(nextBeat, tail)
                    beatFrames[beatCount % KEPT_BEATS] = nextBeat
                    beatCount++
                    nextBeat += (periodSec(bpm) * RATE).roundToInt()
                }
                mix.fill(0)
                voices.removeAll { it.startFrame + it.data.size <= frame }
                for (v in voices) {
                    val from = maxOf(v.startFrame, frame)
                    val to = min(v.startFrame + v.data.size, end)
                    for (f in from until to) mix[(f - frame).toInt()] += v.data[(f - v.startFrame).toInt()]
                }
                for (i in 0 until CHUNK) chunk[i] = mix[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                if (t.write(chunk, 0, CHUNK) < 0) {
                    Log.w(TAG, "metronome lost its sound")
                    break // the clock pulse carries on
                }
                frame = end
                if (!played) {
                    t.play()
                    played = true
                }
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "metronome stopped", e)
        }
        if (track === t) audible = false
    }

    private companion object {
        const val TAG = "jtrak"
        const val RATE = 48000
        const val CHUNK = 480 // 10 ms
        const val KEPT_BEATS = 8
        const val DEFAULT = 120.0
        const val NS_PER_SEC = 1_000_000_000.0
        const val FIRST_BEAT_NS = 100_000_000L
        const val STAMP_EVERY_MS = 50L
        const val STAMP_WAIT_NS = 1_000_000_000L
        const val JOIN_MS = 500L
        const val TICK_HZ = 1000.0
        const val TICK_SEC = 0.06
        const val TICK_VOLUME = 0.25
        const val ATTACK_SEC = 0.005
        const val TAIL_SEC = 1.5
        const val TAIL_VOLUME = 0.12
        const val TAIL_DECAY = 6.0

        /** The tick: a short sine that fades in and out. */
        val tick: ShortArray =
            ShortArray((RATE * TICK_SEC).toInt()) { i ->
                val t = i.toDouble() / RATE
                val attack = min(1.0, t / ATTACK_SEC)
                val release = min(1.0, (TICK_SEC - t) / ATTACK_SEC)
                (sin(2 * PI * TICK_HZ * t) * TICK_VOLUME * attack * release * Short.MAX_VALUE).toInt().toShort()
            }

        /** The soft tail of a tick on tempo: decaying noise, as the web's generated reverb, started with the tick. */
        val tail: ShortArray =
            Random(1).let { rnd ->
                val n = (RATE * TAIL_SEC).toInt()
                ShortArray(n) { i ->
                    ((rnd.nextDouble() * 2 - 1) * exp(-TAIL_DECAY * i / n) * TAIL_VOLUME * Short.MAX_VALUE).toInt().toShort()
                }
            }
    }
}
