package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import dev.jtrack.core.util.jsHypot
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.max

/** Port of `src/game/feedback.test.ts`. */
class FeedbackTest {
    private fun result(
        detectedSec: Double = 10.0,
        hit: Boolean = true,
        score: Int = 75,
        dxPx: Double = 10.0,
        dyPx: Double = -10.0,
    ) = HitResult(
        Peak(3, 1, detectedSec - 0.01, 470.0, 90.0, detectedSec, 0.5, 20),
        Side.RIGHT,
        hit,
        score,
        dxPx,
        dyPx,
        jsHypot(10.0, 10.0),
        40.0,
        40.0,
    )

    @Test
    fun fadeAlphaFallsLinearlyFrom1To0OverTheLifeAndIs0OutsideIt() {
        assertEquals(1.0, fadeAlpha(0.0, 2.0), 0.0)
        assertEquals(0.5, fadeAlpha(1.0, 2.0), 0.0)
        assertEquals(0.0, fadeAlpha(2.0, 2.0), 0.0)
        assertEquals(0.0, fadeAlpha(3.0, 2.0), 0.0)
        assertEquals(0.0, fadeAlpha(-0.1, 2.0), 0.0)
        assertEquals(0.0, fadeAlpha(Double.NaN, 2.0), 0.0)
        assertEquals(0.0, fadeAlpha(0.5, 0.0), 0.0)
    }

    @Test
    fun pulseBumpSwellsToThePeakAtTheMiddleAndIs0AtTheEndsAndOutside() {
        assertEquals(0.0, pulseBump(0.0), 1e-9)
        assertEquals(2.0, pulseBump(PULSE_SEC / 2, 2.0), 1e-9)
        assertEquals(0.0, pulseBump(PULSE_SEC), 0.0)
        assertEquals(0.0, pulseBump(PULSE_SEC + 1), 0.0)
        assertEquals(0.0, pulseBump(-0.1), 0.0)
        assertEquals(0.0, pulseBump(Double.NaN), 0.0)
    }

    @Test
    fun toneRisesWithTheScoreFrom440HzTo880Hz() {
        assertEquals(440.0, toneFrequencyHz(0.0), 1e-9)
        assertEquals(880.0, toneFrequencyHz(100.0), 1e-9)
        assertEquals(440 * Math.sqrt(2.0), toneFrequencyHz(50.0), 1e-9)
        assertEquals(true, toneFrequencyHz(80.0) > toneFrequencyHz(60.0))
    }

    @Test
    fun toneClampsScoresOutside0To100AndIgnoresNaN() {
        assertEquals(880.0, toneFrequencyHz(150.0), 1e-9)
        assertEquals(440.0, toneFrequencyHz(-5.0), 1e-9)
        assertEquals(440.0, toneFrequencyHz(Double.NaN), 1e-9)
    }

    @Test
    fun startsAnEntryOnTheFrameItWasDetectedOnWithTheTargetAsItWasThen() {
        val log = FeedbackLog()
        val e = log.add(result(10.0))
        assertEquals(true, e.hit)
        assertEquals(Side.RIGHT, e.side)
        assertEquals(75, e.score)
        assertEquals(10.0, e.atSec, 0.0)
        assertEquals(470.0, e.peakXPx, 0.0)
        assertEquals(90.0, e.peakYPx, 0.0)
        assertEquals(460.0, e.targetXPx, 0.0) // peak - offset
        assertEquals(100.0, e.targetYPx, 0.0)
        assertEquals(40.0, e.radiusPx, 0.0)
        assertEquals(listOf(ActiveFeedback(e, 0.0)), log.active(10.0))
        assertEquals(0.25, log.active(10.25)[0].ageSec, 1e-9)
    }

    @Test
    fun forgetsAnEntryOnceItIsOlderThanTheLongestFeedback() {
        val log = FeedbackLog()
        log.add(result(10.0))
        val longest = max(max(FLASH_SEC, POPUP_SEC), MISS_MARKER_SEC)
        assertEquals(1, log.active(10 + longest - 0.01).size)
        assertEquals(0, log.active(10 + longest).size)
        assertEquals(0, log.active(10.0).size) // gone for good, not just hidden
    }

    @Test
    fun forgetsEntriesFromTheFutureTimeWentBackwards() {
        val log = FeedbackLog()
        log.add(result(10.0))
        assertEquals(0, log.active(5.0).size)
        assertEquals(0, log.active(10.0).size)
    }

    @Test
    fun keepsAPausedClipShowingItsFeedback() {
        val log = FeedbackLog()
        log.add(result(10.0))
        assertEquals(log.active(10.3), log.active(10.3))
        assertEquals(1, log.active(10.3).size)
    }

    @Test
    fun listsEntriesOldestFirstAndKeepsAtMost64() {
        val log = FeedbackLog()
        for (i in 0 until 100) log.add(result(10 + i * 0.001))
        val active = log.active(10.2)
        assertEquals(64, active.size)
        assertEquals(10.036, active[0].entry.atSec, 1e-9)
        assertEquals(10.099, active[63].entry.atSec, 1e-9)
    }

    @Test
    fun recordsAMissAtTheRealPeakPosition() {
        val e = FeedbackLog().add(result(hit = false, score = 0, dxPx = 60.0, dyPx = 5.0))
        assertEquals(false, e.hit)
        assertEquals(470.0, e.peakXPx, 0.0)
        assertEquals(410.0, e.targetXPx, 0.0)
        assertEquals(85.0, e.targetYPx, 0.0)
    }

    @Test
    fun clearEmptiesIt() {
        val log = FeedbackLog()
        log.add(result())
        log.clear()
        assertEquals(0, log.active(10.0).size)
    }
}
