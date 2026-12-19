package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import dev.jtrack.core.util.jsHypot
import org.junit.Assert.assertEquals
import org.junit.Test

/** Port of `src/game/roundLog.test.ts`. */
class RoundLogTest {
    @Test
    fun addsUpFrameGapsAndStartsANewSegmentAddingNoTimeAcrossALoop() {
        val line = RoundTimeline()
        line.advance(10.0, false)
        line.advance(10.5, false)
        line.advance(11.0, false)
        line.advance(0.0, true) // the clip looped
        line.advance(0.25, false)
        assertEquals(1.25, line.elapsedSec, 1e-9)
        assertEquals(1, line.segment)
        assertEquals(1.15, line.timeOf(0.15), 1e-9)
    }

    @Test
    fun startsAtZeroOnTheFirstFrameAfterAResetAndNeverGoesNegative() {
        val line = RoundTimeline()
        line.advance(5.0, false)
        line.advance(6.0, false)
        line.reset()
        line.advance(20.0, true)
        assertEquals(0.0, line.elapsedSec, 0.0)
        assertEquals(0, line.segment)
        assertEquals(0.0, line.timeOf(19.9), 0.0)
    }

    private fun result(
        side: Side,
        dxPx: Double,
        dyPx: Double,
    ) = HitResult(
        Peak(1, 0, 2.0, 100.0, 50.0, 2.05, 1.0, 10),
        side,
        false,
        0,
        dxPx,
        dyPx,
        jsHypot(dxPx, dyPx),
        20.0,
        20.0,
    )

    @Test
    fun measuresUpAsAboveTheTargetAndOutAsAwayFromTheCenterLineInRadii() {
        val line = RoundTimeline()
        line.advance(1.0, false)
        line.advance(2.05, false)
        val left = roundThrow(result(Side.LEFT, -10.0, -40.0), line)
        assertEquals(2.0, left.upRadii, 0.0)
        assertEquals(0.5, left.outRadii, 0.0)
        assertEquals(1.0, left.tSec, 1e-9)
        val right = roundThrow(result(Side.RIGHT, -10.0, 20.0), line)
        assertEquals(-1.0, right.upRadii, 0.0)
        assertEquals(-0.5, right.outRadii, 0.0)
    }
}
