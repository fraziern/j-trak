package dev.jtrack.core.game

import dev.jtrack.core.track.Track
import dev.jtrack.core.track.TrackStatus

/** How far back a trail reaches, in seconds: short, so it is a tail and not a drawing. */
private const val TRAIL_WINDOW_SEC = 0.28

/** A ball unseen for longer than this is a guess, and gets no trail. */
private const val MAX_COAST_SEC = 0.15

/** The trail ends just behind the ball's edge, this many ball sizes from its center. */
private const val GAP_SIZES = 0.62
private const val HEAD_WIDTH_SIZES = 0.5
private const val SMOOTH_STEPS = 4

/** The ball size used before the tracker knows one: this share of the frame's height. */
private const val UNKNOWN_SIZE_FRAC = 1.0 / 25

/** A ball's tail as the screen draws it: a ribbon from nothing at [tail] to its full width at [head]. */
class BallTrail(
    val ribbon: Ribbon,
    val tail: Pt,
    val head: Pt,
    /** The LED color's hue in degrees; null before it is known (drawn white). */
    val hueDeg: Double?,
)

/**
 * The "Ball color" look (2) of the web's `drawFeedbackTrails` (`src/ui/feedbackTrail.ts`), without the drawing. Null
 * for a ball that is not in flight or whose path is still shorter than the gap behind it.
 */
fun ballTrail(
    track: Track,
    frameHeightPx: Double,
): BallTrail? {
    if (track.status != TrackStatus.ACTIVE || track.coastSec > MAX_COAST_SEC) return null
    val sizePx = if (track.sizePx > 0) track.sizePx else frameHeightPx * UNKNOWN_SIZE_FRAC
    val samples = track.trail.map { TrailSample(it.tSec, it.xPx, it.yPx, it.gap) }
    val raw = trailPath(samples, TRAIL_WINDOW_SEC, sizePx * GAP_SIZES).map { Pt(it.xPx, it.yPx) }
    if (raw.size < 2) return null
    val path = smoothPath(raw, SMOOTH_STEPS)
    return BallTrail(ribbonEdges(path, 0.0, sizePx * HEAD_WIDTH_SIZES), path.first(), path.last(), track.color?.hueDeg)
}
