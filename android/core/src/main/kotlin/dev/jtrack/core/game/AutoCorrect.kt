package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import dev.jtrack.core.util.jsHypot
import dev.jtrack.core.util.median

/**
 * Auto-correcting the targets early in a round. Port of `src/game/autoCorrect.ts`. Pure: times are seconds of footage
 * on the round timeline, positions unmirrored video pixels.
 *
 * [WINDOW_SEC] after the first scored throw of a run (or as soon after as there are enough throws), both targets are
 * shifted together by how far the throws peaked from them, and the peaks measured are scored again against the shifted
 * targets. That happens once per run: a drop before the correction is taken starts the measurement over, but after it
 * nothing more is corrected.
 */
const val WINDOW_SEC = 5.0

/** A peak is found a little after its apex: a quiet stretch is only a drop this much later. */
const val PEAK_LAG_SEC = 0.4

/** Fewest scored throws a correction is made from, when there are some on each side. */
const val MIN_THROWS = 4

/** Fewest when they are all on one side of the center line ([oneSidedShift]). */
const val MIN_THROWS_ONE_SIDED = 8

/** Each group of a pattern that is all on one side has at least this share of its throws... */
const val MIN_GROUP_SHARE = 0.25

/** ...and the groups are at least this many target radii apart; else it is one column of throws. */
const val MIN_GROUP_GAP_RADII = 0.5

/** A shift smaller than this many target radii is not worth moving for. */
const val MIN_SHIFT_RADII = 0.1

data class Shift(
    val dxPx: Double,
    val dyPx: Double,
)

/** A peak of the run, with what is needed to score it again. */
data class RunPeak(
    val peak: Peak,
    /** The targets it was scored against. */
    val targets: TargetPair,
    /** The apex on the round timeline, and the timeline's segment (see [RoundThrow]). */
    val tSec: Double,
    val segment: Int,
    /** Null for a peak too low to count. */
    val result: HitResult?,
    /** The share of their radius it was judged against (a sniper round); 1 if not set. */
    val radiusScale: Double = 1.0,
    /** The throw rate against the metronome when it was thrown; kept so a rebuild keeps the counts. */
    val tempo: TempoClass? = null,
    /** What its points are multiplied by; it does not depend on the targets, so a rebuild keeps it. */
    val multiplier: Int = 1,
    /** The picture's scale it was judged with ([HitOptions.pxPerCm]). */
    val pxPerCm: Double? = null,
)

/**
 * The shift that centers the targets on the throws: each side's median offset from its target, then the average of the
 * two sides, so uneven numbers of throws do not bias it. Only hits and misses count. Null with too few of them or none
 * on one side.
 */
fun correctionShift(results: List<HitResult>): Shift? {
    val left = results.filter { it.side == Side.LEFT }
    val right = results.filter { it.side == Side.RIGHT }
    if (results.size < MIN_THROWS || left.isEmpty() || right.isEmpty()) return null

    fun meanOfSideMedians(of: (HitResult) -> Double): Double = (median(left.map(of)) + median(right.map(of))) / 2
    return Shift(meanOfSideMedians { it.dxPx }, meanOfSideMedians { it.dyPx })
}

/**
 * The shift for targets so far off that every throw is on one side of their center line, where [correctionShift] has
 * nothing to compare. The throws are split into a left and a right group, as Suggest targets does, and the center line
 * goes halfway between the groups' medians, the targets to the median height. Null with too few throws, throws on both
 * sides, a single column of throws, or half of them hits: that is someone who does throw to one side only. The peaks
 * must share one target pair.
 */
fun oneSidedShift(peaks: List<RunPeak>): Shift? {
    val results = peaks.mapNotNull { it.result }
    val first = results.firstOrNull() ?: return null
    if (results.size < MIN_THROWS_ONE_SIDED || results.any { it.side != first.side }) return null
    if (results.count { it.hit } * 2 >= results.size) return null
    val targets = peaks[0].targets
    val (left, right) = splitInTwo(results.map { it.peak.xPx })
    if (minOf(left.size, right.size) < MIN_GROUP_SHARE * results.size) return null
    val leftXPx = median(left)
    val rightXPx = median(right)
    if (rightXPx - leftXPx < MIN_GROUP_GAP_RADII * first.radiusPx) return null
    return Shift(
        (leftXPx + rightXPx) / 2 - (targets.left.xPx + targets.right.xPx) / 2,
        median(results.map { it.dyPx }),
    )
}

fun isWorthMoving(
    shift: Shift,
    radiusPx: Double,
): Boolean = jsHypot(shift.dxPx, shift.dyPx) >= MIN_SHIFT_RADII * radiusPx

fun translatePair(
    pair: TargetPair,
    shift: Shift,
): TargetPair {
    fun move(c: Circle) = Circle(c.xPx + shift.dxPx, c.yPx + shift.dyPx, c.radiusPx)
    return TargetPair(move(pair.left), move(pair.right))
}

/**
 * The peaks scored again as if their targets had been [shift] from where they were (each keeps the radius it was
 * thrown at). A peak that was too low may now count, and the reverse. [pxPerCm] is a better scale than they had, if
 * any.
 */
fun rescore(
    peaks: List<RunPeak>,
    shift: Shift,
    pxPerCm: Double? = null,
): List<RunPeak> =
    peaks.map { p ->
        val targets = translatePair(p.targets, shift)
        val scale = pxPerCm ?: p.pxPerCm
        val options = HitOptions(radiusScale = p.radiusScale, pxPerCm = scale)
        p.copy(targets = targets, result = evaluatePeak(p.peak, targets, options), pxPerCm = scale)
    }

/** The run's stats and its dashboard throws. */
class RebuiltRun(
    val stats: SessionStats,
    val throws: List<RoundThrow>,
)

/** The run's stats and dashboard throws, built afresh from its peaks (after [rescore]). */
fun rebuildRun(
    peaks: List<RunPeak>,
    timeline: RoundTimeline,
): RebuiltRun {
    var stats = emptyStats()
    val throws = ArrayList<RoundThrow>()
    for (p in peaks) {
        val result = p.result ?: continue
        stats = addBonus(addResult(stats, result, p.tempo), (p.multiplier - 1) * result.score)
        // The time and segment the peak had when it was thrown, not the timeline's now.
        throws.add(roundThrow(result, timeline, p.multiplier).copy(tSec = p.tSec, segment = p.segment))
    }
    return RebuiltRun(stats, throws)
}

/** What [AutoCorrector.take] says: how far to move, and where in the run the peaks it measured begin. */
data class Correction(
    val shift: Shift,
    val from: Int,
)

/** The peaks of a [Correction] as they were, as they are now, and the whole run with them replaced. */
class Applied(
    val before: List<RunPeak>,
    val after: List<RunPeak>,
    val run: List<RunPeak>,
)

/** Collects a run's peaks and says when and how far to move the targets. */
class AutoCorrector {
    private var on = false

    /** Measuring toward a correction; false once it is taken. */
    private var measuring = false

    /** The run's one correction has been taken: nothing more is measured. */
    private var corrected = false
    private val peaks = ArrayList<RunPeak>()

    /** Index of the first peak of the current measurement. */
    private var from = 0

    /** The last scored throw since the run began or the last drop; null if none. */
    private var lastThrowSec: Double? = null

    /** A run begins. */
    fun arm() {
        on = true
        clear()
    }

    /** The run is over, or the targets were set by hand: nothing more until the next [arm]. */
    fun disarm() {
        on = false
        clear()
    }

    /** Forgets the peaks (the stats were reset); the measurement starts over. */
    fun clear() {
        measuring = on
        peaks.clear()
        from = 0
        lastThrowSec = null
        corrected = false
    }

    /** On for this run and not yet corrected: its peaks are to be added. */
    val active: Boolean get() = on && !corrected

    fun add(peak: RunPeak) {
        if (!on) return
        if (peak.result != null) {
            // The apexes decide: this throw may come after a drop that the clock has not shown yet.
            val last = lastThrowSec
            if (last != null && peak.tSec - last >= DROP_SEC) startOver()
            lastThrowSec = peak.tSec
        }
        peaks.add(peak)
    }

    /** The run's peaks, scored again with a better scale, take the place of those added so far. */
    fun replace(run: List<RunPeak>) {
        check(run.size == peaks.size) { "the same peaks, in the same order" }
        peaks.clear()
        peaks.addAll(run)
    }

    /** At round time [nowSec], notices a drop before the correction: the measurement starts over. */
    fun checkDrop(nowSec: Double) {
        val last = lastThrowSec
        if (last != null && nowSec - last >= DROP_SEC + PEAK_LAG_SEC) {
            startOver()
            lastThrowSec = null
        }
    }

    private fun startOver() {
        if (corrected) return
        from = peaks.size
    }

    /**
     * At round time [nowSec]: null until the window has passed and there are enough throws. Then, once, the
     * correction.
     */
    fun take(nowSec: Double): Correction? {
        if (!measuring) return null
        val measured = peaks.subList(from, peaks.size)
        val results = measured.mapNotNull { it.result }
        val first = measured.firstOrNull { it.result != null }
        if (first == null || nowSec - first.tSec < WINDOW_SEC) return null
        val shift = correctionShift(results) ?: oneSidedShift(measured) ?: return null
        measuring = false
        corrected = true
        return Correction(shift, from)
    }

    /**
     * The targets moved by the correction's shift: scores the peaks from its `from` on again. Returns those as they
     * were and as they are now, and the whole run with them replaced.
     */
    fun apply(correction: Correction): Applied {
        val before = peaks.subList(correction.from, peaks.size).toList()
        val after = rescore(before, correction.shift)
        peaks.subList(correction.from, peaks.size).clear()
        peaks.addAll(after)
        return Applied(before, after, peaks.toList())
    }
}
