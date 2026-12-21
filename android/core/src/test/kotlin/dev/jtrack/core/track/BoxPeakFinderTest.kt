package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val G = 5700.0
private const val APEX_SEC = 1.0
private const val APEX_X = 600.0
private const val APEX_Y = 320.0
private const val BLUE = 2
private const val PURPLE = 4

/** The detector's rate on the phone, about 15 results a second. */
private const val ROUND_SEC = 0.066

class BoxPeakFinderTest {
    private val added = mutableListOf<Peak>()
    private val tooLow = mutableListOf<Peak>()
    private val finder = BoxPeakFinder(onAdded = { added.add(it) }, onTooLow = { tooLow.add(it) })

    private fun box(
        xPx: Double,
        yPx: Double,
        classId: Int = BLUE,
    ) = Detection(Box(xPx - 18, yPx - 18, xPx + 18, yPx + 18), 0.8, classId)

    /** A ball in flight with the apex at [APEX_SEC]; [g] other than gravity is a ball moved by a hand. */
    private fun ball(
        tSec: Double,
        g: Double = G,
        classId: Int = BLUE,
    ): Detection {
        val tau = tSec - APEX_SEC
        return box(APEX_X - 230 * tau, APEX_Y + 0.5 * g * tau * tau, classId)
    }

    private fun trailPeak(
        tSec: Double,
        classId: Int = BLUE,
        yPx: Double = APEX_Y,
    ) = Peak(1, classId, tSec, APEX_X, yPx, tSec, 1.0, 10)

    /** Plays 60 fps frames with a detector round every [ROUND_SEC] from [fromSec] to [toSec]. */
    private fun play(
        fromSec: Double,
        toSec: Double,
        trail: Map<Int, Peak> = emptyMap(),
        boxes: (Double) -> List<Detection>,
    ): List<Peak> {
        val out = mutableListOf<Peak>()
        var nextSec = fromSec
        for (i in 30..90) {
            val t = i / 60.0
            out.addAll(finder.update(t, listOfNotNull(trail[i]), emptyList(), G))
            if (t >= nextSec && t <= toSec) {
                finder.detections(t, boxes(t))
                nextSec += ROUND_SEC
            }
        }
        return out
    }

    @Test
    fun findsTheApexOfABallFirstSeenJustBeforeIt() {
        val peaks = play(0.91, 1.3) { listOf(ball(it)) }
        assertEquals(1, peaks.size)
        assertEquals(APEX_SEC, peaks[0].tSec, 0.005)
        assertEquals(APEX_X, peaks[0].xPx, 2.0)
        assertEquals(APEX_Y, peaks[0].yPx, 2.0)
        assertEquals(BLUE, peaks[0].classId)
        assertTrue(peaks[0].detectedSec - peaks[0].tSec in 0.03..0.2)
        assertEquals(peaks, added)
    }

    @Test
    fun addsNothingWhenTheTrailReportedTheThrow() {
        val fromTrail = trailPeak(1.01)
        assertEquals(listOf(fromTrail), play(0.7, 1.3, mapOf(62 to fromTrail)) { listOf(ball(it)) })
        assertTrue(added.isEmpty())
    }

    @Test
    fun dropsATrailPeakThatComesAfterTheBoxesReportedTheThrow() {
        val peaks = play(0.7, 1.3, mapOf(78 to trailPeak(1.02))) { listOf(ball(it)) }
        assertEquals(added, peaks)
        assertEquals(1, peaks.size)
    }

    @Test
    fun aFalseTrailPeakFarBelowJustBeforeDoesNotHideTheThrow() {
        val low = trailPeak(0.79, yPx = APEX_Y + 260)
        val peaks = play(0.7, 1.3, mapOf(48 to low)) { listOf(ball(it)) }
        assertEquals(2, peaks.size)
        assertEquals(APEX_SEC, peaks[1].tSec, 0.005)
    }

    @Test
    fun anotherBallsPeakAtTheSameTimeDoesNotHideTheThrow() {
        val other = trailPeak(1.0, PURPLE, APEX_Y + 200)
        assertEquals(2, play(0.7, 1.3, mapOf(62 to other)) { listOf(ball(it)) }.size)
    }

    @Test
    fun aFallAloneIsNoPeak() {
        assertEquals(emptyList<Peak>(), play(1.0, 1.3) { listOf(ball(it)) })
    }

    @Test
    fun aBallMovedByAHandIsNoPeak() {
        assertEquals(emptyList<Peak>(), play(0.7, 1.3) { listOf(ball(it, g = 0.6 * G)) })
        finder.reset()
        assertEquals(emptyList<Peak>(), play(0.7, 1.3) { listOf(box(APEX_X, 650.0)) })
    }

    /** Balls are caught and held at y 650; the throws so far peaked at [APEX_Y]. */
    private fun learnHeights() {
        for (i in 0 until 5) {
            val t = -3.0 + 0.5 * i
            finder.update(t, listOf(trailPeak(t)), emptyList(), G)
            finder.detections(t, listOf(box(400.0, 650.0, PURPLE), box(800.0, 650.0, PURPLE)))
        }
    }

    @Test
    fun anApexNearTheHandsIsNoPeakOnceTheThrowsAreKnown() {
        val low = { t: Double -> listOf(Detection(ball(t).box.let { Box(it.x1, it.y1 + 250, it.x2, it.y2 + 250) }, 0.8, BLUE)) }
        assertEquals(1, play(0.7, 1.2, boxes = low).size) // nothing to compare with yet
        finder.reset()
        learnHeights()
        assertEquals(emptyList<Peak>(), play(0.7, 1.2, boxes = low))
    }

    @Test
    fun aThrowAtTheUsualHeightPassesTheHeightCheck() {
        learnHeights()
        assertEquals(1, play(0.91, 1.3) { listOf(ball(it)) }.size)
    }

    @Test
    fun aLowTrailPeakJustBeforeTheApexIsDroppedAndTheBoxesReportTheThrow() {
        learnHeights()
        // A track picked up again after the catch: 0.1 s early and 150 px below the apex (0.45 of the way to the hands).
        val low = trailPeak(0.9, yPx = APEX_Y + 150)
        val peaks = play(0.7, 1.3, mapOf(54 to low)) { listOf(ball(it)) }
        assertEquals(listOf(low), tooLow)
        assertEquals(added, peaks)
        assertEquals(1, peaks.size)
        assertEquals(APEX_SEC, peaks[0].tSec, 0.005)
    }

    @Test
    fun aTrailPeakSomewhatBelowTheUsualHeightPasses() {
        learnHeights()
        val lower = trailPeak(1.0, yPx = APEX_Y + 80)
        assertEquals(listOf(lower), play(0.7, 1.3, mapOf(60 to lower)) { listOf(ball(it)) })
        assertTrue(tooLow.isEmpty())
    }

    @Test
    fun aLowTrailPeakPassesWhileTheThrowsAreNotKnown() {
        val low = trailPeak(0.9, yPx = APEX_Y + 250)
        assertEquals(listOf(low), play(0.7, 1.3, mapOf(54 to low)) { emptyList() })
        assertTrue(tooLow.isEmpty())
    }

    @Test
    fun leavesOutAFixedObjectOfTheBallsColor() {
        val peaks = play(0.85, 1.3) { listOf(box(600.0, 198.0), ball(it)) }
        assertEquals(1, peaks.size)
        assertEquals(APEX_Y, peaks[0].yPx, 2.0)
    }

    @Test
    fun ignoresBallsWithoutAColorOfTheirOwn() {
        assertEquals(emptyList<Peak>(), play(0.7, 1.3) { listOf(ball(it, classId = 3)) })
    }

    @Test
    fun timeGoingBackForgetsEverything() {
        assertEquals(1, play(0.7, 1.3) { listOf(ball(it)) }.size)
        assertEquals(1, play(0.7, 1.3) { listOf(ball(it)) }.size)
    }
}
