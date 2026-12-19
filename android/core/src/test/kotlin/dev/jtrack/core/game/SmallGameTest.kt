package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ports of `siteswap.test.ts`, `trackingZone.test.ts`, the drill-length and clock tests, and `roundMode.test.ts`. */
class SmallGameTest {
    @Test
    fun countsTheBallsOfASiteswap() {
        val cases =
            listOf(
                "3" to 3,
                "552" to 4,
                " 5 5 2 " to 4,
                "441" to 3,
                "51" to 3,
                "744" to 5,
                "97531" to 5,
                "[54]24" to 5,
                "(4,4)" to 4,
                "(4X, 2x)" to 3,
                "(4,2x)*" to 3,
                "(6x,4)*" to 5,
            )
        for ((text, balls) in cases) assertEquals(text, balls, siteswapBalls(text))
    }

    @Test
    fun takesOtherTextAsNoSiteswap() {
        for (text in listOf("", "0", "Mills Mess", "box", "552 drill", "43", "543", "(3,4)", "(4,4", "4,4")) {
            assertNull(text, siteswapBalls(text))
        }
    }

    private val box = PatternBox(100.0, 200.0, 300.0, 300.0) // 200 x 100

    @Test
    fun growsTheBoxByMarginsInItsOwnWidthAndHeight() {
        assertEquals(
            PatternBox(0.0, 125.0, 400.0, 450.0),
            trackingZone(box, ZoneMargins(side = 0.5, top = 0.75, bottom = 1.5)),
        )
    }

    @Test
    fun theActiveZoneIsOffWhenSwitchedOffWithoutABoxAndInPractice() {
        val m = defaultZoneMargins
        assertEquals(trackingZone(box), activeZone(m, box, false, null))
        assertNull(activeZone(null, box, false, null))
        assertNull(activeZone(m, null, false, null))
        assertNull(activeZone(m, box, true, null))
    }

    @Test
    fun theActiveZoneIsNotChangedByTargetsWellInsideIt() {
        val targets = TargetPair(Circle(120.0, 220.0, 20.0), Circle(280.0, 220.0, 20.0))
        assertEquals(trackingZone(box), activeZone(defaultZoneMargins, box, false, targets))
    }

    @Test
    fun theActiveZoneStretchesToTargetsDraggedAwayFromTheBox() {
        val targets = TargetPair(Circle(-100.0, 20.0, 20.0), Circle(500.0, 20.0, 20.0))
        val zone = activeZone(defaultZoneMargins, box, false, targets)
        assertEquals(trackingZone(box).copy(x1 = -160.0, x2 = 560.0, y1 = -40.0), zone)
    }

    @Test
    fun keepsADrillLengthOnOfferAndTakesAnythingElseAsTheDefault() {
        for (s in DRILL_LENGTHS_SEC) assertEquals(s, parseDrillSec(s))
        for (bad in listOf<Any?>(45, -1, Double.NaN, "60", null)) assertEquals(DEFAULT_DRILL_SEC, parseDrillSec(bad))
        assertEquals(60, DEFAULT_DRILL_SEC)
        assertEquals("1 min", drillLabel(60))
        assertEquals("30 s", drillLabel(30))
        assertEquals("Untimed", drillLabel(0))
    }

    @Test
    fun formatClockWritesMssRoundingAPartSecondUp() {
        assertEquals("1:00", formatClock(60.0))
        assertEquals("1:00", formatClock(59.2))
        assertEquals("1:05", formatClock(65.0))
        assertEquals("0:09", formatClock(9.0))
        assertEquals("0:00", formatClock(0.0))
        assertEquals("0:00", formatClock(-3.0))
        assertEquals("0:00", formatClock(Double.NaN))
    }

    @Test
    fun sniperScaleIsFullSizeUntilTheLastSecondsThenShrinksEvenly() {
        assertEquals(1.0, sniperScaleAt(60.0), 0.0)
        assertEquals(1.0, sniperScaleAt(SNIPER_SHRINK_SEC), 0.0)
        assertEquals((1 + SNIPER_MIN_SCALE) / 2, sniperScaleAt(SNIPER_SHRINK_SEC / 2), 1e-9)
        assertEquals(SNIPER_MIN_SCALE, sniperScaleAt(0.0), 0.0)
        assertEquals(SNIPER_MIN_SCALE, sniperScaleAt(-1.0), 0.0)
        assertEquals(1.0, sniperScaleAt(Double.NaN), 0.0)
    }

    @Test
    fun knowsTheThreeRoundModes() {
        assertTrue(listOf("basic", "beat", "sniper").all { RoundMode.fromCode(it) != null })
        assertFalse(RoundMode.fromCode("zen") != null)
    }
}
