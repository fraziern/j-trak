package dev.jtrack.core.labeler

import dev.jtrack.core.detect.ballColorNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Translated from `src/labeler/boxEdit.test.ts`. */
class BoxEditTest {
    private val w = 1920.0
    private val h = 1080.0

    private fun b(
        ball: String,
        x1: Number,
        y1: Number,
        x2: Number,
        y2: Number,
    ) = LabelBox(ball, x1.toDouble(), y1.toDouble(), x2.toDouble(), y2.toDouble())

    private fun det(
        x1: Number,
        y1: Number,
        x2: Number,
        y2: Number,
        ball: String = "unknown",
    ) = b(ball, x1, y1, x2, y2)

    private fun f(
        tSec: Double,
        vararg boxes: LabelBox,
    ) = FrameLabel(tSec, boxes.toList())

    @Test
    fun normalizeBoxOrdersCornersAndClampsToTheFrame() {
        assertEquals(b("red", 0, 20, 50, 60), normalizeBox(b("red", 50, 60, -10, 20), w, h))
        assertEquals(b("red", 1900, 1000, w, h), normalizeBox(b("red", 1900, 1000, 2000, 1200), w, h))
    }

    @Test
    fun isUsableBoxRejectsAClickWithoutADrag() {
        assertEquals(false, isUsableBox(b("red", 5, 5, 6, 6)))
        assertEquals(true, isUsableBox(b("red", 5, 5, 15, 15)))
    }

    @Test
    fun hitTestFindsCornersEdgesAndTheInterior() {
        val boxes = listOf(b("red", 100, 100, 200, 200))
        assertEquals(Hit(0, Handle.NW), hitTest(boxes, 101.0, 99.0, 4.0, null))
        assertEquals(Hit(0, Handle.E), hitTest(boxes, 200.0, 150.0, 4.0, null))
        assertEquals(Hit(0, Handle.S), hitTest(boxes, 150.0, 203.0, 4.0, null))
        assertEquals(Hit(0, Handle.MOVE), hitTest(boxes, 150.0, 150.0, 4.0, null))
        assertNull(hitTest(boxes, 300.0, 300.0, 4.0, null))
    }

    @Test
    fun hitTestPrefersTheSelectedBoxThenTheSmallestOne() {
        val boxes = listOf(b("red", 0, 0, 500, 500), b("green", 100, 100, 120, 120))
        assertEquals(1, hitTest(boxes, 110.0, 110.0, 2.0, null)?.index)
        assertEquals(0, hitTest(boxes, 110.0, 110.0, 2.0, 0)?.index)
    }

    @Test
    fun hitTestOnATinyBoxPicksTheNearerEdge() {
        assertEquals(Handle.SW, hitTest(listOf(b("red", 100, 100, 104, 104)), 100.5, 103.5, 4.0, null)?.handle)
    }

    @Test
    fun dragBoxMovesWithoutResizingAndStopsAtTheFrameEdge() {
        val start = b("red", 10, 10, 30, 30)
        assertEquals(b("red", 15, 17, 35, 37), dragBox(start, Handle.MOVE, 5.0, 7.0, w, h))
        assertEquals(b("red", 0, 10, 20, 30), dragBox(start, Handle.MOVE, -50.0, 0.0, w, h))
    }

    @Test
    fun dragBoxResizesOneEdgeOrCornerAndCrossingFlipsTheBox() {
        val start = b("red", 10, 10, 30, 30)
        assertEquals(b("red", 10, 10, 35, 30), dragBox(start, Handle.E, 5.0, 99.0, w, h))
        assertEquals(b("red", 8, 7, 30, 30), dragBox(start, Handle.NW, -2.0, -3.0, w, h))
        assertEquals(b("red", 30, 10, 40, 30), dragBox(start, Handle.W, 30.0, 0.0, w, h))
    }

    @Test
    fun nextBallIdTakesTheFirstUnusedColor() {
        assertEquals("red", nextBallId(emptyList()))
        assertEquals("green", nextBallId(listOf(b("red", 0, 0, 5, 5), b("blue", 0, 0, 5, 5))))
        val rgb = listOf(b("red", 0, 0, 5, 5), b("green", 0, 0, 5, 5), b("blue", 0, 0, 5, 5))
        assertEquals("purple", nextBallId(rgb))
        assertEquals("white", nextBallId(rgb + b("purple", 0, 0, 5, 5)))
    }

    @Test
    fun nextBallIdIsUnknownOnceEveryColorIsInTheFrame() {
        val all = ballColorNames.filter { it != "unknown" }.map { b(it, 0, 0, 5, 5) }
        assertEquals("unknown", nextBallId(all))
    }

    @Test
    fun carryOverCopiesBoxesFromOneEarlierFrame() {
        val prev = listOf(f(1.0, b("red", 10, 10, 20, 20)))
        assertEquals(listOf(b("red", 10, 10, 20, 20)), carryOver(prev, 1.1, w, h))
    }

    @Test
    fun carryOverKeepsEachBallMovingAtItsVelocityMatchedByIdentity() {
        val prev =
            listOf(
                f(0.25, b("red", 110, 100, 120, 110), b("green", 50, 50, 60, 60)),
                f(0.125, b("green", 50, 70, 60, 80), b("red", 100, 100, 110, 110)),
            )
        assertEquals(listOf(b("red", 120, 100, 130, 110), b("green", 50, 30, 60, 40)), carryOver(prev, 0.375, w, h))
    }

    @Test
    fun carryOverCopiesABallNewInTheLastFrameOrUnknown() {
        val prev =
            listOf(
                f(0.2, b("blue", 10, 10, 20, 20), b("unknown", 40, 40, 50, 50)),
                f(0.1, b("unknown", 0, 0, 10, 10)),
            )
        assertEquals(prev[0].boxes, carryOver(prev, 0.3, w, h))
    }

    @Test
    fun carryOverSuggestsNothingAfterALongGapOrForAnEarlierTime() {
        val prev = listOf(f(1.0, b("red", 10, 10, 20, 20)))
        assertEquals(emptyList<LabelBox>(), carryOver(prev, 2.0, w, h))
        assertEquals(emptyList<LabelBox>(), carryOver(prev, 0.9, w, h))
        assertEquals(emptyList<LabelBox>(), carryOver(emptyList(), 1.0, w, h))
    }

    @Test
    fun carryOverKeepsABoxClampedAtTheEdgeAtItsSize() {
        val prev = listOf(f(2.0, b("red", 0, 0, 10, 10)), f(1.9, b("red", 50, 50, 60, 60)))
        assertEquals(listOf(b("red", 0, 0, 10, 10)), carryOver(prev, 2.1, w, h))
    }

    // --- mergeDetections ---

    private val j = 330.0 // maxJumpPx: 15% of a 1080p frame's diagonal, as the labeler uses

    @Test
    fun mergeMovesEachBoxToItsNearestDetectionKeepingTheBall() {
        val current = listOf(b("red", 100, 100, 120, 120), b("green", 300, 100, 320, 120))
        assertEquals(
            listOf(b("red", 96, 98, 118, 121), b("green", 305, 104, 327, 126)),
            mergeDetections(current, listOf(det(305, 104, 327, 126), det(96, 98, 118, 121)), j),
        )
    }

    @Test
    fun mergeKeepsBoxesTheModelMissed() {
        val current = listOf(b("blue", 100, 100, 120, 120), b("red", 500, 100, 520, 120))
        assertEquals(
            listOf(b("blue", 100, 100, 120, 120), b("red", 503, 101, 523, 121)),
            mergeDetections(current, listOf(det(503, 101, 523, 121)), j),
        )
    }

    @Test
    fun mergeAddsDetectionsBeyondTheBoxesAsUnknown() {
        val current = listOf(b("red", 500, 100, 520, 120))
        assertEquals(
            listOf(b("red", 503, 101, 523, 121), b("unknown", 900, 500, 920, 520)),
            mergeDetections(current, listOf(det(900, 500, 920, 520), det(503, 101, 523, 121)), j),
        )
    }

    @Test
    fun mergeGivesABoxBeyondReachALeftoverDetectionWithinTheJump() {
        val current = listOf(b("red", 100, 100, 120, 120), b("green", 1000, 100, 1020, 120))
        assertEquals(
            listOf(b("red", 300, 200, 320, 220), b("green", 1250, 150, 1270, 170)),
            mergeDetections(current, listOf(det(300, 200, 320, 220), det(1250, 150, 1270, 170)), j),
        )
    }

    @Test
    fun mergeKeepsAFarFalsePositiveFromTakingAMissedBallsIdentity() {
        val current = listOf(b("red", 100, 100, 120, 120))
        assertEquals(
            listOf(b("red", 100, 100, 120, 120), b("unknown", 1500, 800, 1520, 820)),
            mergeDetections(current, listOf(det(1500, 800, 1520, 820)), j),
        )
    }

    @Test
    fun mergeGivesTheNearestBoxTheLeftoverDetection() {
        val current = listOf(b("red", 300, 100, 320, 120), b("green", 400, 100, 420, 120))
        assertEquals(
            listOf(b("red", 300, 100, 320, 120), b("green", 510, 100, 530, 120)),
            mergeDetections(current, listOf(det(510, 100, 530, 120)), j),
        )
    }

    @Test
    fun mergeJumpCapIncludesItsLimit() {
        val red = b("red", 0, 0, 20, 20)
        assertEquals(listOf(b("red", 330, 0, 350, 20)), mergeDetections(listOf(red), listOf(det(330, 0, 350, 20)), j))
        assertEquals(
            listOf(red, b("unknown", 331, 0, 351, 20)),
            mergeDetections(listOf(red), listOf(det(331, 0, 351, 20)), j),
        )
    }

    @Test
    fun mergeReachIsTwiceTheLargerSide() {
        val red = b("red", 0, 0, 100, 100)
        val green = b("green", 270, 40, 290, 60)
        assertEquals(
            listOf(b("red", 190, 40, 210, 60), green),
            mergeDetections(listOf(red, green), listOf(det(190, 40, 210, 60)), j),
        )
    }

    @Test
    fun mergeGivesADetectionToOnlyTheNearerBox() {
        val current = listOf(b("red", 100, 100, 120, 120), b("green", 130, 100, 150, 120))
        assertEquals(
            listOf(b("red", 100, 100, 120, 120), b("green", 128, 100, 148, 120)),
            mergeDetections(current, listOf(det(128, 100, 148, 120)), j),
        )
    }

    @Test
    fun mergeWithNoBoxesMakesEveryDetectionUnknown() {
        assertEquals(listOf(b("unknown", 1, 2, 11, 12)), mergeDetections(emptyList(), listOf(det(1, 2, 11, 12)), j))
    }

    @Test
    fun colorModelSendsADetectionToTheBoxOfItsColorThoughFarther() {
        val current = listOf(b("red", 100, 100, 120, 120), b("green", 140, 100, 160, 120))
        assertEquals(
            listOf(b("red", 100, 100, 120, 120), b("green", 105, 100, 125, 120)),
            mergeDetections(current, listOf(det(105, 100, 125, 120, "green")), j),
        )
    }

    @Test
    fun colorModelNeverMatchesDifferentKnownColors() {
        val red = b("red", 100, 100, 120, 120)
        assertEquals(
            listOf(red, b("blue", 200, 100, 220, 120)),
            mergeDetections(listOf(red), listOf(det(200, 100, 220, 120, "blue")), j),
        )
    }

    @Test
    fun colorModelNamesAnUnknownBoxButAKnownOneKeepsItsColor() {
        val current = listOf(b("unknown", 100, 100, 120, 120), b("blue", 500, 100, 520, 120))
        assertEquals(
            listOf(b("red", 102, 100, 122, 120), b("blue", 502, 100, 522, 120)),
            mergeDetections(current, listOf(det(102, 100, 122, 120, "red"), det(502, 100, 522, 120, "unknown")), j),
        )
    }

    @Test
    fun colorModelTakesASameColorDetectionBeforeANearerUnknownOne() {
        val red = b("red", 100, 100, 120, 120)
        assertEquals(
            listOf(b("red", 130, 100, 150, 120), b("unknown", 105, 100, 125, 120)),
            mergeDetections(listOf(red), listOf(det(105, 100, 125, 120, "unknown"), det(130, 100, 150, 120, "red")), j),
        )
        assertEquals(
            listOf(b("red", 300, 100, 320, 120), b("unknown", 105, 100, 125, 120)),
            mergeDetections(listOf(red), listOf(det(105, 100, 125, 120, "unknown"), det(300, 100, 320, 120, "red")), j),
        )
    }

    @Test
    fun colorModelSameColorPassStopsAtTheJumpCap() {
        val red = b("red", 100, 100, 120, 120)
        assertEquals(
            listOf(b("red", 105, 100, 125, 120), b("unknown", 431, 100, 451, 120)),
            mergeDetections(listOf(red), listOf(det(105, 100, 125, 120, "unknown"), det(431, 100, 451, 120, "red")), j),
        )
        assertEquals(
            listOf(b("red", 200, 100, 220, 120), b("unknown", 300, 100, 320, 120), b("unknown", 105, 100, 125, 120)),
            mergeDetections(
                listOf(red),
                listOf(
                    det(300, 100, 320, 120, "red"),
                    det(200, 100, 220, 120, "red"),
                    det(105, 100, 125, 120, "unknown"),
                ),
                j,
            ),
        )
    }

    @Test
    fun colorModelOutranksPosition() {
        val red = b("red", 100, 100, 120, 120)
        val unknown = b("unknown", 150, 100, 170, 120)
        assertEquals(
            listOf(b("red", 152, 100, 172, 120), b("unknown", 102, 100, 122, 120)),
            mergeDetections(
                listOf(red, unknown),
                listOf(det(102, 100, 122, 120, "unknown"), det(152, 100, 172, 120, "red")),
                j,
            ),
        )
    }

    @Test
    fun colorModelNamesOnlyTheFirstOfTwoUnknownBoxes() {
        val current = listOf(b("unknown", 100, 100, 120, 120), b("unknown", 500, 100, 520, 120))
        assertEquals(
            listOf(b("green", 102, 100, 122, 120), b("unknown", 502, 100, 522, 120)),
            mergeDetections(current, listOf(det(502, 100, 522, 120, "green"), det(102, 100, 122, 120, "green")), j),
        )
    }

    @Test
    fun colorModelNeverGivesAColorToTwoBoxes() {
        val red = b("red", 100, 100, 120, 120)
        assertEquals(
            listOf(red, b("unknown", 1500, 800, 1520, 820)),
            mergeDetections(listOf(red), listOf(det(1500, 800, 1520, 820, "red")), j),
        )
        val unknown = b("unknown", 500, 100, 520, 120)
        assertEquals(
            listOf(red, b("unknown", 502, 100, 522, 120)),
            mergeDetections(listOf(red, unknown), listOf(det(502, 100, 522, 120, "red")), j),
        )
        assertEquals(
            listOf(b("blue", 0, 0, 10, 10), b("unknown", 900, 0, 910, 10)),
            mergeDetections(emptyList(), listOf(det(0, 0, 10, 10, "blue"), det(900, 0, 910, 10, "blue")), j),
        )
    }

    @Test
    fun colorModelAddsLeftoverDetectionsWithTheirColor() {
        assertEquals(
            listOf(b("green", 1, 2, 11, 12)),
            mergeDetections(emptyList(), listOf(det(1, 2, 11, 12, "green")), j),
        )
    }

    // --- fillMissingColor and removeBox ---

    @Test
    fun fillMissingColorNamesALoneUnknownBesideTwoColors() {
        val out =
            fillMissingColor(listOf(b("red", 0, 0, 10, 10), b("unknown", 20, 0, 30, 10), b("blue", 40, 0, 50, 10)))
        assertEquals(listOf("red", "green", "blue"), out.map { it.ball })
        assertEquals(b("green", 20, 0, 30, 10), out[1])
        val first =
            fillMissingColor(listOf(b("unknown", 0, 0, 10, 10), b("green", 20, 0, 30, 10), b("blue", 40, 0, 50, 10)))
        assertEquals(listOf("red", "green", "blue"), first.map { it.ball })
        val last =
            fillMissingColor(listOf(b("green", 0, 0, 10, 10), b("red", 20, 0, 30, 10), b("unknown", 40, 0, 50, 10)))
        assertEquals(listOf("green", "red", "blue"), last.map { it.ball })
    }

    @Test
    fun fillMissingColorLeavesAmbiguousOrCompleteFramesAlone() {
        val cases =
            listOf(
                listOf(b("red", 0, 0, 10, 10), b("unknown", 20, 0, 30, 10)),
                listOf(b("red", 0, 0, 10, 10), b("unknown", 20, 0, 30, 10), b("unknown", 40, 0, 50, 10)),
                listOf(b("red", 0, 0, 10, 10), b("red", 20, 0, 30, 10), b("unknown", 40, 0, 50, 10)),
                listOf(b("red", 0, 0, 10, 10), b("green", 20, 0, 30, 10), b("blue", 40, 0, 50, 10)),
                listOf(b("unknown", 0, 0, 10, 10)),
                listOf(b("purple", 0, 0, 10, 10), b("unknown", 20, 0, 30, 10), b("white", 40, 0, 50, 10)),
                listOf(b("red", 0, 0, 10, 10), b("unknown", 20, 0, 30, 10), b("lightblue", 40, 0, 50, 10)),
                listOf(
                    b("red", 0, 0, 10, 10),
                    b("blue", 20, 0, 30, 10),
                    b("red", 40, 0, 50, 10),
                    b("unknown", 60, 0, 70, 10),
                ),
                emptyList(),
            )
        for (boxes in cases) assertEquals(boxes, fillMissingColor(boxes))
    }

    private val four =
        listOf(
            b("red", 0, 0, 10, 10),
            b("green", 20, 0, 30, 10),
            b("unknown", 40, 0, 50, 10),
            b("green", 60, 0, 70, 10),
        )

    @Test
    fun removeBoxNamesALoneUnknownOnAnUnacceptedFrame() {
        assertEquals(
            listOf(b("red", 0, 0, 10, 10), b("green", 20, 0, 30, 10), b("blue", 40, 0, 50, 10)),
            removeBox(four, 3, false),
        )
        assertEquals(four.take(3), removeBox(four, 3, true))
    }

    @Test
    fun removeBoxEdgeCases() {
        val three = four.take(3)
        assertEquals(three.take(2), removeBox(three, 2, false))
        assertEquals(listOf("green", "unknown"), removeBox(three, 0, false).map { it.ball })
        assertEquals(three, removeBox(three, 5, true))
    }
}
