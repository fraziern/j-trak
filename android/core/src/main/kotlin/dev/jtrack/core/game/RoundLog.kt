package dev.jtrack.core.game

import kotlin.math.max

/**
 * What the round dashboard keeps of a round: one entry per scored throw, on a round timeline. Port of
 * `src/game/roundLog.ts`. Pure: no clock; times come from frame `mediaTime`.
 */
data class RoundThrow(
    /** The apex, in seconds of footage since the round began. */
    val tSec: Double,
    /** Throws in different segments have a seek or loop between them: no interval spans one. */
    val segment: Int,
    /** Video-space side; the UI maps it to the side on screen. */
    val side: Side,
    val hit: Boolean,
    val score: Int,
    /** The apex, unmirrored video pixels. */
    val xPx: Double,
    val yPx: Double,
    /** Offset from the target center in target radii: above it is positive. */
    val upRadii: Double,
    /** Offset from the target center in target radii: away from the pattern's center line is positive. */
    val outRadii: Double,
    /** What its [score] was multiplied by for juggling nonstop (SPEC N12); 1 for the web's points. */
    val multiplier: Int = 1,
) {
    /** What it added to the round's points. */
    val points: Int get() = multiplier * score
}

/**
 * Seconds of footage since [reset], from frame media times. Media time itself will not do: a clip loops or is sought
 * back. A discontinuity adds no time and starts a new segment.
 */
class RoundTimeline {
    private var lastSec: Double? = null

    var elapsedSec = 0.0
        private set

    var segment = 0
        private set

    fun reset() {
        lastSec = null
        elapsedSec = 0.0
        segment = 0
    }

    fun advance(
        mediaTimeSec: Double,
        discontinuity: Boolean,
    ) {
        val last = lastSec
        if (last != null) {
            if (discontinuity) segment++ else elapsedSec += max(0.0, mediaTimeSec - last)
        }
        lastSec = mediaTimeSec
    }

    /** The round time of a media time at or shortly before the last frame's (a peak's apex). */
    fun timeOf(mediaTimeSec: Double): Double {
        val last = lastSec ?: return elapsedSec
        return max(0.0, elapsedSec - (last - mediaTimeSec))
    }
}

fun roundThrow(
    result: HitResult,
    timeline: RoundTimeline,
    multiplier: Int = 1,
): RoundThrow {
    val peak = result.peak
    return RoundThrow(
        tSec = timeline.timeOf(peak.tSec),
        segment = timeline.segment,
        side = result.side,
        hit = result.hit,
        score = result.score,
        xPx = peak.xPx,
        yPx = peak.yPx,
        upRadii = -result.dyPx / result.radiusPx,
        outRadii = (if (result.side == Side.LEFT) -result.dxPx else result.dxPx) / result.radiusPx,
        multiplier = multiplier,
    )
}
