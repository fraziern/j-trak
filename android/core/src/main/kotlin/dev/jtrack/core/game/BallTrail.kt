package dev.jtrack.core.game

import dev.jtrack.core.track.Track
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.util.jsHypot
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** How far back a trail reaches, in seconds: short, so it is a tail and not a drawing. */
private const val TRAIL_WINDOW_SEC = 0.28
private const val WILD_WINDOW_SEC = 0.45

/** A ball unseen for longer than this is a guess, and gets no trail. */
private const val MAX_COAST_SEC = 0.15

/** The trail ends just behind the ball's edge, this many ball sizes from its center. */
private const val GAP_SIZES = 0.62
private const val SMOOTH_STEPS = 4

/** Half the points of the other looks: the wild one draws three layers of them. */
private const val WILD_SMOOTH_STEPS = 2
private const val WILD_LAYERS = 3
private const val FULL_TURN_DEG = 360.0

/** The ball size used before the tracker knows one: this share of the frame's height. */
private const val UNKNOWN_SIZE_FRAC = 1.0 / 25

/** A color as the web writes it: hue in degrees, the rest 0 to 1. */
data class Hsl(
    val hueDeg: Double,
    val saturation: Double,
    val lightness: Double,
    val alpha: Double = 1.0,
)

/** One thing to draw for a trail, in unmirrored video pixels. [additive]: its light is added to the picture's. */
sealed interface TrailMark {
    val additive: Boolean
}

/** A ribbon that fades from clear at [tail] to [color] at [head]; [glowPx] is the reach of a soft glow around it. */
class FadingRibbon(
    val ribbon: Ribbon,
    val tail: Pt,
    val head: Pt,
    val color: Hsl,
    override val additive: Boolean = false,
    val glowPx: Double = 0.0,
) : TrailMark

/** A ribbon with a color for each piece between two of its points. */
class ColoredRibbon(
    val ribbon: Ribbon,
    val colors: List<Hsl>,
) : TrailMark {
    override val additive get() = true
}

class TrailDot(
    val center: Pt,
    val radiusPx: Double,
    val color: Hsl,
    override val additive: Boolean = false,
) : TrailMark

/**
 * What to draw behind a ball in the look [style], in drawing order. Port of the web's `drawFeedbackTrails`
 * (`src/ui/feedbackTrail.ts`) without the drawing; [pulse] (0 to 1, the metronome's) only lightens the colors. Empty
 * for a ball that is not in flight or whose path is still shorter than the gap behind it.
 */
fun ballTrail(
    track: Track,
    frameHeightPx: Double,
    style: TrailStyle,
    pulse: Double = 0.0,
): List<TrailMark> {
    val inFlight = track.status == TrackStatus.ACTIVE && track.coastSec <= MAX_COAST_SEC
    if (style == TrailStyle.OFF || !inFlight) return emptyList()
    val sizePx = if (track.sizePx > 0) track.sizePx else frameHeightPx * UNKNOWN_SIZE_FRAC
    val samples = track.trail.map { TrailSample(it.tSec, it.xPx, it.yPx, it.gap) }
    if (style == TrailStyle.PSYCHEDELIC) return psychedelic(samples, sizePx, pulse)
    val raw = trailPath(samples, TRAIL_WINDOW_SEC, sizePx * GAP_SIZES).map { Pt(it.xPx, it.yPx) }
    if (raw.size < 2) return emptyList()
    val path = smoothPath(raw, SMOOTH_STEPS)
    val hue = track.color?.hueDeg
    val color = if (hue == null) Hsl(0.0, 0.0, 1.0) else Hsl(hue, 1.0, 0.58 + 0.34 * pulse)

    fun ribbon(
        headWidthSizes: Double,
        c: Hsl,
        additive: Boolean = false,
        glowPx: Double = 0.0,
    ) = FadingRibbon(ribbonEdges(path, 0.0, sizePx * headWidthSizes), path.first(), path.last(), c, additive, glowPx)
    return when (style) {
        TrailStyle.COMET -> listOf(ribbon(0.42, Hsl(0.0, 0.0, 1.0, 0.75 + 0.25 * pulse)))
        TrailStyle.BEADS -> beads(path, sizePx, color)
        TrailStyle.NEON ->
            listOf(
                ribbon(0.62, color.copy(alpha = 0.3), additive = true),
                ribbon(0.16, color.copy(lightness = 0.88), additive = true),
            )
        else -> listOf(ribbon(0.5, color.copy(alpha = 0.9), glowPx = sizePx * 0.5))
    }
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

/**
 * Three wobbling ribbons that run through every hue, added together so overlaps burn white, with sparks. It reaches the
 * ball and may cover it.
 */
private fun psychedelic(
    samples: List<TrailSample>,
    sizePx: Double,
    pulse: Double,
): List<TrailMark> {
    val raw = trailPath(samples, WILD_WINDOW_SEC, 0.0)
    if (raw.size < 2) return emptyList()
    val base = smoothPath(raw.map { Pt(it.xPx, it.yPx) }, WILD_SMOOTH_STEPS)
    val last = base.size - 1
    val nowSec = raw.last().tSec
    val ribbons =
        List(WILD_LAYERS) { layer ->
            // Each ribbon is the path pushed sideways by a wave that runs along it.
            val wavy =
                base.mapIndexed { i, p ->
                    val a = base[max(0, i - 1)]
                    val b = base[min(last, i + 1)]
                    val h = jsHypot(b.xPx - a.xPx, b.yPx - a.yPx)
                    val len = if (h == 0.0) 1.0 else h
                    val amp = sizePx * 0.55 * (i.toDouble() / last) * sin(nowSec * 9 + i * 1.1 + layer * 2.1)
                    Pt(p.xPx - (b.yPx - a.yPx) / len * amp, p.yPx + (b.xPx - a.xPx) / len * amp)
                }
            val colors =
                List(last) { i ->
                    val hue = (nowSec * 220 + i * 18 + layer * 120) % FULL_TURN_DEG
                    Hsl(hue, 1.0, 0.55 + 0.35 * pulse, 0.3 * i / last + 0.03)
                }
            ColoredRibbon(ribbonEdges(wavy, 0.0, sizePx * (0.95 - layer * 0.2)), colors)
        }
    // Sparks flung off the path, one every few points.
    val sparks =
        (0..last step 2).map { i ->
            val p = base[i]
            val u = i.toDouble() / last
            val angle = i * 2.4 + nowSec * 5
            val r = sizePx * (0.3 + 0.5 * u)
            val hue = (nowSec * 220 + i * 17) % FULL_TURN_DEG
            TrailDot(
                Pt(p.xPx + cos(angle) * r, p.yPx + sin(angle) * r),
                sizePx * 0.07 * (0.4 + u),
                Hsl(hue, 1.0, 0.7 + 0.25 * pulse, 0.8 * u),
                additive = true,
            )
        }
    return ribbons + sparks
}
