package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Test

// 1920x1080 at 320: scale 1/6, padY 70. An input box (x, y) maps to (6x, 6(y - 70)).
private val lb = computeLetterbox(1920, 1080, 320)
private val balls = defaultPostprocess.copy(classIds = setOf(CocoClass.SPORTS_BALL))

/** Raw [1, 84, N] tensor from columns of (cx, cy, w, h, classId, score). */
private fun raw(vararg columns: List<Double>): Pair<FloatArray, IntArray> {
    val n = columns.size
    val data = FloatArray(84 * n)
    columns.forEachIndexed { c, col ->
        data[c] = col[0].toFloat()
        data[n + c] = col[1].toFloat()
        data[2 * n + c] = col[2].toFloat()
        data[3 * n + c] = col[3].toFloat()
        data[(4 + col[4].toInt()) * n + c] = col[5].toFloat()
    }
    return data to intArrayOf(1, 84, n)
}

private fun ball(
    cx: Double,
    cy: Double,
    w: Double,
    h: Double,
    classId: Int,
    score: Double,
) = listOf(cx, cy, w, h, classId.toDouble(), score)

private val sports = CocoClass.SPORTS_BALL
private val person = CocoClass.PERSON
private val dims3 = intArrayOf(1, 3, 6)
private val dims2 = intArrayOf(1, 2, 6)

class PostprocessTest {
    @Test
    fun rawFiltersToBallsRunsNmsAndMapsToVideoPixels() {
        val (data, dims) =
            raw(
                ball(100.0, 100.0, 10.0, 10.0, sports, 0.8),
                ball(101.0, 100.0, 10.0, 10.0, sports, 0.6),
                ball(200.0, 150.0, 10.0, 10.0, sports, 0.7),
                ball(160.0, 160.0, 50.0, 100.0, person, 0.95),
            )
        val dets = postprocess(data, dims, lb, 1920, 1080, balls)
        assertEquals(listOf(Box(570.0, 150.0, 630.0, 210.0), Box(1170.0, 450.0, 1230.0, 510.0)), dets.map { it.box })
    }

    @Test
    fun end2EndNeedsNoNmsAndMapsTheSame() {
        val data = floatArrayOf(95f, 95f, 105f, 105f, 0.8f, 32f, 0f, 0f, 0f, 0f, 0f, 0f)
        val dets = postprocess(data, dims2, lb, 1920, 1080, balls)
        assertEquals(1, dets.size)
        assertEquals(Box(570.0, 150.0, 630.0, 210.0), dets[0].box)
        assertEquals(0.8, dets[0].score, 1e-6)
        assertEquals(32, dets[0].classId)
    }

    @Test
    fun end2EndMergeAcrossClassesKeepsOneBoxPerBall() {
        val data =
            floatArrayOf(
                90f,
                90f,
                110f,
                110f,
                0.8f,
                0f,
                94f,
                90f,
                114f,
                110f,
                0.5f,
                3f,
                190f,
                140f,
                210f,
                160f,
                0.7f,
                2f,
            )
        assertEquals(3, postprocess(data, dims3, lb, 1920, 1080, defaultPostprocess).size)
        val merged = postprocess(data, dims3, lb, 1920, 1080, defaultPostprocess.copy(mergeAcrossClasses = true))
        assertEquals(listOf(0, 2), merged.map { it.classId })
        assertEquals(listOf("0.8", "0.7"), merged.map { String.format(java.util.Locale.US, "%.1f", it.score) })
    }

    @Test
    fun rawPerClassNmsThenTheLooserMergeAcrossClasses() {
        val (data, dims) =
            raw(
                ball(100.0, 100.0, 20.0, 20.0, 0, 0.8),
                ball(104.0, 100.0, 20.0, 20.0, 3, 0.5),
                ball(200.0, 150.0, 20.0, 20.0, 2, 0.7),
            )
        assertEquals(3, postprocess(data, dims, lb, 1920, 1080, defaultPostprocess).size)
        val merged = postprocess(data, dims, lb, 1920, 1080, defaultPostprocess.copy(mergeAcrossClasses = true))
        assertEquals(listOf(0, 2), merged.map { it.classId })
    }

    @Test
    fun mergeKeepsDifferentColorBoxesThatOverlapLessThanHalf() {
        val data = floatArrayOf(90f, 90f, 110f, 110f, 0.8f, 0f, 98f, 90f, 118f, 110f, 0.6f, 2f)
        val dets = postprocess(data, dims2, lb, 1920, 1080, defaultPostprocess.copy(mergeAcrossClasses = true))
        assertEquals(listOf(0, 2), dets.map { it.classId })
    }

    @Test
    fun capsMaxDetectionsAfterTheMerge() {
        val data =
            floatArrayOf(
                90f,
                90f,
                110f,
                110f,
                0.9f,
                0f,
                94f,
                90f,
                114f,
                110f,
                0.8f,
                3f,
                190f,
                140f,
                210f,
                160f,
                0.7f,
                2f,
            )
        val opts = defaultPostprocess.copy(mergeAcrossClasses = true, maxDetections = 2)
        assertEquals(listOf(0, 2), postprocess(data, dims3, lb, 1920, 1080, opts).map { it.classId })
    }

    @Test
    fun capsTheOutputAfterDroppingPaddingOnlyBoxes() {
        val (data, dims) =
            raw(
                ball(160.0, 30.0, 10.0, 10.0, sports, 0.95),
                ball(100.0, 100.0, 10.0, 10.0, sports, 0.9),
                ball(200.0, 150.0, 10.0, 10.0, sports, 0.8),
            )
        val dets = postprocess(data, dims, lb, 1920, 1080, balls.copy(maxDetections = 1))
        assertEquals(listOf(Box(570.0, 150.0, 630.0, 210.0)), dets.map { it.box })
    }

    @Test
    fun end2EndAlsoDropsPaddingOnlyBoxesBeforeTheCap() {
        val data =
            floatArrayOf(
                150f,
                20f,
                160f,
                30f,
                0.99f,
                32f,
                95f,
                95f,
                105f,
                105f,
                0.8f,
                32f,
                195f,
                145f,
                205f,
                155f,
                0.7f,
                32f,
            )
        val dets = postprocess(data, dims3, lb, 1920, 1080, balls.copy(maxDetections = 1))
        assertEquals(listOf(Box(570.0, 150.0, 630.0, 210.0)), dets.map { it.box })
    }

    @Test
    fun aPaddingOnlyBoxCannotSuppressAnInFrameBox() {
        val (data, dims) =
            raw(
                ball(100.0, 62.0, 20.0, 16.0, sports, 0.95),
                ball(100.0, 63.0, 20.0, 16.0, sports, 0.9),
            )
        val dets = postprocess(data, dims, lb, 1920, 1080, balls)
        assertEquals(1, dets.size)
        assertEquals(0.9, dets[0].score, 1e-6)
    }

    @Test
    fun edgeBoxesAreComparedAfterClamping() {
        val (data, dims) =
            raw(
                ball(10.0, 160.0, 40.0, 20.0, sports, 0.9),
                ball(20.0, 160.0, 40.0, 20.0, sports, 0.8),
            )
        assertEquals(1, postprocess(data, dims, lb, 1920, 1080, balls).size)
    }

    @Test
    fun clampsToTheFrameAndDropsBoxesEntirelyInThePadding() {
        val (data, dims) =
            raw(
                ball(2.0, 75.0, 10.0, 10.0, sports, 0.9),
                ball(160.0, 30.0, 10.0, 10.0, sports, 0.9),
            )
        val dets = postprocess(data, dims, lb, 1920, 1080, balls)
        assertEquals(listOf(Box(0.0, 0.0, 42.0, 60.0)), dets.map { it.box })
    }
}
