package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Test

class RoundCardsTest {
    private fun peak(
        side: Side,
        up: Double,
        out: Double,
    ) = RoundThrow(1.0, 0, side, true, 10, 0.0, 0.0, up, out)

    private fun round(
        endedAtMs: Long,
        points: Int,
        plannedSec: Double = 60.0,
        balls: Int? = 3,
        pattern: String? = "3",
        hits: Int = 17,
        throws: Int = 20,
    ) = RoundRecord(endedAtMs, 60.0, plannedSec, points, hits, throws, 5, balls = balls, pattern = pattern)

    @Test
    fun aPeakIsDrawnAroundItsTargetInTargetRadii() {
        assertEquals(
            listOf(
                ThumbDot(THUMB_LEFT_X, THUMB_CENTER_Y, Side.LEFT),
                ThumbDot(THUMB_LEFT_X - THUMB_TARGET_RADIUS, THUMB_CENTER_Y, Side.LEFT),
                ThumbDot(THUMB_RIGHT_X + THUMB_TARGET_RADIUS, THUMB_CENTER_Y - THUMB_TARGET_RADIUS, Side.RIGHT),
            ),
            thumbDots(listOf(peak(Side.LEFT, 0.0, 0.0), peak(Side.LEFT, 0.0, 1.0), peak(Side.RIGHT, 1.0, 1.0)), false),
        )
    }

    @Test
    fun aMirroredRoundIsDrawnAsThePlayerSawIt() {
        assertEquals(
            listOf(ThumbDot(THUMB_RIGHT_X + THUMB_TARGET_RADIUS, THUMB_CENTER_Y, Side.RIGHT)),
            thumbDots(listOf(peak(Side.LEFT, 0.0, 1.0)), true),
        )
    }

    @Test
    fun aPeakFarOutIsKeptAtTheEdge() {
        assertEquals(
            listOf(ThumbDot(THUMB_EDGE, THUMB_HEIGHT - THUMB_EDGE, Side.LEFT)),
            thumbDots(listOf(peak(Side.LEFT, -20.0, 20.0)), false),
        )
    }

    @Test
    fun theBestRoundIsOfItsLengthBallsAndPattern() {
        val rounds =
            listOf(
                round(1, 100),
                round(2, 300),
                round(3, 300), // a tie: the first keeps it
                round(4, 900, plannedSec = 120.0), // the only one of its length
                round(5, 50, balls = 4),
                round(6, 60, balls = 4),
            )
        assertEquals(setOf(2L, 6L), bestRounds(rounds))
    }

    @Test
    fun untimedAndPointlessRoundsAreNeverTheBest() {
        assertEquals(emptySet<Long>(), bestRounds(listOf(round(1, 5, 0.0), round(2, 9, 0.0), round(3, 0), round(4, 0))))
    }

    @Test
    fun aCardLeavesOutWhatTheRoundLacks() {
        assertEquals(RoundCardText("85%", 20, "1:00 · 3 balls · 3", null), roundCardText(round(1, 42)))
        assertEquals(
            RoundCardText(null, 0, "1:00", null),
            roundCardText(round(1, 0, balls = null, pattern = null, hits = 0, throws = 0)),
        )
    }

    @Test
    fun aCardSaysTheStops() {
        val r = round(1, 42).copy(stops = RoundStops(2, 9))
        assertEquals("1:00 · 3 balls · 3 · 2 stops/drops", roundCardText(r).what)
    }

    @Test
    fun aCardSaysTheTempoOfAnAnalyzedRound() {
        val analysis = RoundAnalysis(1.3, 0.58, 0.2, 0.2, 2, 3.32, 38, 17.6, 122.8, 16.7, 0.88, 0.03, 0.1)
        val analyzed = round(1, 42).copy(analysis = analysis)
        assertEquals("123 BPM", roundCardText(analyzed).tempo)
        val metronome = MetronomeRecord(120, 15, 3, 2)
        assertEquals("123/120 BPM", roundCardText(analyzed.copy(metronome = metronome)).tempo)
    }

    @Test
    fun whatWasJuggledIsThePatternElseTheBallCount() {
        val r = parseExport(java.io.File("../../shared/golden/history-export.json").readText()).first().record
        assertEquals("552", juggledText(r.copy(balls = 4, pattern = "552")))
        assertEquals("4 balls", juggledText(r.copy(balls = 4, pattern = null)))
        assertEquals("1 ball", juggledText(r.copy(balls = 1, pattern = null)))
        assertEquals(null, juggledText(r.copy(balls = null, pattern = null)))
    }
}
