package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.median
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Metronome rounds. Port of `src/game/metronome.ts`. Pure: no clock, no audio. The metronome rewards a throw *rate*
 * close to its BPM, not throws that land on the beats, so tempo comes from the throws' own apex times (media time).
 */
const val MIN_BPM = 40.0

/** The slider's top: 7 throws/s, above what 5 balls need. */
const val MAX_BPM = 420.0
const val DEFAULT_BPM = 120.0

/**
 * The highest rate Match my throws believes before it halves it (two apexes per beat). A 3-ball cascade runs about 3-5
 * throws/s; more balls get a bit more room.
 */
fun throwRateCeilingBpm(balls: Int = DEFAULT_BALL_COUNT): Double = (300 + 60 * (balls - 3)).toDouble()

fun clampBpm(bpm: Double): Double {
    if (!bpm.isFinite()) return DEFAULT_BPM
    return min(MAX_BPM, max(MIN_BPM, jsRound(bpm).toDouble()))
}

fun periodSec(bpm: Double): Double = 60 / bpm

/** Throws closer together than this are one beat (two balls thrown together). */
const val SAME_BEAT_SEC = 0.1

/** Gaps in the rolling tempo. */
const val TEMPO_WINDOW = 6

/** The window's BPM may be this far from the metronome's (a fraction) to be on tempo. */
const val ON_TEMPO_TOLERANCE = 0.05

/** Up to this far it is fast or slow; beyond it, neither. */
const val NEAR_TEMPO_TOLERANCE = 0.15

/** The window's gaps may vary at most this much (their SD over their mean) to be steady. */
const val MAX_STEADINESS = 0.15

enum class TempoClass(
    val code: String,
) {
    ON_TEMPO("onTempo"),
    FAST("fast"),
    SLOW("slow"),
}

class RollingTempo(
    val bpm: Double,
    /** SD of the window's gaps over their mean: 0 is perfectly even. */
    val variation: Double,
)

private fun beatsOf(throwTimesSec: List<Double>): List<Double> {
    val beats = ArrayList<Double>()
    for (t in throwTimesSec) {
        val last = beats.lastOrNull()
        if (last == null || t - last >= SAME_BEAT_SEC) beats.add(t)
    }
    return beats
}

/**
 * The tempo over the last [TEMPO_WINDOW] beat gaps of ascending throw times. Null with too few throws, or when a drop
 * or pause (a gap of [DROP_SEC] or more) is inside the window.
 */
fun rollingTempo(throwTimesSec: List<Double>): RollingTempo? {
    val beats = beatsOf(throwTimesSec)
    if (beats.size < TEMPO_WINDOW + 1) return null
    val recent = beats.takeLast(TEMPO_WINDOW + 1)
    val gaps = (1 until recent.size).map { recent[it] - recent[it - 1] }
    if (gaps.any { it >= DROP_SEC }) return null
    val total = gaps.fold(0.0) { a, b -> a + b }
    val meanGap = total / gaps.size
    if (!(meanGap > 0)) return null
    val sd = sqrt(gaps.fold(0.0) { a, g -> a + (g - meanGap) * (g - meanGap) } / (gaps.size - 1))
    return RollingTempo(60 / meanGap, sd / meanGap)
}

/** How the rolling tempo stands against the metronome; null when it is far off or unknown. */
fun classifyTempo(
    tempo: RollingTempo?,
    targetBpm: Double,
): TempoClass? {
    if (tempo == null || !(targetBpm > 0)) return null
    val error = tempo.bpm / targetBpm - 1
    return when {
        abs(error) <= ON_TEMPO_TOLERANCE && tempo.variation <= MAX_STEADINESS -> TempoClass.ON_TEMPO
        abs(error) <= ON_TEMPO_TOLERANCE -> null
        abs(error) <= NEAR_TEMPO_TOLERANCE -> if (error > 0) TempoClass.FAST else TempoClass.SLOW
        else -> null
    }
}

/** Throws needed before Match my throws suggests a tempo. */
private const val MIN_MARKS_FOR_SUGGESTION = 4

/** The rolling tempo only looks at the last few beats, so this many recent throw times are enough. */
const val MAX_THROWS_KEPT = 32

/**
 * The BPM that matches practice throws: the median interval between consecutive apexes is one beat. Halved while over
 * the ball count's [throwRateCeilingBpm]; null with too few apexes.
 */
fun bpmFromApexes(
    apexTimesSec: List<Double>,
    balls: Int = DEFAULT_BALL_COUNT,
): Double? {
    if (apexTimesSec.size < MIN_MARKS_FOR_SUGGESTION) return null
    val sorted = apexTimesSec.sorted()
    val gaps = (1 until sorted.size).map { sorted[it] - sorted[it - 1] }.filter { it >= SAME_BEAT_SEC }
    if (gaps.isEmpty()) return null
    var bpm = 60 / median(gaps)
    val ceiling = throwRateCeilingBpm(balls)
    while (bpm > ceiling) bpm /= 2
    return clampBpm(bpm)
}

/** Round-level numbers for the dashboard and history. */
class MetronomeMetrics(
    val bpm: Double,
    /** Mean throw tempo over the round's beats, BPM; null without 2 beats. */
    val averageBpm: Double?,
    /** (averageBpm / bpm - 1) in percent; negative is slower than the metronome. */
    val errorPct: Double?,
    /** Throws scored on tempo, fast and slow. */
    val onTempo: Int,
    val fast: Int,
    val slow: Int,
    /** Share of the round's throws that were on tempo, 0-1; null without throws. */
    val onTempoShare: Double?,
    /** Mean over the round's windows of the gap variation; null without a full window. */
    val variation: Double?,
)

/** Classify every throw of a round (ascending times) the way the live game did. */
fun metronomeMetrics(
    throwTimesSec: List<Double>,
    bpm: Double,
): MetronomeMetrics {
    var onTempo = 0
    var fast = 0
    var slow = 0
    val variations = ArrayList<Double>()
    for (i in throwTimesSec.indices) {
        // A window of recent throws is enough (the tempo looks at the last few beats).
        val tempo = rollingTempo(throwTimesSec.subList(max(0, i + 1 - MAX_THROWS_KEPT), i + 1))
        if (tempo != null) variations.add(tempo.variation)
        when (classifyTempo(tempo, bpm)) {
            TempoClass.ON_TEMPO -> onTempo++
            TempoClass.FAST -> fast++
            TempoClass.SLOW -> slow++
            null -> Unit
        }
    }
    val whole = rollingTempoOverall(throwTimesSec)
    return MetronomeMetrics(
        bpm,
        whole,
        if (whole == null) null else (whole / bpm - 1) * 100,
        onTempo,
        fast,
        slow,
        if (throwTimesSec.isNotEmpty()) onTempo.toDouble() / throwTimesSec.size else null,
        if (variations.isNotEmpty()) variations.fold(0.0) { a, b -> a + b } / variations.size else null,
    )
}

/** Mean BPM over every beat gap shorter than [DROP_SEC]; null without one. */
private fun rollingTempoOverall(throwTimesSec: List<Double>): Double? {
    val beats = beatsOf(throwTimesSec)
    var count = 0
    var total = 0.0
    for (i in 1 until beats.size) {
        val g = beats[i] - beats[i - 1]
        if (g < DROP_SEC) {
            count++
            total += g
        }
    }
    return if (total > 0) 60.0 * count / total else null
}

/** How long a tick's visual pulse lasts, in seconds. */
const val BEAT_PULSE_SEC = 0.15

/** 0..1: a fast attack at the tick and an ease-out over [BEAT_PULSE_SEC]; 0 outside. */
fun beatPulse(sinceBeatSec: Double): Double {
    if (!(sinceBeatSec >= 0) || sinceBeatSec >= BEAT_PULSE_SEC) return 0.0
    val x = sinceBeatSec / BEAT_PULSE_SEC
    return (1 - x) * (1 - x)
}
