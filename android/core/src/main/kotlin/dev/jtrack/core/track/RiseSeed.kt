package dev.jtrack.core.track

import dev.jtrack.core.util.jsHypot
import dev.jtrack.core.util.requireNumber
import kotlin.math.max

/**
 * Options of the tracker's rise seed (Android only, `TrackManagerOptions.riseSeed`; null turns it off). The pixel ones
 * are for a 720 px high frame; [riseSeedOptionsForFrame] scales them.
 *
 * A ball thrown from a hand is often lost by the tracker: its track fell at the catch, or restarts on each sparse box
 * of the rise, so the peak detector never sees it rising and the apex is reported late, from the boxes. When a box of
 * a ball color is not taken by a steady confirmed track, the color's recent boxes are fitted with a rising parabola;
 * if they fit, the color's track is put on it at once, its trail filled with those boxes.
 */
data class RiseSeedOptions(
    /** How far back the color's boxes are used. */
    val windowSec: Double = 0.35,
    /** Boxes on the parabola, at least (the new one included), and the time from the first to the last. */
    val minBoxes: Int = 3,
    val minSpanSec: Double = 0.1,
    /** Largest residual of the fit: this, or [maxRmsBallFrac] of the ball's size if that is more. */
    val maxRmsPx: Double = 4.0,
    val maxRmsBallFrac: Double = 0.1,
    /** The apex must be at least this far ahead of now, so the trail can still see the ball rising. */
    val minLeadSec: Double = 0.06,
    /** Velocity uncertainty of the seeded filter (the fit knows the velocity well). */
    val velocitySigmaPxPerS: Double = 150.0,
)

fun riseSeedOptionsForFrame(heightPx: Double): RiseSeedOptions {
    requireNumber("heightPx", heightPx)
    val d = RiseSeedOptions()
    return d.copy(
        maxRmsPx = d.maxRmsPx * heightPx / 720,
        velocitySigmaPxPerS = d.velocitySigmaPxPerS * heightPx / 720,
    )
}

/** A detector box of a ball color, kept for the rise seed. */
internal class SeedBox(
    val tSec: Double,
    val xPx: Double,
    val yPx: Double,
    val sizePx: Double,
)

/** A rising parabola through [boxes]; position and velocity at the newest box's time [tSec]. */
internal class RiseFit(
    val boxes: List<SeedBox>,
    val tSec: Double,
    val xPx: Double,
    val yPx: Double,
    val vxPxPerS: Double,
    val vyPxPerS: Double,
    val apexSec: Double,
)

/**
 * The rising parabola (gravity [gPxPerS2], y down) through [newest] and the most of [boxes] (time order, none after
 * it), or null if none fits as [opt] asks. Two boxes give a candidate; boxes off it are left out (the hand before the
 * throw, another object of the color), at most one per detector round.
 */
internal fun fitRise(
    boxes: List<SeedBox>,
    newest: SeedBox,
    gPxPerS2: Double,
    opt: RiseSeedOptions,
): RiseFit? {
    if (boxes.size < opt.minBoxes || !(gPxPerS2 > 0)) return null
    val sizePx = boxes.map { it.sizePx }.sorted()[boxes.size / 2]
    val limitPx = max(opt.maxRmsPx, opt.maxRmsBallFrac * sizePx)
    var best: List<SeedBox>? = null
    for (a in boxes) {
        val dt = newest.tSec - a.tSec
        if (dt < opt.minSpanSec / 2) continue
        val vx = (newest.xPx - a.xPx) / dt
        val vy = (newest.yPx - a.yPx) / dt - 0.5 * gPxPerS2 * dt
        val on = mutableListOf<SeedBox>()
        var lastOffPx = 0.0
        for (p in boxes) {
            val t = p.tSec - a.tSec
            val offPx = jsHypot(p.xPx - (a.xPx + vx * t), p.yPx - (a.yPx + vy * t + 0.5 * gPxPerS2 * t * t))
            if (offPx > OUTLIER_LIMITS * limitPx) continue
            if (on.lastOrNull()?.tSec == p.tSec) {
                if (offPx >= lastOffPx) continue
                on.removeAt(on.lastIndex)
            }
            on.add(p)
            lastOffPx = offPx
        }
        if (newest !in on || on.size < opt.minBoxes) continue
        if (best == null || on.size > best.size) best = on
    }
    val on = best ?: return null
    if (on.last().tSec - on.first().tSec < opt.minSpanSec) return null
    val fit = fitApex(on.map { TrailPoint(it.tSec, it.xPx, it.yPx) }, gPxPerS2, opt.minBoxes) ?: return null
    if (fit.rmsPx > limitPx) return null
    val meanSec = on.sumOf { it.tSec } / on.size
    val meanX = on.sumOf { it.xPx } / on.size
    val sTT = on.sumOf { (it.tSec - meanSec) * (it.tSec - meanSec) }
    val vxPxPerS = on.sumOf { (it.tSec - meanSec) * (it.xPx - meanX) } / sTT
    val tau = newest.tSec - fit.tSec
    // Rising: the apex is still ahead of the newest box.
    if (tau >= 0) return null
    return RiseFit(
        boxes = on,
        tSec = newest.tSec,
        xPx = fit.xPx + vxPxPerS * tau,
        yPx = fit.yPx + 0.5 * gPxPerS2 * tau * tau,
        vxPxPerS = vxPxPerS,
        vyPxPerS = gPxPerS2 * tau,
        apexSec = fit.tSec,
    )
}

/** A box counts as on the candidate parabola within this many residual limits. */
private const val OUTLIER_LIMITS = 2.0
