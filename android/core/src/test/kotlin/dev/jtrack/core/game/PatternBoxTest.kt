package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/game/patternBox.test.ts`. */
class PatternBoxTest {
    private val box = PatternBox(100.0, 50.0, 300.0, 250.0)
    private val w = 640.0
    private val h = 360.0

    @Test
    fun ordersAndClampsCorners() {
        assertEquals(PatternBox(20.0, 0.0, w, h), normalizeBox(PatternBox(700.0, -5.0, 20.0, 400.0), w, h))
    }

    @Test
    fun rejectsABoxUnderTheMinimumSide() {
        assertFalse(isUsableBox(PatternBox(0.0, 0.0, 7.0, 100.0)))
        assertTrue(isUsableBox(PatternBox(0.0, 0.0, 8.0, 8.0)))
    }

    @Test
    fun hasItsCenterLineHalfwayBetweenTheSides() {
        assertEquals(200.0, centerXPx(box), 0.0)
    }

    @Test
    fun hitTestsCornersEdgesInsideAndOutside() {
        assertEquals(Handle.NW, hitTest(box, 100.0, 50.0, 6.0))
        assertEquals(Handle.SE, hitTest(box, 300.0, 250.0, 6.0))
        assertEquals(Handle.NE, hitTest(box, 300.0, 50.0, 6.0))
        assertEquals(Handle.SW, hitTest(box, 100.0, 250.0, 6.0))
        assertEquals(Handle.N, hitTest(box, 200.0, 52.0, 6.0))
        assertEquals(Handle.E, hitTest(box, 298.0, 150.0, 6.0))
        assertEquals(Handle.MOVE, hitTest(box, 200.0, 150.0, 6.0))
        assertNull(hitTest(box, 50.0, 150.0, 6.0))
        assertEquals(Handle.W, hitTest(box, 104.0, 150.0, 6.0)) // an edge beats the inside
    }

    @Test
    fun movesWithoutResizingAndStopsAtTheFrameEdge() {
        assertEquals(PatternBox(110.0, 30.0, 310.0, 230.0), dragBox(box, Handle.MOVE, 10.0, -20.0, w, h))
        assertEquals(PatternBox(w - 200, h - 200, w, h), dragBox(box, Handle.MOVE, 9999.0, 9999.0, w, h))
    }

    @Test
    fun resizesByAnEdgeOrCorner() {
        assertEquals(box.copy(x2 = 340.0), dragBox(box, Handle.E, 40.0, 999.0, w, h))
        assertEquals(PatternBox(70.0, 30.0, 300.0, 250.0), dragBox(box, Handle.NW, -30.0, -20.0, w, h))
    }

    @Test
    fun letsAnEdgeCrossTheOppositeOneAndRefusesACollapsedBox() {
        assertEquals(PatternBox(0.0, 50.0, 100.0, 250.0), dragBox(box, Handle.E, -300.0, 0.0, w, h))
        assertEquals(box, dragBox(box, Handle.E, -195.0, 0.0, w, h)) // 5 px wide: refused
    }

    @Test
    fun clampsAResizeToTheFrame() {
        assertEquals(box.copy(x2 = w, y2 = h), dragBox(box, Handle.SE, 9999.0, 9999.0, w, h))
        assertEquals(box.copy(x1 = 0.0, y1 = 0.0), dragBox(box, Handle.NW, -9999.0, -9999.0, w, h))
    }

    @Test
    fun onATinyBoxTakesTheNearerEdge() {
        val tiny = PatternBox(100.0, 100.0, 110.0, 110.0)
        assertEquals(Handle.SW, hitTest(tiny, 102.0, 108.0, 8.0)) // both y edges in reach: the bottom is nearer
        assertEquals(Handle.NE, hitTest(tiny, 108.0, 102.0, 8.0))
    }

    @Test
    fun scalesWithTheFrame() {
        assertEquals(
            PatternBox(200.0, 100.0, 600.0, 500.0),
            scaleBox(box, FrameSize(640.0, 360.0), FrameSize(1280.0, 720.0)),
        )
    }

    private fun editor() = PatternBoxEditor().also { it.setFrame(w, h) }

    @Test
    fun drawsABoxByDraggingInEmptySpaceShowingADraftMeanwhile() {
        val e = editor()
        e.pointerDown(300.0, 200.0, 6.0)
        e.pointerMove(100.0, 50.0)
        assertNull(e.box)
        assertEquals(PatternBox(100.0, 50.0, 300.0, 200.0), e.displayBox)
        assertTrue(e.pointerUp())
        assertEquals(PatternBox(100.0, 50.0, 300.0, 200.0), e.box)
        assertFalse(e.dragging)
    }

    @Test
    fun makesNoBoxFromAClick() {
        val e = editor()
        e.pointerDown(300.0, 200.0, 6.0)
        e.pointerMove(302.0, 203.0)
        assertFalse(e.pointerUp())
        assertNull(e.box)
    }

    @Test
    fun aSavedBoxIsSetInItsOwnFrameAndScaledToTheNextOne() {
        val e = PatternBoxEditor()
        assertEquals(FrameSize(0.0, 0.0), e.frameSize)
        e.setFrame(400.0, 300.0)
        e.setBox(PatternBox(40.0, 30.0, 200.0, 150.0))
        assertEquals(FrameSize(400.0, 300.0), e.frameSize)
        e.setFrame(800.0, 600.0)
        assertEquals(PatternBox(80.0, 60.0, 400.0, 300.0), e.box)
    }

    @Test
    fun dragsAnExistingBoxInsteadOfDrawingANewOneAndReportsAChange() {
        val e = editor()
        e.setBox(box)
        e.pointerDown(200.0, 150.0, 6.0)
        e.pointerMove(210.0, 140.0)
        assertTrue(e.pointerUp())
        assertEquals(PatternBox(110.0, 40.0, 310.0, 240.0), e.box)
    }

    @Test
    fun reportsNoChangeForAGrabThatDidNotMove() {
        val e = editor()
        e.setBox(box)
        e.pointerDown(200.0, 150.0, 6.0)
        e.pointerMove(200.0, 150.0)
        assertFalse(e.pointerUp())
    }

    @Test
    fun drawingOverTheOldBoxReplacesItOnlyWhenTheNewOneIsBigEnough() {
        val e = editor()
        e.setBox(box)
        e.pointerDown(400.0, 300.0, 6.0)
        e.pointerMove(402.0, 301.0)
        e.pointerUp()
        assertEquals(box, e.box)
        e.pointerDown(400.0, 300.0, 6.0)
        e.pointerMove(500.0, 340.0)
        e.pointerUp()
        assertEquals(PatternBox(400.0, 300.0, 500.0, 340.0), e.box)
    }

    @Test
    fun cancelRestoresAnEditAndDropsADraft() {
        val e = editor()
        e.setBox(box)
        e.pointerDown(200.0, 150.0, 6.0)
        e.pointerMove(260.0, 190.0)
        e.cancel()
        assertEquals(box, e.box)
        assertFalse(e.dragging)
        e.pointerDown(500.0, 300.0, 6.0)
        e.pointerMove(600.0, 350.0)
        e.cancel()
        assertEquals(box, e.displayBox)
    }

    @Test
    fun keepsItsPlaceInTheFrameWhenTheFrameSizeChangesAndEndsADrag() {
        val e = editor()
        e.setBox(box)
        e.pointerDown(200.0, 150.0, 6.0)
        e.setFrame(1280.0, 720.0)
        assertFalse(e.dragging)
        assertEquals(PatternBox(200.0, 100.0, 600.0, 500.0), e.box)
        e.setFrame(1280.0, 720.0) // same size: no change
        assertEquals(PatternBox(200.0, 100.0, 600.0, 500.0), e.box)
    }

    @Test
    fun aFrameChangeDropsADraftBeingDrawn() {
        val e = editor()
        e.pointerDown(300.0, 200.0, 6.0)
        e.pointerMove(100.0, 50.0)
        assertNotNull(e.displayBox)
        e.setFrame(1280.0, 720.0)
        assertNull(e.displayBox)
    }

    @Test
    fun ignoresInputBeforeItKnowsTheFrame() {
        val e = PatternBoxEditor()
        e.pointerDown(10.0, 10.0, 6.0)
        assertFalse(e.dragging)
    }

    @Test
    fun clearRemovesTheBoxAndSetBoxClampsAndDropsAnUnusableOne() {
        val e = editor()
        e.setBox(PatternBox(-50.0, 10.0, 9999.0, 100.0))
        assertEquals(PatternBox(0.0, 10.0, w, 100.0), e.box)
        e.setBox(PatternBox(5.0, 5.0, 6.0, 6.0))
        assertNull(e.box)
        e.setBox(box)
        e.clear()
        assertNull(e.box)
    }
}
