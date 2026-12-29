package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/ui/dashboard/chartMath.test.ts` and the `changeText` test of `views.test.ts`. */
class DashboardMathTest {
    private fun lightness(c: Rgb) = 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b

    @Test
    fun timeColorGetsDarkerAllTheWayThroughTheRoundAndClamps() {
        val levels = (0..20).map { lightness(timeColor(it / 20.0)) }
        for (i in 1 until levels.size) assertTrue(levels[i] < levels[i - 1])
        assertEquals(timeColor(0.0), timeColor(-1.0))
        assertEquals(timeColor(1.0), timeColor(2.0))
        assertEquals(Rgb(255, 243, 176), timeColor(0.0))
        assertEquals(Rgb(59, 15, 112), timeColor(1.0))
    }

    @Test
    fun cropIsTheWholeFrameWithNothingToShow() {
        assertEquals(CropRect(0.0, 0.0, 1280.0, 720.0), cropRect(emptyList(), null, 1280.0, 720.0))
    }

    @Test
    fun cropShowsAtLeast35PercentOfTheWidthWithTheFrameShape() {
        val r = cropRect(listOf(Pt(640.0, 300.0)), null, 1280.0, 720.0)
        assertEquals(416.0, r.xPx, 1e-9)
        assertEquals(174.0, r.yPx, 1e-9)
        assertEquals(448.0, r.widthPx, 1e-9)
        assertEquals(252.0, r.heightPx, 1e-9)
    }

    @Test
    fun cropStaysInsideTheFrameAndHoldsTheTargets() {
        val targets = TargetPair(Circle(100.0, 100.0, 50.0), Circle(900.0, 100.0, 50.0))
        val r = cropRect(listOf(Pt(20.0, 10.0)), targets, 1280.0, 720.0)
        assertEquals(0.0, r.xPx, 0.0)
        assertEquals(0.0, r.yPx, 0.0)
        assertTrue(r.xPx + r.widthPx >= 950)
        assertTrue(r.widthPx <= 1280)
        assertEquals(1280.0 / 720.0, r.widthPx / r.heightPx, 1e-9)
    }

    @Test
    fun cropTakesTheShapeOfAWideSpaceAndHoldsTheDotsAndTargets() {
        val targets = TargetPair(Circle(560.0, 200.0, 80.0), Circle(720.0, 200.0, 80.0))
        val r = cropRect(listOf(Pt(600.0, 90.0), Pt(700.0, 310.0)), targets, 1280.0, 720.0, aspect = 3.0)
        assertEquals(3.0, r.widthPx / r.heightPx, 1e-9)
        assertEquals(220.0 * 1.3, r.heightPx, 1e-9)
        assertTrue(r.yPx <= 90 && r.yPx + r.heightPx >= 310)
        assertTrue(r.xPx <= 480 && r.xPx + r.widthPx >= 800)
    }

    @Test
    fun cropIsNoWiderThanTheFrameAndNoNarrowerThanItsShape() {
        val tall = cropRect(listOf(Pt(600.0, 50.0), Pt(700.0, 650.0)), null, 1280.0, 720.0, aspect = 3.0)
        assertEquals(CropRect(0.0, 0.0, 1280.0, 720.0), tall)
        val portrait = cropRect(listOf(Pt(640.0, 300.0)), null, 1280.0, 720.0, aspect = 0.5)
        assertEquals(1280.0 / 720.0, portrait.widthPx / portrait.heightPx, 1e-9)
    }

    @Test
    fun displayCropFlipsAboutTheFrameWhenMirrored() {
        val crop = CropRect(100.0, 20.0, 400.0, 225.0)
        assertEquals(crop, displayCrop(crop, 1280.0, false))
        assertEquals(CropRect(780.0, 20.0, 400.0, 225.0), displayCrop(crop, 1280.0, true))
    }

    @Test
    fun offsetExtentIgnoresAStrayValueAndKeepsAMinimumRange() {
        assertEquals(1.5, offsetExtent(emptyList()), 0.0)
        assertEquals(2.5, offsetExtent(List(40) { -2.0 } + 50.0), 0.0)
        assertEquals(8.0, offsetExtent(listOf(100.0)), 0.0)
        assertEquals(4.5, offsetExtent(listOf(0.0, 4.0)), 0.0)
    }

    @Test
    fun timeTicksPicksRoundSteps() {
        assertEquals(listOf(0.0, 5.0, 10.0, 15.0, 20.0, 25.0, 30.0), timeTicks(30.0))
        assertEquals(listOf(0.0, 10.0, 20.0, 30.0, 40.0, 50.0, 60.0), timeTicks(60.0))
    }

    @Test
    fun arcPointsInFrameDropsThePointsAboveBelowAndBesideTheFrame() {
        val peak =
            dev.jtrack.core.track
                .Peak(0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0)
        val arc =
            Arc(
                peak,
                ArcDirection.LTR,
                listOf(Pt(10.0, -40.0), Pt(20.0, 5.0), Pt(30.0, 800.0), Pt(2000.0, 100.0)),
                0.0,
                1.0,
            )
        assertEquals(listOf(Pt(20.0, 5.0)), arcPointsInFrame(listOf(arc), 1920.0, 720.0))
    }

    @Test
    fun changeTextIsASignedWholeChangeEmptyWithoutBothNumbers() {
        assertEquals("+17 pts", changeText(0.61, 0.44, 100.0, " pts"))
        assertEquals("\u221243", changeText(10.0, 53.0))
        assertEquals("\u00b10", changeText(5.2, 5.0))
        assertEquals("", changeText(null, 5.0))
        assertEquals("", changeText(5.0, null))
    }

    private fun throwAt(
        up: Double,
        out: Double,
        side: Side,
    ) = RoundThrow(1.0, 0, side, true, 50, 0.0, 0.0, up, out)

    @Test
    fun offsetsAreWordedAsSeenOnScreen() {
        // The circle drawn on the left is the video's left one: away from the center line is left of it.
        assertEquals("0.4 high, 0.2 left (radii)", offsetText(throwAt(0.4, 0.2, Side.LEFT), Side.LEFT))
        assertEquals("0.4 low, 0.2 right (radii)", offsetText(throwAt(-0.4, 0.2, Side.RIGHT), Side.LEFT))
        // Mirrored: the video's right circle is drawn on the left.
        assertEquals(Side.RIGHT, screenSide(Side.LEFT, true))
        assertEquals(0.2, rightRadii(throwAt(0.0, 0.2, Side.LEFT), Side.RIGHT), 0.0)
    }

    @Test
    fun dotsAreAddedOneLeftAndOneRightAtEachStep() {
        val sides = listOf(Side.LEFT, Side.RIGHT, Side.LEFT, Side.LEFT, Side.RIGHT)
        assertEquals(DotSchedule(listOf(0, 0, 1, 2, 1), DOT_STEP_MS), dotSchedule(sides.map { throwAt(0.0, 0.0, it) }))
    }

    @Test
    fun aLongRoundsDotsFitIn10sTheLastPopIncluded() {
        val throws = (0 until 1000).map { throwAt(0.0, 0.0, if (it % 2 == 0) Side.LEFT else Side.RIGHT) }
        val (steps, stepMs) = dotSchedule(throws)
        assertEquals(DOTS_MAX_MS, steps.max() * stepMs + DOT_POP_MS, 1e-9)
    }

    @Test
    fun dotScheduleIsEmptyForNoThrows() {
        assertEquals(DotSchedule(emptyList(), DOT_STEP_MS), dotSchedule(emptyList()))
    }

    @Test
    fun thePointsCountUpWithTheDots() {
        val throws = listOf(Side.LEFT, Side.RIGHT, Side.LEFT).map { throwAt(0.0, 0.0, it) }
        val multiplied = throws.dropLast(1) + throws.last().copy(multiplier = 4) // 50 + 50, then 200
        val schedule = dotSchedule(multiplied)

        fun at(
            ms: Double,
            total: Int = 300,
        ) = talliedPoints(multiplied, schedule, ms, total)
        assertEquals(0, at(0.0))
        assertEquals("the first pair, half in", 50, at(DOT_POP_MS / 2))
        assertEquals("the pair is in, the third half", 200, at(DOT_STEP_MS + DOT_POP_MS / 2))
        assertEquals(300, at(schedule.endMs))
        assertEquals(300, at(Double.POSITIVE_INFINITY))
        assertEquals("an older round's bonus counts up too", 400, at(schedule.endMs, 400))
        assertEquals(66, at(DOT_POP_MS / 2, 400))
        assertEquals("nothing to count", 100, talliedPoints(emptyList(), dotSchedule(emptyList()), 0.0, 100))
    }
}
