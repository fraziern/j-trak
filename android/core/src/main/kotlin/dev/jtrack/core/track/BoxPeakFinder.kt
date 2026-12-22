package dev.jtrack.core.track

import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.identityClassIds
import dev.jtrack.core.util.jsHypot
import dev.jtrack.core.util.requireNumber
import kotlin.math.abs
import kotlin.math.max

/** Options of [BoxPeakFinder]. The pixel ones are for a 720 px high frame; [boxPeakOptionsForFrame] scales them. */
data class BoxPeakOptions(
    /** How far back boxes are used. */
    val windowSec: Double = 0.45,
    /** Boxes on the parabola, at least, and the time from the first to the last. */
    val minBoxes: Int = 4,
    val minSpanSec: Double = 0.15,
    /**
     * The boxes must reach at least this far before and after the apex: a fall alone only extrapolates one. Short, as
     * is [waitSec], so the peak (and its tone) comes sooner: 0.04 and 0.1 s gave a median 130 ms after the apex on the
     * phone, these 113 ms, with the same recall and extras in replay.
     */
    val minSideSec: Double = 0.02,
    /** Largest residual of the fit: this, or [maxRmsBallFrac] of the ball's size if that is more. */
    val maxRmsPx: Double = 4.0,
    val maxRmsBallFrac: Double = 0.1,
    /**
     * The gravity the boxes themselves show may differ from the known one by this share. A ball carried by a hand can
     * follow a parabola for a moment, but seldom this one.
     */
    val maxGravityError: Double = 0.15,
    /** Share of the detector rounds with a box of the color, between the first and last box used, that must fit. */
    val minFitShare: Double = 0.75,
    /**
     * A hand never moves a ball as high as a throw: an apex must be within this share of the way from the usual apex
     * (0) down to the hands (1). Both are learned from the last [heightMemorySec], once there are [minHeightPeaks].
     */
    val maxDropToHands: Double = 0.5,
    /**
     * The same for the trail's peaks, stricter: a track lost at the catch and picked up again late fits a peak 0.1 s
     * early and well below the throw's apex. Such a peak is dropped, so the boxes can report the throw.
     */
    val maxTrailDropToHands: Double = 0.35,
    val heightMemorySec: Double = 8.0,
    val minHeightPeaks: Int = 4,
    /** Wait this long after the apex, so the trail's peak comes first, and give up after [maxStaleSec]. */
    val waitSec: Double = 0.03,
    val maxStaleSec: Double = 0.35,
    /** Two peaks of a color this close in time are one throw, whatever the position. */
    val sameThrowSec: Double = 0.15,
    /** ... and up to this far apart in time if they are also within [samePlacePx]. */
    val minPeakGapSec: Double = 0.3,
    val samePlacePx: Double = 100.0,
    /** Peaks of different colors this close in time and place are one ball whose color was misread. */
    val sameBallSec: Double = 0.1,
    val sameBallPx: Double = 40.0,
)

fun boxPeakOptionsForFrame(heightPx: Double): BoxPeakOptions {
    requireNumber("heightPx", heightPx)
    val s = heightPx / 720
    val d = BoxPeakOptions()
    return d.copy(maxRmsPx = d.maxRmsPx * s, samePlacePx = d.samePlacePx * s, sameBallPx = d.sameBallPx * s)
}

/**
 * Finds the apexes the trail's [PeakDetector] cannot report because the track was lost, or born too late to be seen
 * rising: fits the detector's own boxes of each ball color with a parabola (gravity fixed), without the tracker.
 * Android only: the web app has no such step (it is mirrored there only if it proves itself here).
 *
 * The trail's peaks pass first, unless one is too low to be a throw's apex ([BoxPeakOptions.maxTrailDropToHands]); a
 * box peak is added only for a throw that has none. Pure; media seconds.
 */
class BoxPeakFinder(
    private val opt: BoxPeakOptions = BoxPeakOptions(),
    /** Called for each peak that was added. */
    private val onAdded: ((Peak) -> Unit)? = null,
    /** Called for each trail peak dropped for being too low (nearer the hands than a throw's apex). */
    private val onTooLow: ((Peak) -> Unit)? = null,
) {
    private class BoxPoint(
        val tSec: Double,
        val xPx: Double,
        val yPx: Double,
        val sizePx: Double,
    )

    private val boxes = mutableMapOf<Int, MutableList<BoxPoint>>()
    private val recent = mutableListOf<Peak>()

    /** Heights (time, y) of the peaks reported lately, and of all the boxes: the usual apex and the hands. */
    private val apexHeights = ArrayDeque<Pair<Double, Double>>()
    private val boxHeights = ArrayDeque<Pair<Double, Double>>()
    private var lastNowSec = Double.NEGATIVE_INFINITY

    fun reset() {
        boxes.clear()
        recent.clear()
        apexHeights.clear()
        boxHeights.clear()
        lastNowSec = Double.NEGATIVE_INFINITY
    }

    /** One detector round for the frame at [tSec]: the boxes the tracker got. */
    fun detections(
        tSec: Double,
        detections: List<Detection>,
    ) {
        for (d in detections) {
            if (d.classId !in identityClassIds) continue
            val b = d.box
            val size = max(b.x2 - b.x1, b.y2 - b.y1)
            boxHeights.addLast(Pair(tSec, (b.y1 + b.y2) / 2))
            boxes
                .getOrPut(d.classId) { mutableListOf() }
                .add(BoxPoint(tSec, (b.x1 + b.x2) / 2, (b.y1 + b.y2) / 2, size))
        }
    }

    /**
     * One frame: [trailPeaks] are the [PeakDetector]'s for it. Returns them, less any that a box peak has already
     * reported or that are too low, plus the box peaks that are due.
     */
    fun update(
        tNowSec: Double,
        trailPeaks: List<Peak>,
        tracks: List<Track>,
        gPxPerS2: Double,
    ): List<Peak> {
        if (tNowSec < lastNowSec) reset()
        lastNowSec = tNowSec
        recent.removeAll { tNowSec - it.tSec > KEEP_SEC }
        for (heights in listOf(apexHeights, boxHeights)) {
            while (heights.isNotEmpty() && tNowSec - heights.first().first > opt.heightMemorySec) heights.removeFirst()
        }
        val out = mutableListOf<Peak>()
        for (p in trailPeaks) {
            if (recent.any { it.samples == BOX_PEAK && sameThrow(it, p) }) continue
            if (isHandHigh(p.yPx, opt.maxTrailDropToHands)) {
                onTooLow?.invoke(p)
                continue
            }
            out.add(p)
            recent.add(p)
            apexHeights.addLast(Pair(p.tSec, p.yPx))
        }
        for ((classId, points) in boxes) {
            points.removeAll { tNowSec - it.tSec > opt.windowSec }
            val fit = bestFit(points, gPxPerS2) ?: continue
            val ageSec = tNowSec - fit.tSec
            if (ageSec < opt.waitSec || ageSec > opt.maxStaleSec) continue
            val peak =
                Peak(trackOf(classId, tracks), classId, fit.tSec, fit.xPx, fit.yPx, tNowSec, fit.rmsPx, fit.samples)
            if (recent.any { sameThrow(it, peak) } || isHandHigh(peak.yPx, opt.maxDropToHands)) continue
            recent.add(peak.copy(samples = BOX_PEAK))
            apexHeights.addLast(Pair(peak.tSec, peak.yPx))
            out.add(peak)
            onAdded?.invoke(peak)
        }
        return out.sortedBy { it.tSec }
    }

    /** Whether a trail apex at [yPx] is too low to be a throw's ([BoxPeakOptions.maxTrailDropToHands]): `PeakDetector`'s hook. */
    fun trailTooLow(yPx: Double): Boolean = isHandHigh(yPx, opt.maxTrailDropToHands)

    /**
     * Whether an apex at [yPx] is more than [maxDrop] of the way from the usual apex down to the hands. False until
     * both are known.
     */
    private fun isHandHigh(
        yPx: Double,
        maxDrop: Double,
    ): Boolean {
        if (apexHeights.size < opt.minHeightPeaks) return false
        val apexes = apexHeights.map { it.second }.sorted()
        val apexPx = apexes[apexes.size / 2]
        // The lowest boxes are the balls in the hands; not the very lowest, which may be a drop.
        val lows = boxHeights.map { it.second }.sorted()
        val handsPx = lows[((lows.size - 1) * HANDS_QUANTILE).toInt()]
        return yPx > apexPx + maxDrop * (handsPx - apexPx)
    }

    private fun sameThrow(
        a: Peak,
        b: Peak,
    ): Boolean {
        val dtSec = abs(a.tSec - b.tSec)
        val distPx = jsHypot(a.xPx - b.xPx, a.yPx - b.yPx)
        return if (a.classId == b.classId) {
            dtSec < opt.sameThrowSec || (dtSec < opt.minPeakGapSec && distPx < opt.samePlacePx)
        } else {
            dtSec < opt.sameBallSec && distPx < opt.sameBallPx
        }
    }

    /** The color's active track, whose trail draws the arc; 0 (no arc) when it has none. */
    private fun trackOf(
        classId: Int,
        tracks: List<Track>,
    ): Int = tracks.firstOrNull { it.id > 0 && it.status == TrackStatus.ACTIVE && it.classId == classId }?.id ?: 0

    /**
     * The parabola through the most boxes, refitted to them. Gravity is known, so two boxes give a candidate; the
     * boxes off it (another object of the color, the hand before the throw) are left out.
     */
    private fun bestFit(
        points: List<BoxPoint>,
        gPxPerS2: Double,
    ): ApexFit? {
        if (points.size < opt.minBoxes || !(gPxPerS2 > 0)) return null
        val sizePx = points.map { it.sizePx }.sorted()[points.size / 2]
        val limitPx = max(opt.maxRmsPx, opt.maxRmsBallFrac * sizePx)
        var best: ApexFit? = null
        for (i in points.indices) {
            for (j in i + 1 until points.size) {
                if (points[j].tSec - points[i].tSec < opt.minSpanSec / 2) continue
                val on = onParabola(points, points[i], points[j], gPxPerS2, OUTLIER_LIMITS * limitPx)
                if (on.size < max(opt.minBoxes, best?.samples ?: 0)) continue
                val trail = on.map { TrailPoint(it.tSec, it.xPx, it.yPx) }
                val fit = fitApex(trail, gPxPerS2, opt.minBoxes) ?: continue
                if (fit.rmsPx > limitPx || !covers(points, on, fit) || !inFreeFall(on, gPxPerS2)) continue
                val b = best
                if (b == null || fit.samples > b.samples || fit.rmsPx < b.rmsPx) best = fit
            }
        }
        return best
    }

    /** Whether the height of the boxes, fitted with gravity free, curves as gravity does. */
    private fun inFreeFall(
        on: List<BoxPoint>,
        gPxPerS2: Double,
    ): Boolean {
        val n = on.size
        val meanSec = on.sumOf { it.tSec } / n
        val tau = on.map { it.tSec - meanSec }
        val s2 = tau.sumOf { it * it }
        val s3 = tau.sumOf { it * it * it }
        // tau^2 with its mean and its slope taken out: what only the curvature can explain.
        val q = tau.map { it * it - s2 / n - s3 / s2 * it }
        val qq = q.sumOf { it * it }
        if (!(qq > 0)) return false
        val g = 2 * q.indices.sumOf { q[it] * on[it].yPx } / qq
        return abs(g - gPxPerS2) <= opt.maxGravityError * gPxPerS2
    }

    private fun covers(
        points: List<BoxPoint>,
        on: List<BoxPoint>,
        fit: ApexFit,
    ): Boolean {
        val firstSec = on.first().tSec
        val lastSec = on.last().tSec
        if (lastSec - firstSec < opt.minSpanSec) return false
        if (fit.tSec - firstSec < opt.minSideSec || lastSec - fit.tSec < opt.minSideSec) return false
        val rounds = points.filter { it.tSec in firstSec..lastSec }.distinctBy { it.tSec }.size
        return on.size >= opt.minFitShare * rounds
    }

    /** The boxes within [tolPx] of the parabola through [a] and [b], at most one (the nearest) per detector round. */
    private fun onParabola(
        points: List<BoxPoint>,
        a: BoxPoint,
        b: BoxPoint,
        gPxPerS2: Double,
        tolPx: Double,
    ): List<BoxPoint> {
        val dt = b.tSec - a.tSec
        val vx = (b.xPx - a.xPx) / dt
        val vy = (b.yPx - a.yPx) / dt - 0.5 * gPxPerS2 * dt
        val on = mutableListOf<BoxPoint>()
        var lastOffPx = 0.0
        for (p in points) {
            val t = p.tSec - a.tSec
            val offPx = jsHypot(p.xPx - (a.xPx + vx * t), p.yPx - (a.yPx + vy * t + 0.5 * gPxPerS2 * t * t))
            if (offPx > tolPx) continue
            if (on.lastOrNull()?.tSec == p.tSec) {
                if (offPx >= lastOffPx) continue
                on.removeAt(on.lastIndex)
            }
            on.add(p)
            lastOffPx = offPx
        }
        return on
    }

    private companion object {
        /** How long reported peaks are remembered. */
        const val KEEP_SEC = 1.0

        /** A box counts as on the candidate parabola within this many residual limits. */
        const val OUTLIER_LIMITS = 2.0

        const val HANDS_QUANTILE = 0.9

        /** Marks, in [recent] only, a peak this class added. */
        const val BOX_PEAK = -1
    }
}
