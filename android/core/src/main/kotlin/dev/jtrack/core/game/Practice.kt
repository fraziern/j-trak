package dev.jtrack.core.game

import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.median
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Setting the targets from a few throws on a live camera. Port of `src/game/practice.ts`. Pure: no clock; the marks
 * use media seconds (frame presentation time), the countdown the wall-clock milliseconds the caller passes in (it is a
 * person getting back in position, not physics).
 *
 * Between rounds each peak leaves a mark that fades out. The marks show where the apexes cluster, and
 * [suggestSetup] places the target there. A countdown then gives the player time to get back into position before
 * scoring starts.
 */
const val DEFAULT_FADE_SEC = 30.0
const val MIN_FADE_SEC = 5.0
const val MAX_FADE_SEC = 120.0

/** The most marks kept (a juggler throws a few peaks a second; this is minutes of them). */
private const val MAX_MARKS = 600

/** Fewest marks [suggestTarget] will use. */
const val MIN_MARKS_FOR_SUGGESTION = 4
const val DEFAULT_COUNTDOWN_SEC = 5.0

/** A point in unmirrored video pixels (a mark or a throw's apex). */
data class Xy(
    val xPx: Double,
    val yPx: Double,
)

data class ApexMark(
    val xPx: Double,
    val yPx: Double,
    /** The frame time the peak was detected on. */
    val tSec: Double,
    /** The interpolated apex time (the peak's own `tSec`), for Match my throws; falls back to [tSec]. */
    val apexSec: Double? = null,
    /** In a round, whether the throw hit (the app only, not on the web); null between rounds. */
    val hit: Boolean? = null,
)

data class FadingMark(
    val xPx: Double,
    val yPx: Double,
    /** 1 when new, falling to 0 at the fade time. */
    val alpha: Double,
    /** As in [ApexMark]. */
    val hit: Boolean? = null,
)

fun clampFadeSec(fadeSec: Double): Double {
    if (!fadeSec.isFinite()) return DEFAULT_FADE_SEC
    return min(MAX_FADE_SEC, max(MIN_FADE_SEC, fadeSec))
}

class ApexMarks {
    private val marks = ArrayList<ApexMark>()

    val count: Int get() = marks.size

    /** Adds a mark and forgets those older than the longest fade (the slider can still be raised). */
    fun add(mark: ApexMark) {
        marks.removeAll { !(mark.tSec - it.tSec < MAX_FADE_SEC) }
        marks.add(mark)
        if (marks.size > MAX_MARKS) marks.subList(0, marks.size - MAX_MARKS).clear()
    }

    fun clear() {
        marks.clear()
    }

    /** The apex times of the marks kept, oldest first. */
    fun apexTimesSec(): List<Double> = marks.map { it.apexSec ?: it.tSec }

    /** The positions of the marks still visible at [nowSec], oldest first (what [autoBox] and [suggestSetup] take). */
    fun positions(
        nowSec: Double,
        fadeSec: Double,
    ): List<Xy> = active(nowSec, fadeSec).map { Xy(it.xPx, it.yPx) }

    /** The marks still visible at [nowSec], with their opacity (a longer [fadeSec] brings older ones back). */
    fun active(
        nowSec: Double,
        fadeSec: Double,
    ): List<FadingMark> {
        val fade = clampFadeSec(fadeSec)
        return marks
            .filter { nowSec - it.tSec < fade }
            .map { FadingMark(it.xPx, it.yPx, max(0.0, 1 - max(0.0, nowSec - it.tSec) / fade), it.hit) }
    }
}

/** The left and right clusters of throws must be at least this many box widths apart to re-center the box. */
private const val MIN_CLUSTER_GAP_FRAC = 0.1
private const val SPLIT_ITERATIONS = 20

private fun mean(values: List<Double>): Double = values.fold(0.0) { a, b -> a + b } / values.size

/**
 * Splits x values into a left and a right group: two-means in one dimension, started at the midrange, so uneven
 * numbers of throws on the two sides (or a few strays) do not shift the split the way a median split would.
 */
internal fun splitInTwo(xs: List<Double>): Pair<List<Double>, List<Double>> {
    var split = (xs.min() + xs.max()) / 2
    var left = emptyList<Double>()
    var right = emptyList<Double>()
    var round = 0
    while (round < SPLIT_ITERATIONS) {
        left = xs.filter { x -> x <= split }
        right = xs.filter { x -> x > split }
        if (left.isEmpty() || right.isEmpty()) break
        val next = (mean(left) + mean(right)) / 2
        if (next == split) break
        split = next
        round++
    }
    return Pair(left, right)
}

/** A box around the throws is this many times as wide as the throws' own spread. */
private const val AUTO_BOX_WIDTH_PER_SPREAD = 1.5

/** ... and this many times as tall as it is wide. */
private const val AUTO_BOX_HEIGHT_PER_WIDTH = 0.9

/** The median throw height sits this many box heights below the top edge. */
private const val AUTO_BOX_MEDIAN_DOWN = 0.1

private fun quantile(
    sorted: List<Double>,
    q: Double,
): Double = sorted[min(sorted.size - 1, max(0, jsRound(q * (sorted.size - 1))))]

/**
 * A pattern box implied by the throws, for when none was drawn: centered on the middle of the throws, 1.5
 * times their spread wide (10th to 90th percentile, so a stray apex does not stretch it), the median apex a tenth of
 * its height below the top. The box is only the targets' reference frame, so it stays hidden; the target radius is a
 * fraction of its width. Null with too few throws or no spread.
 */
fun autoBox(
    marks: List<Xy>,
    frame: FrameSize,
): PatternBox? {
    if (marks.size < MIN_MARKS_FOR_SUGGESTION || !(frame.widthPx > 0) || !(frame.heightPx > 0)) return null
    val xs = marks.map { it.xPx }.sorted()
    val lowPx = quantile(xs, 0.1)
    val highPx = quantile(xs, 0.9)
    val cx = (lowPx + highPx) / 2
    // A box lies inside the frame (the editor clamps it); shrink about the center so that it stays the middle of the
    // throws, and slide it vertically.
    val halfWidthPx = min(min(((highPx - lowPx) * AUTO_BOX_WIDTH_PER_SPREAD) / 2, cx), frame.widthPx - cx)
    if (!(halfWidthPx > 0)) return null
    val heightPx = min(2 * halfWidthPx * AUTO_BOX_HEIGHT_PER_WIDTH, frame.heightPx)
    val topWanted = median(marks.map { it.yPx }) - AUTO_BOX_MEDIAN_DOWN * heightPx
    val top = min(max(topWanted, 0.0), frame.heightPx - heightPx)
    return PatternBox(cx - halfWidthPx, top, cx + halfWidthPx, top + heightPx)
}

class SuggestedSetup(
    /** The box, moved sideways so its center line is the middle of the throws (or unchanged). */
    val box: PatternBox,
    /** The target for that box (see [Target]). */
    val target: Place,
    /** True when the box was moved. */
    val boxMoved: Boolean,
)

/**
 * Where the box and target should be for these apexes. The targets are mirror images about the box's center
 * line, so that line has to be the middle of the pattern: if the box is drawn off to one side, one target would land
 * between the left and right throws and its mirror far outside them. The marks are split into a left and a right group
 * (two-means); the middle of the pattern is halfway between the two groups' medians, and the box moves sideways to put
 * its center line there (a pattern with one column of throws keeps the box where it is). The target is then at the
 * median distance from that line, at the median height. Null with too few marks or a box with no size.
 */
fun suggestSetup(
    box: PatternBox,
    marks: List<Xy>,
): SuggestedSetup? {
    val widthPx = box.x2 - box.x1
    val heightPx = box.y2 - box.y1
    if (marks.size < MIN_MARKS_FOR_SUGGESTION || !(widthPx > 0) || !(heightPx > 0)) return null
    val (left, right) = splitInTwo(marks.map { it.xPx })
    var placed = box
    var boxMoved = false
    if (left.isNotEmpty() && right.isNotEmpty()) {
        val leftXPx = median(left)
        val rightXPx = median(right)
        if (rightXPx - leftXPx >= MIN_CLUSTER_GAP_FRAC * widthPx) {
            val shiftPx = (leftXPx + rightXPx) / 2 - centerXPx(box)
            if (shiftPx != 0.0) {
                placed = PatternBox(box.x1 + shiftPx, box.y1, box.x2 + shiftPx, box.y2)
                boxMoved = true
            }
        }
    }
    val cx = centerXPx(placed)
    val dxPx = median(marks.map { abs(it.xPx - cx) })
    val yPx = median(marks.map { it.yPx })
    return SuggestedSetup(placed, Place(dxPx / (widthPx / 2), (yPx - placed.y1) / heightPx), boxMoved)
}

/** One reading of a [Countdown]. */
data class CountdownTick(
    val secondsLeft: Int,
    val changed: Boolean,
    val finished: Boolean,
)

/** A countdown on wall-clock milliseconds. */
class Countdown {
    private var endMs: Double? = null
    private var lastShown: Int? = null

    val running: Boolean get() = endMs != null

    fun start(
        nowMs: Double,
        seconds: Double = DEFAULT_COUNTDOWN_SEC,
    ) {
        endMs = nowMs + seconds * MS_PER_SEC
        lastShown = null
    }

    /** Pushes the end back by [ms] (the clock stands still while a clip is paused). */
    fun extend(ms: Double) {
        val end = endMs
        if (end != null && ms > 0) endMs = end + ms
    }

    /** The milliseconds left at [nowMs], never below 0; null when not running. */
    fun leftMs(nowMs: Double): Double? = endMs?.let { max(0.0, it - nowMs) }

    fun cancel() {
        endMs = null
        lastShown = null
    }

    /**
     * The whole seconds left, rounded up (5, 4, ... 1), and whether this is a new number since the last call (for a
     * tick). `finished` is true once, when the time is up; the countdown then stops.
     */
    fun tick(nowMs: Double): CountdownTick? {
        val end = endMs ?: return null
        val leftMs = end - nowMs
        if (leftMs <= 0) {
            cancel()
            return CountdownTick(0, changed = true, finished = true)
        }
        val secondsLeft = ceil(leftMs / MS_PER_SEC).toInt()
        val changed = secondsLeft != lastShown
        lastShown = secondsLeft
        return CountdownTick(secondsLeft, changed, finished = false)
    }

    private companion object {
        const val MS_PER_SEC = 1000.0
    }
}
