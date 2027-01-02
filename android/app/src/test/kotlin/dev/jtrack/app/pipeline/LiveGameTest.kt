package dev.jtrack.app.pipeline

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.game.APP_ANDROID
import dev.jtrack.core.game.ArcadeKind
import dev.jtrack.core.game.ArcadePopup
import dev.jtrack.core.game.FinishedRound
import dev.jtrack.core.game.Place
import dev.jtrack.core.game.RoundMode
import dev.jtrack.core.game.RoundPhase
import dev.jtrack.core.game.SavedBox
import dev.jtrack.core.game.TrailStyle
import dev.jtrack.core.game.defaultSettings
import dev.jtrack.core.game.storedRound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What happens to a round, a countdown and a message when the camera stops and comes back. */
class LiveGameTest {
    private var logs = 0
    private val game = LiveGame().also { it.onRoundLog = { logs++ } }

    private fun frameAt(sec: Double) = game.onFrame((sec * 1e9).toLong() + 1, 1280, 720)

    private fun phase() = game.snapshot().round.phase

    private fun startRound(countdownSec: Int) {
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = countdownSec)) }
        frameAt(0.0)
        game.setEditMode(EditMode.TARGETS) // makes default targets
        game.startRound()
    }

    private fun startRunning() {
        startRound(countdownSec = 0)
        frameAt(0.1)
        assertEquals(RoundPhase.RUNNING, phase())
    }

    private var hitTones = 0

    private fun countHitTones() {
        game.sounds =
            object : GameSounds {
                override fun hit(score: Int) {
                    hitTones++
                }

                override fun tick(final: Boolean) = Unit

                override fun countdownBeep() = Unit

                override fun end() = Unit

                override fun start() = Unit

                override fun popup(popup: ArcadePopup) {
                    popupSounds.add(popup.kind)
                }

                override fun miss() {
                    missSounds++
                }

                override fun placed() {
                    placedSounds++
                }
            }
    }

    private val popupSounds = mutableListOf<ArcadeKind>()
    private var missSounds = 0
    private var placedSounds = 0

    /** One ball thrown from hand to hand, once a second, with its peaks at x 440 and 840 (y 200), seen in every frame. */
    private fun juggle(
        fromSec: Int,
        toSec: Int,
    ) {
        for (frame in fromSec * FPS until toSec * FPS) juggleFrame(frame)
    }

    private fun juggleFrame(
        frame: Int,
        apexYPx: Double = 200.0,
        gravityPxPerS2: Double = 2400.0,
    ) {
        val sec = frame.toDouble() / FPS
        val u = sec % 1.0
        val goingRight = sec.toInt() % 2 == 0
        val x = if (goingRight) 340 + 200 * u else 940 - 200 * u
        val y = apexYPx + gravityPxPerS2 * (u - 0.5) * (u - 0.5) / 2
        frameAt(sec)
        game.onDetections(
            (sec * 1e9).toLong() + 1,
            listOf(Detection(Box(x - 15, y - 15, x + 15, y + 15), score = 0.9, classId = 0)),
        )
    }

    @Test
    fun throwsBetweenRoundsLeaveDotsThatSuggestTargetsUses() {
        juggle(0, 8)
        val before = game.snapshot()
        assertTrue("${before.marks.size} dots", before.marks.size >= 4)
        assertNull(before.targets)
        assertTrue(before.feedback.isEmpty())
        game.suggestTargets()
        val targets = game.snapshot().targets!!
        assertEquals(440.0, targets.left.xPx, 20.0)
        assertEquals(840.0, targets.right.xPx, 20.0)
    }

    @Test
    fun theTutorialPreviewsExactlyWhatSuggestTargetsMakes() {
        juggle(0, 8)
        assertNull("only in the tutorial", game.snapshot().suggestion)
        game.tutorialOn = true
        val before = game.snapshot()
        assertNull("a preview makes no targets", before.targets)
        game.suggestTargets()
        val after = game.snapshot()
        assertNotNull(after.targets)
        assertEquals(after.targets, before.suggestion)
        assertNull("the targets are there now", after.suggestion)
    }

    @Test
    fun theTutorialPreviewsNothingWithTooFewThrows() {
        game.tutorialOn = true
        juggle(0, 2)
        assertNull(game.snapshot().suggestion)
    }

    @Test
    fun theDetectorRestsOnlyWhileNothingIsThrownOrSetUp() {
        frameAt(0.0)
        assertFalse("no targets yet", game.detectorMayRest())
        game.setEditMode(EditMode.TARGETS)
        assertFalse("setting targets", game.detectorMayRest())
        game.setEditMode(EditMode.OFF)
        assertTrue("between rounds", game.detectorMayRest())
        game.tutorialOn = true
        assertFalse("the tutorial", game.detectorMayRest())
        game.tutorialOn = false
        juggle(1, 3)
        assertFalse("throws between rounds", game.detectorMayRest())
        frameAt(9.0)
        assertTrue("the throws are over", game.detectorMayRest())
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 5)) }
        game.startRound()
        assertFalse("the countdown", game.detectorMayRest())
        game.stopRound()
        assertTrue(game.detectorMayRest())
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        frameAt(9.1)
        assertEquals(RoundPhase.RUNNING, phase())
        assertFalse("the round", game.detectorMayRest())
        game.interrupt("test")
        assertEquals(RoundPhase.OVER, phase())
        assertTrue("the summary", game.detectorMayRest())
    }

    @Test
    fun throwsBetweenRoundsAreJudgedButDoNotCount() {
        countHitTones()
        juggle(0, 8)
        game.suggestTargets()
        juggle(8, 12)
        val view = game.snapshot()
        assertTrue(hitTones > 0)
        assertTrue(view.feedback.any { it.entry.hit })
        assertTrue(view.feedback.none { it.entry.showScore })
        assertEquals(0, view.summary.scored)
        assertEquals(0, view.summary.totalScore)
        assertTrue(view.marks.size > 8)
    }

    @Test
    fun aRoundClearsTheDotsAndCounts() {
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        juggle(8, 12)
        val view = game.snapshot()
        assertEquals(RoundPhase.RUNNING, view.round.phase)
        assertTrue(view.marks.isEmpty())
        assertTrue(view.summary.scored > 0)
        assertTrue(view.feedback.any { it.entry.showScore })
    }

    @Test
    fun theCountdownLeavesNoDotsAndJudgesNothing() {
        juggle(0, 8)
        game.suggestTargets()
        countHitTones()
        frameAt(30.0) // the dots so far are still up, the feedback is not
        val dots = game.snapshot().marks.size
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 10)) }
        game.startRound()
        juggle(31, 35)
        assertEquals(RoundPhase.STARTING, phase())
        assertTrue(game.snapshot().marks.size <= dots)
        assertTrue(game.snapshot().feedback.isEmpty())
        assertEquals(0, hitTones)
    }

    @Test
    fun aRoundsPeaksFadeAsSlowlyAsTheDotsBetweenRounds() {
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        juggle(8, 16)
        frameAt(23.0) // 7 s after the last throw: the flashes are long gone
        val view = game.snapshot()
        assertEquals(RoundPhase.RUNNING, view.round.phase)
        assertTrue(view.feedback.isEmpty())
        assertEquals("every scored throw", view.summary.scored, view.roundMarks.size)
        assertEquals(view.summary.hits, view.roundMarks.count { it.hit == true })
        // The newest is about 7 s old, of the 30 s both take to fade.
        assertEquals(1 - 7 / 30.0, view.roundMarks.last().alpha, 0.04)
        assertTrue("for Suggest targets only throws between rounds count", view.marks.isEmpty())
        game.stopRound()
        game.interrupt("the round is closed at once")
        assertTrue(game.snapshot().roundMarks.isEmpty())
    }

    @Test
    fun whenTheTargetsAreCorrectedTheRoundsMarksAreJudgedAgainToo() {
        juggle(0, 8)
        // Circles of 50 px centered 70 px below the peaks: every throw misses until they move.
        game.applySettings(savedSetup.copy(target = Place(1.0, 0.275), radiusFrac = 0.125))
        val before = game.snapshot().targets!!
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        var frame = 8 * FPS
        while (game.snapshot().targets == before && frame < 20 * FPS) {
            assertTrue("misses until then", game.snapshot().roundMarks.all { it.hit == false })
            juggleFrame(frame++)
        }
        val view = game.snapshot()
        assertEquals("Targets adjusted", view.message)
        assertTrue("${view.roundMarks.size} marks", view.roundMarks.size >= 4)
        assertEquals(view.summary.scored, view.roundMarks.size)
        assertTrue("now hits", view.roundMarks.all { it.hit == true })
        assertTrue("still fading from when they were thrown", view.roundMarks.first().alpha < view.roundMarks.last().alpha)
    }

    @Test
    fun whenTheScaleIsMeasuredTheRoundsMarksAreJudgedAgainToo() {
        juggle(0, 8)
        // The peaks are 95 px below the targets: too low to count, until the scale turns out to be twice the first guess.
        game.applySettings(savedSetup.copy(target = Place(1.0, 0.1125), radiusFrac = 0.05, autoCorrect = false))
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        var most = 0
        var scored = 0
        for (frame in 8 * FPS until 24 * FPS) {
            juggleFrame(frame, apexYPx = 300.0, gravityPxPerS2 = 4800.0)
            val view = game.snapshot()
            assertEquals("a mark for each scored throw, at frame $frame", view.summary.scored, view.roundMarks.size)
            most = maxOf(most, view.summary.scored - scored)
            scored = view.summary.scored
        }
        assertTrue("throws began to count together, not one by one", most > 1)
    }

    @Test
    fun editingTheTargetsInARoundCancelsItAndItsDots() {
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        juggle(8, 12)
        assertTrue(game.snapshot().roundMarks.isNotEmpty())
        game.setEditMode(EditMode.TARGETS)
        assertEquals(RoundPhase.IDLE, phase())
        assertTrue(game.snapshot().roundMarks.isEmpty())
    }

    @Test
    fun afterARoundTheDotsAreBackAndNothingCounts() {
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        juggle(8, 12)
        game.stopRound()
        game.interrupt("the round is closed at once") // without waiting for its last throws
        assertTrue(game.snapshot().summary.scored > 0)
        game.dismissRound()
        juggle(12, 16)
        val view = game.snapshot()
        assertEquals(RoundPhase.IDLE, view.round.phase)
        assertTrue(view.marks.isNotEmpty())
        assertTrue(view.feedback.any { it.entry.hit && !it.entry.showScore })
        assertEquals(0, view.summary.scored)
    }

    /** Balls held still at [places] (x to y) from [fromSec] to [toSec]. */
    private fun holdUp(
        fromSec: Double,
        toSec: Double,
        vararg places: Pair<Double, Double>,
    ) {
        for (frame in (fromSec * FPS).toInt() until (toSec * FPS).toInt()) {
            val sec = frame.toDouble() / FPS
            frameAt(sec)
            val balls = places.map { (x, y) -> Detection(Box(x - 15, y - 15, x + 15, y + 15), score = 0.9, classId = 0) }
            game.onDetections((sec * 1e9).toLong() + 1, balls)
        }
    }

    private fun editTargets(): () -> Int {
        countHitTones()
        frameAt(0.0)
        game.setEditMode(EditMode.TARGETS)
        var saves = 0
        game.onSetupChanged = { saves++ }
        return { saves }
    }

    @Test
    fun twoBallsHeldUpPlaceTheTargetsOnceAtTheHigherBall() {
        val saves = editTargets()
        holdUp(0.1, 3.0, 400.0 to 180.0, 700.0 to 150.0, 600.0 to 600.0) // the third is low, and does not matter
        val targets = game.snapshot().targets!!
        assertEquals(400.0, targets.left.xPx, 0.01)
        assertEquals(700.0, targets.right.xPx, 0.01)
        assertEquals(150.0, targets.left.yPx, 0.01)
        assertEquals("Targets set", game.snapshot().message)
        assertEquals(1, saves())
        assertEquals(1, placedSounds)
        holdUp(3.0, 5.0, 400.0 to 600.0, 700.0 to 600.0) // the hands go down
        assertEquals(targets, game.snapshot().targets)
    }

    @Test
    fun moreBallsHeldUpOnlyMoveTheTargetsToTheHighestBall() {
        val saves = editTargets()
        val before = game.snapshot().targets!!
        holdUp(0.1, 2.0, 300.0 to 180.0, 600.0 to 120.0, 640.0 to 160.0)
        val after = game.snapshot().targets!!
        assertEquals(before.left.xPx, after.left.xPx, 0.01)
        assertEquals(before.right.xPx, after.right.xPx, 0.01)
        assertEquals(before.right.radiusPx, after.right.radiusPx, 0.01)
        assertEquals(120.0, after.left.yPx, 0.01)
        assertEquals("Target height set", game.snapshot().message)
        assertEquals(1, saves())
    }

    @Test
    fun ballsHeldUpPlaceNothingUnlessTheTargetsAreEdited() {
        val saves = editTargets()
        game.setEditMode(EditMode.OFF)
        val before = game.snapshot().targets
        holdUp(0.1, 3.0, 400.0 to 150.0, 700.0 to 150.0)
        assertEquals(before, game.snapshot().targets)
        assertEquals(0, saves())
    }

    @Test
    fun aFingerOnThePictureComesBeforeBallsHeldUp() {
        val saves = editTargets()
        val before = game.snapshot().targets
        game.pointerDown(640.0, 600.0, 10.0)
        holdUp(0.1, 2.0, 400.0 to 150.0, 700.0 to 150.0)
        game.pointerUp()
        game.pinchBegin()
        holdUp(2.0, 4.0, 400.0 to 150.0, 700.0 to 150.0)
        assertEquals(before, game.snapshot().targets)
        assertEquals(0, placedSounds)
        game.pinchEnd()
        holdUp(4.0, 5.5, 400.0 to 150.0, 700.0 to 150.0)
        val targets = game.snapshot().targets!!
        assertEquals(400.0, targets.left.xPx, 0.01)
        assertEquals(2, saves()) // the pinch and the hold
    }

    @Test
    fun aPinchThatWasCutOffDoesNotBlockBallsHeldUp() {
        val saves = editTargets()
        game.pinchBegin()
        game.setEditMode(EditMode.OFF)
        assertEquals(1, saves())
        game.setEditMode(EditMode.TARGETS)
        holdUp(0.1, 2.0, 400.0 to 150.0, 700.0 to 150.0)
        assertEquals(1, placedSounds)
    }

    @Test
    fun jugglingWhileTheTargetsAreEditedDoesNotMoveThem() {
        val saves = editTargets()
        val before = game.snapshot().targets
        for (frame in 1 until 8 * FPS) {
            val sec = frame.toDouble() / FPS
            frameAt(sec)
            val balls =
                listOf(0.0, 1.0 / 3, 2.0 / 3).map { phase ->
                    val u = (sec + phase) % 1.0
                    val x = 440 + 400 * u
                    val y = 200 + 1200 * (u - 0.5) * (u - 0.5)
                    Detection(Box(x - 15, y - 15, x + 15, y + 15), score = 0.9, classId = 0)
                }
            game.onDetections((sec * 1e9).toLong() + 1, balls)
        }
        assertEquals(before, game.snapshot().targets)
        assertEquals(0, saves())
    }

    private val savedSetup =
        defaultSettings.copy(box = SavedBox(440.0, 160.0, 840.0, 560.0, 1280.0, 720.0), target = Place(0.5, 0.1))

    @Test
    fun aSavedSetupIsMarkedAsRestored() {
        frameAt(0.0)
        game.applySettings(savedSetup)
        assertTrue(game.snapshot().setupRestored)
    }

    @Test
    fun aSetupMadeBeforeTheLoadIsKeptAndNotMarkedAsRestored() {
        frameAt(0.0)
        game.setEditMode(EditMode.TARGETS)
        val made = game.snapshot().targets
        game.applySettings(savedSetup)
        assertFalse(game.snapshot().setupRestored)
        assertEquals(made, game.snapshot().targets)
    }

    @Test
    fun suggestTargetsIgnoresDotsThatHaveFaded() {
        juggle(0, 8)
        frameAt(60.0)
        game.suggestTargets()
        assertNull(game.snapshot().targets)
        assertEquals("Need 4+ throws (0 so far)", game.snapshot().message)
    }

    @Test
    fun aRoundAfterThePhoneWasMovedIsScoredWithItsOwnScale() {
        val finished = mutableListOf<FinishedRound>()
        game.onRoundFinished = { finished += it }
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(autoCorrect = false, prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        // Twice as close now: 40 px is 8.2 cm (59 points), and 16.3 cm (12 points) by the scale from before.
        for (frame in 8 * FPS until 24 * FPS) juggleFrame(frame, apexYPx = 240.0, gravityPxPerS2 = 4800.0)
        game.stopRound()
        game.interrupt("test")
        val scores = finished.single().throws.map { it.score }
        assertTrue("$scores", scores.size > 10 && scores.all { it in 50..80 })
    }

    @Test
    fun aRoundThatScoredThrowsIsHandedToTheHistoryOnce() {
        val finished = mutableListOf<FinishedRound>()
        game.onRoundFinished = { finished += it }
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        juggle(8, 20) // long enough for 2x
        game.stopRound()
        game.interrupt("test") // the summary comes after a wall-clock grace; an interrupt closes it now
        assertEquals(RoundPhase.OVER, phase())
        val round = finished.single()
        assertEquals(
            game
                .snapshot()
                .round.over
                ?.scored,
            round.summary.scored,
        )
        assertEquals(round.summary.scored, round.throws.size)
        assertNotNull(round.targets)
        assertEquals(1280.0, round.frameWidthPx, 0.0)
        assertTrue(round.footageSec > 0)
        val stored = storedRound(round)
        assertEquals(round.summary.totalScore, stored.record.points)
        assertEquals(APP_ANDROID, stored.record.app)
        val steadiness = stored.record.steadiness!!
        assertTrue("$steadiness", steadiness.stops == 0 && steadiness.nonstopSec > 10 && steadiness.spreadCm!! < 5)
        // The last throws, after 10 s without a stop, counted double.
        assertTrue(round.summary.totalScore > round.throws.sumOf { it.score })
        assertEquals(2, game.snapshot().multiplier)
    }

    @Test
    fun aRoundWithNoScoredThrowsLeavesNothingForTheHistory() {
        var finished = 0
        game.onRoundFinished = { finished++ }
        startRunning()
        game.stopRound()
        game.interrupt("test")
        assertEquals(RoundPhase.OVER, phase())
        assertEquals(0, finished)
    }

    @Test
    fun interruptedRoundEndsWithItsSummaryLogAndReason() {
        startRunning()
        game.interrupt("the app left the screen")
        game.reset() // the camera is back
        frameAt(1.0)
        val round = game.snapshot().round
        assertEquals(RoundPhase.OVER, round.phase)
        assertNotNull(round.over)
        assertEquals("the app left the screen", round.interruption)
        assertEquals(1, logs)
        game.dismissRound()
        assertEquals(RoundPhase.IDLE, phase())
        assertNull(game.snapshot().round.interruption)
    }

    @Test
    fun aRestartAloneAlsoEndsTheRoundOnce() {
        startRunning()
        game.reset()
        game.interrupt("again")
        assertEquals(RoundPhase.OVER, phase())
        assertEquals(1, logs)
    }

    @Test
    fun aStopThatWasAlreadyEndingStillGivesItsSummary() {
        startRunning()
        game.stopRound()
        assertEquals(RoundPhase.ENDING, phase())
        game.interrupt("the app left the screen")
        assertEquals(RoundPhase.OVER, phase())
        assertNull(game.snapshot().round.interruption)
        assertEquals(1, logs)
    }

    @Test
    fun interruptedCountdownIsCanceledAndSaysSo() {
        startRound(countdownSec = 5)
        assertEquals(RoundPhase.STARTING, phase())
        game.interrupt("the app left the screen")
        game.reset()
        frameAt(100.0)
        assertEquals(RoundPhase.IDLE, phase())
        assertEquals("Start canceled: the app left the screen", game.snapshot().message)
        frameAt(105.0)
        assertNull(game.snapshot().message)
        assertEquals(0, logs)
    }

    @Test
    fun resettingTheAppClearsTheSetupAndSavesIt() {
        game.applySettings(defaultSettings.copy(mirror = false, ballCount = 5, drillSec = 0, radiusFrac = 0.2))
        frameAt(0.0)
        game.setEditMode(EditMode.TARGETS)
        assertNotNull(game.snapshot().targets)
        var saves = 0
        game.onSetupChanged = { saves++ }
        game.resetApp()
        val view = game.snapshot()
        assertNull(view.targets)
        assertFalse(view.setupRestored)
        assertEquals(EditMode.OFF, view.editMode)
        assertEquals(GameOptions(), view.options)
        assertEquals(defaultSettings, game.settings())
        assertEquals(1, saves)
    }

    @Test
    fun theAppIsNotResetDuringARound() {
        startRunning()
        game.resetApp()
        assertEquals(RoundPhase.RUNNING, phase())
        assertNotNull(game.snapshot().targets)
    }

    @Test
    fun noRoundStartsWithoutACamera() {
        frameAt(0.0)
        game.setEditMode(EditMode.TARGETS)
        game.interrupt("another app took the camera")
        game.startRound()
        assertEquals(RoundPhase.IDLE, phase())
        assertEquals("Waiting for the camera", game.snapshot().message)
        game.reset()
        frameAt(1.0)
        game.startRound()
        assertEquals(RoundPhase.STARTING, phase())
    }

    @Test
    fun aLateFrameOfAStoppedCameraDoesNotLetARoundStart() {
        frameAt(0.0)
        game.setEditMode(EditMode.TARGETS)
        game.interrupt("another app took the camera")
        game.onFrame(20_000_000L, 1280, 720, cameraAlive = { false })
        game.startRound()
        assertEquals(RoundPhase.IDLE, phase())
        assertEquals("Waiting for the camera", game.snapshot().message)
    }

    @Test
    fun anExpiredMessageDoesNotReturnAfterARestart() {
        frameAt(0.0)
        frameAt(600.0)
        game.suggestTargets() // says it needs throws
        assertNotNull(game.snapshot().message)
        frameAt(610.0)
        assertNull(game.snapshot().message)
        game.reset()
        frameAt(1000.0)
        assertNull(game.snapshot().message)
    }

    @Test
    fun theTrailLookIsTheSavedOneAndCanBeChanged() {
        game.applySettings(defaultSettings.copy(trailStyle = TrailStyle.NEON))
        assertEquals(TrailStyle.NEON, game.options().trailStyle)
        for (style in TrailStyle.entries) {
            game.changeOptions { it.copy(trailStyle = style) }
            assertEquals(style, game.settings().trailStyle)
        }
    }

    @Test
    fun aSiteswapSetsTheBallsAndAChangedCountDropsIt() {
        game.setPattern("441")
        assertEquals(3, game.options().ballCount)
        game.setPattern(" 5 ")
        assertEquals(5, game.options().ballCount)
        assertEquals("5", game.settings().pattern)
        assertEquals("Balls set to 5", game.snapshot().message)
        game.changeOptions { it.copy(ballCount = 4) } // 5 is not a 4-ball pattern
        assertEquals("", game.options().pattern)
        game.setPattern("my box")
        game.changeOptions { it.copy(ballCount = 3) } // a name stays
        assertEquals("my box", game.options().pattern)
    }

    @Test
    fun aSiteswapOutsideThreeToFiveBallsLeavesTheCountAlone() {
        game.setPattern("97531") // 5 balls, fine
        assertEquals(5, game.options().ballCount)
        game.setPattern("7")
        assertEquals(5, game.options().ballCount)
        assertEquals("7", game.options().pattern)
        assertEquals("Balls goes from 3 to 5, so not set for 7 (7)", game.snapshot().message)
    }

    @Test
    fun theModeAndPatternAreSavedAndOnlyChangeBetweenRounds() {
        game.setRoundMode(RoundMode.SNIPER)
        assertEquals(RoundMode.SNIPER, game.settings().roundMode)
        game.applySettings(defaultSettings.copy(roundMode = RoundMode.BEAT, pattern = "a", bpm = 150.0))
        assertEquals(RoundMode.BEAT, game.options().roundMode)
        assertEquals(150.0, game.settings().bpm, 0.0)
        game.setRoundMode(RoundMode.SNIPER)
        game.applySettings(defaultSettings.copy(roundMode = RoundMode.SNIPER, pattern = "a"))
        assertEquals("a", game.settings().pattern)
        startRunning()
        game.setRoundMode(RoundMode.BASIC)
        game.setPattern("b")
        assertEquals(RoundMode.SNIPER, game.options().roundMode)
        assertEquals("a", game.options().pattern)
    }

    @Test
    fun sniperWithoutATimeSaysSo() {
        game.applySettings(defaultSettings.copy(drillSec = 0))
        game.setRoundMode(RoundMode.SNIPER)
        assertEquals("Sniper needs a timed round: pick a Round length", game.snapshot().message)
    }

    private class FakeMetronome : GameMetronome {
        var started = 0
        var stopped = 0
        var tempo = 0.0
        override var onTempo = false
        override var tailEnabled = true
        override var running = false
        var hasSound = true
        override val audible get() = running && hasSound

        override fun start(bpm: Double) {
            started++
            tempo = bpm
            running = true
        }

        override fun stop() {
            stopped++
            running = false
            onTempo = false
        }

        override fun setBpm(bpm: Double) {
            tempo = bpm
        }

        override fun pulse(): Double = if (running) 0.5 else 0.0
    }

    private fun beatRound(metronome: FakeMetronome) {
        game.metronome = metronome
        game.setPattern("")
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(roundMode = RoundMode.BEAT, bpm = 150.0, prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        frameAt(8.0)
    }

    @Test
    fun beatModeTicksFromTheStartOfTheRoundToItsEnd() {
        val m = FakeMetronome()
        beatRound(m)
        frameAt(8.1)
        assertEquals(RoundPhase.RUNNING, phase())
        assertEquals(1, m.started)
        assertEquals(150.0, m.tempo, 0.0)
        assertEquals(0.5, game.snapshot().beatPulse, 0.0)
        game.stopRound()
        assertFalse(m.running)
        assertEquals(0.0, game.snapshot().beatPulse, 0.0)
    }

    private fun tenThrowsRound() {
        countHitTones()
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        frameAt(8.0)
        for (sec in 9 until 30) {
            juggle(sec, sec + 1)
            if (popupSounds.isNotEmpty() || game.snapshot().popups.isNotEmpty()) break
        }
    }

    @Test
    fun theTenthThrowPopsUpTossesWithItsSound() {
        tenThrowsRound()
        assertEquals(listOf(ArcadeKind.TOSSES), popupSounds)
        val shown = game.snapshot().popups
        assertEquals("10 TOSSES!", shown.single().popup.text)
        game.interrupt("test")
    }

    @Test
    fun withPopupsOffThereAreNoPopupsAndNoSound() {
        game.changeOptions { it.copy(arcadePopups = false) }
        tenThrowsRound()
        assertTrue(popupSounds.isEmpty())
        assertTrue(game.snapshot().popups.isEmpty())
        game.interrupt("test")
    }

    @Test
    fun aMissSoundIsOnlyPlayedWhenAsked() {
        countHitTones()
        frameAt(0.0)
        game.setEditMode(EditMode.TARGETS) // the default targets, away from where the throws land
        game.setEditMode(EditMode.OFF)
        juggle(0, 6)
        val judged = game.snapshot().feedback.count { !it.entry.hit }
        assertTrue(judged > 0)
        assertEquals(0, missSounds)
        game.changeOptions { it.copy(missSound = true) }
        juggle(6, 12)
        assertTrue(missSounds > 0)
    }

    @Test
    fun theTicksAreTheSoundSoAHitMakesNoTone() {
        val m = FakeMetronome()
        countHitTones()
        beatRound(m)
        frameAt(8.1)
        val before = hitTones
        juggle(9, 14)
        assertTrue(game.snapshot().summary.scored > 0)
        assertEquals(before, hitTones)
        game.stopRound()
    }

    @Test
    fun theControlsStayEqualWhileOnlyThePictureChanges() {
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        frameAt(8.0)
        var changes = 0
        var before = game.snapshot().controls()
        for (frame in 8 * FPS until 14 * FPS) {
            juggleFrame(frame)
            val now = game.snapshot().controls()
            if (now != before) changes++
            before = now
        }
        val throws = game.snapshot().summary.scored
        assertTrue(throws >= 4)
        assertTrue("$changes changes in 360 frames with $throws throws", changes in throws..throws * 3 + 12)
    }

    @Test
    fun aMetronomeWithoutSoundLeavesTheHitTones() {
        val m = FakeMetronome().apply { hasSound = false }
        countHitTones()
        beatRound(m)
        frameAt(8.1)
        val before = hitTones
        juggle(9, 14)
        assertTrue(hitTones > before)
        game.stopRound()
    }

    @Test
    fun aTempoChangedInTheRoundIsTheOneSaved() {
        var finished: FinishedRound? = null
        game.onRoundFinished = { finished = it }
        beatRound(FakeMetronome())
        frameAt(8.1)
        juggle(9, 12)
        game.setBpm(180.0)
        juggle(12, 14)
        game.interrupt("test")
        assertEquals(180.0, finished!!.bpm, 0.0)
    }

    @Test
    fun aCameraRestartDropsTheWaitingPopups() {
        countHitTones()
        juggle(0, 8)
        game.suggestTargets()
        game.changeOptions { it.copy(prefs = it.prefs.copy(countdownSec = 0)) }
        game.startRound()
        // The 50th throw in a row that hits brings two popups at once: one shows and the other waits its turn.
        var frame = 8 * FPS
        while (ArcadeKind.STREAK !in popupSounds && frame < 80 * FPS) juggleFrame(frame++)
        assertEquals(ArcadeKind.STREAK, popupSounds.last())
        game.reset()
        juggle(0, 3)
        assertEquals(ArcadeKind.STREAK, popupSounds.last()) // "50 TOSSES!" was waiting
        assertTrue(game.snapshot().popups.isEmpty())
    }

    @Test
    fun theRoundRemembersItsTempoAndOtherModesDoNotTick() {
        var finished: FinishedRound? = null
        game.onRoundFinished = { finished = it }
        val m = FakeMetronome()
        beatRound(m)
        frameAt(8.1)
        juggle(9, 14)
        game.interrupt("test") // closes the round now (the wall clock is not moving in a unit test)
        assertEquals(150.0, finished!!.bpm, 0.0)
        game.dismissRound()
        finished = null
        game.changeOptions { it.copy(roundMode = RoundMode.BASIC) }
        frameAt(30.0) // the camera is back
        game.startRound()
        frameAt(31.0)
        assertEquals(RoundPhase.RUNNING, phase())
        juggle(32, 37)
        game.interrupt("test")
        assertEquals(1, m.started)
        assertEquals(0.0, finished!!.bpm, 0.0) // not the Beat round's
    }

    @Test
    fun matchMyThrowsSetsTheTempoFromTheThrowsOrSaysWhy() {
        game.matchThrows()
        assertEquals("Throw a few more (4 or more) to match your tempo", game.snapshot().message)
        juggle(0, 8)
        game.matchThrows()
        val bpm = game.options().bpm
        assertEquals(60.0, bpm, 12.0) // one throw a second
        assertEquals("Tempo set to ${bpm.toInt()} BPM from your throws", game.snapshot().message)
    }

    private companion object {
        const val FPS = 60
    }
}
