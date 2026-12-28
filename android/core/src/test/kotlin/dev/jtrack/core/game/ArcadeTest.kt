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
        assertEquals(emptyList<ArcadePopup>(), ArcadeTracker().onThrow(TempoClass.ON_TEMPO, 0.0))
    }

    @Test
    fun `counts tosses`() {
        val t = ArcadeTracker()
        var last = emptyList<ArcadePopup>()
        repeat(10) { last = t.onThrow(null, 0.0) }
        assertEquals(listOf(ArcadePopup(ArcadeKind.TOSSES, "10 TOSSES!", 10, 0)), last)
    }

    /** What is said about not stopping, over throws every half second from 0. */
    private fun ArcadeTracker.saidUntil(sec: Int): List<ArcadePopup> {
        val all = (0..2 * sec).flatMap { onThrow(null, it * 0.5) }
        return all.filter { it.kind == ArcadeKind.STREAK }
    }

    @Test
    fun `calls out every 20 seconds without a stop, for no points`() {
        val said = ArcadeTracker().saidUntil(59)
        assertEquals(listOf("20 SECONDS NONSTOP!", "40 SECONDS NONSTOP!"), said.map { it.text })
        assertEquals(listOf(20, 40), said.map { it.count })
        assertTrue(said.all { it.points == 0 })
    }

    @Test
    fun `a stop restarts the time`() {
        val t = ArcadeTracker()
        assertEquals(1, t.saidUntil(39).size)
        assertEquals(listOf(20), t.saidUntil(39).map { it.count })
    }

    @Test
    fun `says in the groove after 10 on-tempo throws in a row and a break restarts the count`() {
        val t = ArcadeTracker()
        repeat(9) { t.onThrow(TempoClass.ON_TEMPO, 0.0) }
        t.onThrow(TempoClass.FAST, 0.0)
        repeat(9) { t.onThrow(TempoClass.ON_TEMPO, 0.0) }
        assertTrue(t.onThrow(TempoClass.ON_TEMPO, 0.0).any { it.kind == ArcadeKind.GROOVE })
    }

    @Test
    fun `starts over on reset`() {
        val t = ArcadeTracker()
        repeat(9) { t.onThrow(null, 0.0) }
        t.reset()
        assertEquals(emptyList<ArcadePopup>(), t.onThrow(null, 0.0))
    }

    @Test
    fun `bonus points are 100 for a groove and 0 for tosses`() {
        val t = ArcadeTracker()
        var points = 0
        repeat(50) { points += t.onThrow(TempoClass.ON_TEMPO, 0.0).sumOf { p -> p.points } }
        assertEquals(200, points)
    }
}
