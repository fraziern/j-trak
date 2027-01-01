package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import dev.jtrack.core.track.TrackLogWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class RoundPointsTest {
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
    ): List<Peak> =
        (0..((toSec - fromSec) / 0.5).toInt()).map { i ->
            val y = 300.0 + listOf(offCm, 0.0, -offCm, 0.0)[i / 2 % 4] * scale
            peak(fromSec + i * 0.5, if (i % 2 == 0) 400.0 else 800.0, y)
        }

    private fun peak(
        tSec: Double,
        xPx: Double = 400.0,
        yPx: Double = 300.0,
    ) = Peak(1, 0, tSec, xPx, yPx, tSec, 0.0, 5)

    /** A round of these [peaks]; the scale is a guess, [guess], for the first [guessed] of them. */
    private fun play(
        peaks: List<Peak>,
        targets: TargetPair = targets(),
        pxPerCm: Double = scale,
        guessed: Int = 0,
        guess: Double = 11.0,
        autoCorrect: Boolean = false,
    ): RoundScorer {
        val sc = RoundScorer(TrackLogWriter())
        sc.begin(autoCorrect)
        sc.frame(0.0, false)
        peaks.forEachIndexed { i, p ->
            sc.frame(p.tSec, false)
            val learned = i >= guessed
            val px = if (learned) pxPerCm else guess
            sc.score(p, ScoringSetup(targets, gravityPxPerS2 = 6000.0, pxPerCm = px, scaleLearned = learned))
        }
        return sc
    }

    private fun total(peaks: List<Peak>) = play(peaks).summary.totalScore

    @Test
    fun `points fall with the distance in cm`() {
        assertEquals(100.0, throwPoints(0.0), 0.0)
        assertEquals(88.25, throwPoints(4.0), 0.01)
        assertEquals(60.65, throwPoints(8.0), 0.01)
        assertEquals(32.47, throwPoints(12.0), 0.01)
    }

    @Test
    fun `the multiplier is 2 after 10 seconds, 4 after 20, and stays there`() {
        val m = NonstopMultiplier()
        val at = (0..240).associate { it * 0.25 to m.onPeak(it * 0.25) }
        assertEquals(1, at[0.0])
        assertEquals(1, at[9.75])
        assertEquals(2, at[10.0])
        assertEquals(2, at[19.75])
        assertEquals(4, at[20.0])
        assertEquals(4, at[60.0])
    }

    @Test
    fun `a stop takes it one step down, however long, and 10 more seconds bring it back`() {
        val m = NonstopMultiplier()
        for (i in 0..50) m.onPeak(i * 0.5) // to 25 s
        assertEquals(4, m.onPeak(26.49))
        assertEquals(2, m.onPeak(40.0))
        for (i in 1..19) assertEquals(2, m.onPeak(40 + i * 0.5))
        assertEquals(4, m.onPeak(50.0))
        assertEquals(2, m.onPeak(51.5))
        assertEquals(1, m.onPeak(53.0))
        assertEquals(1, m.onPeak(54.5))
        m.reset()
        assertEquals(1, m.onPeak(0.0))
    }

    @Test
    fun `shows the lower multiplier once a stop is certain`() {
        val m = NonstopMultiplier()
        assertEquals(1, m.at(5.0))
        for (i in 0..20) m.onPeak(i * 0.5)
        assertEquals(2, m.at(10.0 + STOP_SEC))
        assertEquals(1, m.at(10.0 + STOP_SEC + PEAK_LAG_SEC))
        assertEquals("only shown: the next peak decides", 2, m.onPeak(11.4))
    }

    @Test
    fun `points add up over the round, times the multiplier`() {
        val sc = play(juggle(0.0, 29.5))
        assertEquals(20 * 100 + 20 * 200 + 20 * 400, sc.summary.totalScore)
        assertEquals("a throw's own points are plain", 100.0, sc.summary.meanScore!!, 0.0)
        assertEquals("the dashboard's throws add up to it", sc.summary.totalScore, sc.throws.sumOf { it.points })
        assertEquals(4, sc.multiplier)
        sc.reset()
        assertEquals(1, sc.multiplier)
        assertNull(sc.steadiness(null))
    }

    @Test
    fun `a longer round earns more, and stops never take points away`() {
        assertTrue(total(juggle(0.0, 60.0)) > 2 * total(juggle(0.0, 30.0)))
        val peaks = (0 until 12).flatMap { juggle(it * 5.0, it * 5.0 + 2) }
        val totals = peaks.indices.map { total(peaks.take(it + 1)) }
        assertTrue(totals.zipWithNext().all { (a, b) -> b > a })
        assertEquals(peaks.size * 100, totals.last())
    }

    @Test
    fun `the size of the targets and the distance to the camera do not matter`() {
        val peaks = juggle(0.0, 30.0, 6.0)
        val expected = total(peaks)
        for (r in listOf(20.0, 140.0)) assertEquals(expected, play(peaks, targets(r)).summary.totalScore)
        val far = peaks.map { peak(it.tSec, it.xPx / 2, it.yPx / 2) }
        val farTargets = TargetPair(Circle(200.0, 150.0, 30.0), Circle(400.0, 150.0, 30.0))
        assertEquals(expected, play(far, farTargets, scale / 2).summary.totalScore)
    }

    @Test
    fun `a scale learned during the round scores the earlier throws again`() {
        val peaks = juggle(0.0, 30.0, 6.0) + peak(30.5, 400.0, 300.0 + 30 * scale)
        val expected = play(peaks)
        for (autoCorrect in listOf(false, true)) {
            val late = play(peaks, guessed = 24, autoCorrect = autoCorrect)
            assertEquals(expected.summary, late.summary)
            assertEquals(expected.throws, late.throws)
            assertEquals(expected.peakCounts, late.peakCounts)
        }
    }

    @Test
    fun `the first measured scale is kept for the round`() {
        val sc = play(juggle(0.0, 2.0))
        val off = peak(2.5, 400.0, 300.0 + 8 * scale)
        val drifted = ScoringSetup(targets(), gravityPxPerS2 = 6000.0, pxPerCm = 2 * scale, scaleLearned = true)
        assertEquals(61, sc.score(off, drifted)?.points)
    }

    @Test
    fun `auto-correct keeps the multipliers`() {
        val sc = play(juggle(0.0, 24.0).map { peak(it.tSec, it.xPx + 45, it.yPx) }, autoCorrect = true)
        val before = sc.summary.totalScore
        val editor =
            object : ShiftableTargets {
                override val circles = targets()

                override fun shift(
                    dxPx: Double,
                    dyPx: Double,
                ) = Shifted(dxPx, dyPx)
            }
        assertNotNull(sc.autoCorrect(24.0, editor))
        assertEquals(total(juggle(0.0, 24.0)), sc.summary.totalScore)
        assertTrue(sc.summary.totalScore > before)
        assertEquals(sc.summary.totalScore, sc.throws.sumOf { it.points })
    }

    @Test
    fun `a throw's multiplier is stored, and is 1 where there is none`() {
        val plain = play(listOf(peak(0.0, 390.0, 290.0))).throws.single()
        val detail = parseExport(java.io.File("../../shared/golden/history-export.json").readText()).first().detail!!
        val throws = listOf(plain, plain.copy(tSec = 12.0, multiplier = 2))
        val text = detailText(detail.copy(throws = throws))
        assertEquals(throws, parseDetailText(text)!!.throws)
        assertEquals("only where it says something", 1, text.split("\"multiplier\"").size - 1)
    }

    @Test
    fun `low passes keep the run going but earn nothing`() {
        val low = peak(21.0, 400.0, 300.0 + 40 * scale)
        val sc = play(juggle(0.0, 20.0) + low + juggle(22.0, 40.0))
        assertEquals(0, sc.steadiness(40.0)?.stops)
        assertEquals(4, sc.multiplier)
        assertEquals(1, sc.peakCounts.low)
    }

    @Test
    fun `points go by the distance in cm, for a miss too`() {
        fun judge(
            yPx: Double,
            radiusPx: Double,
        ) = evaluatePeak(peak(0.0, 400.0, yPx), targets(radiusPx), HitOptions(pxPerCm = scale))
        val small = judge(300.0 + 8 * scale, 20.0)!!
        val large = judge(300.0 + 8 * scale, 90.0)!!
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
    fun `steadiness has the stops, the longest nonstop time and the spread`() {
        val s = play(juggle(0.0, 20.0, 5.0) + juggle(24.0, 40.0, 5.0)).steadiness(60.0)!!
        assertEquals(2, s.stops)
        assertEquals(20.0, s.nonstopSec, 1e-9)
        assertEquals(4, s.nonstopMultiplier)
        assertEquals(5.0 * sqrt(0.5), s.spreadCm!!, 0.3)
        assertEquals("the player ended it", 1, play(juggle(0.0, 20.0) + juggle(24.0, 40.0)).steadiness(null)?.stops)
        assertNull("too few throws", play(juggle(0.0, 4.0)).steadiness(4.0)?.spreadCm)
        assertNull("no scale", play(juggle(0.0, 20.0), guessed = 100).steadiness(20.0)?.spreadCm)
    }

    @Test
    fun `the summary's streak has its time and the multiplier it reached`() {
        fun text(
            sec: Double,
            multiplier: Int,
        ) = RoundSteadiness(null, 0, sec, multiplier).let { "${nonstopClock(it)} ${streakLabel(it)}" }
        assertEquals("0:26.2 Streak (4x)", text(26.29, 4))
        assertEquals("0:09.9 Streak", text(9.99, 1))
        assertEquals("1:05.0 Streak (4x)", text(65.0, 4))
        val s = play(juggle(0.0, 5.0) + juggle(8.0, 20.0)).steadiness(null)!!
        assertEquals("0:12.0 Streak (2x)", "${nonstopClock(s)} ${streakLabel(s)}")
        // A round saved before the multiplier was kept.
        val text = serializeHistory(listOf(record(1, 500, true))).replace(",\"nonstopMultiplier\":4", "")
        assertFalse(text.contains("nonstopMultiplier"))
        assertEquals(4, parseHistory(text).single().steadiness?.nonstopMultiplier)
    }

    private fun record(
        at: Long,
        points: Int,
        inCm: Boolean,
    ): RoundRecord {
        val steadiness = RoundSteadiness(4.5, 1, 30.0, 4).takeIf { inCm }
        return RoundRecord(at, 60.0, 60.0, points, 5, 10, 3, app = APP_ANDROID, steadiness = steadiness)
    }

    @Test
    fun `is kept in the history file, and a bad one is dropped`() {
        val noSpread = record(2, 900, true).copy(steadiness = RoundSteadiness(null, 0, 3.0))
        val rounds = listOf(record(1, 500, true), noSpread, record(3, 700, false))
        assertEquals(rounds, parseHistory(serializeHistory(rounds)))
        val broken = serializeHistory(rounds.take(1)).replace("\"nonstopSec\":", "\"other\":")
        assertNull(parseHistory(broken).single().steadiness)
    }

    @Test
    fun `a round of the first trial still loads, as one with the older points`() {
        val old = """"score":{"score":14,"consistency":24.2,"continuity":0.2,"stops":17,"nonstopSec":4}"""
        val text = serializeHistory(listOf(record(1, 500, false))).replace("\"points\":500", "\"points\":500,$old")
        assertEquals(listOf(record(1, 500, false)), parseHistory(text))
    }

    @Test
    fun `rounds with the two kinds of points are not compared`() {
        val rounds = listOf(record(1, 900, false), record(2, 800, false), record(3, 9000, true), record(4, 7000, true))
        assertEquals(setOf(1L, 3L), bestRounds(rounds))
        assertEquals(8000.0, previousRounds(rounds, 60.0, 60.0, inCm = true)?.points)
        assertEquals(850.0, previousRounds(rounds, 60.0, 60.0)?.points)

        fun tiles(of: List<RoundRecord>) = appKpis(of).associate { it.label to it.value }
        val mixed = tiles(rounds + record(5, 20_000, false))
        assertEquals(
            listOf("5", "9000", "8000", "8000"),
            listOf("rounds", "best points", "average points", "last 5 rounds").map { mixed[it] },
        )
        assertEquals("only older rounds", "900", tiles(rounds.take(2))["best points"])
        assertEquals(
            listOf(null, null, 9000.0, 7000.0),
            trendCharts(rounds, setOf(HistoryChartId.POINTS)).single().values,
        )
    }
}
