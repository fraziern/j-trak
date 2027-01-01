package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Translated from `src/game/finishedRound.test.ts`. */
class FinishedRoundTest {
    private val sample =
        parseExport(File("../../shared/golden/history-export.json").readText())[0].detail ?: error("no detail")

    private fun finished(
        throws: List<RoundThrow> = sample.throws,
        bpm: Double = 0.0,
        patternText: String = "",
        footageSec: Double = 29.5,
    ) = FinishedRound(
        throws = throws,
        mode = sample.mode,
        mirrored = sample.mirrored,
        targets = sample.targets,
        frameWidthPx = sample.frameWidthPx,
        frameHeightPx = sample.frameHeightPx,
        stillUrl = null,
        arcs = sample.arcs,
        summary = sample.summary.copy(scored = 3, hits = 2, totalScore = 150, onTempo = 2, fast = 1),
        endedAtMs = 1000,
        durationSec = 30.0,
        plannedSec = 30.0,
        footageSec = footageSec,
        bpm = bpm,
        patternText = patternText,
        ballsSeen = 3,
    )

    @Test
    fun makesARecordAndADetailThatReadBackAsTheyWere() {
        val round = storedRound(finished())
        val record = round.record
        assertEquals(150, record.points)
        assertEquals(2, record.hits)
        assertEquals(3, record.throws)
        assertEquals(3, record.balls)
        assertEquals(30.0, record.plannedSec, 0.0)
        assertEquals(APP_ANDROID, record.app)
        assertNull(record.pattern)
        assertNull(record.metronome)
        assertEquals(roundStops(sample.throws, 29.5), record.stops)
        assertEquals(round, parseExport(serializeExport(listOf(round))).single())
        assertEquals(
            listOf(record),
            parseHistory(serializeHistory(listOf(record))),
        )
    }

    @Test
    fun believesASiteswapOverTheColorsButNotAPatternsName() {
        val swap = storedRound(finished(patternText = " 552 ")).record
        assertEquals("552", swap.pattern)
        assertEquals(4, swap.balls)
        assertEquals(3, storedRound(finished(patternText = "Mills Mess")).record.balls)
    }

    @Test
    fun keepsTheTempoOnlyOfARoundWithTheMetronome() {
        val round = storedRound(finished(bpm = 180.0))
        assertEquals(MetronomeRecord(180, 2, 1, 0), round.record.metronome)
        assertEquals(180.0, round.detail?.metronomeBpm)
        assertNull(storedRound(finished()).detail?.metronomeBpm)
    }

    @Test
    fun lastsUntilTheLastThrowWhichCanBeScoredAfterTheClockStopped() {
        val late = listOf(sample.throws.first().copy(tSec = 29.8))
        assertEquals(29.8, storedRound(finished(throws = late)).detail?.endSec)
        assertEquals(30.0, storedRound(finished(throws = late, footageSec = 30.0)).detail?.endSec)
        assertEquals(1.0, storedRound(finished(throws = emptyList(), footageSec = 0.2)).detail?.endSec)
    }
}
