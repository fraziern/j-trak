package dev.jtrack.core.labeler

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/peaks/peakLabels.test.ts`. */
class PeakLabelsTest {
    private val data = emptyPeaks("a.mp4", 1280.0, 720.0)

    private fun p(
        tSec: Double,
        xPx: Double = 100.0,
        yPx: Double = 50.0,
    ) = PeakLabel(tSec, xPx, yPx)

    @Test
    fun keepsLabelsSortedByTime() {
        val a = data.addPeak(p(2.0)).addPeak(p(1.0))
        assertEquals(listOf(1.0, 2.0), a.peaks.map { it.tSec })
        assertEquals(0, data.peaks.size)
    }

    @Test
    fun aSecondTapCloseToALabelOnTheSameFrameReplacesIt() {
        assertEquals(listOf(p(1.0, 105.0, 52.0)), data.addPeak(p(1.0, 100.0, 50.0)).addPeak(p(1.0, 105.0, 52.0)).peaks)
    }

    @Test
    fun keepsTwoApexesOnOneFrameWhenTheyAreDifferentBalls() {
        assertEquals(
            2,
            data
                .addPeak(p(1.0, 100.0, 50.0))
                .addPeak(p(1.0, 100 + DUPLICATE_RADIUS_PX, 50.0))
                .peaks.size,
        )
    }

    @Test
    fun keepsLabelsOnOtherFramesEvenAtTheSamePlace() {
        assertEquals(
            2,
            data
                .addPeak(p(1.0))
                .addPeak(p(1.0167))
                .peaks.size,
        )
    }

    @Test
    fun removesExactlyOneLabelAndIgnoresOneThatIsNotThere() {
        val a = data.addPeak(p(1.0)).addPeak(p(2.0))
        assertEquals(listOf(p(2.0)), a.removePeak(p(1.0)).peaks)
        assertSame(a, a.removePeak(p(3.0)))
    }

    @Test
    fun pruneAddedDropsLabelsNoLongerInTheData() {
        val first = p(1.0, 100.0, 50.0)
        val second = p(1.0, 105.0, 52.0)
        val other = p(2.0)
        val d = data.addPeak(first).addPeak(other).addPeak(second)
        assertEquals(false, d.hasPeak(first))
        assertEquals(true, d.hasPeak(second))
        assertEquals(listOf(other, second), d.pruneAdded(listOf(first, other, second)))
        val a = p(1.0, 100.0, 50.0)
        val b = p(1.0, 100 + DUPLICATE_RADIUS_PX, 50.0)
        val c = p(1.0, 100 + DUPLICATE_RADIUS_PX / 2, 50.0)
        val e = data.addPeak(a).addPeak(b).addPeak(c)
        assertEquals(listOf(c), e.peaks)
        assertEquals(listOf(c), e.pruneAdded(listOf(a, b, c)))
    }

    @Test
    fun pickPeakPicksTheNearestLabelOnThatFrameWithinReach() {
        val a = data.addPeak(p(1.0, 100.0, 50.0)).addPeak(p(1.0, 300.0, 60.0)).addPeak(p(2.0, 100.0, 50.0))
        assertEquals(p(1.0, 300.0, 60.0), a.pickPeak(1.0, 290.0, 70.0))
        assertEquals(p(1.0, 100.0, 50.0), a.pickPeak(1.0, 110.0, 50.0))
        assertNull(a.pickPeak(3.0, 100.0, 50.0))
        assertNull(a.pickPeak(1.0, 200.0, 400.0))
    }

    @Test
    fun peaksNearAndNeighborPeak() {
        val a = listOf(1.0, 2.0, 4.0).fold(data) { d, t -> d.addPeak(p(t)) }
        assertEquals(listOf(2.0), a.peaksNear(2.5, 0.6).map { it.tSec })
        assertEquals(listOf(2.0, 4.0), a.peaksNear(3.0, 1.0).map { it.tSec })
        assertEquals(4.0, a.neighborPeak(2.0, 1)?.tSec)
        assertEquals(1.0, a.neighborPeak(2.0, -1)?.tSec)
        assertNull(a.neighborPeak(4.0, 1))
        assertNull(a.neighborPeak(1.0, -1))
        assertEquals(2.0, a.neighborPeak(2.5, -1)?.tSec)
    }

    @Test
    fun parsePeaksRoundTripsAndSorts() {
        val a = data.addPeak(p(2.0)).addPeak(p(1.0))
        val json = peaksJson(a)
        val reversed = JsonObject(json + ("peaks" to JsonArray((json["peaks"] as JsonArray).reversed())))
        assertEquals(a, parsePeaks(reversed))
        assertEquals(a, parsePeaks(serializePeaks(a)))
    }

    @Test
    fun parsePeaksRejectsBadFilesWithAReason() {
        val json = peaksJson(data)

        fun with(
            key: String,
            v: JsonElement,
        ) = JsonObject(json + (key to v))
        assertMessage("not an object") { parsePeaks(JsonNull) }
        assertMessage("version") { parsePeaks(with("version", JsonPrimitive(2))) }
        assertMessage("clip") { parsePeaks(with("clip", JsonPrimitive(3))) }
        assertMessage("size") { parsePeaks(with("videoWidthPx", JsonPrimitive("x"))) }
        assertMessage("peaks") { parsePeaks(with("peaks", JsonPrimitive("no"))) }
        val nan = JsonObject(mapOf("tSec" to JsonPrimitive(1), "xPx" to JsonNull, "yPx" to JsonPrimitive(1)))
        assertMessage("peak fields") { parsePeaks(with("peaks", JsonArray(listOf(nan)))) }
    }

    @Test
    fun peaksSummarySaysHowManyAndOverWhatSpan() {
        assertEquals("no peaks yet", peaksSummary(data))
        assertEquals("1 peak, 3.0 s – 3.0 s", peaksSummary(data.addPeak(p(3.04))))
        assertEquals("2 peaks, 3.0 s – 44.2 s", peaksSummary(listOf(3.0, 44.2).fold(data) { d, t -> d.addPeak(p(t)) }))
    }

    private fun assertMessage(
        part: String,
        block: () -> Unit,
    ) {
        val e = assertThrows(IllegalArgumentException::class.java) { block() }
        assertTrue("'${e.message}' should mention $part", e.message.orEmpty().contains(part))
    }

    @Test
    fun serializedTextIsTheWebsByteForByte() {
        // From Node: `${JSON.stringify(data, null, 1)}\n`, as src/peaks/api.ts saves it
        val one = emptyPeaks("a.mp4", 1280.0, 720.0).addPeak(PeakLabel(1.5, 100.0, 50.75))
        assertEquals(
            "{\n \"version\": 1,\n \"clip\": \"a.mp4\",\n \"videoWidthPx\": 1280,\n \"videoHeightPx\": 720,\n" +
                " \"peaks\": [\n  {\n   \"tSec\": 1.5,\n   \"xPx\": 100,\n   \"yPx\": 50.75\n  }\n ]\n}\n",
            serializePeaks(one),
        )
        assertEquals(
            "{\n \"version\": 1,\n \"clip\": \"b.mp4\",\n \"videoWidthPx\": 1280,\n \"videoHeightPx\": 720,\n" +
                " \"peaks\": []\n}\n",
            serializePeaks(emptyPeaks("b.mp4", 1280.0, 720.0)),
        )
    }
}
