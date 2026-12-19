package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/game/roundFlow.test.ts`. */
class RoundFlowTest {
    private val startMs = DEFAULT_COUNTDOWN_SEC * 1000
    private val playing = TickContext(paused = false, sniper = false, footageSec = 0.0)

    /** A round of [plannedSec] that began at [startMs], after its countdown. */
    private fun running(plannedSec: Double): RoundFlow {
        val round = RoundFlow()
        round.start(0.0)
        assertEquals(true, round.tickStart(startMs)?.finished)
        round.begin(startMs, plannedSec)
        return round
    }

    private fun timed(t: RoundTick?) = t as RoundTick.Timed

    @Test
    fun `counts down to the start`() {
        val round = RoundFlow()
        assertEquals(RoundPhase.IDLE, round.phase)
        round.start(0.0)
        assertEquals(RoundPhase.STARTING, round.phase)
        assertEquals(CountdownTick(5, changed = true, finished = false), round.tickStart(100.0))
        assertEquals(5, round.startSecondsLeft)
        assertEquals(false, round.tickStart(200.0)?.changed)
        assertEquals(true, round.tickStart(startMs)?.finished)
        assertEquals(0, round.startSecondsLeft)
    }

    @Test
    fun `can be canceled while starting but not by what cancels a round`() {
        val round = RoundFlow()
        round.start(0.0)
        round.tickStart(100.0)
        round.cancel()
        assertEquals(RoundPhase.STARTING, round.phase)
        round.cancelStart()
        assertEquals(RoundPhase.IDLE, round.phase)
        assertEquals(0, round.startSecondsLeft)
        assertNull(round.tickStart(200.0))
    }

    @Test
    fun `runs a timed round down and ends it by itself`() {
        val round = running(30.0)
        assertEquals(RoundPhase.RUNNING, round.phase)
        assertEquals(30, timed(round.tick(startMs, playing)).secondsLeft)
        assertEquals(1, timed(round.tick(startMs + 29_500, playing)).secondsLeft)
        val last = timed(round.tick(startMs + 30_040, playing.copy(footageSec = 29.9)))
        assertTrue(last.finished)
        assertEquals(RoundPhase.ENDING, round.phase)
        assertEquals(listOf(30.0, 30.0, 29.9), listOf(round.plannedSec, round.durationSec, round.footageSec))
        assertNull(round.tick(startMs + 30_100, playing))
        round.close()
        assertEquals(RoundPhase.OVER, round.phase)
        round.cancel()
        assertEquals(RoundPhase.IDLE, round.phase)
    }

    @Test
    fun `runs an untimed round up until it is ended`() {
        val round = running(0.0)
        assertEquals(RoundTick.Untimed(90.5), round.tick(startMs + 90_500, playing))
        round.end(startMs + 91_000, 90.0)
        assertEquals(RoundPhase.ENDING, round.phase)
        assertEquals(listOf(0.0, 91.0, 90.0), listOf(round.plannedSec, round.durationSec, round.footageSec))
    }

    @Test
    fun `holds a timed round's clock while the clip is paused`() {
        val round = running(30.0)
        round.tick(startMs + 1000, playing)
        val paused = playing.copy(paused = true)
        var ms = 1100
        while (ms <= 9000) {
            round.tick(startMs + ms, paused)
            ms += 100
        }
        assertEquals(29, timed(round.tick(startMs + 9100, playing)).secondsLeft)
    }

    @Test
    fun `shrinks the targets late in a timed sniper round and holds the size while it ends`() {
        val sniper = playing.copy(sniper = true)
        val round = running(30.0)
        round.tick(startMs + 9000, sniper)
        assertEquals(1.0, round.targetScale, 0.0)
        round.tick(startMs + 20_000, sniper)
        assertTrue(round.targetScale < 1)
        assertTrue(round.targetScale > SNIPER_MIN_SCALE)
        round.updateTargetScale(startMs + 20_000, false)
        assertEquals(1.0, round.targetScale, 0.0)
        round.tick(startMs + 30_000, sniper)
        assertEquals(SNIPER_MIN_SCALE, round.targetScale, 0.0)
        round.updateTargetScale(startMs + 30_100, false)
        assertEquals(SNIPER_MIN_SCALE, round.targetScale, 0.0)
        round.close()
        assertEquals(SNIPER_MIN_SCALE, round.targetScale, 0.0)
        round.cancel()
        assertEquals(1.0, round.targetScale, 0.0)
    }

    @Test
    fun `never shrinks them in an untimed run`() {
        val round = running(0.0)
        round.updateTargetScale(startMs + 60_000, true)
        assertEquals(1.0, round.targetScale, 0.0)
    }

    @Test
    fun `ignores an end or a close out of turn`() {
        val round = RoundFlow()
        round.end(0.0, 0.0)
        round.close()
        assertEquals(RoundPhase.IDLE, round.phase)
    }

    @Test
    fun `starts over from any phase`() {
        val round = running(30.0)
        round.start(startMs + 5000)
        assertEquals(RoundPhase.STARTING, round.phase)
        val tick = round.tickStart(startMs + 5100)
        assertEquals(5, tick?.secondsLeft)
        assertEquals(true, tick?.changed)
    }
}
