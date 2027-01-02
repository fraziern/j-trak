package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/game/targets.test.ts`. */
class TargetsTest {
    private val box = PatternBox(100.0, 50.0, 500.0, 450.0) // 400x400, center line at x = 300
    private val w = 640.0
    private val h = 480.0
    private val tol = 4.0

    @Test
    fun putsTheDefaultCirclesInTheTopCornersTouchingTheTopAndSideEdges() {
        val (left, right) = targetCircles(box, defaultTarget(box))
        assertEquals(40.0, right.radiusPx, 1e-9)
        assertEquals(460.0, right.xPx, 1e-9) // 500 - radius
        assertEquals(90.0, right.yPx, 1e-9) // 50 + radius
        assertEquals(140.0, left.xPx, 1e-9)
        assertEquals(90.0, left.yPx, 1e-9)
    }

    @Test
    fun alwaysMakesTheSecondCircleTheMirrorImageAboutTheCenterLine() {
        for (t in listOf(Target(0.3, -0.2, 0.05), Target(0.9, 0.5, 0.2), Target(0.0, 0.1, 0.1))) {
            val (left, right) = targetCircles(box, t)
            assertEquals(600.0, left.xPx + right.xPx, 1e-9) // twice the center line
            assertEquals(left.yPx, right.yPx, 0.0)
            assertEquals(left.radiusPx, right.radiusPx, 0.0)
        }
    }

    @Test
    fun followsTheBoxMovedResizedOrRescaled() {
        val t = defaultTarget(box)
        val moved = targetCircles(PatternBox(200.0, 150.0, 600.0, 550.0), t)
        assertEquals(560.0, moved.right.xPx, 1e-9)
        assertEquals(190.0, moved.right.yPx, 1e-9)
        val doubled = targetCircles(PatternBox(200.0, 100.0, 1000.0, 900.0), t)
        assertEquals(80.0, doubled.right.radiusPx, 1e-9)
        assertEquals(920.0, doubled.right.xPx, 1e-9)
    }

    @Test
    fun keepsTheCirclesInsideABoxTooNarrowForTheRadius() {
        val narrow = PatternBox(0.0, 0.0, 100.0, 400.0)
        assertEquals(0.0, defaultTarget(narrow, 0.5).xFrac, 0.0) // both circles meet on the center line
        assertEquals(0.5, defaultTarget(narrow, 0.25).xFrac, 1e-9)
    }

    @Test
    fun scalesAPairAboutTheSameCenters() {
        val p = scalePair(TargetPair(Circle(1.0, 2.0, 10.0), Circle(5.0, 2.0, 10.0)), 0.5)
        assertEquals(Circle(1.0, 2.0, 5.0), p.left)
        assertEquals(Circle(5.0, 2.0, 5.0), p.right)
    }

    @Test
    fun keepsARadiusInTheSliderRange() {
        assertEquals(MAX_RADIUS_FRAC, clampRadiusFrac(5.0, 0.1), 0.0)
        assertEquals(MIN_RADIUS_FRAC, clampRadiusFrac(0.0, 0.1), 0.0)
        assertEquals(0.1, clampRadiusFrac(Double.NaN, 0.1), 0.0)
        assertEquals(0.1, clampRadiusFrac(null, 0.1), 0.0)
    }

    private class Harness(
        var current: PatternBox?,
        movable: Boolean = false,
    ) {
        val editor: TargetEditor =
            if (movable) {
                TargetEditor({ current }, { current = it })
            } else {
                TargetEditor({ current })
            }
    }

    private fun make(
        b: PatternBox? = box,
        w: Double = this.w,
        h: Double = this.h,
        movable: Boolean = false,
    ) = Harness(b, movable).also { it.editor.setFrame(w, h) }

    private fun TargetEditor.grabRightCenter() {
        val c = circles!!.right
        pointerDown(c.xPx, c.yPx, tol)
    }

    @Test
    fun hasNoTargetUntilThereIsABoxThenDefaultsToTheTopCorners() {
        val m = make(null)
        assertNull(m.editor.circles)
        assertNull(m.editor.target)
        m.current = box
        assertEquals(
            460.0,
            m.editor.circles!!
                .right.xPx,
            1e-9,
        )
    }

    @Test
    fun draggingTheRightCircleMovesBothSymmetricallyWithoutAJumpOnGrab() {
        val e = make().editor
        e.pointerDown(465.0, 95.0, tol) // 5 px right of and below the right circle's center
        e.pointerMove(425.0, 195.0)
        assertTrue(e.pointerUp())
        val c = e.circles!!
        assertEquals(420.0, c.right.xPx, 1e-9)
        assertEquals(190.0, c.right.yPx, 1e-9)
        assertEquals(180.0, c.left.xPx, 1e-9) // mirror
        assertEquals(190.0, c.left.yPx, 1e-9)
    }

    @Test
    fun draggingTheLeftCircleMovesBothToo() {
        val e = make().editor
        e.pointerDown(140.0, 90.0, tol)
        e.pointerMove(200.0, 150.0)
        e.pointerUp()
        val c = e.circles!!
        assertEquals(200.0, c.left.xPx, 1e-9)
        assertEquals(400.0, c.right.xPx, 1e-9)
        assertEquals(150.0, c.left.yPx, 1e-9)
    }

    @Test
    fun draggingOneCircleAcrossTheCenterLineSwapsTheSidesStillSymmetrical() {
        val e = make().editor
        e.pointerDown(460.0, 90.0, tol)
        e.pointerMove(150.0, 90.0) // over to the left half
        e.pointerUp()
        val c = e.circles!!
        assertEquals(150.0, c.left.xPx, 1e-9)
        assertEquals(450.0, c.right.xPx, 1e-9)
    }

    @Test
    fun keepsTheCirclesInsideTheFrame() {
        val m = make(PatternBox(400.0, 100.0, 600.0, 300.0)) // center line 500
        m.editor.grabRightCenter()
        m.editor.pointerMove(9999.0, 9999.0)
        m.editor.pointerUp()
        assertEquals(
            w,
            m.editor.circles!!
                .right.xPx,
            1e-9,
        ) // frame edge 640
        assertEquals(
            h,
            m.editor.circles!!
                .right.yPx,
            1e-9,
        )
        m.current = null
        assertNull(m.editor.circles)
    }

    @Test
    fun grabsNothingOnEmptySpace() {
        val e = make().editor
        e.pointerDown(300.0, 300.0, tol)
        assertFalse(e.dragging)
        assertNull(e.hover(300.0, 300.0, tol))
        assertEquals(Side.RIGHT, e.hover(460.0, 90.0, tol))
        assertEquals(Side.LEFT, e.hover(140.0, 90.0, tol))
    }

    @Test
    fun cancelPutsTheTargetBackAndAGrabThatDidNotMoveIsNoChange() {
        val e = make().editor
        val before = e.circles
        e.pointerDown(460.0, 90.0, tol)
        e.pointerMove(400.0, 200.0)
        e.cancel()
        assertEquals(before, e.circles)
        e.pointerDown(460.0, 90.0, tol)
        e.pointerMove(460.0, 90.0)
        assertFalse(e.pointerUp())
    }

    @Test
    fun aFrameChangeEndsADrag() {
        val e = make().editor
        e.pointerDown(460.0, 90.0, tol)
        e.setFrame(1280.0, 960.0)
        assertFalse(e.dragging)
    }

    @Test
    fun theRadiusSliderSetsTheRadiusForBothCirclesWithinItsRange() {
        val e = make().editor
        e.setRadiusFrac(0.2)
        assertEquals(80.0, e.circles!!.left.radiusPx, 1e-9)
        assertEquals(80.0, e.circles!!.right.radiusPx, 1e-9)
        e.setRadiusFrac(5.0)
        assertEquals(MAX_RADIUS_FRAC, e.target!!.radiusFrac, 0.0)
        e.setRadiusFrac(0.0)
        assertEquals(MIN_RADIUS_FRAC, e.target!!.radiusFrac, 0.0)
        e.setRadiusFrac(Double.NaN)
        assertEquals(MIN_RADIUS_FRAC, e.target!!.radiusFrac, 0.0)
    }

    @Test
    fun draggingKeepsTheRadiusResetGoesBackToTheCornersAndKeepsTheRadius() {
        val e = make().editor
        e.setRadiusFrac(0.15)
        e.grabRightCenter()
        e.pointerMove(350.0, 300.0)
        e.pointerUp()
        assertEquals(60.0, e.circles!!.right.radiusPx, 1e-9)
        e.reset()
        assertEquals(60.0, e.circles!!.right.radiusPx, 1e-9)
        assertEquals(440.0, e.circles!!.right.xPx, 1e-9) // 500 - 60
        assertEquals(110.0, e.circles!!.right.yPx, 1e-9) // 50 + 60
    }

    @Test
    fun keepsARadiusSetBeforeThereIsABoxAndMidDrag() {
        val m = make(null)
        m.editor.setRadiusFrac(0.2)
        assertEquals(0.2, m.editor.radiusFrac, 0.0)
        m.current = box
        assertEquals(
            80.0,
            m.editor.circles!!
                .right.radiusPx,
            1e-9,
        )
        m.editor.grabRightCenter()
        m.editor.pointerMove(400.0, 150.0)
        m.editor.setRadiusFrac(0.05) // the slider, by keyboard, during the drag
        m.editor.pointerMove(390.0, 160.0)
        assertEquals(
            20.0,
            m.editor.circles!!
                .right.radiusPx,
            1e-9,
        )
        m.editor.cancel()
        assertEquals(
            20.0,
            m.editor.circles!!
                .right.radiusPx,
            1e-9,
        ) // cancel keeps the new radius
    }

    @Test
    fun draggingTheEdgeOfACircleResizesBothAndKeepsTheGapBetweenThem() {
        val e = make().editor
        val c = e.circles!!.right
        assertTrue(e.onEdge(c.xPx + c.radiusPx - 2, c.yPx, tol))
        assertFalse(e.onEdge(c.xPx, c.yPx, tol)) // the body moves
        e.pointerDown(c.xPx + c.radiusPx - 2, c.yPx, tol)
        e.pointerMove(c.xPx + 60, c.yPx + 80) // 100 px from the center: a quarter of the box
        assertEquals(0.25, e.radiusFrac, 1e-9)
        assertEquals(c.xPx + 60, e.circles!!.right.xPx, 1e-9)
        assertEquals(c.yPx, e.circles!!.right.yPx, 1e-9)
        assertEquals(100.0, e.circles!!.left.radiusPx, 1e-9)
        assertTrue(e.pointerUp())
    }

    @Test
    fun aResizeIsKeptInTheSliderRangeAndEscapePutsTheOldRadiusBack() {
        val e = make().editor
        val c = e.circles!!.right
        val old = e.radiusFrac
        val before = e.circles
        e.pointerDown(c.xPx + c.radiusPx, c.yPx, tol)
        e.pointerMove(c.xPx + 5000, c.yPx)
        assertEquals(0.25, e.radiusFrac, 0.0)
        e.pointerMove(c.xPx, c.yPx)
        assertEquals(0.02, e.radiusFrac, 0.0)
        e.cancel()
        assertEquals(old, e.radiusFrac, 0.0)
        assertEquals(before, e.circles)
    }

    @Test
    fun aTinyCircleStillHasABodyToGrab() {
        val e = make().editor
        e.setRadiusFrac(0.02) // 8 px
        val c = e.circles!!.right
        assertFalse(e.onEdge(c.xPx, c.yPx, 10.0))
    }

    @Test
    fun placeIsNullUntilTheTargetIsMadeOrMovedAndSurvivesLosingTheBox() {
        val m = make()
        assertNull(m.editor.place)
        m.editor.setTarget(Place(0.4, 0.3))
        m.current = null
        assertEquals(Place(0.4, 0.3), m.editor.place)
    }

    @Test
    fun setTargetPlacesTheTargetAndKeepsTheSliderRadius() {
        val e = make().editor
        e.setRadiusFrac(0.15)
        e.setTarget(Place(0.5, 0.2))
        assertEquals(Target(0.5, 0.2, 0.15), e.target)
        e.setTarget(Place(Double.NaN, 0.0))
        assertEquals(0.5, e.target!!.xFrac, 0.0) // a bad place is ignored
    }

    // Shift-drag

    @Test
    fun movesBothCirclesTogetherByMovingTheBoxFromAnywhere() {
        val m = make(movable = true)
        val before = m.editor.circles!!
        m.editor.pointerDown(10.0, 10.0, tol, true) // empty space, nowhere near a circle
        m.editor.pointerMove(40.0, 30.0)
        assertTrue(m.editor.pointerUp())
        val after = m.editor.circles!!
        assertEquals(PatternBox(130.0, 70.0, 530.0, 470.0), m.current)
        assertEquals(before.left.xPx + 30, after.left.xPx, 1e-9)
        assertEquals(before.right.xPx + 30, after.right.xPx, 1e-9)
        assertEquals(before.left.yPx + 20, after.left.yPx, 1e-9)
        assertEquals(before.right.xPx - before.left.xPx, after.right.xPx - after.left.xPx, 1e-9)
        assertEquals(before.left.radiusPx, after.left.radiusPx, 1e-9)
    }

    @Test
    fun keepsTheBoxAndSoTheCirclesInsideTheFrame() {
        val m = make(movable = true)
        m.editor.pointerDown(300.0, 200.0, tol, true)
        m.editor.pointerMove(300.0 + 5000, 200.0 - 5000)
        assertEquals(PatternBox(w - 400, 0.0, w, 400.0), m.current)
        m.editor.pointerMove(300.0 - 5000, 200.0 + 5000)
        assertEquals(PatternBox(0.0, h - 400, 400.0, h), m.current)
    }

    @Test
    fun putsTheBoxBackOnCancelAndDoesNothingWithoutAWayToMoveIt() {
        val m = make(movable = true)
        m.editor.pointerDown(300.0, 200.0, tol, true)
        m.editor.pointerMove(350.0, 220.0)
        m.editor.cancel()
        assertEquals(box, m.current)
        assertFalse(m.editor.dragging)
        val plain = make().editor
        plain.pointerDown(300.0, 200.0, tol, true)
        assertFalse(plain.dragging)
    }

    @Test
    fun shiftMovesBothCirclesAndSaysHowFarTheyWentWhenTheFrameStopsThem() {
        val m = make(movable = true)
        assertEquals(Shifted(30.0, 20.0), m.editor.shift(30.0, 20.0))
        assertEquals(PatternBox(130.0, 70.0, 530.0, 470.0), m.current)
        assertEquals(Shifted(w - 530, 0.0), m.editor.shift(5000.0, 0.0))
        assertNull(make().editor.shift(1.0, 1.0))
    }

    @Test
    fun shiftMovesTheTargetWithinABoxTheFrameStopsUpToTheCircleCenters() {
        val m = make(PatternBox(100.0, 0.0, 500.0, 400.0), movable = true) // touching the top
        m.editor.setTarget(Place(0.5, 0.25)) // centers at y = 100
        assertEquals(Shifted(0.0, -60.0), m.editor.shift(0.0, -60.0))
        assertEquals(0.0, m.current!!.y1, 0.0)
        assertEquals(
            40.0,
            m.editor.circles!!
                .right.yPx,
            1e-9,
        )
        assertEquals(-40.0, m.editor.shift(0.0, -500.0)!!.dyPx, 1e-9) // stops at the frame edge
        assertEquals(
            0.0,
            m.editor.circles!!
                .right.yPx,
            1e-9,
        )
        // A center already outside the frame is not pulled back by a shift the other way.
        m.editor.setTarget(Place(0.5, -0.25))
        assertEquals(0.0, m.editor.shift(0.0, -10.0)!!.dyPx, 1e-9)
        assertEquals(
            -100.0,
            m.editor.circles!!
                .right.yPx,
            1e-9,
        )
    }

    @Test
    fun aShiftPressWithoutMovementReportsNoChange() {
        val e = make(movable = true).editor
        e.pointerDown(300.0, 200.0, tol, true)
        assertFalse(e.pointerUp())
    }

    @Test
    fun `a larger maximum radius is honored by the editor and the clamp`() {
        val e = TargetEditor({ PatternBox(0.0, 0.0, 400.0, 300.0) }, null, maxRadiusFrac = 0.8)
        e.setRadiusFrac(0.6)
        assertEquals(0.6, e.radiusFrac, 0.0)
        e.setRadiusFrac(5.0)
        assertEquals(0.8, e.radiusFrac, 0.0)
        assertEquals(0.6, clampRadiusFrac(0.6, 0.1, 0.8), 0.0)
        assertEquals(MAX_RADIUS_FRAC, clampRadiusFrac(0.6, 0.1), 0.0)
    }

    private fun assertCircles(
        e: TargetEditor,
        leftXPx: Double,
        rightXPx: Double,
        yPx: Double,
        radiusPx: Double,
    ) {
        val (left, right) = e.circles!!
        assertEquals(leftXPx, left.xPx, 1e-9)
        assertEquals(rightXPx, right.xPx, 1e-9)
        assertEquals(yPx, left.yPx, 1e-9)
        assertEquals(yPx, right.yPx, 1e-9)
        assertEquals(radiusPx, right.radiusPx, 1e-9)
    }

    /** An editor that moves its own box, in the app's way. */
    private fun makeMovable(): TargetEditor {
        val boxes = PatternBoxEditor()
        boxes.setFrame(w, h)
        boxes.setBox(box)
        return TargetEditor({ boxes.box }, { boxes.setBox(it) }).also { it.setFrame(w, h) }
    }

    @Test
    fun centerOnPutsTheCirclesAtTwoPlacesAndKeepsTheirSize() {
        val e = makeMovable()
        assertTrue(e.centerOn(470.0, 190.0, 30.0)) // in any order, and above the box
        assertCircles(e, 190.0, 470.0, 30.0, radiusPx = 40.0)
        assertFalse(make().editor.centerOn(190.0, 470.0, 30.0)) // its box cannot move
    }

    @Test
    fun centerOnReachesPlacesNearTheSideOfTheFrame() {
        val e = makeMovable()
        assertTrue(e.centerOn(20.0, 180.0, 100.0))
        assertCircles(e, 20.0, 180.0, 100.0, radiusPx = 40.0)
        assertTrue(e.centerOn(500.0, 620.0, 100.0))
        assertCircles(e, 500.0, 620.0, 100.0, radiusPx = 40.0)
    }

    @Test
    fun centerOnNearASideDoesNotLimitTheSizeForGood() {
        val e = makeMovable()
        assertTrue(e.centerOn(20.0, 60.0, 100.0)) // leaves room for a box of only 80 px
        assertTrue(e.centerOn(180.0, 460.0, 100.0))
        e.setRadiusFrac(MAX_RADIUS_FRAC)
        assertEquals(MAX_RADIUS_FRAC * w / 2, e.circles!!.right.radiusPx, 1e-9)
    }

    @Test
    fun centerOnKeepsTheCentersInTheFrame() {
        val e = makeMovable()
        assertTrue(e.centerOn(190.0, 470.0, -20.0))
        assertCircles(e, 190.0, 470.0, 0.0, radiusPx = 40.0)
    }

    @Test
    fun centerOnShrinksCirclesThatWouldOverlap() {
        val e = makeMovable()
        assertTrue(e.centerOn(300.0, 350.0, 100.0))
        assertCircles(e, 300.0, 350.0, 100.0, radiusPx = 25.0)
    }

    private fun gapPx(e: TargetEditor): Double {
        val (left, right) = e.circles!!
        return right.xPx - right.radiusPx - (left.xPx + left.radiusPx)
    }

    @Test
    fun aSmallerOrLargerRadiusKeepsTheGapBetweenTheEdgesAndComesBackWithoutDrift() {
        val e = make().editor
        e.setTarget(Place(0.6, 0.2)) // centers 120 px out, radius 40: a gap of 160
        for (r in listOf(0.08, 0.05, 0.02, 0.12, 0.2, 0.1)) {
            e.setRadiusFrac(r)
            assertEquals(160.0, gapPx(e), 1e-9)
        }
        assertEquals(0.6, e.target!!.xFrac, 1e-9)
    }

    @Test
    fun growingStopsTheCentersAtTheFrameEdgeAndShrinkingAgainRestoresTheGap() {
        val e = make(PatternBox(0.0, 50.0, 400.0, 450.0)).editor // center line 200
        e.setTarget(Place(0.9, 0.2)) // center 180 px out, 20 px from the limit
        e.setRadiusFrac(0.2)
        assertEquals(0.0, e.circles!!.left.xPx, 1e-9)
        e.setRadiusFrac(0.05)
        assertEquals(280.0, gapPx(e), 1e-9) // as placed: 2 * (180 - 40)
    }

    @Test
    fun growingTheRadiusPushesTheCirclesApartInsteadOfOverlapping() {
        val editor = TargetEditor({ box })
        editor.setFrame(w, h)
        editor.setTarget(Place(0.3, 0.1)) // centers 60 px from the center line
        editor.setRadiusFrac(0.2) // 80 px: they would overlap
        val (left, right) = editor.circles!!
        assertTrue(right.xPx - left.xPx >= 2 * right.radiusPx - 1e-9)
    }

    @Test
    fun draggingACircleTowardTheCenterLineStopsWhenTheyTouch() {
        val editor = TargetEditor({ box })
        editor.setFrame(w, h)
        editor.setRadiusFrac(0.1) // 40 px
        editor.pointerDown(460.0, 90.0, tol)
        editor.pointerMove(300.0, 90.0) // onto the center line
        val (left, right) = editor.circles!!
        assertEquals(2 * right.radiusPx, right.xPx - left.xPx, 1e-9)
    }
}
