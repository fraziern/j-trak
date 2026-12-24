package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FRAME_MS = 1000.0 / 60

/** Presents [n] frames from [startIndex] at 60 fps, detecting (and starting) whenever one is due. */
private fun run(
    cadence: Cadence,
    startIndex: Int,
    n: Int,
    gapMs: Double = FRAME_MS,
): List<Int> {
    val detected = ArrayList<Int>()
    for (i in startIndex until startIndex + n) {
        if (cadence.onFrame(i * gapMs, false)) {
            detected.add(i)
            cadence.started()
        }
    }
    return detected
}

private fun trips(
    cadence: Cadence,
    ms: Double,
    n: Int = 200,
) {
    repeat(n) { cadence.recordRoundTrip(ms) }
}

class CadenceTest {
    @Test
    fun detectsEveryFrameUntilARoundTripIsMeasured() {
        val cadence = Cadence()
        assertEquals(listOf(0, 1, 2, 3), run(cadence, 0, 4))
        assertEquals(1, cadence.everyFrames)
    }

    @Test
    fun spacesDetectionsNFramesApart() {
        val cadence = Cadence()
        run(cadence, 0, 20)
        trips(cadence, 27.0)
        assertEquals(2, cadence.everyFrames)
        assertEquals(listOf(21, 23, 25, 27), run(cadence, 20, 8))
        assertEquals(30.0, cadence.perSecond, 0.5)
        trips(cadence, 40.0)
        assertEquals(3, cadence.everyFrames)
        trips(cadence, 10.0)
        assertEquals(1, cadence.everyFrames)
    }

    @Test
    fun followsTheFramesActuallyArriving() {
        val slow = Cadence()
        run(slow, 0, 20, 2 * FRAME_MS)
        trips(slow, 27.0)
        assertEquals(1, slow.everyFrames)
        val fast = Cadence()
        run(fast, 0, 20, FRAME_MS / 2)
        trips(fast, 27.0)
        assertEquals(4, fast.everyFrames)
    }

    @Test
    fun isCapped() {
        val cadence = Cadence()
        run(cadence, 0, 20)
        trips(cadence, 2000.0)
        assertEquals(MAX_EVERY_FRAMES, cadence.everyFrames)
    }

    @Test
    fun aMinimumSpacingSlowsItDownUntilItIsLifted() {
        val cadence = Cadence()
        run(cadence, 0, 20)
        trips(cadence, 40.0)
        cadence.minSpacingMs = 200.0
        assertEquals(12, cadence.everyFrames)
        assertEquals(listOf(31, 43), run(cadence, 20, 30))
        cadence.minSpacingMs = 0.0
        assertEquals(listOf(50, 53), run(cadence, 50, 5))
        cadence.minSpacingMs = 20.0 // shorter than a detection takes
        assertEquals(3, cadence.everyFrames)
    }

    @Test
    fun staysDueWhileADueFrameCouldNotStart() {
        val cadence = Cadence()
        run(cadence, 0, 20)
        trips(cadence, 27.0, 50)
        cadence.started()
        assertFalse(cadence.onFrame(20 * FRAME_MS, false))
        assertTrue(cadence.onFrame(21 * FRAME_MS, false))
        assertTrue(cadence.onFrame(22 * FRAME_MS, false))
    }

    @Test
    fun requestMakesTheNextFrameDue() {
        val cadence = Cadence()
        run(cadence, 0, 20)
        trips(cadence, 40.0, 50)
        cadence.started()
        assertFalse(cadence.onFrame(20 * FRAME_MS, false))
        cadence.request()
        assertTrue(cadence.onFrame(21 * FRAME_MS, false))
        cadence.started()
        assertFalse(cadence.onFrame(22 * FRAME_MS, false))
    }

    @Test
    fun aDiscontinuityMakesItsFrameDue() {
        val cadence = Cadence()
        run(cadence, 0, 20)
        trips(cadence, 40.0, 50)
        cadence.started()
        assertFalse(cadence.onFrame(20 * FRAME_MS, false))
        assertTrue(cadence.onFrame(21 * FRAME_MS, true))
    }

    @Test
    fun doesNotTakeAGapAcrossADiscontinuityOrPauseAsTheFrameInterval() {
        val flagged = Cadence()
        val unflagged = Cadence()
        for (cadence in listOf(flagged, unflagged)) {
            run(cadence, 0, 20)
            trips(cadence, 27.0)
        }
        flagged.onFrame(20 * FRAME_MS + 400, true)
        unflagged.onFrame(20 * FRAME_MS + 400, false)
        flagged.onFrame(21 * FRAME_MS + 400, false)
        unflagged.onFrame(21 * FRAME_MS + 400, false)
        assertEquals(2, flagged.everyFrames)
        assertTrue(unflagged.everyFrames < 2)
        val paused = Cadence()
        run(paused, 0, 20)
        paused.onFrame(20 * FRAME_MS + 5000, false)
        trips(paused, 27.0)
        assertEquals(2, paused.everyFrames)
    }

    @Test
    fun resetForgetsTheMeasurements() {
        val cadence = Cadence()
        run(cadence, 0, 20)
        trips(cadence, 40.0, 50)
        cadence.reset()
        assertEquals(1, cadence.everyFrames)
        assertTrue(cadence.onFrame(100000.0, false))
    }
}
