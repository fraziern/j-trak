package dev.jtrack.core.game

import dev.jtrack.core.detect.identityClassIds
import dev.jtrack.core.track.LogRecord
import dev.jtrack.core.track.Peak
import dev.jtrack.core.track.PeakOutcome
import dev.jtrack.core.track.ScoredTarget
import dev.jtrack.core.track.Track
import dev.jtrack.core.track.TrackLogWriter
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.track.confirmedTracks
import java.util.IdentityHashMap
import kotlin.math.max

// Scores the peaks the tracker finds (SPEC 3.4) and keeps what comes of them: the stats, the round's throws and arcs
// for its dashboard (SPEC 5.8, 8.1), the throw rate (SPEC 5.10), and the early correction of the targets (SPEC 5.9).
// Port of `src/game/roundScorer.ts`. Pure: no clock. The caller decides which peaks are scored, and shows and sounds
// the outcome.

/** What a peak is scored against. */
class ScoringSetup(
    val targets: TargetPair,
    /** The share of the targets' radius that counts (a sniper round), else 1. */
    val radiusScale: Double = 1.0,
    /** The metronome's BPM, or null while it is off. */
    val bpm: Double? = null,
    /** The tracks on screen and the gravity, for the throw's arc. */
    val tracks: List<Track> = emptyList(),
    val gravityPxPerS2: Double,
    /** The picture's scale, for points by the distance in cm (SPEC N12); null for the web app's points. */
    val pxPerCm: Double? = null,
)

class ScoredPeak(
    val result: HitResult,
    /** The throw rate against the metronome; null without it, or with too few throws. */
    val tempo: TempoClass?,
    /** The arcade messages it earned; their points are already counted. */
    val popups: List<ArcadePopup>,
)

/** Peaks by what scoring did with them, in this pass of the clip. */
data class PeakCounts(
    var hit: Int = 0,
    var miss: Int = 0,
    var low: Int = 0,
    var off: Int = 0,
) {
    fun add(
        outcome: PeakOutcome,
        by: Int,
    ) {
        when (outcome) {
            PeakOutcome.HIT -> hit += by
            PeakOutcome.MISS -> miss += by
            PeakOutcome.LOW -> low += by
            PeakOutcome.OFF -> off += by
        }
    }
}

/** The targets as auto-correct sees them: where they are, and a way to move them. */
interface ShiftableTargets {
    val circles: TargetPair?

    /** Moves them (less if the frame stops it); null when nothing can move. */
    fun shift(
        dxPx: Double,
        dyPx: Double,
    ): Shifted?
}

private fun outcomeOf(result: HitResult?): PeakOutcome =
    when {
        result == null -> PeakOutcome.LOW
        result.hit -> PeakOutcome.HIT
        else -> PeakOutcome.MISS
    }

private fun loggedTarget(result: HitResult?): ScoredTarget? =
    result?.let {
        ScoredTarget(it.peak.xPx - it.dxPx, it.peak.yPx - it.dyPx, it.hitRadiusPx, it.distPx)
    }

class RoundScorer(
    private val log: TrackLogWriter,
) {
    /** The arcs of the scored throws (SPEC 8.1). */
    val arcs = ArcStore()

    val peakCounts = PeakCounts()
    private var stats = emptyStats()

    /** The scored throws behind [stats]. */
    private val throwList = ArrayList<RoundThrow>()
    private val timeline = RoundTimeline()

    /** Every peak judged in the round, low passes included, for its score. */
    private val judged = ArrayList<JudgedPeak>()

    /** When the juggling since the last stop began, and its newest peak. */
    private var runFromSec: Double? = null
    private var lastPeakSec = 0.0

    /** The colors the tracker follows during a round: the round's ball count (SPEC 8.3). */
    private val colors = BallColorCounter()
    private val arcade = ArcadeTracker()

    /** The scored throws' apex times, for the rolling tempo. */
    private val throwTimesSec = ArrayList<Double>()
    private val corrector = AutoCorrector()

    /** The log's record of each of the run's peaks, to rewrite when they are scored again. */
    private val runRecords = IdentityHashMap<Peak, LogRecord>()

    val summary: StatsSummary get() = summarize(stats)

    val throws: List<RoundThrow> get() = throwList.toList()

    /** Seconds of footage since the round began. */
    val elapsedSec: Double get() = timeline.elapsedSec

    /**
     * The round's score (SPEC N12) at the scale [pxPerCm]; [endSec] as in [dev.jtrack.core.game.roundScore]. Null with
     * too few throws.
     */
    fun roundScore(
        pxPerCm: Double,
        endSec: Double?,
    ): RoundScore? = roundScore(judged, pxPerCm, endSec)

    /** Seconds juggled without a stop, up to the peak at [tSec]. */
    private fun nonstopSec(tSec: Double): Double {
        val from = runFromSec?.takeIf { tSec - lastPeakSec < STOP_SEC }
        lastPeakSec = if (from == null) tSec else max(tSec, lastPeakSec)
        runFromSec = from ?: tSec
        return max(0.0, tSec - (from ?: tSec))
    }

    /** Forgets the throws and their stats; the round's time and colors go on. */
    fun reset() {
        stats = emptyStats()
        throwList.clear()
        judged.clear()
        runFromSec = null
        throwTimesSec.clear()
        arcade.reset()
        arcs.clear()
        corrector.clear()
        runRecords.clear()
    }

    fun resetPeakCounts() {
        peakCounts.hit = 0
        peakCounts.miss = 0
        peakCounts.low = 0
        peakCounts.off = 0
    }

    /** A round begins: its time starts at 0. [autoCorrect]: the targets may be corrected in it. */
    fun begin(autoCorrect: Boolean) {
        colors.reset()
        timeline.reset()
        if (autoCorrect) corrector.arm()
    }

    /** No correction of the targets until another round begins with it. */
    fun stopAutoCorrect() {
        corrector.disarm()
        runRecords.clear()
    }

    /** A new frame, before its peaks are scored. */
    fun frame(
        tSec: Double,
        discontinuity: Boolean,
    ) {
        timeline.advance(tSec, discontinuity)
    }

    /** Counts the ball colors in a frame of the round. */
    fun observeBalls(tracks: List<Track>) {
        val confirmed = confirmedTracks(tracks)
        if (confirmed.any { it.status == TrackStatus.ACTIVE }) {
            colors.observe(confirmed.map { it.classId }.filter { it in identityClassIds })
        }
    }

    /** The round's ball count by the colors seen, [fallback] when they cannot tell. */
    fun ballsSeen(fallback: Int): Int = colors.detected(fallback)

    /** No throw for so long that the throw rate is no longer the player's tempo (a drop or a pause). */
    fun tempoLost(nowSec: Double): Boolean {
        val lastSec = throwTimesSec.lastOrNull()
        return lastSec != null && nowSec - lastSec >= DROP_SEC
    }

    /** A peak that is not judged (no targets, the Start countdown, or the summary is up). */
    fun skip(peak: Peak) {
        peakCounts.off++
        log.peak(peak, PeakOutcome.OFF)
    }

    /**
     * Judges a throw between rounds: a hit or a miss to show and sound, which counts toward nothing (no points, streak,
     * arc or tempo). Null for a low pass.
     */
    fun judge(
        peak: Peak,
        targets: TargetPair,
        pxPerCm: Double? = null,
    ): HitResult? {
        val result = evaluatePeak(peak, targets, HitOptions(pxPerCm = pxPerCm))
        peakCounts.add(outcomeOf(result), 1)
        log.peak(peak, outcomeOf(result), loggedTarget(result))
        return result
    }

    /** Scores a peak; null for a low pass, which counts as neither a hit nor a miss. */
    fun score(
        peak: Peak,
        setup: ScoringSetup,
    ): ScoredPeak? {
        val options = HitOptions(radiusScale = setup.radiusScale, pxPerCm = setup.pxPerCm)
        val result = evaluatePeak(peak, setup.targets, options)
        val tSec = timeline.timeOf(peak.tSec)
        judged.add(JudgedPeak(tSec, peak.xPx, peak.yPx, setup.targets))
        val nonstopSec = nonstopSec(tSec)
        keepArc(peak, result != null, setup)
        val outcome = outcomeOf(result)
        peakCounts.add(outcome, 1)
        val record = log.peak(peak, outcome, loggedTarget(result))
        val bpm = setup.bpm
        val tempo = if (result == null || bpm == null) null else tempoWith(peak, bpm)
        val popups = if (result == null) emptyList() else arcade.onThrow(tempo, nonstopSec)
        val bonus = popups.sumOf { it.points }
        if (corrector.active) {
            corrector.add(
                RunPeak(
                    peak = peak,
                    targets = setup.targets,
                    tSec = tSec,
                    segment = timeline.segment,
                    result = result,
                    radiusScale = setup.radiusScale,
                    tempo = tempo,
                    bonus = bonus,
                    pxPerCm = setup.pxPerCm,
                ),
            )
            runRecords[peak] = record
        }
        if (result == null) return null
        stats = addBonus(addResult(stats, result, tempo), bonus)
        throwList.add(roundThrow(result, timeline))
        return ScoredPeak(result, tempo, popups)
    }

    /**
     * When due (early in a run, once), shifts the targets to fit the throws and scores those throws again against
     * them (SPEC 5.9). Returns the shift, or null when nothing moved.
     */
    fun autoCorrect(
        nowSec: Double,
        targets: ShiftableTargets,
    ): Shift? {
        corrector.checkDrop(timeline.elapsedSec)
        val due = corrector.take(timeline.elapsedSec) ?: return null
        val radiusPx = targets.circles?.right?.radiusPx ?: return null
        if (!isWorthMoving(due.shift, radiusPx)) return null
        val shift = targets.shift(due.shift.dxPx, due.shift.dyPx) // less if the frame stops it
        if (shift == null || (shift.dxPx == 0.0 && shift.dyPx == 0.0)) return null
        val applied = corrector.apply(Correction(Shift(shift.dxPx, shift.dyPx), due.from))
        val rebuilt = rebuildRun(applied.run, timeline)
        stats = rebuilt.stats
        throwList.clear()
        throwList.addAll(rebuilt.throws)
        judged.clear()
        applied.run.mapTo(judged) { JudgedPeak(it.tSec, it.peak.xPx, it.peak.yPx, it.targets) }
        applied.after.forEachIndexed { i, p ->
            val was = applied.before.getOrNull(i)?.result
            arcs.setCounted(p.peak, p.result != null)
            // The counts are for this pass of the clip.
            if (p.segment == timeline.segment) {
                peakCounts.add(outcomeOf(was), -1)
                peakCounts.add(outcomeOf(p.result), 1)
            }
            runRecords[p.peak]?.let { log.rescorePeak(it, p.peak, outcomeOf(p.result), loggedTarget(p.result)) }
        }
        val moved = "${fixed0(shift.dxPx)}, ${fixed0(shift.dyPx)} px"
        log.note(nowSec, "targets auto-corrected by $moved")
        return Shift(shift.dxPx, shift.dyPx)
    }

    /**
     * The metronome rewards the throw rate, not the beat (SPEC 5.10): the tempo of the last few throws, this one
     * included, against the BPM, whatever the phase.
     */
    private fun tempoWith(
        peak: Peak,
        bpm: Double,
    ): TempoClass? {
        throwTimesSec.add(peak.tSec)
        if (throwTimesSec.size > MAX_THROWS_KEPT) throwTimesSec.removeAt(0)
        return classifyTempo(rollingTempo(throwTimesSec), bpm)
    }

    /**
     * Keeps the arc of a scored peak whether or not arcs are shown, since the dashboard shows them. [counted] is
     * whether the peak is a hit or a miss; auto-correct can score it again.
     */
    private fun keepArc(
        peak: Peak,
        counted: Boolean,
        setup: ScoringSetup,
    ) {
        val track = setup.tracks.firstOrNull { it.id == peak.trackId } ?: return
        val arc = buildArc(peak, track.trail, setup.gravityPxPerS2, ArcOptions(ballSizePx = track.sizePx))
        if (arc != null) arcs.add(arc, counted)
    }
}

/** JavaScript's `toFixed(0)`. */
private fun fixed0(v: Double): String = String.format(java.util.Locale.US, "%.0f", v)
