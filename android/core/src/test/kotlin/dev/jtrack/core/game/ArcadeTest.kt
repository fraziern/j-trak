package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/game/arcade.test.ts`. */
class ArcadeTest {
    @Test
    fun `milestones are 10, 25, 50, 100, then every 50`() {
        assertTrue(listOf(10, 25, 50, 100, 150, 200).all { isMilestone(it) })
        assertFalse(listOf(0, 1, 9, 11, 75, 120, -50).any { isMilestone(it) })
    }

    @Test
    fun `groove is at 10 then every 25`() {
        assertTrue(listOf(10, 35, 60).all { isGroove(it) })
        assertFalse(listOf(1, 9, 11, 25).any { isGroove(it) })
    }

    @Test
    fun `shows nothing for a single on-tempo hit`() {
        assertEquals(emptyList<ArcadePopup>(), ArcadeTracker().onThrow(TempoClass.ON_TEMPO, 1))
    }

    @Test
    fun `counts tosses`() {
        val t = ArcadeTracker()
        var last = emptyList<ArcadePopup>()
        repeat(10) { last = t.onThrow(null, 1) }
        assertEquals(listOf(ArcadePopup(ArcadeKind.TOSSES, "10 TOSSES!", 10)), last)
    }

    @Test
    fun `calls out each higher multiplier once, and again after it was lost`() {
        val t = ArcadeTracker()
        val said = listOf(1, 1, 2, 2, 4, 4, 2, 2, 4, 2, 1, 2).flatMap { t.onThrow(null, it) }
        val streaks = said.filter { it.kind == ArcadeKind.STREAK }
        assertEquals(listOf("2x POINTS!", "4x POINTS!", "4x POINTS!", "2x POINTS!"), streaks.map { it.text })
        assertEquals(listOf(2, 4, 4, 2), streaks.map { it.count })
    }

    @Test
    fun `says in the groove after 10 on-tempo throws in a row and a break restarts the count`() {
        val t = ArcadeTracker()
        repeat(9) { t.onThrow(TempoClass.ON_TEMPO, 1) }
        t.onThrow(TempoClass.FAST, 1)
        repeat(9) { t.onThrow(TempoClass.ON_TEMPO, 1) }
        assertTrue(t.onThrow(TempoClass.ON_TEMPO, 1).any { it.kind == ArcadeKind.GROOVE })
    }

    @Test
    fun `starts over on reset`() {
        val t = ArcadeTracker()
        repeat(9) { t.onThrow(null, 1) }
        t.reset()
        assertEquals(emptyList<ArcadePopup>(), t.onThrow(null, 1))
    }

    @Test
    fun `each multiplier has a sound of its own`() {
        val t = ArcadeTracker()
        val said = listOf(1, 2, 4).flatMap { t.onThrow(null, it) }
        assertEquals(listOf("2x", "4x"), said.map { it.sound })
        assertEquals("groove", ArcadePopup(ArcadeKind.GROOVE, "", 10).sound)
    }
}
