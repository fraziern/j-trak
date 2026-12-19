package dev.jtrack.core.track

import dev.jtrack.core.util.requireNumber
import dev.jtrack.core.util.requireNumbers
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One detected apex of a throw. */
data class Peak(
    val trackId: Int,
    /** The track's color class, so the caller can tell the balls apart. */
    val classId: Int,
    /** The apex time, sub-frame (not the time it was detected). */
    val tSec: Double,
    /** Where the ball is at the apex. */
    val xPx: Double,
    val yPx: Double,
    /** When it was detected: the frame time of the update that reported it. */
    val detectedSec: Double,
    /** RMS residual of the fit (x and y together) and the samples it used. */
    val rmsPx: Double,
    val samples: Int,
)

/** Options of [PeakDetector]; the same names, meanings and defaults as the web app's `PeakDetectorOptions`. */
data class PeakDetectorOptions(
    val windowsSec: List<Double> = listOf(0.4, 0.3, 0.22, 0.16, 0.12),
    val minSamples: Int = 6,
    val maxRmsPx: Double = 4.0,
    val maxRmsBallFrac: Double = 0.18,
    val risingMarginSec: Double = 0.025,
    val rearmAfterSec: Double = 0.15,
    val maxStaleSec: Double = 0.25,
    val maxTrailAgeSec: Double = 0.1,
    val minPeakGapSec: Double = 0.3,
    val maxSinceRisingSec: Double = 0.45,
)

/**
 * A late fit (an apex reported by the first clean fit after it) needs at least this much of its window before the
 * apex, and a residual of at most this share of the limit: it was not seen rising, so it must be cleaner.
 */
private const val LATE_FIT_MIN_BEFORE_SEC = 0.05
private const val LATE_FIT_RMS_FRAC = 0.5

/** ... and the fits were lost no longer than this ago (a caught ball's old flag must not report a later fall). */
private const val LATE_FIT_MAX_LOSS_SEC = 0.5
private const val RMS_SLACK_FACTOR = 1.5
private const val RMS_SLACK_PX = 0.5

class ApexFit(
    val tSec: Double,
    val xPx: Double,
    val yPx: Double,
    val rmsPx: Double,
    val samples: Int,
    /** Time of the first point used. */
    val startSec: Double,
)

/**
 * The apex of the parabola of height through the points, with gravity fixed at [gPxPerS2], and the ball's x there (a
 * straight line in x). Null when there are fewer than [minSamples] points, they span no time, or gravity is not
 * positive. Port of `fitApex`.
 */
fun fitApex(
    points: List<TrailPoint>,
    gPxPerS2: Double,
    minSamples: Int = 6,
): ApexFit? {
    val n = points.size
    if (n < minSamples || !(gPxPerS2 > 0)) return null
    var t0 = 0.0
    for (p in points) t0 += p.tSec
    t0 /= n
    // z = y - g tau^2 / 2 is a line in tau (centered on the mean time, so the sums decouple).
    var sumZ = 0.0
    var sumX = 0.0
    var sumTauZ = 0.0
    var sumTauX = 0.0
    var sumTau2 = 0.0
    for (p in points) {
        val tau = p.tSec - t0
        val z = p.yPx - 0.5 * gPxPerS2 * tau * tau
        sumZ += z
        sumX += p.xPx
        sumTauZ += tau * z
        sumTauX += tau * p.xPx
        sumTau2 += tau * tau
    }
    if (!(sumTau2 > 0)) return null
    val c0 = sumZ / n
    val c1 = sumTauZ / sumTau2
    val a = sumX / n
    val b = sumTauX / sumTau2
    var sumSq = 0.0
    for (p in points) {
        val tau = p.tSec - t0
        val ry = p.yPx - (c0 + c1 * tau + 0.5 * gPxPerS2 * tau * tau)
        val rx = p.xPx - (a + b * tau)
        sumSq += ry * ry + rx * rx
    }
    val tauStar = -c1 / gPxPerS2
    return ApexFit(
        tSec = t0 + tauStar,
        xPx = a + b * tauStar,
        yPx = c0 - (c1 * c1) / (2 * gPxPerS2),
        rmsPx = sqrt(sumSq / n),
        samples = n,
        startSec = points.firstOrNull()?.tSec ?: t0,
    )
}

/** Options for a frame of the given height: the pixel residual limit scales with it. */
fun peakOptionsForFrame(heightPx: Double): PeakDetectorOptions {
    requireNumber("heightPx", heightPx)
    // minSamples 4: a ball picked up in flight is fitted from its first few points (SPEC 7.3).
    return PeakDetectorOptions(maxRmsPx = (PeakDetectorOptions().maxRmsPx * heightPx) / 720, minSamples = 4)
}

private class TrackState {
    /** Seen rising since the last report: the next apex may be reported. */
    var armed = false

    /** May arm: no report yet, or the fall (or a gap in clean fits) after the last one was seen. */
    var rearmOk = true

    /** When the track was last seen rising with a clean fit before it lost its fits, apex not yet reported. */
    var lostArmedSec = Double.NEGATIVE_INFINITY

    /** Last time a clean fit existed. */
    var lastFitSec = Double.NEGATIVE_INFINITY

    /** Apex time of the last peak reported. */
    var lastPeakSec = Double.NEGATIVE_INFINITY
}

/**
 * Peak (apex) detector. Port of `src/track/peakDetector.ts` (see its header for the method): a linear least-squares
 * fit of the trail with gravity fixed, a peak once per throw, sub-frame. Pure; times are media seconds.
 */
class PeakDetector(
    private val opt: PeakDetectorOptions = PeakDetectorOptions(),
) {
    private var lastNowSec = Double.NEGATIVE_INFINITY
    private val states = mutableMapOf<Int, TrackState>()

    init {
        require(opt.windowsSec.isNotEmpty() && opt.windowsSec.all { it > 0 }) {
            "windowsSec must be a non-empty list of positive numbers"
        }
        requireNumbers(
            linkedMapOf(
                "minSamples" to opt.minSamples.toDouble(),
                "maxRmsPx" to opt.maxRmsPx,
                "risingMarginSec" to opt.risingMarginSec,
                "rearmAfterSec" to opt.rearmAfterSec,
                "maxStaleSec" to opt.maxStaleSec,
                "maxTrailAgeSec" to opt.maxTrailAgeSec,
                "minPeakGapSec" to opt.minPeakGapSec,
                "maxSinceRisingSec" to opt.maxSinceRisingSec,
            ),
        )
        // Zero turns the ball-size scaling off.
        requireNumber("maxRmsBallFrac", opt.maxRmsBallFrac, true)
    }

    /** Forget every track (a seek, a source switch). */
    fun reset() {
        states.clear()
        lastNowSec = Double.NEGATIVE_INFINITY
    }

    /**
     * One frame: [tNowSec] is the frame's time (the tracks have been advanced to it) and [gPxPerS2] the tracker's
     * learned gravity. Returns the peaks that have just been completed, oldest first (usually none). Time going
     * backwards resets the detector, as it does the tracker.
     */
    fun update(
        tNowSec: Double,
        tracks: List<Track>,
        gPxPerS2: Double,
    ): List<Peak> {
        require(tNowSec.isFinite()) { "tNowSec must be finite" }
        if (tNowSec < lastNowSec) reset()
        lastNowSec = tNowSec
        val peaks = mutableListOf<Peak>()
        val seen = mutableSetOf<Int>()
        for (track in tracks) {
            // Only a confirmed track in the air: a tentative, dormant (caught, hidden) or unconfirmed one has no apex.
            if (track.id <= 0 || track.status != TrackStatus.ACTIVE) continue
            seen.add(track.id)
            val state = states.getOrPut(track.id) { TrackState() }
            updateTrack(track, state, tNowSec, gPxPerS2, peaks)
        }
        states.keys.retainAll(seen)
        return peaks.sortedBy { it.tSec }
    }

    private fun updateTrack(
        track: Track,
        state: TrackState,
        tNowSec: Double,
        gPxPerS2: Double,
        peaks: MutableList<Peak>,
    ) {
        val newest = track.trail.lastOrNull()
        val stale = newest == null || tNowSec - newest.tSec > opt.maxTrailAgeSec
        val scaledPx = opt.maxRmsBallFrac * track.sizePx
        val limitPx = if (scaledPx.isFinite()) max(opt.maxRmsPx, scaledPx) else opt.maxRmsPx
        val fit = if (stale) null else bestFit(track.trail, tNowSec, gPxPerS2, limitPx)
        if (fit == null) {
            if (tNowSec - state.lastFitSec > opt.rearmAfterSec) {
                if (state.armed) state.lostArmedSec = state.lastFitSec
                state.armed = false
                state.rearmOk = true
            }
            return
        }
        state.lastFitSec = tNowSec
        if (fit.tSec > tNowSec + opt.risingMarginSec) {
            if (state.rearmOk) {
                state.armed = true
                state.lostArmedSec = Double.NEGATIVE_INFINITY
            }
        } else if (fit.tSec <= tNowSec) {
            reportIfPast(track, state, fit, tNowSec, limitPx, peaks)
        }
    }

    /** The fitted apex is not ahead of now: report it if the track was seen rising (or a clean late fit). */
    private fun reportIfPast(
        track: Track,
        state: TrackState,
        fit: ApexFit,
        tNowSec: Double,
        limitPx: Double,
        peaks: MutableList<Peak>,
    ) {
        // Normally the track was seen rising first. A filter restart just before the apex can leave too few points
        // for a fit until the apex has passed: then the first clean fit is the report, if the apex lies inside its
        // window (a fit of a fall alone only extrapolates one).
        val lateFit =
            state.rearmOk &&
                // The apex was still ahead when the fits were lost, and that was not long ago.
                fit.tSec >= state.lostArmedSec &&
                tNowSec - state.lostArmedSec <= LATE_FIT_MAX_LOSS_SEC &&
                fit.startSec <= fit.tSec - LATE_FIT_MIN_BEFORE_SEC &&
                fit.rmsPx <= LATE_FIT_RMS_FRAC * limitPx
        // Not flying up lately: no throw to report, and nothing consumed, so the next throw can arm. Measured at the
        // apex, not at the report: how late the fit arrives is not the ball's doing.
        val flying = fit.tSec - track.lastRisingSec <= opt.maxSinceRisingSec
        if ((state.armed || lateFit) && flying) {
            state.armed = false
            state.lostArmedSec = Double.NEGATIVE_INFINITY
            state.rearmOk = false
            if (tNowSec - fit.tSec <= opt.maxStaleSec && fit.tSec - state.lastPeakSec >= opt.minPeakGapSec) {
                state.lastPeakSec = fit.tSec
                peaks.add(
                    Peak(
                        trackId = track.id,
                        classId = track.classId,
                        tSec = fit.tSec,
                        xPx = fit.xPx,
                        yPx = fit.yPx,
                        detectedSec = tNowSec,
                        rmsPx = fit.rmsPx,
                        samples = fit.samples,
                    ),
                )
            }
        }
        // Clearly past the apex: the fall has been seen, so the next rise is a new throw.
        if (fit.tSec < tNowSec - opt.risingMarginSec) state.rearmOk = true
    }

    /** The longest trail window, from the last gap on, that is one clean parabola. */
    private fun bestFit(
        trail: List<TrailPoint>,
        tNowSec: Double,
        gPxPerS2: Double,
        maxRmsPx: Double,
    ): ApexFit? {
        // The trail from its last restart-gap on: a gap is a throw, a catch or a jump.
        var from = 0
        for (i in trail.indices.reversed()) {
            if (trail[i].gap) {
                from = i
                break
            }
        }
        // Fit every window. A longer one has less noise in it, but one that reaches back across a throw, a catch or a
        // filter restart has a kink the parabola cannot follow: take the longest window whose residual is close to
        // the best one's.
        val fits = mutableListOf<ApexFit>()
        for (windowSec in opt.windowsSec) {
            var start = from
            while (start < trail.size && trail[start].tSec < tNowSec - windowSec) start++
            val points = trail.subList(start, trail.size)
            if (points.size < opt.minSamples) continue
            val fit = fitApex(points, gPxPerS2, opt.minSamples)
            if (fit != null && fit.rmsPx <= maxRmsPx) fits.add(fit)
        }
        if (fits.isEmpty()) return null
        var best = Double.POSITIVE_INFINITY
        for (f in fits) best = min(best, f.rmsPx)
        return fits.firstOrNull { it.rmsPx <= RMS_SLACK_FACTOR * best + RMS_SLACK_PX }
    }
}
