package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PopupQueueTest {
    private fun popup(text: String) = ArcadePopup(ArcadeKind.TOSSES, text, 10, 0)

    @Test
    fun popupsThatFireTogetherStartASpaceApart() {
        val q = PopupQueue { 0.5 }
        q.show(popup("a"))
        q.show(popup("b"))
        assertEquals("a", q.advance(10.0)?.text)
        assertNull(q.advance(10.3))
        assertEquals("b", q.advance(10.0 + POPUP_GAP_SEC)?.text)
        assertNull(q.advance(12.0))
    }

    @Test
    fun aLongLineDropsTheOldestWaitingOne() {
        val q = PopupQueue { 0.5 }
        for (i in 1..POPUP_MAX_QUEUED + 2) q.show(popup("p$i"))
        assertEquals("p3", q.advance(0.0)?.text)
    }

    @Test
    fun aPopupLivesItsLifeThenGoes() {
        val q = PopupQueue { 0.75 }
        q.show(popup("a"))
        q.advance(5.0)
        val now = q.active(5.5).single()
        assertEquals(0.5, now.ageSec, 1e-9)
        assertEquals(0.25, now.dxUnit, 1e-9)
        assertEquals(0, q.active(5.0 + POPUP_LIFE_SEC + 0.01).size)
    }

    @Test
    fun clearEmptiesTheLineAndTheStage() {
        val q = PopupQueue { 0.5 }
        q.show(popup("a"))
        q.show(popup("b"))
        q.advance(1.0)
        q.clear()
        assertEquals(0, q.active(1.1).size)
        assertNull(q.advance(1.2))
    }

    @Test
    fun aClockThatRestartsDoesNotStallTheLine() {
        val q = PopupQueue { 0.5 }
        q.show(popup("a"))
        q.advance(100.0)
        q.show(popup("b"))
        assertEquals("b", q.advance(0.5)?.text)
    }

    @Test
    fun withAGapLongerThanAPopupLivesTheyTakeTurns() {
        val q = PopupQueue(gapSec = POPUP_LIFE_SEC + 0.4)
        q.show(popup("a"))
        q.show(popup("b"))
        assertEquals("a", q.advance(0.0)?.text)
        assertEquals(null, q.advance(POPUP_LIFE_SEC + 0.1))
        assertEquals(0, q.active(POPUP_LIFE_SEC + 0.1).size)
        assertEquals("b", q.advance(POPUP_LIFE_SEC + 0.5)?.text)
        assertEquals(listOf("b"), q.active(POPUP_LIFE_SEC + 0.6).map { it.popup.text })
    }
}
