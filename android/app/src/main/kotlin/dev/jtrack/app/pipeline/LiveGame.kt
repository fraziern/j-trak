package dev.jtrack.app.pipeline

import dev.jtrack.app.settings.AppPrefs
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.HeldBall
import dev.jtrack.core.detect.HoldWatch
import dev.jtrack.core.detect.MotionWatch
import dev.jtrack.core.game.ActiveFeedback
import dev.jtrack.core.game.ActivePopup
import dev.jtrack.core.game.ApexMark
import dev.jtrack.core.game.ApexMarks
import dev.jtrack.core.game.ArcadePopup
import dev.jtrack.core.game.BALL_COUNTS
import dev.jtrack.core.game.DEFAULT_BALL_COUNT
import dev.jtrack.core.game.DEFAULT_BPM
import dev.jtrack.core.game.DEFAULT_DRILL_SEC
import dev.jtrack.core.game.DEFAULT_FADE_SEC
import dev.jtrack.core.game.DEFAULT_TRAIL_STYLE
import dev.jtrack.core.game.DRILL_LENGTHS_SEC
import dev.jtrack.core.game.FadingMark
import dev.jtrack.core.game.FeedbackLog
import dev.jtrack.core.game.FinishedRound
import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION
import dev.jtrack.core.game.POPUP_LIFE_SEC
import dev.jtrack.core.game.PatternBox
import dev.jtrack.core.game.PatternBoxEditor
import dev.jtrack.core.game.Place
import dev.jtrack.core.game.PopupQueue
import dev.jtrack.core.game.ROUND_SCALE_FITS
import dev.jtrack.core.game.RoundFlow
import dev.jtrack.core.game.RoundMode
import dev.jtrack.core.game.RoundPhase
import dev.jtrack.core.game.RoundScorer
import dev.jtrack.core.game.RoundSteadiness
import dev.jtrack.core.game.RoundTick
import dev.jtrack.core.game.SNIPER_SHRINK_SEC
import dev.jtrack.core.game.SavedBox
import dev.jtrack.core.game.ScoredPeak
import dev.jtrack.core.game.ScoringSetup
import dev.jtrack.core.game.Settings
import dev.jtrack.core.game.ShiftableTargets
import dev.jtrack.core.game.Shifted
import dev.jtrack.core.game.StatsSummary
import dev.jtrack.core.game.SuggestedSetup
import dev.jtrack.core.game.TargetEditor
import dev.jtrack.core.game.TargetPair
import dev.jtrack.core.game.TempoClass
import dev.jtrack.core.game.TickContext
import dev.jtrack.core.game.TrailMark
import dev.jtrack.core.game.TrailStyle
import dev.jtrack.core.game.Xy
import dev.jtrack.core.game.autoBox
import dev.jtrack.core.game.ballTrail
import dev.jtrack.core.game.bpmFromApexes
import dev.jtrack.core.game.clampBpm
import dev.jtrack.core.game.defaultSettings
import dev.jtrack.core.game.isBallCount
import dev.jtrack.core.game.parsePattern
import dev.jtrack.core.game.pxPerCm
import dev.jtrack.core.game.ranInFull
import dev.jtrack.core.game.scalePair
import dev.jtrack.core.game.siteswapBalls
import dev.jtrack.core.game.suggestSetup
import dev.jtrack.core.track.Peak
import dev.jtrack.core.track.TrackLogMeta
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.track.TrackingPipeline
import kotlin.math.max
import kotlin.math.roundToLong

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

/** The largest circle radius a touch can make, in box widths: lets the two circles overlap by half a diameter. */
const val TOUCH_MAX_RADIUS_FRAC = 0.8

/**
 * How long to hold a peak's sound so it plays [delayMs] after the apex at [apexSec]: what is left of the delay once
 * the peak was found at [detectedSec] (media seconds); 0 when it was found later than that, or the delay is off. A
 * peak found before its apex (a predicted one) waits for the apex too, but only when the delay is on.
 */
fun beepWaitMs(
    delayMs: Int,
    apexSec: Double,
    detectedSec: Double,
): Long = if (delayMs <= 0) 0L else max(0L, delayMs - ((detectedSec - apexSec) * 1000).roundToLong())

/** The Beat mode metronome (made by the app; a fake in tests). */
interface GameMetronome {
    /** Ticks from now at [bpm]. */
    fun start(bpm: Double)

    fun stop()

    /** Takes effect from the next tick. */
    fun setBpm(bpm: Double)

    /** The throw rate is on tempo: the ticks get a tail. */
    var onTempo: Boolean

    /** Whether a tick on tempo gets its tail. */
    var tailEnabled: Boolean
    val running: Boolean

    /** The ticks can be heard: false when not running, and when the phone gave no audio output (it still pulses). */
    val audible: Boolean

    /** 0..1: how strongly the picture pulses now (0 when not running). */
    fun pulse(): Double
}

/** The sounds the game asks for (made by the app; null in tests). */
interface GameSounds {
    fun hit(score: Int)

    /** The Start countdown's tick; [final] is the one that starts the round. */
    fun tick(final: Boolean)

    /** One of the beeps in the last seconds of a timed round. */
    fun countdownBeep()

    fun end()

    /** The round begins: a rising pair of notes, unlike the countdown's ticks and the end. */
    fun start()

    /** An arcade popup appears: the sound pack's sound for it. */
    fun popup(popup: ArcadePopup)

    /** A missed throw: the sound pack's miss sound. */
    fun miss()

    /** Balls held up have placed the targets. */
    fun placed()
}

/** Short buzzes for the player's hands (a phone propped 2 m away is felt, not seen, when held). */
interface GameHaptics {
    fun hit()

    fun miss()
}

/** Spoken cues (the countdown, start, end and the setup steps). */
interface GameSpeech {
    fun say(text: String)
}

/** What the settings sheet changes: the web's settings that apply, and the app's own [prefs]. */
data class GameOptions(
    /** Mirror the picture like a selfie (the front camera). */
    val mirror: Boolean = true,
    /** Show the tracker HUD (camera, fps, detector ms); warnings always show. */
    val hudVisible: Boolean = false,
    val ballCount: Int = DEFAULT_BALL_COUNT,
    /** The targets are shifted to fit the throws early in a round. */
    val autoCorrect: Boolean = true,
    /** The look of the short tail behind each ball in flight, or off. */
    val trailStyle: TrailStyle = DEFAULT_TRAIL_STYLE,
    /** Basic, or sniper (the targets shrink late in a timed round), or beat. Beat adds the metronome. */
    val roundMode: RoundMode = RoundMode.BASIC,
    /** Beat mode's tempo, in beats per minute. */
    val bpm: Double = DEFAULT_BPM,
    /** The targets brighten with each tick, a hit on tempo sends out a ripple, and the ticks get a tail on tempo. */
    val metronomePulse: Boolean = true,
    val metronomeRipple: Boolean = true,
    val metronomeTail: Boolean = true,
    /** The pattern saved with each round, such as "531"; empty for none. */
    val pattern: String = "",
    /** Big arcade messages for milestones, with the sound pack's sounds as they appear. */
    val arcadePopups: Boolean = true,
    /** A sound for each missed throw. */
    val missSound: Boolean = false,
    val prefs: AppPrefs = AppPrefs(),
)

/** Where a round is, for the screen. */
data class RoundView(
    val phase: RoundPhase,
    /** The Start countdown's number; 0 outside it. */
    val startSecondsLeft: Int,
    /** A timed round: the seconds left; an untimed run: the seconds gone; shown while running. */
    val clockSec: Int,
    val timed: Boolean,
    /** The round's length in seconds, 0 for an untimed run (also the setting while idle). */
    val drillSec: Int,
    /** The finished round's stats, while its summary is up. */
    val over: StatsSummary?,
    /** Why the round ended before its time without Stop (the app left the screen, the camera was lost), or null. */
    val interruption: String?,
    val durationSec: Double,
)

/** Between two milestone messages, so one is back up under the score before the next comes down. */
private const val POPUP_PAUSE_SEC = 0.4

/** What the live screen draws of the game. */
class GameView(
    val tSec: Double,
    val tracks: List<TrackDot>,
    /** What the balls' trails are drawn from, in drawing order. */
    val trails: List<TrailMark>,
    val targets: TargetPair?,
    val summary: StatsSummary,
    val feedback: List<ActiveFeedback>,
    /** The dots the throws between rounds leave, fading. */
    val marks: List<FadingMark>,
    /** The peaks scored in this round, fading as slowly as [marks]. */
    val roundMarks: List<FadingMark>,
    val editMode: EditMode,
    val message: String?,
    val round: RoundView,
    val options: GameOptions,
    /** The targets are the ones a saved setup came with, not made since. */
    val setupRestored: Boolean,
    /** 0..1: how strongly the targets pulse with the metronome now. */
    val beatPulse: Double = 0.0,
    /** The arcade popups on the stage now. */
    val popups: List<ActivePopup> = emptyList(),
    /** In the tutorial, while there are no targets: where Suggest targets would put them now. */
    val suggestion: TargetPair? = null,
    /** What the next throw's points are multiplied by. */
    val multiplier: Int = 1,
) {
    /** What the controls and texts show: equal to the one before unless one of them has to change. */
    fun controls() =
        ControlsView(
            targets != null,
            marks.size,
            summary,
            editMode,
            message,
            round,
            options,
            setupRestored,
            popups.lastOrNull()?.popup,
            multiplier,
        )
}

/**
 * The part of a [GameView] that the controls and texts around the picture need. It changes a few times a second at most,
 * where the picture and what is drawn on it change with every frame, so the screen composes again only when this does.
 */
data class ControlsView(
    val hasTargets: Boolean,
    /** How many dots the throws between rounds have left. */
    val markCount: Int,
    val summary: StatsSummary,
    val editMode: EditMode,
    val message: String?,
    val round: RoundView,
    val options: GameOptions,
    val setupRestored: Boolean,
    /** The milestone message out under the score now. */
    val popup: ArcadePopup? = null,
    /** What the next throw's points are multiplied by, shown under the score above 1. */
    val multiplier: Int = 1,
)

/**
 * The tracker, peak detector, scorer and setup of the live screen. Between rounds every peak leaves a fading mark, and
 * is judged against the targets (none until Suggest targets or Edit targets makes them) for its feedback only; in a
 * round the throws count. Not thread-safe by itself; every call takes [lock], so the camera thread (frames),
 * the detector thread (measurements) and the UI thread (touch) can share it.
 */
class LiveGame(
    expectedBalls: Int = DEFAULT_BALLS,
) {
    private val lock = Any()
    private val tracking = TrackingPipeline(expectedBalls) { null }

    /** The tracker's gravity fits when the round began: its scale is to rest on newer ones. */
    private var fitsBeforeRound = 0
    private val scorer = RoundScorer(tracking.log).also { it.begin(false) }
    private val popupQueue = PopupQueue(gapSec = POPUP_LIFE_SEC + POPUP_PAUSE_SEC)
    private val feedback = FeedbackLog()
    private val boxEditor = PatternBoxEditor()
    private val targetEditor = TargetEditor({ boxEditor.box }, { boxEditor.setBox(it) }, TOUCH_MAX_RADIUS_FRAC)
    private val marks = ApexMarks()

    /** Apart from [marks], which Suggest targets and Match my throws use. */
    private val roundMarks = ApexMarks()
    private val motion = MotionWatch()
    private val hold = HoldWatch()
    private var firstTsNs = Long.MIN_VALUE
    private var frameSec = 0.0
    private var frameWidthPx = 0.0
    private var frameHeightPx = 0.0

    /** The tutorial is on the screen (the UI keeps it current). */
    @Volatile var tutorialOn = false

    /** The setup came from [applySettings], so a tutorial has nothing to teach. */
    private var setupRestored = false
    private val flow = RoundFlow()
    private var drillSec = DEFAULT_DRILL_SEC
    private var clockSec = 0
    private var closeAtMs = 0.0
    private var overSummary: StatsSummary? = null
    private var interruption: String? = null

    /** Frames are coming: false from an [interrupt] to the next frame. */
    private var cameraOn = false
    private var base = defaultSettings
    private val shiftable =
        object : ShiftableTargets {
            override val circles get() = targetEditor.circles

            override fun shift(
                dxPx: Double,
                dyPx: Double,
            ): Shifted? = targetEditor.shift(dxPx, dyPx)
        }

    @Volatile private var options = GameOptions()

    /** The mirror setting, for the camera thread that builds the picture. */
    @Volatile var mirror = true
        private set

    /** The app's buzzes; null for none. */
    @Volatile var haptics: GameHaptics? = null

    /** The app's voice; null for none. */
    @Volatile var speech: GameSpeech? = null

    /** Speaks [text] when spoken cues are on (any thread). */
    fun speak(text: String) {
        if (options.prefs.spoken) speech?.say(text)
    }

    /** The metronome of Beat mode; null for none. */
    @Volatile var metronome: GameMetronome? = null

    /** The app's sounds; null for none. */
    @Volatile var sounds: GameSounds? = null

    /**
     * Runs an action after a delay in milliseconds (the app posts it to the main thread), for the beep delay; null
     * runs it at once (tests).
     */
    @Volatile var schedule: ((Long, () -> Unit) -> Unit)? = null

    /** Called with a finished round's track log (the web's JSON text), on the thread that ended it. */
    @Volatile var onRoundLog: ((String) -> Unit)? = null

    /** Called when a round's scoring begins, so the app can take the still of its first frame. */
    @Volatile var onRoundBegan: (() -> Unit)? = null

    /** Called with a finished round that scored a throw, on the thread that ended it. */
    @Volatile var onRoundFinished: ((FinishedRound) -> Unit)? = null

    /** Called when the box, targets or round length change, so the app can save them. */
    @Volatile var onSetupChanged: (() -> Unit)? = null
    private var editMode = EditMode.OFF
    private var message: String? = null
    private var messageUntilSec = 0.0

    /**
     * The camera has stopped (the app left the screen, another app took it): a running round ends here, with its
     * summary and log, and a Start countdown is canceled. [why] is shown to the player.
     */
    fun interrupt(why: String) {
        synchronized(lock) {
            cameraOn = false
            when (flow.phase) {
                RoundPhase.STARTING -> {
                    flow.cancelStart()
                    say("Start canceled: $why")
                }
                RoundPhase.RUNNING -> {
                    flow.end(nowMs(), scorer.elapsedSec)
                    interruption = why
                    closeRound()
                }
                RoundPhase.ENDING -> closeRound()
                RoundPhase.IDLE, RoundPhase.OVER -> Unit
            }
        }
    }

    /** A new run of the camera: forgets the tracks, the throws and the clock (the setup and a summary that is up stay). */
    fun reset() {
        synchronized(lock) {
            interrupt("the camera restarted") // the round's clock, scorer and timeline start over
            // The frame clock starts over, so a message that is up gets its time again and an old one must not return.
            if (frameSec >= messageUntilSec) message = null
            messageUntilSec = MESSAGE_SEC
            frameSec = 0.0
            tracking.reset()
            motion.reset()
            hold.reset()
            scorer.reset()
            scorer.resetPeakCounts()
            scorer.begin(false)
            feedback.clear()
            marks.clear()
            roundMarks.clear()
            popupQueue.clear() // a popup still waiting must not appear, with its sound, when the camera is back
            firstTsNs = Long.MIN_VALUE
        }
    }

    /** Seconds since the first frame, from the camera's sensor timestamp. */
    private fun timeOf(sensorTimestampNs: Long): Double = (sensorTimestampNs - firstTsNs) / NS_PER_SEC

    /** The sensor timestamp of the track log's time 0 (its first frame), or null before one. */
    fun logStartSensorNs(): Long? = synchronized(lock) { firstTsNs.takeIf { it != Long.MIN_VALUE } }

    /** The video the current round is recorded to (the log's `clip`), or null when it is not recorded. */
    @Volatile var roundClip: String? = null

    /** A round that had begun was dropped without closing (no log, no summary). */
    var onRoundCanceled: (() -> Unit)? = null

    /**
     * A new frame (camera thread): moves the tracks to it and judges the peaks found. [cameraAlive] false: its camera
     * was stopped while the frame was on its way; after the [interrupt] it must not look as if the camera were on.
     */
    fun onFrame(
        sensorTimestampNs: Long,
        uprightWidthPx: Int,
        uprightHeightPx: Int,
        cameraAlive: () -> Boolean = { true },
    ) {
        synchronized(lock) {
            if (!cameraAlive()) return
            if (firstTsNs == Long.MIN_VALUE) firstTsNs = sensorTimestampNs
            if (uprightWidthPx.toDouble() != frameWidthPx || uprightHeightPx.toDouble() != frameHeightPx) {
                frameWidthPx = uprightWidthPx.toDouble()
                frameHeightPx = uprightHeightPx.toDouble()
                boxEditor.setFrame(frameWidthPx, frameHeightPx)
                targetEditor.setFrame(frameWidthPx, frameHeightPx)
                hold.reset()
            }
            val t = timeOf(sensorTimestampNs)
            frameSec = t
            cameraOn = true
            scorer.frame(t, false)
            // After a drop or a pause the throw rate is no longer on tempo, and the tail should stop.
            if (metronome?.onTempo == true && scorer.tempoLost(t)) metronome?.onTempo = false
            tickRound(nowMs())
            popupQueue.advance(t)?.let { sounds?.popup(it) } // its sound plays as it appears
            for (peak in tracking.frame(t, frameHeightPx)) onPeak(peak)
            autoCorrectTargets(t)
        }
    }

    private fun onPeak(peak: Peak) {
        val targets = targetEditor.circles
        if (flow.phase == RoundPhase.STARTING || flow.phase == RoundPhase.OVER) {
            scorer.skip(peak) // not judged: the countdown, or the summary is up
            return
        }
        val inRound = flow.phase != RoundPhase.IDLE
        if (!inRound) marks.add(ApexMark(peak.xPx, peak.yPx, peak.detectedSec, peak.tSec))
        if (targets == null) {
            scorer.skip(peak)
            return
        }
        var tempo: TempoClass? = null
        var points = 0
        val result =
            if (inRound) {
                val scored = scoreInRound(peak, targets) ?: return
                tempo = scored.tempo
                points = scored.points
                if (options.arcadePopups) scored.popups.forEach(popupQueue::show)
                scored.result
            } else {
                scorer.judge(peak, targets, pxPerCm(tracking.tracker.gravityPxPerS2)) ?: return
            }
        if (inRound) addRoundMark(peak, result.hit)
        val ticksHeard = metronome?.audible == true
        if (metronome?.running == true) metronome?.onTempo = tempo == TempoClass.ON_TEMPO
        feedback.add(result, onTempo = result.hit && tempo == TempoClass.ON_TEMPO, showScore = inRound, points = points)
        val sound = sounds
        val buzz = haptics.takeIf { options.prefs.haptics }
        val missSound = options.missSound
        val cue: () -> Unit = {
            if (result.hit && !ticksHeard) sound?.hit(result.score) // the ticks are the sound
            if (!result.hit && missSound) sound?.miss()
            if (result.hit) buzz?.hit() else buzz?.miss()
        }
        val waitMs = beepWaitMs(options.prefs.beepDelayMs, peak.tSec, peak.detectedSec)
        val later = schedule
        if (waitMs > 0 && later != null) later(waitMs, cue) else cue()
    }

    private fun addRoundMark(
        peak: Peak,
        hit: Boolean,
    ) = roundMarks.add(ApexMark(peak.xPx, peak.yPx, peak.detectedSec, peak.tSec, hit))

    private fun scoreInRound(
        peak: Peak,
        targets: TargetPair,
    ): ScoredPeak? {
        val bpm = if (metronome?.running == true) options.bpm else null
        val setup =
            ScoringSetup(
                targets,
                radiusScale = flow.targetScale,
                bpm = bpm,
                tracks = tracking.tracker.tracks,
                gravityPxPerS2 = tracking.tracker.gravityPxPerS2,
                pxPerCm = pxPerCm(tracking.tracker.gravityPxPerS2),
                scaleLearned = tracking.tracker.gravityFitsTotal - fitsBeforeRound >= ROUND_SCALE_FITS,
            )
        val hadScale = scorer.scaleHeld
        val scored = scorer.score(peak, setup)
        // The scale was measured just now, and the throws before this one were judged again with it.
        if (scorer.scaleHeld != hadScale) redrawRoundMarks(except = peak)
        return scored
    }

    /** The marks of the round's throws as they are judged now: a cross may be a dot, and a throw may count or not. */
    private fun redrawRoundMarks(except: Peak? = null) {
        roundMarks.clear()
        for (p in scorer.judgedPeaks) if (p.peak !== except) p.result?.let { addRoundMark(p.peak, it.hit) }
    }

    /** The detector's balls for the frame with this timestamp, which may be a few frames old (detector thread). */
    fun onDetections(
        sensorTimestampNs: Long,
        detections: List<Detection>,
    ) {
        synchronized(lock) {
            if (firstTsNs == Long.MIN_VALUE) return
            val t = timeOf(sensorTimestampNs)
            motion.onDetections(t, detections)
            tracking.detections(t, detections)
            watchHeldBalls(t, detections)
        }
    }

    /** While the targets are edited, balls held up still place them; a finger on the picture comes first. */
    private fun watchHeldBalls(
        tSec: Double,
        detections: List<Detection>,
    ) {
        if (editMode != EditMode.TARGETS) return
        if (targetEditor.dragging || pinchStartRadiusFrac != null) {
            hold.reset()
            return
        }
        hold.onDetections(tSec, detections, frameHeightPx)?.let(::placeTargetsAt)
    }

    /**
     * Two held balls: the targets go to them, level with the higher one. With more, which hand holds which is not clear,
     * so the targets only go to the height of the highest ball.
     */
    private fun placeTargetsAt(balls: List<HeldBall>) {
        val yPx = balls.minOf { it.yPx }
        val text =
            if (balls.size == 2) {
                if (!targetEditor.centerOn(balls[0].xPx, balls[1].xPx, yPx)) return
                "Targets set"
            } else {
                val fromYPx = targetEditor.circles?.right?.yPx ?: return
                targetEditor.shift(0.0, yPx - fromYPx) ?: return
                "Target height set"
            }
        say(text)
        speak(text)
        sounds?.placed()
        onSetupChanged?.invoke()
    }

    /**
     * The detector may run slowly, to keep the phone cool: nothing is scored or set up, and no balls are moving. Throws
     * between rounds bring it back to full speed, because Suggest targets, Match my throws and the hit sounds need them.
     */
    fun detectorMayRest(): Boolean =
        synchronized(lock) {
            when (flow.phase) {
                RoundPhase.STARTING, RoundPhase.RUNNING, RoundPhase.ENDING -> false
                RoundPhase.OVER -> true // the summary covers the picture, and throws are not judged
                RoundPhase.IDLE ->
                    targetEditor.circles != null && editMode == EditMode.OFF && !tutorialOn && !motion.moving(frameSec)
            }
        }

    // ---- setup (UI thread)

    /**
     * Turns target editing on or off. The box is only the targets' reference frame and is never shown or edited:
     * with none yet, a default one (the middle of the frame) gives the targets a place to start.
     */
    fun setEditMode(mode: EditMode) {
        synchronized(lock) {
            if (mode != EditMode.OFF) cancelRound()
            cancelDrags()
            pinchEnd() // a pinch that was cut off must not keep held balls from placing the targets
            hold.reset()
            editMode = mode
            if (mode == EditMode.TARGETS && boxEditor.box == null && frameWidthPx > 0) {
                val w = frameWidthPx
                val h = frameHeightPx
                boxEditor.setBox(PatternBox(w * BOX_X_FRAC, h * BOX_TOP_FRAC, w * (1 - BOX_X_FRAC), h * BOX_BOTTOM_FRAC))
            }
        }
    }

    /** Places the box and target from the dots still on screen (the web's Suggest targets). */
    fun suggestTargets() {
        synchronized(lock) {
            val m = marks.positions(frameSec, DEFAULT_FADE_SEC)
            val setup = suggestedSetup(m)
            if (setup == null) {
                say("Need $MIN_MARKS_FOR_SUGGESTION+ throws (${m.size} so far)")
                return
            }
            place(setup, boxEditor, targetEditor)
            say("Targets set from ${m.size} throws" + if (setup.boxMoved) ", box centered on them" else "")
            onSetupChanged?.invoke()
        }
    }

    private fun suggestedSetup(m: List<Xy>): SuggestedSetup? {
        val box = boxEditor.box ?: autoBox(m, boxEditor.frameSize)
        return if (box == null) null else suggestSetup(box, m)
    }

    private fun place(
        setup: SuggestedSetup,
        box: PatternBoxEditor,
        target: TargetEditor,
    ) {
        if (box.box == null || setup.boxMoved) box.setBox(setup.box)
        // Big enough that the two circles touch in the middle, so they are easy to grab and resize.
        target.setRadiusFrac(setup.target.xFrac / 2)
        target.setTarget(setup.target)
    }

    /** What [suggestTargets] would make now, tried on editors of its own so nothing changes; null with too few throws. */
    private fun previewSuggestion(): TargetPair? {
        val setup = suggestedSetup(marks.positions(frameSec, DEFAULT_FADE_SEC)) ?: return null
        val box = PatternBoxEditor().also { it.setFrame(frameWidthPx, frameHeightPx) }
        val target = TargetEditor({ box.box }, { box.setBox(it) }, TOUCH_MAX_RADIUS_FRAC)
        target.setFrame(frameWidthPx, frameHeightPx)
        boxEditor.box?.let { box.setBox(it) }
        place(setup, box, target)
        return target.circles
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
            if (editMode == EditMode.TARGETS) {
                if (targetEditor.pointerUp()) onSetupChanged?.invoke()
            }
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
        synchronized(lock) {
            if (pinchStartRadiusFrac != null) onSetupChanged?.invoke()
            pinchStartRadiusFrac = null
        }
    }

    fun pointerCancel() {
        synchronized(lock) { cancelDrags() }
    }

    private fun cancelDrags() {
        boxEditor.cancel()
        targetEditor.cancel()
    }

    private var pinchStartRadiusFrac: Double? = null

    // ---- rounds

    private fun nowMs(): Double = System.nanoTime() / NS_PER_MS

    /** Counts down, then scores a round of the set length (0: untimed, until Stop). Needs targets. */
    fun startRound() {
        synchronized(lock) {
            if (flow.phase == RoundPhase.STARTING || flow.phase == RoundPhase.RUNNING) return
            if (!cameraOn) {
                say("Waiting for the camera")
                return
            }
            if (boxEditor.box == null || targetEditor.circles == null) {
                say("Throw a few, then Suggest targets")
                return
            }
            cancelDrags()
            editMode = EditMode.OFF
            overSummary = null
            interruption = null
            flow.start(nowMs(), options.prefs.countdownSec.toDouble())
            say(null)
        }
    }

    /** A long press on the picture puts the targets back at their default place (not during a round). */
    fun longPress() {
        synchronized(lock) {
            if (flow.phase != RoundPhase.IDLE || targetEditor.circles == null) return
            targetEditor.reset()
            say("Targets reset")
            onSetupChanged?.invoke()
        }
    }

    /** A deliberate double tap on the picture starts a round, if that is switched on. */
    fun doubleTap() {
        synchronized(lock) {
            if (options.prefs.doubleTapStart && flow.phase == RoundPhase.IDLE && editMode == EditMode.OFF) startRound()
        }
    }

    /** Ends a running round now (the Stop button). */
    fun stopRound() {
        synchronized(lock) {
            when (flow.phase) {
                RoundPhase.RUNNING -> {
                    flow.end(nowMs(), scorer.elapsedSec)
                    onRoundEnding(nowMs())
                }
                RoundPhase.STARTING -> flow.cancelStart()
                else -> Unit
            }
        }
    }

    /** Closes the summary of a finished round. */
    fun dismissRound() {
        synchronized(lock) { cancelRound() }
    }

    private fun cancelRound() {
        if (flow.phase == RoundPhase.RUNNING || flow.phase == RoundPhase.ENDING) {
            // Ended without its log (e.g. target editing opened mid-round): the recording must end too.
            roundClip = null
            onRoundCanceled?.invoke()
        }
        stopMetronome()
        popupQueue.clear()
        roundMarks.clear()
        flow.cancel()
        overSummary = null
        interruption = null
        scorer.stopAutoCorrect()
        scorer.reset() // the round's score is not shown between rounds
    }

    /** The next round length on offer (off, 30 s, ... 3 min), for the next round. */
    fun cycleDrill() {
        synchronized(lock) {
            if (flow.phase != RoundPhase.IDLE) return
            val i = DRILL_LENGTHS_SEC.indexOf(drillSec)
            drillSec = DRILL_LENGTHS_SEC[(i + 1) % DRILL_LENGTHS_SEC.size]
            onSetupChanged?.invoke()
        }
    }

    /** Steps the round length along the lengths on offer, stopping at the ends (the settings sheet's stepper). */
    fun stepDrill(step: Int) {
        synchronized(lock) {
            if (flow.phase != RoundPhase.IDLE) return
            val i = DRILL_LENGTHS_SEC.indexOf(drillSec) + step
            drillSec = DRILL_LENGTHS_SEC[i.coerceIn(0, DRILL_LENGTHS_SEC.size - 1)]
            onSetupChanged?.invoke()
        }
    }

    private fun tickRound(now: Double) {
        when (flow.phase) {
            RoundPhase.STARTING -> {
                val s = flow.tickStart(now) ?: return
                if (s.finished) {
                    beginRound(now)
                } else if (s.changed) {
                    sounds?.tick(false)
                    speak(s.secondsLeft.toString())
                }
            }
            RoundPhase.RUNNING -> {
                val t =
                    flow.tick(
                        now,
                        TickContext(paused = false, sniper = options.roundMode == RoundMode.SNIPER, footageSec = scorer.elapsedSec),
                    )
                        ?: return
                when (t) {
                    is RoundTick.Untimed -> clockSec = t.elapsedSec.toInt()
                    is RoundTick.Timed -> {
                        clockSec = t.secondsLeft
                        if (t.finished) {
                            onRoundEnding(now)
                        } else if (t.changed && t.secondsLeft <= BEEP_FROM_SEC) {
                            sounds?.countdownBeep()
                        }
                    }
                }
            }
            RoundPhase.ENDING -> if (now >= closeAtMs) closeRound()
            else -> Unit
        }
    }

    /** The Start countdown is done: scoring begins from nothing. */
    private fun beginRound(now: Double) {
        marks.clear()
        roundMarks.clear()
        feedback.clear()
        scorer.reset()
        scorer.resetPeakCounts()
        scorer.begin(options.autoCorrect)
        fitsBeforeRound = tracking.tracker.gravityFitsTotal
        popupQueue.clear()
        tracking.log.clear() // the round's log starts here
        sounds?.start()
        speak("Go")
        flow.begin(now, drillSec.toDouble())
        startMetronome()
        onRoundBegan?.invoke()
        clockSec = if (drillSec > 0) drillSec else 0
        say(
            when {
                options.roundMode != RoundMode.SNIPER -> "Scoring"
                drillSec == 0 -> "Scoring (targets only shrink in a timed round)"
                else -> "Scoring: targets shrink in the last ${SNIPER_SHRINK_SEC.toInt()} s"
            },
        )
    }

    /** The clock has stopped: a last tone now, and the summary once the last throws have been scored. */
    private fun onRoundEnding(now: Double) {
        stopMetronome()
        sounds?.end()
        speak("Time")
        closeAtMs = now + GRACE_MS
    }

    private fun closeRound() {
        stopMetronome()
        roundMarks.clear() // the dashboard has them all
        flow.close()
        flow.updateTargetScale(nowMs(), false) // the targets are full size again for the summary
        scorer.stopAutoCorrect()
        overSummary = scorer.summary
        onRoundLog?.invoke(tracking.savedLogJson(logMeta()))
        finishedRound()?.let { onRoundFinished?.invoke(it) }
    }

    /** What the round that just closed leaves for the history (without its still); null if it scored nothing. */
    private fun finishedRound(): FinishedRound? {
        val summary = scorer.summary
        if (summary.scored == 0) return null
        return FinishedRound(
            throws = scorer.throws,
            mode = base.scoreMode,
            mirrored = options.mirror,
            targets = targetEditor.circles,
            frameWidthPx = frameWidthPx,
            frameHeightPx = frameHeightPx,
            stillUrl = null,
            arcs = scorer.arcs.counted(),
            summary = summary,
            endedAtMs = System.currentTimeMillis(),
            durationSec = flow.durationSec,
            plannedSec = flow.plannedSec,
            footageSec = flow.footageSec,
            ballsSeen = scorer.ballsSeen(options.ballCount),
            patternText = options.pattern,
            bpm = flow.bpm,
            steadiness = steadiness(),
        )
    }

    /** How steady the finished round was (SPEC N12). */
    private fun steadiness(): RoundSteadiness? {
        val ranOut = flow.plannedSec > 0 && ranInFull(flow.durationSec, flow.plannedSec)
        return scorer.steadiness(if (ranOut) flow.footageSec else null)
    }

    private fun startMetronome() {
        val beat = options.roundMode == RoundMode.BEAT
        flow.bpm = if (beat) options.bpm else 0.0 // 0: no tempo to judge this round by
        if (!beat) return
        metronome?.start(options.bpm)
    }

    private fun stopMetronome() {
        metronome?.stop()
    }

    private fun logMeta() = trackLogMeta(roundClip ?: "live round", frameWidthPx.toInt(), frameHeightPx.toInt())

    /** Early in a round, once: moves the targets to fit the throws (SPEC 5.9). */
    private fun autoCorrectTargets(tSec: Double) {
        if (flow.phase != RoundPhase.RUNNING || targetEditor.dragging) return
        if (scorer.autoCorrect(tSec, shiftable) != null) {
            redrawRoundMarks()
            say("Targets adjusted")
            onSetupChanged?.invoke()
        }
    }

    // ---- saved setup

    /** The saved setup: the targets' box and place and the round length; the other settings are kept as loaded. */
    fun settings(): Settings =
        synchronized(lock) {
            base.copy(
                box = boxEditor.box?.let { savedBoxOf(it) },
                target = targetEditor.target?.let { Place(it.xFrac, it.yFrac) },
                radiusFrac = targetEditor.radiusFrac,
                drillSec = drillSec,
                mirror = options.mirror,
                hudVisible = options.hudVisible,
                ballCount = options.ballCount,
                autoCorrect = options.autoCorrect,
                trailStyle = options.trailStyle,
                roundMode = options.roundMode,
                bpm = options.bpm,
                metronomePulse = options.metronomePulse,
                metronomeRipple = options.metronomeRipple,
                metronomeTail = options.metronomeTail,
                pattern = options.pattern,
                arcadePopups = options.arcadePopups,
                missSound = options.missSound,
            )
        }

    private fun applyOptions(o: GameOptions) {
        options = o
        mirror = o.mirror
        tracking.setExpectedBalls(o.ballCount)
        metronome?.setBpm(o.bpm)
        if (metronome?.running == true) flow.bpm = o.bpm // the dashboard judges against the last tempo
        metronome?.tailEnabled = o.metronomeTail
    }

    fun options(): GameOptions = synchronized(lock) { options }

    /** Sets Beat mode's tempo; it takes effect from the next tick, also during a round. */
    fun setBpm(bpm: Double) {
        synchronized(lock) {
            applyOptions(options.copy(bpm = clampBpm(bpm)))
            onSetupChanged?.invoke()
        }
    }

    /** Sets the tempo from the throws made since the last round (the median gap between apexes); says so, or why not. */
    fun matchThrows() {
        synchronized(lock) {
            if (flow.phase != RoundPhase.IDLE) return
            val bpm = bpmFromApexes(marks.apexTimesSec(), options.ballCount)
            if (bpm == null) {
                say("Throw a few more (4 or more) to match your tempo")
            } else {
                applyOptions(options.copy(bpm = bpm))
                say("Tempo set to ${bpm.toInt()} BPM from your throws")
                onSetupChanged?.invoke()
            }
        }
    }

    /** Picks the round mode (between rounds). Sniper needs a timed round, so it says so when none is set. */
    fun setRoundMode(mode: RoundMode) {
        synchronized(lock) {
            if (flow.phase != RoundPhase.IDLE || mode == options.roundMode) return
            applyOptions(options.copy(roundMode = mode))
            if (mode == RoundMode.SNIPER && drillSec == 0) say("Sniper needs a timed round: pick a Round length")
            onSetupChanged?.invoke()
        }
    }

    /**
     * Sets the pattern saved with the next rounds, once the player has finished typing it. A siteswap says how many
     * balls it takes, and sets Balls when that is 3 to 5.
     */
    fun setPattern(text: String) {
        synchronized(lock) {
            if (flow.phase != RoundPhase.IDLE) return
            val pattern = parsePattern(text)
            var o = options.copy(pattern = pattern)
            val balls = siteswapBalls(pattern)
            if (balls != null && balls != o.ballCount) {
                if (isBallCount(balls)) {
                    o = o.copy(ballCount = balls)
                    say("Balls set to $balls")
                } else {
                    say("Balls goes from ${BALL_COUNTS.first()} to ${BALL_COUNTS.last()}, so not set for $pattern ($balls)")
                }
            }
            applyOptions(o)
            onSetupChanged?.invoke()
        }
    }

    /** Changes the settings the sheet offers (and saves them). */
    fun changeOptions(change: (GameOptions) -> GameOptions) {
        synchronized(lock) {
            // From the options now, not the ones on screen, which may be older.
            val wanted = change(options)
            // The ball count is not changed during a round (the tracker would change its rules mid-count).
            val idle = flow.phase == RoundPhase.IDLE
            var o =
                if (idle) {
                    wanted
                } else {
                    wanted.copy(
                        ballCount = options.ballCount,
                        roundMode = options.roundMode,
                        pattern = options.pattern,
                    )
                }
            // A siteswap for another number of balls no longer applies; a pattern's name stays.
            val patternBalls = siteswapBalls(o.pattern)
            if (patternBalls != null && patternBalls != o.ballCount) o = o.copy(pattern = "")
            applyOptions(o)
            onSetupChanged?.invoke()
        }
    }

    /** The box with the frame it is in: the live frame, or before the first frame the one it was loaded with. */
    private fun savedBoxOf(box: PatternBox): SavedBox? {
        val live = frameWidthPx > 0 && frameHeightPx > 0
        val width = if (live) frameWidthPx else base.box?.frameWidthPx ?: return null
        val height = if (live) frameHeightPx else base.box?.frameHeightPx ?: return null
        return SavedBox(box.x1, box.y1, box.x2, box.y2, width, height)
    }

    /** Restores a saved setup: with saved targets the app is ready for a round. */
    fun applySettings(
        saved: Settings,
        prefs: AppPrefs = AppPrefs(),
    ) {
        synchronized(lock) {
            base = saved
            drillSec = saved.drillSec
            applyOptions(
                GameOptions(
                    mirror = saved.mirror,
                    hudVisible = saved.hudVisible,
                    ballCount = saved.ballCount,
                    autoCorrect = saved.autoCorrect,
                    trailStyle = saved.trailStyle,
                    roundMode = saved.roundMode,
                    bpm = saved.bpm,
                    metronomePulse = saved.metronomePulse,
                    metronomeRipple = saved.metronomeRipple,
                    metronomeTail = saved.metronomeTail,
                    pattern = saved.pattern,
                    arcadePopups = saved.arcadePopups,
                    missSound = saved.missSound,
                    prefs = prefs,
                ),
            )
            val box = saved.box
            // A setup made before the load finished is not replaced.
            if (box == null || flow.phase != RoundPhase.IDLE || boxEditor.box != null) return
            // The box is in the frame it was saved in; the live frame (if any yet) scales it.
            boxEditor.setFrame(box.frameWidthPx, box.frameHeightPx)
            targetEditor.setFrame(box.frameWidthPx, box.frameHeightPx)
            boxEditor.setBox(box.toPatternBox())
            targetEditor.setRadiusFrac(saved.radiusFrac)
            saved.target?.let { targetEditor.setTarget(it) }
            if (frameWidthPx > 0) {
                boxEditor.setFrame(frameWidthPx, frameHeightPx)
                targetEditor.setFrame(frameWidthPx, frameHeightPx)
            }
            setupRestored = true
        }
    }

    /** Back to how the app starts when new: no targets, the default settings. Saved, unless a round is on. */
    fun resetApp() {
        synchronized(lock) {
            if (flow.phase != RoundPhase.IDLE) return
            cancelDrags()
            editMode = EditMode.OFF
            boxEditor.clear()
            targetEditor.clear()
            marks.clear()
            feedback.clear()
            setupRestored = false
            applySettings(defaultSettings)
            say(null)
            onSetupChanged?.invoke()
        }
    }

    private fun say(text: String?) {
        message = text
        messageUntilSec = frameSec + MESSAGE_SEC
    }

    fun snapshot(): GameView =
        synchronized(lock) {
            val circles = targetEditor.circles
            val beatPulse = if (options.metronomePulse) metronome?.pulse() ?: 0.0 else 0.0
            GameView(
                tSec = frameSec,
                tracks = tracking.tracker.tracks.map { TrackDot(it.id, it.xPx, it.yPx, it.classId, it.status, it.sizePx) },
                trails = tracking.tracker.tracks.flatMap { ballTrail(it, frameHeightPx, options.trailStyle) },
                targets = circles?.let { scalePair(it, flow.targetScale) },
                summary = scorer.summary,
                feedback = feedback.active(frameSec),
                marks = marks.active(frameSec, DEFAULT_FADE_SEC),
                roundMarks = roundMarks.active(frameSec, DEFAULT_FADE_SEC),
                editMode = editMode,
                message = if (frameSec < messageUntilSec) message else null,
                round =
                    RoundView(
                        phase = flow.phase,
                        startSecondsLeft = flow.startSecondsLeft,
                        clockSec = clockSec,
                        timed = flow.plannedSec > 0,
                        drillSec = drillSec,
                        over = overSummary,
                        interruption = interruption,
                        durationSec = flow.durationSec,
                    ),
                options = options,
                setupRestored = setupRestored,
                beatPulse = beatPulse,
                popups = popupQueue.active(frameSec),
                multiplier = scorer.multiplier,
                suggestion = if (tutorialOn && circles == null) previewSuggestion() else null,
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
        const val NS_PER_MS = 1e6
        const val GRACE_MS = 400.0
        const val BEEP_FROM_SEC = 3
        const val MESSAGE_SEC = 4.0

        const val BOX_X_FRAC = 0.2
        const val BOX_TOP_FRAC = 0.1
        const val BOX_BOTTOM_FRAC = 0.8
    }
}
