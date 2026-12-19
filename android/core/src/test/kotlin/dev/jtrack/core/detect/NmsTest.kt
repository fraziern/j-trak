package dev.jtrack.core.detect

import org.junit.Assert.assertEquals
import org.junit.Test

private fun det(
    x1: Double,
    y1: Double,
    x2: Double,
    y2: Double,
    score: Double,
    classId: Int = 32,
) = Detection(Box(x1, y1, x2, y2), score, classId)

class NmsTest {
    @Test
    fun iouIsOneForIdenticalAndZeroForDisjointOrTouching() {
        val a = Box(0.0, 0.0, 10.0, 10.0)
        assertEquals(1.0, iou(a, a), 0.0)
        assertEquals(0.0, iou(a, Box(20.0, 0.0, 30.0, 10.0)), 0.0)
        assertEquals(0.0, iou(a, Box(10.0, 0.0, 20.0, 10.0)), 0.0)
    }

    @Test
    fun iouOfPartialOverlap() {
        assertEquals(1.0 / 3, iou(Box(0.0, 0.0, 10.0, 10.0), Box(5.0, 0.0, 15.0, 10.0)), 1e-12)
    }

    @Test
    fun keepsTheBestOfOverlappingBoxesSortedByScore() {
        val kept =
            nms(
                listOf(
                    det(0.0, 0.0, 10.0, 10.0, 0.7),
                    det(1.0, 1.0, 11.0, 11.0, 0.9),
                    det(100.0, 100.0, 110.0, 110.0, 0.5),
                ),
                0.5,
            )
        assertEquals(listOf(0.9, 0.5), kept.map { it.score })
    }

    @Test
    fun keepsBoxesAtOrBelowTheThreshold() {
        assertEquals(2, nms(listOf(det(0.0, 0.0, 10.0, 10.0, 0.9), det(5.0, 0.0, 15.0, 10.0, 0.8)), 0.5).size)
        // IoU exactly 0.5 is kept: suppression is only above the threshold
        assertEquals(2, nms(listOf(det(0.0, 0.0, 10.0, 10.0, 0.9), det(0.0, 0.0, 10.0, 5.0, 0.8)), 0.5).size)
    }

    @Test
    fun doesNotSuppressAcrossClassesByDefault() {
        val kept = nms(listOf(det(0.0, 0.0, 10.0, 10.0, 0.9, 0), det(0.0, 0.0, 10.0, 10.0, 0.8, 32)), 0.5)
        assertEquals(listOf(0, 32), kept.map { it.classId })
    }

    @Test
    fun capsTheOutputAndDoesNotMutateTheInput() {
        val input = listOf(det(0.0, 0.0, 1.0, 1.0, 0.1), det(5.0, 5.0, 6.0, 6.0, 0.9), det(9.0, 9.0, 10.0, 10.0, 0.5))
        val copy = input.toList()
        assertEquals(listOf(0.9, 0.5), nms(input, 0.5, 2).map { it.score })
        assertEquals(copy, input)
    }

    @Test
    fun suppressesAcrossClassesOnlyWhenAsked() {
        val dets =
            listOf(
                det(0.0, 0.0, 10.0, 10.0, 0.9, 0),
                det(1.0, 0.0, 11.0, 10.0, 0.6, 3),
                det(50.0, 0.0, 60.0, 10.0, 0.5, 0),
            )
        assertEquals(3, nms(dets, 0.5).size)
        assertEquals(listOf(0.9, 0.5), nms(dets, 0.5, Int.MAX_VALUE, true).map { it.score })
    }
}
