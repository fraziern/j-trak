package dev.jtrack.app.pipeline

import dev.jtrack.core.detect.Detection
import dev.jtrack.core.game.ActiveFeedback
import dev.jtrack.core.game.ApexMark
import dev.jtrack.core.game.ApexMarks
import dev.jtrack.core.game.DEFAULT_FADE_SEC
import dev.jtrack.core.game.FadingMark
import dev.jtrack.core.game.FeedbackLog
import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION
import dev.jtrack.core.game.PatternBox
import dev.jtrack.core.game.PatternBoxEditor
import dev.jtrack.core.game.RoundScorer
import dev.jtrack.core.game.ScoringSetup
import dev.jtrack.core.game.StatsSummary
import dev.jtrack.core.game.TargetEditor
import dev.jtrack.core.game.TargetPair
import dev.jtrack.core.game.autoBox
import dev.jtrack.core.game.suggestSetup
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

/** What a touch on the picture edits. */
enum class EditMode { OFF, TARGETS }

/** What the live screen draws of the game. */
class GameView(
    val tSec: Double,
    val tracks: List<TrackDot>,
    val targets: TargetPair?,
    val summary: StatsSummary,
    val feedback: List<ActiveFeedback>,
    val practice: Boolean,
    val marks: List<FadingMark>,
    val editMode: EditMode,
    val message: String?,
)

/**
 * The tracker, peak detector, scorer and setup of the live screen. In practice every peak leaves a fading mark and
 * nothing is scored; otherwise peaks are scored against the targets (none, and so nothing scored, until Suggest
 * targets or a drag makes them). Not thread-safe by itself; every call takes [lock], so the camera thread (frames),
 * the detector thread (measurements) and the UI thread (touch) can share it.
 */
class LiveGame(
    expectedBalls: Int = DEFAULT_BALLS,
) {
    private val lock = Any()
    private val tracking = TrackingPipeline(expectedBalls) { null }
    private val scorer = RoundScorer(tracking.log).also { it.begin(false) }
    private val feedback = FeedbackLog()
    private val boxEditor = PatternBoxEditor()
    private val targetEditor = TargetEditor({ boxEditor.box }, { boxEditor.setBox(it) }, TOUCH_MAX_RADIUS_FRAC)
    private val marks = ApexMarks()
    private var firstTsNs = Long.MIN_VALUE
    private var frameSec = 0.0
    private var frameWidthPx = 0.0
    private var frameHeightPx = 0.0

    // No setup is saved yet, so the app starts with no targets: begin in Practice, which Suggest targets then uses.
    private var practice = true
    private var editMode = EditMode.OFF
    private var message: String? = null
    private var messageUntilSec = 0.0

    /** A new run of the camera: forgets the tracks, the throws and the clock (the setup stays). */
    fun reset() {
        synchronized(lock) {
            tracking.reset()
            scorer.reset()
            scorer.resetPeakCounts()
            scorer.begin(false)
            feedback.clear()
            marks.clear()
            firstTsNs = Long.MIN_VALUE
        }
    }

    /** Seconds since the first frame, from the camera's sensor timestamp. */
    private fun timeOf(sensorTimestampNs: Long): Double = (sensorTimestampNs - firstTsNs) / NS_PER_SEC

    /** A new frame (camera thread): moves the tracks to it and scores (or marks) the peaks found. */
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
                boxEditor.setFrame(frameWidthPx, frameHeightPx)
                targetEditor.setFrame(frameWidthPx, frameHeightPx)
            }
            val t = timeOf(sensorTimestampNs)
            frameSec = t
            scorer.frame(t, false)
            for (peak in tracking.frame(t, frameHeightPx)) onPeak(peak)
        }
    }

    private fun onPeak(peak: dev.jtrack.core.track.Peak) {
        val targets = targetEditor.circles
        if (practice || targets == null) {
            scorer.skip(peak)
            if (practice) marks.add(ApexMark(peak.xPx, peak.yPx, peak.detectedSec, peak.tSec))
            return
        }
        val setup = ScoringSetup(targets, tracks = tracking.tracker.tracks, gravityPxPerS2 = tracking.tracker.gravityPxPerS2)
        val scored = scorer.score(peak, setup) ?: return
        feedback.add(scored.result, onTempo = false)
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

    // ---- setup (UI thread)

    fun setPractice(on: Boolean) {
        synchronized(lock) {
            practice = on
            if (on) {
                feedback.clear()
                say(if (on) "Throw a few, then Suggest targets" else null)
            } else {
                marks.clear()
                say(null)
            }
        }
    }

    /**
     * Turns target editing on or off. The box is only the targets' reference frame and is never shown or edited:
     * with none yet, a default one (the middle of the frame) gives the targets a place to start.
     */
    fun setEditMode(mode: EditMode) {
        synchronized(lock) {
            cancelDrags()
            editMode = mode
            if (mode == EditMode.TARGETS && boxEditor.box == null && frameWidthPx > 0) {
                val w = frameWidthPx
                val h = frameHeightPx
                boxEditor.setBox(PatternBox(w * BOX_X_FRAC, h * BOX_TOP_FRAC, w * (1 - BOX_X_FRAC), h * BOX_BOTTOM_FRAC))
            }
        }
    }

    /** Places the box and target from the practice throws (the web's Suggest targets). */
    fun suggestTargets() {
        synchronized(lock) {
            val m = marks.positions()
            val box = boxEditor.box ?: autoBox(m, boxEditor.frameSize)
            val setup = if (box == null) null else suggestSetup(box, m)
            if (setup == null) {
                say("Need $MIN_MARKS_FOR_SUGGESTION+ practice throws (${m.size} so far)")
                return
            }
            if (boxEditor.box == null || setup.boxMoved) boxEditor.setBox(setup.box)
            // Big enough that the two circles touch in the middle, so they are easy to grab and resize.
            targetEditor.setRadiusFrac(setup.target.xFrac / 2)
            targetEditor.setTarget(setup.target)
            say("Targets set from ${m.size} throws" + if (setup.boxMoved) ", box centered on them" else "")
        }
    }

    /** Puts the target back at its default place in the box. */
    fun resetTargets() {
        synchronized(lock) { targetEditor.reset() }
    }

    fun clearBox() {
        synchronized(lock) {
            boxEditor.clear()
            say("Box removed")
        }
    }

    fun pointerDown(
        xPx: Double,
        yPx: Double,
        tolPx: Double,
    ) {
        synchronized(lock) {
            if (editMode == EditMode.TARGETS) {
                // On a circle: move or resize it. Elsewhere: move both together (they move with the hidden box).
                val onCircle = targetEditor.hover(xPx, yPx, tolPx) != null
                targetEditor.pointerDown(xPx, yPx, tolPx, shift = !onCircle)
            }
        }
    }

    fun pointerMove(
        xPx: Double,
        yPx: Double,
    ) {
        synchronized(lock) {
            if (editMode == EditMode.TARGETS) targetEditor.pointerMove(xPx, yPx)
        }
    }

    fun pointerUp() {
        synchronized(lock) {
            if (editMode == EditMode.TARGETS) targetEditor.pointerUp()
        }
    }

    /** Starts a two-finger resize: remembers the radius the spread is measured against. */
    fun pinchBegin() {
        synchronized(lock) {
            if (editMode == EditMode.TARGETS) pinchStartRadiusFrac = targetEditor.radiusFrac
        }
    }

    /** Sets the radius to the radius at [pinchBegin] times [ratio] (finger spread now over the spread at the start). */
    fun pinchTo(ratio: Double) {
        synchronized(lock) {
            val start = pinchStartRadiusFrac ?: return
            if (editMode == EditMode.TARGETS) targetEditor.setRadiusFrac(start * ratio)
        }
    }

    fun pinchEnd() {
        synchronized(lock) { pinchStartRadiusFrac = null }
    }

    fun pointerCancel() {
        synchronized(lock) { cancelDrags() }
    }

    private fun cancelDrags() {
        boxEditor.cancel()
        targetEditor.cancel()
    }

    private var pinchStartRadiusFrac: Double? = null

    private fun say(text: String?) {
        message = text
        messageUntilSec = frameSec + MESSAGE_SEC
    }

    fun snapshot(): GameView =
        synchronized(lock) {
            GameView(
                tSec = frameSec,
                tracks = tracking.tracker.tracks.map { TrackDot(it.id, it.xPx, it.yPx, it.classId, it.status, it.sizePx) },
                targets = targetEditor.circles,
                summary = scorer.summary,
                feedback = feedback.active(frameSec),
                practice = practice,
                marks = if (practice) marks.active(frameSec, DEFAULT_FADE_SEC) else emptyList(),
                editMode = editMode,
                message = if (frameSec < messageUntilSec) message else null,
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

    private companion object {
        const val DEFAULT_BALLS = 3
        const val NS_PER_SEC = 1e9
        const val MESSAGE_SEC = 4.0

        /** The largest circle radius a touch can make, in box widths: lets the two circles overlap by half a diameter. */
        const val TOUCH_MAX_RADIUS_FRAC = 0.8

        const val BOX_X_FRAC = 0.2
        const val BOX_TOP_FRAC = 0.1
        const val BOX_BOTTOM_FRAC = 0.8
    }
}
