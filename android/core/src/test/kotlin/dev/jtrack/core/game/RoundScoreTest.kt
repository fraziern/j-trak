package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class RoundScoreTest {
    /** 6 px to the cm, about what a round on the phone has. */
    private val scale = 6.0

    private fun targets(radiusPx: Double = 60.0): TargetPair {
        val left = Circle(400.0, 300.0, radiusPx)
        return TargetPair(left, left.copy(xPx = 800.0))
    }

    /** Throws every 0.5 s from [fromSec] to [toSec], left and right in turn; heights vary by [offCm]. */
    private fun juggle(
        fromSec: Double,
        toSec: Double,
        offCm: Double = 0.0,
        targets: TargetPair = targets(),
        xShiftPx: Double = 0.0,
    ): List<JudgedPeak> =
        (0..((toSec - fromSec) / 0.5).toInt()).map { i ->
            val x = (if (i % 2 == 0) 400.0 else 800.0) + xShiftPx
            val y = 300.0 + listOf(offCm, 0.0, -offCm, 0.0)[i / 2 % 4] * scale
            JudgedPeak(fromSec + i * 0.5, x, y, targets)
        }

    @Test
    fun `points fall with the distance in cm`() {
        assertEquals(100.0, throwPoints(0.0), 0.0)
        assertEquals(60.65, throwPoints(5.0), 0.01)
        assertEquals(13.53, throwPoints(10.0), 0.01)
    }

    @Test
    fun `perfect throws without a stop score 100`() {
        val s = roundScore(juggle(0.5, 60.0), scale, 60.0)!!
        assertEquals(100, s.score)
        assertEquals(1.0, s.continuity, 0.0)
        assertEquals(0, s.stops)
        assertEquals(59.5, s.nonstopSec, 1e-9)
    }

    @Test
    fun `the size of the targets does not matter`() {
        val scores = listOf(20.0, 60.0, 140.0).map { roundScore(juggle(0.0, 30.0, 4.0, targets(it)), scale, 30.0) }
        assertNotNull(scores[0])
        assertEquals(1, scores.toSet().size)
    }

    @Test
    fun `nor does the distance to the camera or being off the targets`() {
        val near = roundScore(juggle(0.0, 30.0, 4.0), scale, 30.0)!!
        val far =
            juggle(0.0, 30.0, 4.0).map { p ->
                val t = TargetPair(Circle(200.0, 150.0, 30.0), Circle(400.0, 150.0, 30.0))
                JudgedPeak(p.tSec, p.xPx / 2, p.yPx / 2, t)
            }
        assertEquals(near.score, roundScore(far, scale / 2, 30.0)!!.score)
        assertEquals(near.score, roundScore(juggle(0.0, 30.0, 4.0, xShiftPx = 50.0), scale, 30.0)!!.score)
    }

    @Test
    fun `looser throws score less`() {
        val s = listOf(2.0, 5.0, 8.0).map { roundScore(juggle(0.0, 30.0, it), scale, 30.0)!! }
        assertTrue(s[0].score > s[1].score && s[1].score > s[2].score)
        assertEquals(5.0 * sqrt(0.5), s[1].spreadCm, 0.2)
    }

    @Test
    fun `a stop counts as three seconds longer than it was`() {
        // 60 s with one gap of 4 s, which counts as 7 s: 56 of 63 s juggled.
        val s = roundScore(juggle(0.0, 20.0) + juggle(24.0, 60.0), scale, 60.0)!!
        assertEquals(1, s.stops)
        assertEquals(56.0 / 63, s.continuity, 1e-9)
        assertEquals(94, s.score)
        assertEquals(36.0, s.nonstopSec, 1e-9)
    }

    @Test
    fun `stopping before the time runs out counts, unless the player ended the round`() {
        val peaks = juggle(0.0, 40.0)
        assertEquals(40.0 / 63, roundScore(peaks, scale, 60.0)!!.continuity, 1e-9)
        assertEquals(1.0, roundScore(peaks, scale, null)!!.continuity, 0.0)
    }

    @Test
    fun `tight throws keep at least half the points however often they stop`() {
        // 2 s of juggling, then 3 s of nothing, 12 times over.
        val peaks = (0 until 12).flatMap { juggle(it * 5.0, it * 5.0 + 2) }
        val s = roundScore(peaks, scale, 60.0)!!
        assertEquals(12, s.stops)
        assertEquals(24.0 / 96, s.continuity, 1e-9)
        assertEquals(63, s.score)
    }

    @Test
    fun `every further stop costs something`() {
        fun withStops(n: Int): RoundScore {
            val peaks = juggle(0.0, 60.0).filter { p -> (1..n).none { p.tSec > it * 5.0 && p.tSec < it * 5.0 + 2 } }
            return roundScore(peaks, scale, 60.0)!!
        }
        val scores = (0..10).map { withStops(it) }
        assertEquals((0..10).toList(), scores.map { it.stops })
        assertTrue(scores.zipWithNext().all { (fewer, more) -> more.score < fewer.score })
    }

    @Test
    fun `low passes keep the run going but are not throws`() {
        val low = JudgedPeak(21.0, 400.0, 300.0 + 40 * scale, targets())
        val peaks = juggle(0.0, 20.0) + low + juggle(22.0, 40.0)
        val s = roundScore(peaks, scale, 40.0)!!
        assertEquals(0, s.stops)
        assertEquals(100.0, s.consistency, 1e-9)
    }

    @Test
    fun `too few throws or no scale give no score`() {
        assertNull(roundScore(juggle(0.0, 4.0), scale, 30.0)) // 9 throws
        assertNotNull(roundScore(juggle(0.0, 4.5), scale, 30.0))
        assertNull(roundScore(juggle(0.0, 30.0), 0.0, 30.0))
        assertNull(roundScore(emptyList(), scale, 30.0))
    }

    @Test
    fun `live points go by the distance in cm, for a miss too`() {
        fun judge(
            yPx: Double,
            radiusPx: Double,
        ) = evaluatePeak(Peak(1, 0, 0.0, 400.0, yPx, 0.0, 0.0, 5), targets(radiusPx), HitOptions(pxPerCm = scale))
        val small = judge(330.0, 20.0)!!
        val large = judge(330.0, 90.0)!!
        assertFalse(small.hit)
        assertTrue(large.hit)
        assertEquals(61, small.score)
        assertEquals(61, large.score)
        // The low-pass line is 25 cm down, whatever the target.
        assertNotNull(judge(300.0 + 24.9 * scale, 20.0))
        assertNull(judge(300.0 + 25.1 * scale, 20.0))
        assertNull(judge(300.0 + 25.1 * scale, 90.0))
        assertTrue(judge(300.0 + 25.1 * scale, 200.0)!!.hit)
    }

    @Test
    fun `is kept in the history file, and a bad one is dropped`() {
        val score = roundScore(juggle(0.0, 20.0, 3.0) + juggle(24.0, 60.0, 3.0), scale, 60.0)
        val record = RoundRecord(1L, 60.0, 60.0, 500, 5, 10, 3, app = APP_ANDROID, score = score)
        assertEquals(listOf(record), parseHistory(serializeHistory(listOf(record))))
        val broken = serializeHistory(listOf(record)).replace("\"continuity\":", "\"other\":")
        assertNull(parseHistory(broken).single().score)
    }

    @Test
    fun `rounds with and without a score are not compared`() {
        fun round(
            at: Long,
            points: Int,
            score: Int?,
        ): RoundRecord {
            val own = score?.let { RoundScore(it, 80.0, 1.0, 4.0, 0, 60.0) }
            return RoundRecord(at, 60.0, 60.0, points, 5, 10, 3, score = own)
        }
        val rounds = listOf(round(1, 900, null), round(2, 800, null), round(3, 9000, 60), round(4, 7000, 70))
        assertEquals(setOf(1L, 4L), bestRounds(rounds))
        assertEquals(8000.0, previousRounds(rounds, 60.0, 60.0, inCm = true)?.points)
        assertEquals(850.0, previousRounds(rounds, 60.0, 60.0)?.points)
        assertEquals(
            listOf(null, null, 60.0, 70.0),
            trendCharts(rounds, setOf(HistoryChartId.SCORE)).single().values,
        )
    }
}
