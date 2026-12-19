package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Test

/** Builds a raw [1, 4+C, N] tensor from per-anchor columns [cx, cy, w, h, ...C scores], stored row by row. */
private fun rawTensor(columns: List<List<Double>>): Pair<FloatArray, IntArray> {
    val rows = columns[0].size
    val n = columns.size
    val data = FloatArray(rows * n)
    columns.forEachIndexed { c, col -> col.forEachIndexed { r, v -> data[r * n + c] = v.toFloat() } }
    return data to intArrayOf(1, rows, n)
}

class DecodeTest {
    @Test
    fun recognizesBothLayouts() {
        assertEquals(OutputLayout.RAW, detectLayout(intArrayOf(1, 84, 2100)))
        assertEquals(OutputLayout.END2END, detectLayout(intArrayOf(1, 300, 6)))
    }

    @Test
    fun rejectsOtherLayouts() {
        for (dims in listOf(intArrayOf(1, 84), intArrayOf(2, 84, 2100), intArrayOf(1, 3, 2100))) {
            val thrown = runCatching { detectLayout(dims) }.exceptionOrNull()
            assertEquals(IllegalArgumentException::class.java, thrown?.javaClass)
        }
    }

    private val raw =
        rawTensor(
            listOf(
                listOf(50.0, 60.0, 10.0, 20.0, 0.1, 0.2, 0.9),
                listOf(10.0, 10.0, 4.0, 4.0, 0.1, 0.1, 0.1),
                listOf(200.0, 100.0, 30.0, 30.0, 0.6, 0.3, 0.0),
            ),
        )

    @Test
    fun rawConvertsToCornersAndPicksTheBestClass() {
        val dets = decodeRaw(raw.first, raw.second, DecodeOptions(0.25))
        assertEquals(listOf(Box(45.0, 50.0, 55.0, 70.0), Box(185.0, 85.0, 215.0, 115.0)), dets.map { it.box })
        assertEquals(listOf(2, 0), dets.map { it.classId })
        assertEquals(0.9, dets[0].score, 1e-6)
        assertEquals(0.6, dets[1].score, 1e-6)
    }

    @Test
    fun rawClassFilterDropsAnchorsWhoseBestClassIsNotAllowed() {
        assertEquals(emptyList<Detection>(), decodeRaw(raw.first, raw.second, DecodeOptions(0.15, setOf(1))))
        assertEquals(listOf(0), decodeRaw(raw.first, raw.second, DecodeOptions(0.15, setOf(0))).map { it.classId })
    }

    @Test
    fun rawKeepsAScoreExactlyAtMinScore() {
        val t = rawTensor(listOf(listOf(10.0, 10.0, 2.0, 2.0, 0.5)))
        assertEquals(1, decodeRaw(t.first, t.second, DecodeOptions(0.5)).size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rawRejectsDataThatDoesNotMatchTheDims() {
        decodeRaw(FloatArray(5), intArrayOf(1, 7, 3), DecodeOptions(0.0))
    }

    private val e2e =
        floatArrayOf(
            10f,
            20f,
            30f,
            40f,
            0.8f,
            32f,
            50f,
            60f,
            70f,
            80f,
            0.9f,
            0f,
            1f,
            2f,
            3f,
            4f,
            0.01f,
            32f,
        )

    @Test
    fun end2EndReadsRowsAboveTheThreshold() {
        val dets = decodeEnd2End(e2e, intArrayOf(1, 3, 6), DecodeOptions(0.25))
        assertEquals(listOf(32, 0), dets.map { it.classId })
        assertEquals(Box(10.0, 20.0, 30.0, 40.0), dets[0].box)
        assertEquals(Box(50.0, 60.0, 70.0, 80.0), dets[1].box)
    }

    @Test
    fun end2EndAppliesTheClassFilter() {
        val dets = decodeEnd2End(e2e, intArrayOf(1, 3, 6), DecodeOptions(0.25, setOf(32)))
        assertEquals(listOf(32), dets.map { it.classId })
    }

    @Test
    fun end2EndClassIdRoundsHalvesUpLikeJavaScript() {
        // Math.round(2.5) is 3 in JavaScript; Kotlin's roundToInt and Java's rint would not agree for every half
        assertEquals(3, jsRound(2.5))
        assertEquals(-2, jsRound(-2.5))
        assertEquals(2, jsRound(2.4))
    }
}
