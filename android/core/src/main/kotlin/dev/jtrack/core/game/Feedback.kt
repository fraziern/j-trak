package dev.jtrack.core.game

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * What the player sees and hears for each scored peak. Port of `src/game/feedback.ts`. Pure: no audio; times are media
 * seconds (frame presentation time), positions unmirrored video pixels.
 *
 * [FeedbackLog] remembers recent results so the overlay can draw them fading out. A result is shown from the frame it
 * was detected on, and drawing is a pure function of the log and the current media time.
 */
const val FLASH_SEC = 0.5
const val POPUP_SEC = 1.2

/** How long a hit pops the target's center dot (during a round, when the circles are faded out). */
const val PULSE_SEC = 0.35
const val MISS_MARKER_SEC = 2.0

/** How long the ripple from a hit scored on tempo lasts, and how far it grows (target radii). */
const val RIPPLE_SEC = 0.7
const val RIPPLE_GROWTH = 2.3

/** The longest any feedback lasts; older entries are dropped. */
private val maxLifeSec = max(max(FLASH_SEC, POPUP_SEC), max(MISS_MARKER_SEC, RIPPLE_SEC))

/** The most entries kept (a juggler throws a few peaks a second). */
private const val MAX_ENTRIES = 64

data class FeedbackEntry(
    val hit: Boolean,
    val side: Side,
    val score: Int,
    /** The frame time the result was detected on: when the feedback starts. */
    val atSec: Double,
    /** Where the ball peaked. */
    val peakXPx: Double,
    val peakYPx: Double,
    /** The target it was scored against, as it was then (so moving the targets later does not move this). */
    val targetXPx: Double,
    val targetYPx: Double,
    val radiusPx: Double,
    /** The hit was scored while the throw rate was on tempo: it gets a ripple. */
    val onTempo: Boolean = false,
    /** Float the score up from the target: in a round only, since throws between rounds earn nothing. */
    val showScore: Boolean = true,
    /** The points it earned, which float up: the score times the multiplier. */
    val points: Int = score,
)

data class ActiveFeedback(
    val entry: FeedbackEntry,
    /** Seconds since the feedback started, 0 up to the longest life. */
    val ageSec: Double,
)

/** Extra size of the center dot's pop (0 = none) at an age: swells to [peak] at the middle, then settles. */
fun pulseBump(
    ageSec: Double,
    peak: Double = 1.5,
): Double {
    if (!(ageSec >= 0) || ageSec >= PULSE_SEC) return 0.0
    return peak * sin((PI * ageSec) / PULSE_SEC)
}

/** 1 at the start, falling linearly to 0 at [lifeSec], and 0 outside [0, lifeSec]. */
fun fadeAlpha(
    ageSec: Double,
    lifeSec: Double,
): Double {
    if (!(lifeSec > 0) || !(ageSec >= 0) || ageSec >= lifeSec) return 0.0
    return 1 - ageSec / lifeSec
}

/**
 * The tone for a hit, in Hz: one octave from 440 Hz (an edge hit) to 880 Hz (dead center), rising smoothly with the
 * score, so a better throw sounds higher.
 */
fun toneFrequencyHz(score: Double): Double {
    val clamped = min(max(if (score.isFinite()) score else 0.0, 0.0), 100.0)
    return 440 * 2.0.pow(clamped / 100)
}

class FeedbackLog {
    private val entries = ArrayList<FeedbackEntry>()

    /** Records a result, shown from the frame it was detected on. */
    fun add(
        result: HitResult,
        onTempo: Boolean = false,
        showScore: Boolean = true,
        points: Int = result.score,
    ): FeedbackEntry {
        val entry =
            FeedbackEntry(
                hit = result.hit,
                side = result.side,
                score = result.score,
                atSec = result.peak.detectedSec,
                peakXPx = result.peak.xPx,
                peakYPx = result.peak.yPx,
                targetXPx = result.peak.xPx - result.dxPx,
                targetYPx = result.peak.yPx - result.dyPx,
                radiusPx = result.hitRadiusPx, // the circle as it was drawn (smaller in a sniper round)
                onTempo = onTempo,
                showScore = showScore,
                points = points,
            )
        entries.add(entry)
        if (entries.size > MAX_ENTRIES) entries.subList(0, entries.size - MAX_ENTRIES).clear()
        return entry
    }

    /**
     * The feedback to draw at media time [nowSec], oldest first. Entries older than the longest life are forgotten, and
     * so are entries from the future (time went backwards: a seek or a loop).
     */
    fun active(nowSec: Double): List<ActiveFeedback> {
        entries.removeAll { !(nowSec - it.atSec >= 0 && nowSec - it.atSec < maxLifeSec) }
        return entries.map { ActiveFeedback(it, nowSec - it.atSec) }
    }

    fun clear() {
        entries.clear()
    }
}
