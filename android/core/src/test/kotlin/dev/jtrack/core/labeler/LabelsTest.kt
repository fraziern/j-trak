package dev.jtrack.core.labeler

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/labeler/labels.test.ts` (the parts the phone uses), plus the file the web reads back. */
class LabelsTest {
    private val box = LabelBox("red", 1.0, 2.0, 11.0, 12.0)

    @Test
    fun frameKeyIsWholeMicrosecondsZeroPadded() {
        assertEquals("0001234568", frameKey(1.2345678))
        assertEquals("0000000000", frameKey(0.0))
        assertTrue(frameKey(0.0170001) < frameKey(0.034))
        // A 90 kHz frame time, as phone MP4s have: 1500 / 90000 s rounds to 16667 us, as JavaScript's Math.round does
        assertEquals("0000016667", frameKey(1500.0 / 90000))
    }

    @Test
    fun keyMicrosRoundsHalvesUpAsJavaScriptMathRound() {
        // Expected values from Node: Math.round(t * 1e6)
        assertEquals(1L, keyMicros(0.0000005))
        assertEquals(2L, keyMicros(0.0000015))
        assertEquals(3L, keyMicros(0.0000025))
        assertEquals(1_000_001L, keyMicros(1.0000005))
        assertEquals(16_667L, keyMicros(0.0166665))
        assertEquals(0L, keyMicros(-0.0000005))
    }

    @Test
    fun sameFrameComparesWholeMicroseconds() {
        assertTrue(sameFrame(1500.0 / 90000, 0.016667))
        assertTrue(sameFrame(2.0, 2.0000004))
        assertFalse(sameFrame(2.0, 2.000001))
    }

    @Test
    fun serializedTextIsTheWebsByteForByte() {
        val l =
            emptyLabels("a.mp4", 1280.0, 720.0)
                .upsertFrame(FrameLabel(0.016667, listOf(LabelBox("red", 10.0, 20.5, 30.25, 40.0))))
                .upsertFrame(FrameLabel(2.0, emptyList()))
        // From Node: `${JSON.stringify(labels, null, 1)}\n`, as src/labeler/api.ts saves it
        val web =
            "{\n \"version\": 1,\n \"clip\": \"a.mp4\",\n \"videoWidthPx\": 1280,\n \"videoHeightPx\": 720,\n" +
                " \"frames\": [\n  {\n   \"tSec\": 0.016667,\n   \"boxes\": [\n    {\n     \"ball\": \"red\",\n" +
                "     \"x1\": 10,\n     \"y1\": 20.5,\n     \"x2\": 30.25,\n     \"y2\": 40\n    }\n   ]\n  },\n" +
                "  {\n   \"tSec\": 2,\n   \"boxes\": []\n  }\n ]\n}\n"
        assertEquals(web, serializeLabels(l))
    }

    @Test
    fun upsertKeepsFramesSortedAndReplacesTheSameFrame() {
        var l = emptyLabels("a.mp4", 1920.0, 1080.0)
        l = l.upsertFrame(FrameLabel(2.0, listOf(box)))
        l = l.upsertFrame(FrameLabel(1.0, emptyList()))
        l = l.upsertFrame(FrameLabel(2.0000001, listOf(box, box))) // same microsecond
        assertEquals(listOf(1.0, 2.0000001), l.frames.map { it.tSec })
        assertEquals(2, l.findFrame(2.0)?.boxes?.size)
        assertNull(l.findFrame(3.0))
    }

    @Test
    fun removeAndPreviousFrames() {
        var l = emptyLabels("a.mp4", 1920.0, 1080.0)
        for (t in listOf(1.0, 2.0, 3.0)) l = l.upsertFrame(FrameLabel(t, emptyList()))
        assertEquals(listOf(2.0, 1.0), l.previousFrames(2.5).map { it.tSec })
        assertEquals(emptyList<FrameLabel>(), l.previousFrames(1.0))
        l = l.removeFrame(2.0)
        assertEquals(listOf(3.0, 1.0), l.previousFrames(3.5).map { it.tSec })
    }

    @Test
    fun parseLabelsRoundTripsAndRejectsBadFiles() {
        val l = emptyLabels("a.mp4", 1920.0, 1080.0).upsertFrame(FrameLabel(1.0, listOf(box)))
        assertEquals(l, parseLabels(serializeLabels(l)))
        val json = labelsJson(l)

        fun with(
            key: String,
            v: JsonElement,
        ) = JsonObject(json + (key to v))

        fun frameWith(boxJson: JsonObject) =
            with(
                "frames",
                JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "tSec" to JsonPrimitive(1),
                                "boxes" to JsonArray(listOf(boxJson)),
                            ),
                        ),
                    ),
                ),
            )
        val boxJson =
            ((json["frames"] as JsonArray)[0] as JsonObject)["boxes"].let {
                (it as JsonArray)[0] as JsonObject
            }
        assertMessage("version") { parseLabels(with("version", JsonPrimitive(2))) }
        assertMessage("ball") { parseLabels(frameWith(JsonObject(boxJson + ("ball" to JsonPrimitive("pink"))))) }
        assertMessage("ball") { parseLabels(frameWith(JsonObject(boxJson + ("ball" to JsonPrimitive("light blue"))))) }
        assertMessage("coordinates") { parseLabels(frameWith(JsonObject(boxJson + ("x1" to JsonPrimitive("a"))))) }
    }

    @Test
    fun parseLabelsAcceptsTheNewColors() {
        for (ball in listOf("purple", "white", "lightblue")) {
            val l = emptyLabels("a.mp4", 1920.0, 1080.0).upsertFrame(FrameLabel(1.0, listOf(box.copy(ball = ball))))
            assertEquals(l, parseLabels(serializeLabels(l)))
        }
    }

    @Test
    fun readsTheWebLabelersFile() {
        // As `JSON.stringify(labels, null, 1)` writes it
        val web =
            """
            {
             "version": 1,
             "clip": "20261221_android-room1_phonecam_4b_01.mp4",
             "videoWidthPx": 1280,
             "videoHeightPx": 720,
             "frames": [
              {
               "tSec": 0.516667,
               "boxes": [
                {
                 "ball": "purple",
                 "x1": 601.5,
                 "y1": 200.25,
                 "x2": 630,
                 "y2": 229
                }
               ]
              },
              {
               "tSec": 0.016667,
               "boxes": []
              }
             ]
            }
            """.trimIndent()
        val l = parseLabels(web)
        assertEquals(listOf(0.016667, 0.516667), l.frames.map { it.tSec })
        assertEquals(LabelBox("purple", 601.5, 200.25, 630.0, 229.0), l.frames[1].boxes[0])
        // Whole numbers come back without a fraction, as JavaScript writes them
        val written = Json.parseToJsonElement(serializeLabels(l)) as JsonObject
        assertEquals("1280", written["videoWidthPx"].toString())
        assertEquals(l, parseLabels(written))
    }

    @Test
    fun clipStemDropsTheExtension() {
        assertEquals("round-20261221-181746", clipStem("round-20261221-181746.mp4"))
        assertEquals("a.b", clipStem("a.b.mp4"))
    }

    private fun assertMessage(
        part: String,
        block: () -> Unit,
    ) {
        val e = assertThrows(IllegalArgumentException::class.java) { block() }
        assertTrue("'${e.message}' should mention $part", e.message.orEmpty().contains(part))
    }
}
