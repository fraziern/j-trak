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
        assertEquals(emptyList<ArcadePopup>(), ArcadeTracker().onThrow(true, TempoClass.ON_TEMPO))
    }

    @Test
    fun `counts tosses including misses`() {
        val t = ArcadeTracker()
        var last = emptyList<ArcadePopup>()
        for (i in 0 until 10) last = t.onThrow(i % 2 == 0, null)
        assertEquals(listOf(ArcadePopup(ArcadeKind.TOSSES, "10 TOSSES!", 10, 0)), last)
    }

    @Test
    fun `calls out a hit streak only at multiples of 50`() {
        val t = ArcadeTracker()
        val said = ArrayList<String>()
        for (i in 0 until 100) said += t.onThrow(true, null).filter { it.kind == ArcadeKind.STREAK }.map { it.text }
        assertEquals(listOf("50 IN A ROW! +100", "100 IN A ROW! +100"), said)
    }

    @Test
    fun `a miss restarts the streak count`() {
        val t = ArcadeTracker()
        repeat(49) { t.onThrow(true, null) }
        t.onThrow(false, null)
        repeat(49) { assertFalse(t.onThrow(true, null).any { p -> p.kind == ArcadeKind.STREAK }) }
        assertTrue(t.onThrow(true, null).any { it.kind == ArcadeKind.STREAK })
    }

    @Test
    fun `says in the groove after 10 on-tempo throws in a row and a break restarts the count`() {
        val t = ArcadeTracker()
        repeat(9) { t.onThrow(false, TempoClass.ON_TEMPO) }
        t.onThrow(false, TempoClass.FAST)
        repeat(9) { t.onThrow(false, TempoClass.ON_TEMPO) }
        assertTrue(t.onThrow(false, TempoClass.ON_TEMPO).any { it.kind == ArcadeKind.GROOVE })
    }

    @Test
    fun `starts over on reset`() {
        val t = ArcadeTracker()
        repeat(9) { t.onThrow(true, null) }
        t.reset()
        assertEquals(emptyList<ArcadePopup>(), t.onThrow(true, null))
    }

    @Test
    fun `bonus points are 100 for a groove or an in-a-row message and 0 for tosses`() {
        val t = ArcadeTracker()
        var points = 0
        repeat(50) { points += t.onThrow(true, TempoClass.ON_TEMPO).sumOf { p -> p.points } }
        assertEquals(300, points)
    }
}
