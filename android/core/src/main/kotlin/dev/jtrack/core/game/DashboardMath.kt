package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.jsToFixed
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// The dashboard charts' pure helpers. Port of `src/ui/dashboard/chartMath.ts` and the small text helpers of the web
// dashboard: colors, the scatter crop, axis ranges, offsets as the player sees them.

/** An 8-bit color. */
data class Rgb(
    val r: Int,
    val g: Int,
    val b: Int,
)

/** Early to late: pale yellow to deep purple, getting steadily darker. */
private val TIME_STOPS =
    listOf(
        Rgb(255, 243, 176),
        Rgb(253, 179, 71),
        Rgb(228, 85, 63),
        Rgb(160, 32, 110),
        Rgb(59, 15, 112),
    )

/** The color of a moment [frac] (0 to 1, clamped) of the way through the round. */
fun timeColor(frac: Double): Rgb {
    val f = if (frac.isFinite()) frac.coerceIn(0.0, 1.0) else 0.0
    val at = f * (TIME_STOPS.size - 1)
    val i = min(TIME_STOPS.size - 2, floor(at).toInt())
    val a = TIME_STOPS[i]
    val b = TIME_STOPS[i + 1]

    fun mix(
        x: Int,
        y: Int,
    ) = jsRound(x + (y - x) * (at - i))
    return Rgb(mix(a.r, b.r), mix(a.g, b.g), mix(a.b, b.b))
}

/** A rectangle of the frame, in pixels. */
data class CropRect(
    val xPx: Double,
    val yPx: Double,
    val widthPx: Double,
    val heightPx: Double,
)

/** The least share of the frame's height the scatter shows. */
private const val MIN_CROP_FRAC = 0.35

/** Margin on each side, as a share of the content's size in that direction (the web: of its larger dimension). */
private const val CROP_MARGIN_FRAC = 0.15

/**
 * The part of the frame the scatter shows (unmirrored video pixels): around the dots and the targets with a margin,
 * inside the frame. The whole frame when there is nothing to show. It has the shape [aspect] (width over height) of
 * the space it is drawn in, but is never narrower than the frame's shape, nor wider than the frame.
 */
fun cropRect(
    points: List<Pt>,
    targets: TargetPair?,
    widthPx: Double,
    heightPx: Double,
    aspect: Double = widthPx / heightPx,
): CropRect {
    val xs = points.map { it.xPx }.toMutableList()
    val ys = points.map { it.yPx }.toMutableList()
    for (c in listOfNotNull(targets?.left, targets?.right)) {
        xs += listOf(c.xPx - c.radiusPx, c.xPx + c.radiusPx)
        ys += listOf(c.yPx - c.radiusPx, c.yPx + c.radiusPx)
    }
    if (xs.isEmpty()) return CropRect(0.0, 0.0, widthPx, heightPx)
    val x1 = xs.min()
    val x2 = xs.max()
    val y1 = ys.min()
    val y2 = ys.max()
    val withMargins = 1 + 2 * CROP_MARGIN_FRAC
    val shape = max(aspect, widthPx / heightPx)
    val wantedPx = max((y2 - y1) * withMargins, (x2 - x1) * withMargins / shape)
    val cropHeightPx = min(heightPx, max(wantedPx, MIN_CROP_FRAC * heightPx))
    val cropWidthPx = min(widthPx, cropHeightPx * shape)

    fun inside(
        v: Double,
        limit: Double,
    ) = min(max(v, 0.0), max(0.0, limit))
    return CropRect(
        xPx = inside((x1 + x2) / 2 - cropWidthPx / 2, widthPx - cropWidthPx),
        yPx = inside((y1 + y2) / 2 - cropHeightPx / 2, heightPx - cropHeightPx),
        widthPx = cropWidthPx,
        heightPx = cropHeightPx,
    )
}

/** [crop] (unmirrored) as the part of a frame drawn mirrored or not that is shown. */
fun displayCrop(
    crop: CropRect,
    frameWidthPx: Double,
    mirrored: Boolean,
): CropRect = if (mirrored) crop.copy(xPx = frameWidthPx - crop.xPx - crop.widthPx) else crop

private const val MIN_EXTENT = 1.5
private const val MAX_EXTENT = 8.0
private const val P95 = 0.95
private const val EXTENT_HEADROOM = 1.1

/**
 * The half-range of the offset graphs: enough for 95% of the values (a stray throw is clamped to the edge instead of
 * flattening everything else), in half radii.
 */
fun offsetExtent(values: List<Double>): Double {
    val sorted = values.map { abs(it) }.sorted()
    val p95 = if (sorted.isEmpty()) 0.0 else sorted[ceil(P95 * (sorted.size - 1)).toInt()]
    return min(MAX_EXTENT, max(MIN_EXTENT, ceil(p95 * EXTENT_HEADROOM * 2) / 2))
}

private val TICK_STEPS = listOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600)
private const val MAX_STEP_SEC = 600

/** Round tick times for a time axis from 0 to [endSec]: at most [maxTicks] steps. */
fun timeTicks(
    endSec: Double,
    maxTicks: Int = 8,
): List<Double> {
    val step =
        TICK_STEPS.firstOrNull { endSec / it <= maxTicks }?.toDouble()
            ?: (ceil(endSec / maxTicks / MAX_STEP_SEC) * MAX_STEP_SEC)
    val ticks = ArrayList<Double>()
    var t = 0.0
    while (t <= endSec + 1e-6) {
        ticks += t
        t += step
    }
    return ticks
}

/** The arcs' points that lie inside the frame, for choosing what part of it to show. */
fun arcPointsInFrame(
    arcs: List<Arc>,
    widthPx: Double,
    heightPx: Double,
): List<Pt> = arcs.flatMap { a -> a.points.filter { it.xPx in 0.0..widthPx && it.yPx in 0.0..heightPx } }

/** The side as drawn: a mirrored picture swaps left and right. */
fun screenSide(
    side: Side,
    mirrored: Boolean,
): Side =
    when {
        !mirrored -> side
        side == Side.LEFT -> Side.RIGHT
        else -> Side.LEFT
    }

/**
 * The sideways offset as seen on screen, in target radii: right of the target is positive. [leftSide] is the video
 * side of the circle drawn on the left.
 */
fun rightRadii(
    t: RoundThrow,
    leftSide: Side,
): Double = if (t.side == leftSide) -t.outRadii else t.outRadii

/** A throw's offset in words, as the web's tooltip has it: "0.4 high, 0.2 left (radii)". */
fun offsetText(
    t: RoundThrow,
    leftSide: Side,
): String {
    val right = rightRadii(t, leftSide)
    val up = jsToFixedAbs(t.upRadii)
    val vertical = if (t.upRadii >= 0) "high" else "low"
    val horizontal = if (right >= 0) "right" else "left"
    return "$up $vertical, ${jsToFixedAbs(right)} $horizontal (radii)"
}

private fun jsToFixedAbs(v: Double) = jsToFixed(abs(v), 1)

/**
 * The peaks are added to the picture two at a time, one per side, a pair every this many ms (20 dots a second). Slower
 * than the web's 40 ms, so the points can be watched counting up.
 */
const val DOT_STEP_MS = 100.0

/** How long each added dot takes to pop in. */
const val DOT_POP_MS = 120.0

/** The whole round's dots are in within this long: a long round adds its pairs faster. The web's is 5 s. */
const val DOTS_MAX_MS = 10_000.0

/** For each throw, in the order given, the step that adds it; [stepMs] is the time between steps. */
data class DotSchedule(
    val steps: List<Int>,
    val stepMs: Double,
) {
    /** When the last dot is in. */
    val endMs: Double get() = (steps.maxOrNull() ?: 0) * stepMs + DOT_POP_MS

    /** How far throw [i]'s dot has popped in after [elapsedMs]: 0 before it is added, 1 once it is in. */
    fun grown(
        i: Int,
        elapsedMs: Double,
    ): Double = ((elapsedMs - steps[i] * stepMs) / DOT_POP_MS).coerceIn(0.0, 1.0)
}

/**
 * When each peak is added to the picture (the web's `dotSchedule`): step k adds the k-th throw of each side, so a
 * pair (left and right) comes in at once, every [DOT_STEP_MS], or faster so that the last dot is in by [DOTS_MAX_MS].
 * [throws] must be in time order.
 */
fun dotSchedule(throws: List<RoundThrow>): DotSchedule {
    val seen = mutableMapOf<Side, Int>()
    val steps =
        throws.map { t ->
            val k = seen.getOrDefault(t.side, 0)
            seen[t.side] = k + 1
            k
        }
    val lastStep = steps.maxOrNull() ?: 0
    val stepMs = if (lastStep == 0) DOT_STEP_MS else min(DOT_STEP_MS, (DOTS_MAX_MS - DOT_POP_MS) / lastStep)
    return DotSchedule(steps, stepMs)
}

/**
 * The round's points to show while its dots come in: those of the [throws] in the picture after [elapsedMs], counting
 * up from 0 to [total]. In an older round the throws do not add up to the total (it had bonuses, and their
 * multipliers were not kept), so they count in proportion. [schedule] is that of the same throws.
 */
fun talliedPoints(
    throws: List<RoundThrow>,
    schedule: DotSchedule,
    elapsedMs: Double,
    total: Int,
): Int {
    val sum = throws.sumOf { it.points }
    if (sum == 0 || elapsedMs >= schedule.endMs) return total
    val shown = throws.indices.sumOf { throws[it].points * schedule.grown(it, elapsedMs) }
    return (total * (shown / sum)).toInt()
}
