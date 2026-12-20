package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.detect.Detection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackLogWriterTest {
    private val meta = TrackLogMeta("clip \"A\".mp4", 1280, 720, "test", "ball-416", 416, "android-cpu")

    @Test
    fun writesTheWebFormatWithFrameAndDetectionRecords() {
        val w = TrackLogWriter()
        w.frame(0.0333333)
        w.detections(
            0.0333333,
            0.0333333,
            listOf(
                Detection(Box(10.4, 20.5, 30.6, 40.0), 0.8349, 0, ColorSample(120.4, 0.834, 0.9, 30)),
                Detection(Box(1.0, 2.0, 3.0, 4.0), 0.5, 3),
            ),
        )
        w.detections(0.05, 0.05, emptyList())
        val json = w.toJson(meta)
        assertEquals(
            """{"format":"juggle-targets-track-log","version":1,"meta":{"clip":"clip \"A\".mp4","widthPx":1280,""" +
                """"heightPx":720,"options":{},"app":"test","detector":{"model":"ball-416","selected":"ball-416",""" +
                """"inputSizePx":416,"backend":"android-cpu","gpu":null,"trial":false,"fallbackReason":null}},""" +
                """"records":[{"k":"f","t":0.033,"tracks":[]},""" +
                """{"k":"d","now":0.033,"t":0.033,"boxes":[[10,21,31,40,0.83,120,0.83],[1,2,3,4,0.5]],"cls":[0,3]},""" +
                """{"k":"d","now":0.05,"t":0.05,"boxes":[]}]}""",
            json,
        )
    }

    @Test
    fun writesAPeakRejectionAsAnEventRecordTheWebToolsIgnore() {
        val w = TrackLogWriter()
        w.peakRejected(PeakRejection(PeakRejectReason.TOO_LATE, 7, 12.34567, apexSec = 12.0, ageSec = 0.34567))
        w.peakRejected(PeakRejection(PeakRejectReason.FITS_LOST, 8, 13.0, rmsPx = 6.04, limitPx = 4.0, stale = false))
        val json = w.toJson(meta)
        assertEquals(
            """"records":[{"k":"e","kind":"peakRejected","reason":"tooLate","nowSec":12.346,"id":7,""" +
                """"apexSec":12,"ageSec":0.346},""" +
                """{"k":"e","kind":"peakRejected","reason":"fitsLost","nowSec":13,"id":8,"apexSec":null,""" +
                """"rmsPx":6,"limitPx":4,"stale":false}]}""",
            json.substring(json.indexOf("\"records\"")),
        )
    }

    @Test
    fun printsNumbersLikeJavaScript() {
        val w = TrackLogWriter()
        // -0.0004 rounds to "-0" in a C format, JSON.stringify prints 0; 0.5 box edges round half up
        w.detections(-0.0004, 0.0, listOf(Detection(Box(0.5, 1.5, -0.5, 2.5), 0.5, 1)))
        val json = w.toJson(meta)
        assertEquals(true, json.contains(""""now":0,"t":0,"boxes":[[1,2,0,3,0.5]]"""))
    }

    @Test
    fun writesAPeakTheBoxesGaveAsAnEventRecord() {
        val log = TrackLogWriter()
        log.peakFromBoxes(Peak(3, 2, 1.2345, 600.0, 320.0, 1.35, 1.5, 4))
        assertTrue(
            log
                .toJson(TrackLogMeta("x", 640, 480, "test", "ball-416", 416, "android-cpu"))
                .contains("""{"k":"e","kind":"peakFromBoxes","nowSec":1.35,"id":3,"apexSec":1.235,"classId":2,"boxes":4}"""),
        )
        log.peakTooLow(Peak(5, 4, 2.5, 610.25, 455.5, 2.6, 2.0, 9))
        assertTrue(
            log
                .toJson(TrackLogMeta("x", 640, 480, "test", "ball-416", 416, "android-cpu"))
                .contains("""{"k":"e","kind":"peakTooLow","nowSec":2.6,"id":5,"apexSec":2.5,"classId":4,"x":610.3,"y":455.5}"""),
        )
    }
}
