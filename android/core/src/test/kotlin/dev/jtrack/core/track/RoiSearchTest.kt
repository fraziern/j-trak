package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.jsRound
import dev.jtrack.core.util.jsHypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/** Port of `src/track/roiSearch.test.ts`. */
class RoiSearchTest {
    private val g = 10800.0
    private val fps = 60.0
    private val radiusPx = 20.0
    private val frameW = 1920
    private val frameH = 1080
    private val color = ColorSample(120.0, 0.9, 0.9, 100)

    /** Ground truth of a green ball on a parabola, thrown at t = 0.3 s from the left. */
    private fun truth(tSec: Double): Pair<Double, Double> {
        val t = tSec - 0.3
        return Pair(400 + 500 * max(0.0, t), if (t < 0) 800.0 else 800 - 2800 * t + 0.5 * g * t * t)
    }

    /** A frame with the ball at its place at [tSec], read the way the worker does. */
    private fun sourceAt(tSec: Double): RoiSource =
        object : RoiSource {
            override fun read(region: RoiRegion): RoiImage {
                val (bx, by) = truth(tSec)
                val originX = max(0, jsRound(region.xPx - region.halfPx))
                val originY = max(0, jsRound(region.yPx - region.halfPx))
                val widthPx = max(0, min(frameW, jsRound(region.xPx + region.halfPx)) - originX)
                val heightPx = max(0, min(frameH, jsRound(region.yPx + region.halfPx)) - originY)
                val rgba = ByteArray(widthPx * heightPx * 4)
                for (y in 0 until heightPx) {
                    for (x in 0 until widthPx) {
                        val d = jsHypot(x + originX - bx, y + originY - by)
                        val px =
                            when {
                                d <= 0.4 * radiusPx -> intArrayOf(255, 255, 255)
                                d <= radiusPx -> intArrayOf(0, 230, 0)
                                else -> intArrayOf(20, 20, 20)
                            }
                        val i = (y * widthPx + x) * 4
                        rgba[i] = px[0].toByte()
                        rgba[i + 1] = px[1].toByte()
                        rgba[i + 2] = px[2].toByte()
                        rgba[i + 3] = 255.toByte()
                    }
                }
                return RoiImage(rgba, widthPx, heightPx, originX, originY)
            }
        }

    private fun detAt(
        x: Double,
        y: Double,
    ) = Detection(Box(x - radiusPx, y - radiusPx, x + radiusPx, y + radiusPx), 0.9, 1, color)

    private class Answer(
        val due: Int,
        val tSec: Double,
        val results: List<RoiResult>,
    )

    private class Run(
        val errors: List<Double>,
        val found: Int,
        val asked: Int,
    )

    /**
     * 3 s with the detector every 4th frame (2 frames late) and, if [blobLag] is a number, a color search of every
     * frame whose answer arrives that many frames later, as the worker's would.
     */
    @Suppress("NestedBlockDepth")
    private fun run(blobLag: Int?): Run {
        val m =
            TrackManager(
                TrackManagerOptions(filter = GravityKalmanOptions(gPxPerS2 = g), maxFlightSpeedPxPerS = 20000.0),
            )
        val answers = mutableListOf<Answer>()
        val errors = mutableListOf<Double>()
        var found = 0
        var asked = 0
        for (i in 0 until 180) {
            val tSec = i / fps
            m.advance(tSec)
            if (blobLag != null) {
                val regions = m.roiRequests()
                if (regions.isNotEmpty()) answers.add(Answer(i + blobLag, tSec, searchRegions(sourceAt(tSec), regions)))
                for (a in answers.filter { it.due == i }) {
                    for (r in a.results) {
                        if (a.tSec > 0.6 && a.tSec < 0.9) {
                            asked++
                            if (r.blob != null) found++
                        }
                        if (r.blob != null) m.applyBlob(r.id, r.blob.xPx, r.blob.yPx, a.tSec)
                    }
                }
            }
            val j = i - 2
            if (j >= 0 && j % 4 == 0) {
                val (px, py) = truth(j / fps)
                m.ingest(j / fps, listOf(detAt(px, py)))
            }
            val t = m.tracks.firstOrNull { it.status == TrackStatus.ACTIVE }
            if (t != null && tSec > 0.6 && tSec < 0.9) {
                val (px, py) = truth(tSec)
                errors.add(jsHypot(t.xPx - px, t.yPx - py))
            }
        }
        return Run(errors, found, asked)
    }

    @Test
    fun findsTheBallInEveryRegionItIsAskedAbout() {
        val r = run(3)
        assertTrue(r.asked > 10)
        assertTrue(r.found.toDouble() / r.asked > 0.95)
    }

    @Test
    fun keepsTheRingOnTheBallBetweenDetectorRoundsEvenWithAnswers3FramesLate() {
        val without = run(null)
        val late = run(3)
        assertTrue(late.errors.size > 10)
        assertTrue(late.errors.max() < 8)
        assertTrue(without.errors.max() > late.errors.max())
    }

    @Test
    fun answersNullForARegionWithNoBallInItAndForOneOutsideTheFrame() {
        val results =
            searchRegions(
                sourceAt(0.0),
                listOf(
                    RoiRegion(1, 1600.0, 200.0, 60.0, 20.0, 120.0),
                    RoiRegion(2, 5000.0, 5000.0, 60.0, 20.0, 120.0),
                ),
            )
        assertEquals(listOf(null, null), results.map { it.blob })
        assertEquals(listOf(1, 2), results.map { it.id })
    }

    @Test
    fun doesNothingBeforeAnyTrackKnowsItsColor() {
        val m = TrackManager()
        m.advance(0.0)
        assertEquals(emptyList<RoiRegion>(), m.roiRequests())
    }
}
