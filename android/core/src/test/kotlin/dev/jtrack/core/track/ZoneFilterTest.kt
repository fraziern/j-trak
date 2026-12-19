package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import org.junit.Assert.assertEquals
import org.junit.Test

/** Port of `src/track/zoneFilter.test.ts`, plus the options JSON the track log records. */
class ZoneFilterTest {
    private val box = Box(100.0, 200.0, 300.0, 300.0)

    @Test
    fun includesItsEdgesAndExcludesWhatIsBeyondThem() {
        assertEquals(true, inZone(box, 100.0, 200.0))
        assertEquals(true, inZone(box, 300.0, 300.0))
        assertEquals(false, inZone(box, 99.0, 250.0))
        assertEquals(false, inZone(box, 200.0, 301.0))
    }

    @Test
    fun keepsDetectionsByTheirBoxCenterAndEverythingWithoutAZone() {
        val inside = Detection(Box(80.0, 240.0, 130.0, 260.0), 0.9, 0) // center x 105
        val outside = Detection(Box(60.0, 240.0, 110.0, 260.0), 0.9, 0) // center x 85
        assertEquals(listOf(inside), detectionsInZone(box, listOf(inside, outside)))
        assertEquals(listOf(inside, outside), detectionsInZone(null, listOf(inside, outside)))
    }

    @Test
    fun scalesTheFrameOptionsWithTheHeightAndWritesThemAsJson() {
        val at720 = trackerOptionsForFrame(720.0)
        val at1080 = trackerOptionsForFrame(1080.0)
        assertEquals(at720.gatePx * 1.5, at1080.gatePx, 1e-9)
        assertEquals(10.0 * 1080, at1080.filter.gPxPerS2, 0.0)
        val json = trackerOptionsJson(at720)
        assertEquals(true, json.startsWith("""{"gatePx":60,"""))
        assertEquals(true, json.contains(""""gPxPerS2":7200"""))
    }
}
