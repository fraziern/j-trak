package dev.jtrack.app.pipeline

import dev.jtrack.core.detect.Detection
import dev.jtrack.core.game.ActiveFeedback
import dev.jtrack.core.game.FeedbackLog
import dev.jtrack.core.game.PatternBox
import dev.jtrack.core.game.RoundScorer
import dev.jtrack.core.game.ScoringSetup
import dev.jtrack.core.game.StatsSummary
import dev.jtrack.core.game.TargetPair
import dev.jtrack.core.game.defaultTarget
import dev.jtrack.core.game.targetCircles
import dev.jtrack.core.track.TrackLogMeta
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.track.TrackingPipeline

/** A tracked ball as the screen draws it (unmirrored upright pixels). */
class TrackDot(
    val id: Int,
    val xPx: Double,
    val yPx: Double,
    val classId: Int,
    val status: TrackStatus,
    val sizePx: Double,
)

/** What the live screen draws of the game. */
class GameView(
    val tSec: Double,
    val tracks: List<TrackDot>,
    val box: PatternBox?,
    val targets: TargetPair?,
    val summary: StatsSummary,
    val feedback: List<ActiveFeedback>,
)

/**
 * The tracker, peak detector and scorer of the live screen. Slice 1: every peak is scored against a default pattern
 * box and targets (no round yet, no editing). Not thread-safe by itself; every call takes [lock], so the camera thread
 * (frames) and the detector thread (measurements) can both use it.
 */
class LiveGame(
    expectedBalls: Int = DEFAULT_BALLS,
) {
    private val lock = Any()
    private val tracking = TrackingPipeline(expectedBalls) { null }
    private val scorer =
        RoundScorer(tracking.log).also {
            it.begin(false)
        }
    private val feedback = FeedbackLog()
    private var firstTsNs = Long.MIN_VALUE
    private var frameSec = 0.0
    private var frameWidthPx = 0.0
    private var frameHeightPx = 0.0
    private var box: PatternBox? = null
    private var targets: TargetPair? = null

    /** A new run of the camera: forgets the tracks, the throws and the clock. */
    fun reset() {
        synchronized(lock) {
            tracking.reset()
            scorer.reset()
            scorer.resetPeakCounts()
            scorer.begin(false)
            feedback.clear()
            firstTsNs = Long.MIN_VALUE
            frameWidthPx = 0.0
            frameHeightPx = 0.0
        }
    }

    /** Seconds since the first frame, from the camera's sensor timestamp. */
    fun timeOf(sensorTimestampNs: Long): Double = (sensorTimestampNs - firstTsNs) / NS_PER_SEC

    /** A new frame (camera thread): moves the tracks to it and scores the peaks found. */
    fun onFrame(
        sensorTimestampNs: Long,
        uprightWidthPx: Int,
        uprightHeightPx: Int,
    ) {
        synchronized(lock) {
            if (firstTsNs == Long.MIN_VALUE) firstTsNs = sensorTimestampNs
            if (uprightWidthPx.toDouble() != frameWidthPx || uprightHeightPx.toDouble() != frameHeightPx) {
                frameWidthPx = uprightWidthPx.toDouble()
                frameHeightPx = uprightHeightPx.toDouble()
                resetBox()
            }
            val t = timeOf(sensorTimestampNs)
            frameSec = t
            scorer.frame(t, false)
            val peaks = tracking.frame(t, frameHeightPx)
            val setupTargets = targets
            for (peak in peaks) {
                if (setupTargets == null) {
                    scorer.skip(peak)
                    continue
                }
                val setup =
                    ScoringSetup(
                        targets = setupTargets,
                        tracks = tracking.tracker.tracks,
                        gravityPxPerS2 = tracking.tracker.gravityPxPerS2,
                    )
                val scored = scorer.score(peak, setup) ?: continue
                feedback.add(scored.result, onTempo = false)
            }
        }
    }

    /** The detector's balls for the frame with this timestamp, which may be a few frames old (detector thread). */
    fun onDetections(
        sensorTimestampNs: Long,
        detections: List<Detection>,
    ) {
        synchronized(lock) {
            if (firstTsNs == Long.MIN_VALUE) return
            tracking.detections(timeOf(sensorTimestampNs), detections)
        }
    }

    fun snapshot(): GameView =
        synchronized(lock) {
            GameView(
                tSec = frameSec,
                tracks =
                    tracking.tracker.tracks.map {
                        TrackDot(it.id, it.xPx, it.yPx, it.classId, it.status, it.sizePx)
                    },
                box = box,
                targets = targets,
                summary = scorer.summary,
                feedback = feedback.active(frameSec),
            )
        }

    /** The track log so far as the web's JSON text. */
    fun logJson(meta: TrackLogMeta): String = synchronized(lock) { tracking.savedLogJson(meta) }

    /** The scorer's peak counts, for the HUD. */
    fun peakCountsText(): String =
        synchronized(lock) {
            val c = scorer.peakCounts
            "peaks hit ${c.hit} miss ${c.miss} low ${c.low} off ${c.off}"
        }

    private fun resetBox() {
        val w = frameWidthPx
        val h = frameHeightPx
        val b = PatternBox(w * BOX_X_FRAC, h * BOX_TOP_FRAC, w * (1 - BOX_X_FRAC), h * BOX_BOTTOM_FRAC)
        box = b
        targets = targetCircles(b, defaultTarget(b))
    }

    private companion object {
        const val DEFAULT_BALLS = 3
        const val NS_PER_SEC = 1e9
        const val BOX_X_FRAC = 0.2
        const val BOX_TOP_FRAC = 0.1
        const val BOX_BOTTOM_FRAC = 0.8
    }
}
