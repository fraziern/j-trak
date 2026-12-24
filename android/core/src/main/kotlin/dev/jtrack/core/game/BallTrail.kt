package dev.jtrack.core.game

import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.track.Track
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.track.hueDistanceDeg

/** How far back a trail reaches, in seconds: short, so it is a tail and not a drawing. */
private const val TRAIL_WINDOW_SEC = 0.28

/** A ball unseen for longer than this is a guess, and gets no trail. */
private const val MAX_COAST_SEC = 0.15

/** The trail ends just behind the ball's edge, this many ball sizes from its center. */
private const val GAP_SIZES = 0.62
private const val SMOOTH_STEPS = 4

/** The ball size used before the tracker knows one: this share of the frame's height. */
private const val UNKNOWN_SIZE_FRAC = 1.0 / 25

/** A color as the web writes it: hue in degrees, the rest 0 to 1. */
data class Hsl(
    val hueDeg: Double,
    val saturation: Double,
    val lightness: Double,
    val alpha: Double = 1.0,
)

/** One thing to draw for a trail, in unmirrored video pixels. */
sealed interface TrailMark

/**
 * A ribbon that fades from clear at [tail] to [color] at [head]; [additive]: its light is added to the picture's;
 * [glowPx] is the reach of a soft glow around it.
 */
class FadingRibbon(
    val ribbon: Ribbon,
    val tail: Pt,
    val head: Pt,
    val color: Hsl,
    val additive: Boolean = false,
    val glowPx: Double = 0.0,
) : TrailMark

class TrailDot(
    val center: Pt,
    val radiusPx: Double,
    val color: Hsl,
) : TrailMark

/**
 * What to draw behind a ball in the look [style], in drawing order. Port of the web's `drawFeedbackTrails`
 * (`src/ui/feedbackTrail.ts`) without the drawing, and without the web's lightening with the metronome's ticks.
 * Empty for a ball that is not in flight or whose path is still shorter than the gap behind it.
 */
fun ballTrail(
    track: Track,
    frameHeightPx: Double,
    style: TrailStyle,
): List<TrailMark> {
    val inFlight = track.status == TrackStatus.ACTIVE && track.coastSec <= MAX_COAST_SEC
    if (style == TrailStyle.OFF || !inFlight) return emptyList()
    val sizePx = if (track.sizePx > 0) track.sizePx else frameHeightPx * UNKNOWN_SIZE_FRAC
    val samples = track.trail.map { TrailSample(it.tSec, it.xPx, it.yPx, it.gap) }
    val raw = trailPath(samples, TRAIL_WINDOW_SEC, sizePx * GAP_SIZES).map { Pt(it.xPx, it.yPx) }
    if (raw.size < 2) return emptyList()
    val path = smoothPath(raw, SMOOTH_STEPS)
    val color = trailColor(track)

    fun ribbon(
        headWidthSizes: Double,
        c: Hsl,
        additive: Boolean = false,
        glowPx: Double = 0.0,
    ) = FadingRibbon(ribbonEdges(path, 0.0, sizePx * headWidthSizes), path.first(), path.last(), c, additive, glowPx)
    return when (style) {
        TrailStyle.BEADS -> beads(path, sizePx, color)
        TrailStyle.NEON ->
            listOf(
                ribbon(0.62, color.copy(alpha = 0.3), additive = true),
                ribbon(0.16, color.copy(lightness = 0.88), additive = true),
            )
        else -> listOf(ribbon(0.5, color.copy(alpha = 0.9), glowPx = sizePx * 0.5))
    }
}

/** The hue of a color name, and how far a hue may be from it and still be that color. */
private class NamedHue(
    val hueDeg: Double,
    val reachDeg: Double,
)

private val namedHues =
    mapOf(
        "red" to NamedHue(357.0, 15.0),
        "green" to NamedHue(130.0, 45.0),
        "blue" to NamedHue(217.0, 25.0),
        "purple" to NamedHue(275.0, 30.0),
        "lightblue" to NamedHue(205.0, 25.0),
    )

private val WHITE = Hsl(0.0, 0.0, 1.0)

/**
 * The color a ball's trail is drawn in: the hue learned from its pixels if that fits the color the detector names,
 * else that color's own hue. The learned hue alone is wrong for a dull ball: hands and a warm wall in its box have more
 * color than a purple ball in low light, and turned its trail red or orange. A ball with no named color (an unlit LED
 * ball, or a track without votes) keeps the learned hue, as on the web.
 */
internal fun trailColor(track: Track): Hsl {
    val name = track.colorClassId?.let { ballColorNames.getOrNull(it) }
    if (name == "white") return WHITE
    val learned = track.color?.hueDeg
    val named = namedHues[name]
    val hue =
        when {
            named == null -> learned
            learned != null && hueDistanceDeg(learned, named.hueDeg) <= named.reachDeg -> learned
            else -> named.hueDeg
        }
    return if (hue == null) WHITE else Hsl(hue, 1.0, 0.58)
}

/** Dots in the ball's color, evenly spaced, shrinking and fading toward the tail. */
private fun beads(
    path: List<Pt>,
    sizePx: Double,
    color: Hsl,
): List<TrailMark> {
    val dots = resampleByDistance(path, sizePx * 0.34)
    return dots.mapIndexed { i, p ->
        val u = if (dots.size > 1) i.toDouble() / (dots.size - 1) else 1.0 // 0 at the tail
        TrailDot(p, sizePx * (0.04 + 0.16 * u), color.copy(alpha = 0.15 + 0.8 * u))
    }
}
