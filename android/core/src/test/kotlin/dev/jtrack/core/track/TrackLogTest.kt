package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.util.jsNumberToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of `src/track/trackLog.test.ts` (without `applyZone`, which only the replay test needs). */
class TrackLogTest {
    private val meta = TrackLogMeta("clip.mp4", 1920, 1080, "test", "ball-416", 416, "android-cpu")

    /** The record JSON strings of a log, without the head. */
    private fun records(log: TrackLogWriter): List<String> {
        val text = log.toJson(meta)
        val body = text.substringAfter(""""records":[""").removeSuffix("]}")
        if (body.isEmpty()) return emptyList()
        // Records are flat objects except for arrays of numbers, so split on the "},{" between them.
        return body.split("},{").mapIndexed { i, s ->
            val open = if (i == 0) "" else "{"
            val close = if (i == body.split("},{").size - 1) "" else "}"
            open + s + close
        }
    }

    private val peak =
        Peak(
            trackId = 3,
            classId = 1,
            tSec = 4.12345,
            xPx = 700.44,
            yPx = 210.06,
            detectedSec = 4.1349,
            rmsPx = 1.234,
            samples = 20,
        )

    @Test
    fun recordsDetectionsAndBlobsWithRoundedNumbers() {
        val log = TrackLogWriter()
        log.detections(1.23456, 1.2, listOf(Detection(Box(10.4, 20.6, 50.2, 60.9), 0.8765, 0)))
        log.blob(1.3, 1.25, 4, Blob(100.4, 200.5, 321))
        log.blob(1.3, 1.25, 5, null)
        val r = records(log)
        assertEquals("""{"k":"d","now":1.235,"t":1.2,"boxes":[[10,21,50,61,0.88]],"cls":[0]}""", r[0])
        assertEquals("""{"k":"b","now":1.3,"t":1.25,"id":4,"x":100,"y":201,"px":321}""", r[1])
        assertEquals("""{"k":"b","now":1.3,"t":1.25,"id":5,"x":null,"y":null,"px":null}""", r[2])
    }

    @Test
    fun recordsTheColorOfABoxAndNoClassesForAnEmptyList() {
        val log = TrackLogWriter()
        val color = ColorSample(120.4, 0.834, 0.9, 30)
        log.detections(1.0, 1.0, listOf(Detection(Box(0.0, 0.0, 10.0, 10.0), 0.9, 2, color)))
        log.detections(3.0, 3.0, emptyList())
        val r = records(log)
        assertEquals("""{"k":"d","now":1,"t":1,"boxes":[[0,0,10,10,0.9,120,0.83]],"cls":[2]}""", r[0])
        assertEquals("""{"k":"d","now":3,"t":3,"boxes":[]}""", r[1])
    }

    @Test
    fun recordsAPeakWithItsOutcomeAndTheTargetItWasScoredAgainst() {
        val log = TrackLogWriter()
        log.peak(peak, PeakOutcome.HIT, ScoredTarget(690.0, 200.0, 40.04, 14.5))
        log.peak(peak, PeakOutcome.LOW)
        val r = records(log)
        assertEquals(
            """{"k":"p","t":4.123,"det":4.135,"id":3,"cls":1,"x":700.4,"y":210.1,"rms":1.2,"res":"hit",""" +
                """"tx":690,"ty":200,"r":40,"d":14.5}""",
            r[0],
        )
        assertEquals(
            """{"k":"p","t":4.123,"det":4.135,"id":3,"cls":1,"x":700.4,"y":210.1,"rms":1.2,"res":"low"}""",
            r[1],
        )
    }

    @Test
    fun keepsOnlyTheMostRecentRecords() {
        val log = TrackLogWriter(100)
        for (i in 0 until 250) log.note(i.toDouble(), "x")
        assertTrue(log.length <= 100)
        assertEquals("""{"k":"n","t":249,"what":"x"}""", records(log).last())
    }

    @Test
    fun writesTrackerEventsAndFramesFromARealTracker() {
        val log = TrackLogWriter()
        val m =
            TrackManager(
                TrackManagerOptions(
                    filter = GravityKalmanOptions(gPxPerS2 = 0.0),
                    onEvent = { log.event(it) },
                ),
            )
        for (i in 0 until 8) {
            m.step(at(i), listOf(det(100, 300)))
            log.frame(at(i), m.tracks)
        }
        m.step(at(8), listOf(det(180, 300))) // a far detection: the filter restarts
        val r = records(log)
        val kinds =
            r.map { rec ->
                val k = Regex(""""k":"(\w)"""").find(rec)!!.groupValues[1]
                if (k == "e") "e:" + Regex(""""kind":"(\w+)"""").find(rec)!!.groupValues[1] else k
            }
        assertTrue(kinds.contains("e:birth"))
        assertTrue(kinds.contains("e:restart"))
        assertEquals(8, kinds.count { it == "f" })
        val restart = r.first { it.contains(""""kind":"restart"""") }
        assertTrue(restart.contains(""""cause":"detection""""))
        val toX = Regex(""""toXPx":(-?\d+)""").find(restart)!!.groupValues[1].toInt()
        assertEquals(180, toX)
        // a frame's track: [id,x,y,vx,vy,"state",coastSec]
        assertTrue(r.first { it.startsWith("""{"k":"f"""") && it.contains("[1,100,300,") }.contains(""""t""""))
    }

    @Test
    fun rewritesAPeakScoredAgainstDroppingTheTargetWhenItNoLongerCounts() {
        val log = TrackLogWriter()
        val scored = peak.copy(tSec = 4.0, detectedSec = 4.1, xPx = 700.0, yPx = 210.0, rmsPx = 1.0, samples = 5)
        val record = log.peak(scored, PeakOutcome.HIT, ScoredTarget(690.0, 200.0, 40.0, 14.0))
        log.rescorePeak(record, scored, PeakOutcome.LOW)
        val low = records(log)[0]
        assertTrue(low.contains(""""res":"low""""))
        for (key in listOf("tx", "ty", "r", "d")) assertTrue(!low.contains("\"$key\":"))
        log.rescorePeak(record, scored, PeakOutcome.MISS, ScoredTarget(600.0, 200.0, 40.0, 100.0))
        val miss = records(log)[0]
        assertTrue(miss.contains(""""res":"miss"""") && miss.contains(""""tx":600""") && miss.contains(""""d":100"""))
    }

    @Test
    fun theZoneIsRecordedWhenItChangesAndAgainAfterClearing() {
        val zone = Box(0.0, 0.0, 50.0, 50.0)
        val log = TrackLogWriter()
        log.zone(0.0, null)
        log.zone(1.0, zone)
        log.zone(2.0, zone)
        log.zone(3.0, null)
        assertEquals(
            listOf(
                """{"k":"z","t":0,"zone":null}""",
                """{"k":"z","t":1,"zone":[0,0,50,50]}""",
                """{"k":"z","t":3,"zone":null}""",
            ),
            records(log),
        )
        log.clear()
        log.zone(4.0, null)
        assertEquals(1, log.length)
    }

    @Test
    fun theZoneSurvivesTheOldestRecordsBeingDropped() {
        val log = TrackLogWriter(10)
        log.zone(0.0, Box(0.0, 0.0, 50.0, 50.0))
        for (i in 1..30) log.note(i.toDouble(), "x")
        assertEquals("""{"k":"z","t":0,"zone":[0,0,50,50]}""", records(log)[0])
    }

    @Test
    fun theOptionsJsonIsAnObjectOfTheTrackerOptions() {
        val json = trackerOptionsJson(TrackManagerOptions())
        assertTrue(json.startsWith("{\"gatePx\":") && json.endsWith("}"))
        assertTrue(json.contains(""""filter":{"gPxPerS2":${jsNumberToString(2400.0)},"""))
        // non-finite numbers are null, as JSON.stringify writes them
        assertTrue(!json.contains("Infinity") && !json.contains("NaN"))
    }
}
