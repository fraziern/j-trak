package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Ports of `practice.test.ts`, the countdown tests of `drill.test.ts` and the sniper tests of `roundMode.test.ts`. */
class PracticeTest {
    private val box = PatternBox(100.0, 50.0, 500.0, 450.0) // 400 x 400, center line x = 300

    private fun mark(
        x: Double,
        y: Double,
        t: Double,
    ) = ApexMark(x, y, t)

    @Test
    fun marksFadeLinearlyAndHideMarksOlderThanTheFade() {
        val marks = ApexMarks()
        marks.add(mark(1.0, 2.0, 10.0))
        assertEquals(1.0, marks.active(10.0, 30.0)[0].alpha, 0.0)
        assertEquals(0.5, marks.active(25.0, 30.0)[0].alpha, 1e-9)
        assertEquals(emptyList<FadingMark>(), marks.active(40.0, 30.0))
    }

    @Test
    fun aLongerFadeBringsBackAMarkAShorterOneHid() {
        val marks = ApexMarks()
        marks.add(mark(1.0, 2.0, 0.0))
        assertEquals(emptyList<FadingMark>(), marks.active(40.0, 30.0))
        assertEquals(1, marks.active(40.0, 60.0).size)
        assertEquals(emptyList<Xy>(), marks.positions(40.0, 30.0))
        assertEquals(1, marks.positions(40.0, 60.0).size)
    }

    @Test
    fun forgetsMarksOlderThanTheLongestFadeWhenANewOneIsAdded() {
        val marks = ApexMarks()
        marks.add(mark(1.0, 2.0, 0.0))
        marks.add(mark(3.0, 4.0, 200.0))
        assertEquals(1, marks.count)
    }

    @Test
    fun aMarkFromTheFutureIsFullStrengthNotNegative() {
        val marks = ApexMarks()
        marks.add(mark(1.0, 2.0, 50.0))
        assertEquals(1.0, marks.active(40.0, 30.0)[0].alpha, 0.0)
    }

    @Test
    fun keepsABoundedNumberAndClears() {
        val marks = ApexMarks()
        for (i in 0 until 1000) marks.add(mark(i.toDouble(), 0.0, 0.0))
        assertEquals(600, marks.count)
        marks.clear()
        assertEquals(0, marks.count)
    }

    @Test
    fun clampsTheFadeToTheSliderRangeAndDefaultsABadValue() {
        assertEquals(MIN_FADE_SEC, clampFadeSec(1.0), 0.0)
        assertEquals(MAX_FADE_SEC, clampFadeSec(1e6), 0.0)
        assertEquals(DEFAULT_FADE_SEC, clampFadeSec(Double.NaN), 0.0)
        assertEquals(30.0, DEFAULT_FADE_SEC, 0.0)
    }

    @Test
    fun listsTheApexTimesFallingBackToTheDetectionTime() {
        val marks = ApexMarks()
        marks.add(ApexMark(1.0, 2.0, 5.0, apexSec = 4.9))
        marks.add(ApexMark(1.0, 2.0, 6.0))
        assertEquals(listOf(4.9, 6.0), marks.apexTimesSec())
    }

    private fun ring(
        cx: Double,
        dx: Double,
        y: Double,
    ) = listOf(Xy(cx - dx, y), Xy(cx + dx, y), Xy(cx - dx + 2, y + 2), Xy(cx + dx - 2, y - 2))

    @Test
    fun keepsACenteredBoxAndPutsTheTargetAtTheMedianDistanceAndHeight() {
        val got = suggestSetup(box, ring(300.0, 100.0, 100.0))!!
        assertFalse(got.boxMoved)
        assertEquals(box, got.box)
        assertEquals(0.5, got.target.xFrac, 0.05)
        assertEquals(0.125, got.target.yFrac, 0.05)
    }

    @Test
    fun movesABoxThatIsOffToTheSideSoItsCenterLineIsTheMiddleOfTheThrows() {
        val got = suggestSetup(box, ring(200.0, 100.0, 100.0))!!
        assertTrue(got.boxMoved)
        assertEquals(PatternBox(0.0, 50.0, 400.0, 450.0), got.box)
        assertEquals(200.0, centerXPx(got.box), 0.5)
        assertEquals(0.5, got.target.xFrac, 0.05) // 100 px of a 200 px half width
    }

    @Test
    fun theTwoTargetsThenSitOnTheTwoClustersNotOneBetweenThem() {
        val got = suggestSetup(box, ring(200.0, 100.0, 100.0))!!
        val cx = centerXPx(got.box)
        val dx = got.target.xFrac * 200
        assertTrue(abs(cx - dx - 100) < 3)
        assertTrue(abs(cx + dx - 300) < 3)
    }

    @Test
    fun handlesUnevenNumbersOfLeftAndRightThrows() {
        val marks = List(7) { Xy(150.0, 100.0) } + List(3) { Xy(350.0, 100.0) }
        assertEquals(250.0, centerXPx(suggestSetup(box, marks)!!.box), 0.5)
    }

    @Test
    fun takesAMedianSoAStrayThrowDoesNotMoveIt() {
        val got = suggestSetup(box, ring(300.0, 100.0, 100.0) + Xy(100.0, 400.0))!!
        assertEquals(0.5, got.target.xFrac, 0.05)
        assertEquals(0.125, got.target.yFrac, 0.05)
    }

    @Test
    fun doesNotMoveTheBoxForOneColumnOfThrows() {
        val got = suggestSetup(box, List(6) { Xy(420.0 + it, 100.0) })!!
        assertFalse(got.boxMoved)
        assertEquals(0.6, got.target.xFrac, 0.05)
    }

    @Test
    fun suggestSetupIsNullWithTooFewMarksOrABoxWithoutSize() {
        assertNull(suggestSetup(box, listOf(Xy(400.0, 100.0))))
        assertNull(suggestSetup(PatternBox(5.0, 5.0, 5.0, 50.0), List(5) { Xy(400.0, 100.0) }))
    }

    @Test
    fun countsDownThen5To1AndFinishesOnce() {
        val c = Countdown()
        assertNull(c.tick(0.0))
        c.start(1000.0, 5.0)
        assertTrue(c.running)
        assertEquals(CountdownTick(5, changed = true, finished = false), c.tick(1000.0))
        assertEquals(CountdownTick(5, changed = false, finished = false), c.tick(1500.0))
        assertEquals(CountdownTick(4, changed = true, finished = false), c.tick(2100.0))
        assertEquals(CountdownTick(1, changed = true, finished = false), c.tick(5900.0))
        assertEquals(CountdownTick(0, changed = true, finished = true), c.tick(6000.0))
        assertFalse(c.running)
        assertNull(c.tick(6100.0))
    }

    @Test
    fun aCountdownCanBeCancelled() {
        val c = Countdown()
        c.start(0.0, 3.0)
        c.cancel()
        assertFalse(c.running)
        assertNull(c.tick(10.0))
    }

    @Test
    fun aRoundStandsStillWhenExtendedAndIgnoresAStoppedClock() {
        val clock = Countdown()
        clock.extend(5000.0) // not running: nothing happens
        assertFalse(clock.running)
        clock.start(0.0, 10.0)
        clock.extend(4000.0)
        assertFalse(clock.tick(13_999.0)!!.finished)
        assertTrue(clock.tick(14_000.0)!!.finished)
    }

    @Test
    fun countsA60SecondRoundDownAndFinishesOnce() {
        val clock = Countdown()
        clock.start(1000.0, 60.0)
        assertEquals(60, clock.tick(1000.0)!!.secondsLeft)
        assertEquals(30, clock.tick(31_500.0)!!.secondsLeft)
        assertEquals(1, clock.tick(60_999.0)!!.secondsLeft)
        assertTrue(clock.tick(61_000.0)!!.finished)
        assertFalse(clock.running)
        assertNull(clock.tick(62_000.0))
    }

    @Test
    fun theRoundClocksTimeLeftCountsDownFollowsAPauseAndIsNullWhenNotRunning() {
        val clock = Countdown()
        assertNull(clock.leftMs(0.0))
        clock.start(0.0, 30.0)
        assertEquals(18_000.0, clock.leftMs(12_000.0)!!, 0.0)
        clock.extend(2_000.0)
        assertEquals(20_000.0, clock.leftMs(12_000.0)!!, 0.0)
        assertEquals(0.0, clock.leftMs(99_000.0)!!, 0.0)
    }

    private val frame = FrameSize(640.0, 480.0)
    private val throwsXy =
        listOf(
            Xy(200.0, 100.0),
            Xy(400.0, 100.0),
            Xy(205.0, 104.0),
            Xy(395.0, 96.0),
            Xy(198.0, 102.0),
            Xy(402.0, 98.0),
        )

    @Test
    fun autoBoxIsNullWithTooFewThrowsNoSpreadOrNoFrame() {
        assertNull(autoBox(throwsXy.take(3), frame))
        assertNull(autoBox(List(6) { Xy(300.0, 100.0) }, frame))
        assertNull(autoBox(throwsXy, FrameSize(0.0, 0.0)))
    }

    @Test
    fun autoBoxIsCenteredWiderThanTheThrowsWithTheMedianApexNearTheTop() {
        val b = autoBox(throwsXy, frame)!!
        assertTrue(abs(centerXPx(b) - 300) < 3)
        assertTrue(b.x2 - b.x1 > 200) // 1.5 times the ~200 px spread
        assertTrue(b.y2 - b.y1 > 0)
        assertEquals(0.1, (100 - b.y1) / (b.y2 - b.y1), 0.05)
    }

    @Test
    fun autoBoxStaysInsideTheFrameAndKeepsTheThrowsCentered() {
        val edge = throwsXy.map { Xy(it.xPx - 150, it.yPx - 90) } // near the top left
        val b = autoBox(edge, frame)!!
        assertTrue(b.x1 >= 0)
        assertTrue(b.y1 >= 0)
        assertTrue(b.x2 <= frame.widthPx)
        assertTrue(b.y2 <= frame.heightPx)
        assertTrue(abs(centerXPx(b) - 150) < 3)
    }

    @Test
    fun autoBoxFeedsSuggestSetupWithATargetAtTheThrows() {
        val b = autoBox(throwsXy, frame)!!
        val got = suggestSetup(b, throwsXy)!!
        assertTrue(got.target.xFrac > 0)
        assertEquals(0.1, got.target.yFrac, 0.05)
    }

    // The shrunken (sniper) target tests of roundMode.test.ts.

    private val pair = TargetPair(Circle(100.0, 100.0, 40.0), Circle(300.0, 100.0, 40.0))

    private fun peakAt(
        x: Double,
        y: Double,
    ) = Peak(1, 0, 1.0, x, y, 1.1, 1.0, 10)

    @Test
    fun aShrunkenTargetTurnsAHitNearTheEdgeIntoAMissAndScoresByTheSmallerRadius() {
        assertTrue(evaluatePeak(peakAt(130.0, 100.0), pair)!!.hit)
        val small = evaluatePeak(peakAt(130.0, 100.0), pair, HitOptions(radiusScale = 0.5))!!
        assertFalse(small.hit)
        assertEquals(0, small.score)
        assertEquals(40.0, small.radiusPx, 0.0)
        assertEquals(20.0, small.hitRadiusPx, 0.0)
        assertEquals(50, evaluatePeak(peakAt(110.0, 100.0), pair, HitOptions(radiusScale = 0.5))!!.score)
    }

    @Test
    fun aShrunkenTargetKeepsTheLowPassLineOfTheFullSizeTarget() {
        assertFalse(evaluatePeak(peakAt(100.0, 180.0), pair, HitOptions(radiusScale = 0.5))!!.hit)
        assertNull(evaluatePeak(peakAt(100.0, 181.0), pair, HitOptions(radiusScale = 0.5)))
    }

    @Test
    fun aShrunkenTargetFlashesAtTheSizeItWasJudgedAtAndIsDrawnAboutTheSameCenters() {
        val result = evaluatePeak(peakAt(300.0, 100.0), pair, HitOptions(radiusScale = 0.5))!!
        assertEquals(20.0, FeedbackLog().add(result).radiusPx, 0.0)
        assertEquals(Circle(300.0, 100.0, 20.0), scalePair(pair, 0.5).right)
    }

    @Test
    fun aShrunkenTargetStaysShrunkenWhenAutoCorrectScoresItAgain() {
        val again =
            rescore(
                listOf(RunPeak(peakAt(330.0, 100.0), pair, 1.0, 0, null, radiusScale = 0.5)),
                Shift(0.0, 0.0),
            )[0]
        assertFalse(again.result!!.hit)
        assertEquals(20.0, again.result!!.hitRadiusPx, 0.0)
        assertNotNull(again.result)
    }
}
