package dev.jtrack.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FRAME_NS = 16_666_667L

class FramePacerTest {
    private val pacer = FramePacer()

    /** The frames taken of [frames] at 60 fps, their times off by [jitterNs] in turn. */
    private fun taken(
        frames: IntRange,
        perSec: Int,
        jitterNs: Long = 0,
    ) = frames.filter { i ->
        val t = i * FRAME_NS + (if (i % 3 == 0) jitterNs else -jitterNs)
        pacer.due(t, perSec).also { if (it) pacer.taken(t, perSec) }
    }

    @Test
    fun takesEverySecondOrThirdFrame() {
        assertEquals(listOf(0, 2, 4, 6, 8), taken(0..9, 30))
        assertEquals(listOf(10, 13, 16, 19), taken(10..20, 20))
    }

    @Test
    fun staysEvenWithJitter() {
        val frames = taken(0..599, 30, jitterNs = 1_500_000)
        assertEquals(300, frames.size)
        assertTrue(frames.zipWithNext().all { (a, b) -> b - a == 2 })
    }

    @Test
    fun zeroTakesEveryFrame() {
        assertEquals((0..9).toList(), taken(0..9, 0))
    }

    @Test
    fun aFrameThatCouldNotBeUsedLeavesTheNextOneDue() {
        pacer.taken(0, 30)
        assertTrue(pacer.due(2 * FRAME_NS, 30))
        assertTrue(pacer.due(3 * FRAME_NS, 30))
    }

    @Test
    fun goesOnAfterAPauseWithoutCatchingUpAndAfterTheClockStartsOver() {
        assertEquals(listOf(0, 2, 4), taken(0..5, 30))
        assertEquals(listOf(600, 602, 604), taken(600..605, 30))
        assertEquals(listOf(0, 2, 4), taken(0..5, 30))
    }

    @Test
    fun aHigherRateTakesOverFromThePlannedFrame() {
        assertEquals(listOf(0), taken(0..2, 20))
        assertEquals(listOf(3, 5, 7), taken(3..8, 30))
    }
}
