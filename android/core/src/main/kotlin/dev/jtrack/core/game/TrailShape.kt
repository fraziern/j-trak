package dev.jtrack.core.game

import dev.jtrack.core.util.jsHypot
import kotlin.math.max
import kotlin.math.min

/**
 * Geometry for the feedback trails. Port of `src/game/trailShape.ts`. Pure: the UI draws what this returns.
 * Everything is in unmirrored video pixels, as the tracker's positions are.
 */
data class TrailSample(
    val tSec: Double,
    val xPx: Double,
    val yPx: Double,
    /** The filter restarted here: it does not connect to the sample before it. */
    val gap: Boolean = false,
)

data class Pt(
    val xPx: Double,
    val yPx: Double,
)

/** A trail point with its time. */
data class TimedPt(
    val xPx: Double,
    val yPx: Double,
    val tSec: Double,
)

/** The trail looks, by the web's numbers. The web's 1 (Comet) is left out: a saved 1 becomes the default look. */
enum class TrailStyle(
    /** The number the settings save it under. */
    val value: Int,
    val label: String,
) {
    OFF(0, "Off"),
    BALL_COLOR(2, "2 \u00b7 Ball color"),
    BEADS(3, "3 \u00b7 Beads"),
    NEON(4, "4 \u00b7 Neon"),
    PSYCHEDELIC(5, "5 \u00b7 Psychedelic"),
    ;

    companion object {
        /** The look saved under [v], or null for anything else (the web's `isTrailStyle`). */
        fun fromValue(v: Double?): TrailStyle? = entries.firstOrNull { v != null && it.value.toDouble() == v }
    }
}

val DEFAULT_TRAIL_STYLE = TrailStyle.BALL_COLOR

/**
 * The recent path of a ball, oldest first: the samples of the last [windowSec] since the filter last restarted, with
 * the newest [gapPx] of path cut off so the trail ends behind the ball and never covers it. Empty when the path is not
 * longer than the gap.
 */
fun trailPath(
    trail: List<TrailSample>,
    windowSec: Double,
    gapPx: Double,
): List<TimedPt> {
    val newest = trail.lastOrNull() ?: return emptyList()
    val kept = ArrayList<TrailSample>()
    for (i in trail.indices.reversed()) {
        val p = trail[i]
        if (newest.tSec - p.tSec > windowSec) break
        kept.add(p)
        if (p.gap) break // the path starts here
    }
    kept.reverse()
    if (kept.size < 2) return emptyList()
    if (!(gapPx > 0)) return kept.map { TimedPt(it.xPx, it.yPx, it.tSec) }
    // Walk back from the ball until `gapPx` of path is behind us, then keep the rest.
    var left = gapPx
    for (i in kept.size - 1 downTo 1) {
        val a = kept[i]
        val b = kept[i - 1]
        val d = jsHypot(a.xPx - b.xPx, a.yPx - b.yPx)
        if (d >= left && d > 0) {
            val f = left / d // how far back along this segment the cut is
            val cut =
                TimedPt(a.xPx + (b.xPx - a.xPx) * f, a.yPx + (b.yPx - a.yPx) * f, a.tSec + (b.tSec - a.tSec) * f)
            val rest = kept.subList(0, i).map { TimedPt(it.xPx, it.yPx, it.tSec) }
            return if (rest.isEmpty()) emptyList() else rest + cut
        }
        left -= d
    }
    return emptyList()
}

/** A smooth curve through the points (Catmull-Rom), [steps] points per original segment. */
fun smoothPath(
    points: List<Pt>,
    steps: Int = 4,
): List<Pt> {
    if (points.size < 3) return points.map { Pt(it.xPx, it.yPx) }
    val out = ArrayList<Pt>()

    fun at(i: Int): Pt = points[min(points.size - 1, max(0, i))]
    for (i in 0 until points.size - 1) {
        val p0 = at(i - 1)
        val p1 = at(i)
        val p2 = at(i + 1)
        val p3 = at(i + 2)
        for (s in 0 until steps) {
            val t = s.toDouble() / steps
            val t2 = t * t
            val t3 = t2 * t

            fun f(
                a: Double,
                b: Double,
                c: Double,
                d: Double,
            ): Double = 0.5 * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
            out.add(Pt(f(p0.xPx, p1.xPx, p2.xPx, p3.xPx), f(p0.yPx, p1.yPx, p2.yPx, p3.yPx)))
        }
    }
    val last = points.last()
    out.add(Pt(last.xPx, last.yPx))
    return out
}

/** The two edges of a ribbon. */
class Ribbon(
    val left: List<Pt>,
    val right: List<Pt>,
)

/**
 * The two edges of a ribbon along the path, [tailWidthPx] wide at the first point and [headWidthPx] at the last,
 * easing between (smoothly, so the taper has no kink).
 */
fun ribbonEdges(
    points: List<Pt>,
    tailWidthPx: Double,
    headWidthPx: Double,
): Ribbon {
    val left = ArrayList<Pt>()
    val right = ArrayList<Pt>()
    val n = points.size
    for (i in 0 until n) {
        val p = points[i]
        val a = points[max(0, i - 1)]
        val b = points[min(n - 1, i + 1)]
        val dx = b.xPx - a.xPx
        val dy = b.yPx - a.yPx
        val h = jsHypot(dx, dy)
        val len = if (h == 0.0) 1.0 else h
        val u = if (n > 1) i.toDouble() / (n - 1) else 1.0
        val ease = u * u * (3 - 2 * u)
        val half = (tailWidthPx + (headWidthPx - tailWidthPx) * ease) / 2
        left.add(Pt(p.xPx - (dy / len) * half, p.yPx + (dx / len) * half))
        right.add(Pt(p.xPx + (dy / len) * half, p.yPx - (dx / len) * half))
    }
    return Ribbon(left, right)
}

/** Points [stepPx] apart along the path (the first point, then every [stepPx] of length). */
fun resampleByDistance(
    points: List<Pt>,
    stepPx: Double,
): List<Pt> {
    val first = points.firstOrNull()
    if (first == null || !(stepPx > 0)) return emptyList()
    val out = arrayListOf(first)
    var carry = 0.0
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        val d = jsHypot(b.xPx - a.xPx, b.yPx - a.yPx)
        var at = stepPx - carry
        while (at <= d) {
            val f = at / d
            out.add(Pt(a.xPx + (b.xPx - a.xPx) * f, a.yPx + (b.yPx - a.yPx) * f))
            at += stepPx
        }
        carry = d - (at - stepPx)
    }
    return out
}
