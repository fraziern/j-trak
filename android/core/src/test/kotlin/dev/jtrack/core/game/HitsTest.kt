package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/game/hits.test.ts`. */
class HitsTest {
    /** Center line at x = 300; circles of radius 40 centered at y = 100. */
    private val targets =
        TargetPair(Circle(140.0, 100.0, 40.0), Circle(460.0, 100.0, 40.0))

    private fun peak(
        xPx: Double,
        yPx: Double,
    ) = Peak(2, 1, 3.2, xPx, yPx, 3.21, 0.5, 20)

    private fun eval(
        x: Double,
        y: Double,
        t: TargetPair = targets,
        o: HitOptions = HitOptions(),
    ) = evaluatePeak(peak(x, y), t, o)

    @Test
    fun scores100AtTheCenterOfTheRightTargetWithAZeroOffset() {
        val r = eval(460.0, 100.0)!!
        assertEquals(Side.RIGHT, r.side)
        assertTrue(r.hit)
        assertEquals(100, r.score)
        assertEquals(0.0, r.dxPx, 0.0)
        assertEquals(0.0, r.dyPx, 0.0)
        assertEquals(0.0, r.distPx, 0.0)
    }

    @Test
    fun scores100AtTheCenterOfTheLeftTarget() {
        val r = eval(140.0, 100.0)!!
        assertEquals(Side.LEFT, r.side)
        assertTrue(r.hit)
        assertEquals(100, r.score)
    }

    @Test
    fun fallsOffLinearlyHalfARadiusOutIs50() {
        assertEquals(50, eval(480.0, 100.0)!!.score)
        assertEquals(75, eval(460.0, 110.0)!!.score)
    }

    @Test
    fun scoresAbout0JustInsideTheEdgeAndABoundaryHitScores0() {
        val near = eval(499.5, 100.0)!! // 39.5 of 40 px out
        assertTrue(near.hit)
        assertEquals(1, near.score)
        val onEdge = eval(500.0, 100.0)!!
        assertTrue(onEdge.hit)
        assertEquals(0, onEdge.score)
        assertEquals(40.0, onEdge.distPx, 0.0)
    }

    @Test
    fun isAMissScoring0JustOutsideTheEdge() {
        val r = eval(500.5, 100.0)!!
        assertEquals(Side.RIGHT, r.side)
        assertEquals(false, r.hit)
        assertEquals(0, r.score)
    }

    @Test
    fun recordsTheSignedOffsetFromTheTargetCenterForEitherSide() {
        val r = eval(470.0, 90.0)!!
        assertEquals(10.0, r.dxPx, 0.0)
        assertEquals(-10.0, r.dyPx, 0.0)
        val l = eval(130.0, 112.0)!!
        assertEquals(Side.LEFT, l.side)
        assertEquals(-10.0, l.dxPx, 0.0)
        assertEquals(12.0, l.dyPx, 0.0)
    }

    @Test
    fun attributesByTheCenterLineSoTheWrongSideCaseIsAMissForTheSideItIsOn() {
        val r = eval(299.0, 100.0)!!
        assertEquals(Side.LEFT, r.side)
        assertEquals(false, r.hit)
        assertEquals(0, r.score)
        assertEquals(159.0, r.dxPx, 0.0)
        // Large circles that overlap across the line: a peak inside both is attributed by the line.
        val overlap = TargetPair(Circle(270.0, 100.0, 60.0), Circle(330.0, 100.0, 60.0))
        val a = eval(290.0, 100.0, overlap)!!
        assertEquals(Side.LEFT, a.side)
        assertEquals(20.0, a.distPx, 0.0)
        val b = eval(310.0, 100.0, overlap)!!
        assertEquals(Side.RIGHT, b.side)
        assertEquals(20.0, b.distPx, 0.0)
    }

    @Test
    fun sendsAPeakExactlyOnTheCenterLineToTheRight() {
        assertEquals(Side.RIGHT, eval(300.0, 100.0)!!.side)
    }

    @Test
    fun ignoresAPeakBelowTheMinimumHeightAndCountsOneAtIt() {
        // Bottom edge 140; one radius lower is 180.
        assertNull(eval(460.0, 180.5))
        assertNull(eval(140.0, 200.0))
        val atLowest = eval(460.0, 180.0)!!
        assertEquals(false, atLowest.hit)
        assertEquals(0, atLowest.score)
        assertEquals(false, eval(460.0, 150.0)!!.hit)
    }

    @Test
    fun countsAPeakAboveTheTargetsAsAMissNotIgnored() {
        val r = eval(460.0, 20.0)!!
        assertEquals(false, r.hit)
        assertEquals(0, r.score)
        assertEquals(-80.0, r.dyPx, 0.0)
    }

    @Test
    fun takesTheMinimumHeightFromTheOption() {
        assertNull(eval(460.0, 141.0, o = HitOptions(belowTargetRadii = 0.0)))
        assertNotNull(eval(460.0, 140.0, o = HitOptions(belowTargetRadii = 0.0)))
        assertNotNull(eval(460.0, 260.0, o = HitOptions(belowTargetRadii = 3.0)))
        assertNull(eval(460.0, 261.0, o = HitOptions(belowTargetRadii = 3.0)))
    }

    @Test
    fun isMirrorSymmetric() {
        for ((x, y) in listOf(470.0 to 90.0, 455.0 to 125.0, 520.0 to 100.0, 305.0 to 60.0)) {
            val a = eval(x, y)!!
            val b = eval(600 - x, y)!!
            assertEquals(a.hit, b.hit)
            assertEquals(a.score, b.score)
            assertEquals(a.dyPx, b.dyPx, 1e-6)
            assertEquals(-a.dxPx, b.dxPx, 1e-6)
        }
    }

    @Test
    fun rejectsAPairWhoseSidesAreSwappedAndNonFiniteTargetFields() {
        val swapped = TargetPair(targets.right, targets.left)
        assertThrows(IllegalArgumentException::class.java) { eval(300.0, 100.0, swapped) }
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) {
                eval(460.0, 100.0, targets.copy(right = targets.right.copy(xPx = bad)))
            }
            assertThrows(IllegalArgumentException::class.java) {
                eval(460.0, 100.0, targets.copy(left = targets.left.copy(radiusPx = bad)))
            }
        }
    }

    @Test
    fun sendsAPeakOnTheCenterLineToTheRightAtAnyHeight() {
        val high = eval(300.0, 60.0)!!
        assertEquals(Side.RIGHT, high.side)
        assertEquals(-40.0, high.dyPx, 0.0)
        val low = eval(300.0, 170.0)!!
        assertEquals(Side.RIGHT, low.side)
        assertEquals(false, low.hit)
    }

    @Test
    fun keepsThePeakItEvaluated() {
        val p = peak(460.0, 100.0)
        assertSame(p, evaluatePeak(p, targets)!!.peak)
    }

    @Test
    fun rejectsANonFinitePeakPositionAndBadSettings() {
        assertThrows(IllegalArgumentException::class.java) { eval(Double.NaN, 100.0) }
        assertThrows(IllegalArgumentException::class.java) { eval(460.0, Double.POSITIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) {
            eval(460.0, 100.0, o = HitOptions(belowTargetRadii = -1.0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            eval(460.0, 100.0, targets.copy(right = targets.right.copy(radiusPx = 0.0)))
        }
    }

    @Test
    fun judgesAgainstAShrunkenRadiusButKeepsTheFullSizeLowestHeight() {
        val r = eval(480.0, 100.0, o = HitOptions(radiusScale = 0.4))!! // 20 px out of a 16 px radius
        assertEquals(false, r.hit)
        assertEquals(16.0, r.hitRadiusPx, 1e-9)
        assertEquals(40.0, r.radiusPx, 0.0)
        assertNotNull(eval(460.0, 180.0, o = HitOptions(radiusScale = 0.4)))
    }
}
