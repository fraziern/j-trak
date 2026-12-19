package dev.jtrack.core.track

import dev.jtrack.core.detect.Detection
import dev.jtrack.core.detect.jsRound
import java.util.Locale

/** What a log says about where it came from; see `TrackLogMeta` in the web `src/track/trackLog.ts`. */
data class TrackLogMeta(
    val clip: String,
    val widthPx: Int,
    val heightPx: Int,
    val app: String,
    val detectorModel: String,
    val detectorInputSizePx: Int,
    val detectorBackend: String,
)

/**
 * Writes the web app's track log (`format: juggle-targets-track-log`, version 1) so the existing eval tools score
 * native runs unchanged. This first version holds the `f` (frame) and `d` (detector result) records the detection
 * eval reads; tracks, peaks and the rest join them with the tracker (N3, N5). Pure: times are media times in
 * seconds, positions are unmirrored upright video pixels.
 */
class TrackLogWriter {
    private val records = ArrayList<String>()

    /** A frame at [tSec] with no tracks yet. */
    fun frame(tSec: Double) {
        records.add("""{"k":"f","t":${sec(tSec)},"tracks":[]}""")
    }

    /** A detector result for the frame at [tSec], arriving while [nowSec] was on screen. */
    fun detections(
        nowSec: Double,
        tSec: Double,
        detections: List<Detection>,
    ) {
        val boxes =
            detections.joinToString(",", "[", "]") { d ->
                val b = d.box
                val parts =
                    arrayListOf(
                        jsRound(b.x1).toString(),
                        jsRound(b.y1).toString(),
                        jsRound(b.x2).toString(),
                        jsRound(b.y2).toString(),
                        num(d.score, 2),
                    )
                d.color?.let {
                    parts.add(jsRound(it.hueDeg).toString())
                    parts.add(num(it.saturation, 2))
                }
                parts.joinToString(",", "[", "]")
            }
        val classIds = detections.joinToString(",") { it.classId.toString() }
        val cls = if (detections.isEmpty()) "" else ""","cls":[$classIds]"""
        records.add("""{"k":"d","now":${sec(nowSec)},"t":${sec(tSec)},"boxes":$boxes$cls}""")
    }

    fun toJson(meta: TrackLogMeta): String {
        val detector =
            """{"model":${q(meta.detectorModel)},"selected":${q(meta.detectorModel)},""" +
                """"inputSizePx":${meta.detectorInputSizePx},"backend":${q(meta.detectorBackend)},""" +
                """"gpu":null,"trial":false,"fallbackReason":null}"""
        val m =
            """{"clip":${q(meta.clip)},"widthPx":${meta.widthPx},"heightPx":${meta.heightPx},"options":{},""" +
                """"app":${q(meta.app)},"detector":$detector}"""
        val head = """{"format":"juggle-targets-track-log","version":1,"meta":$m,"records":["""
        return head + records.joinToString(",") + "]}"
    }

    private fun sec(t: Double): String = num(t, 3)

    private fun num(
        v: Double,
        places: Int,
    ): String {
        val s = String.format(Locale.US, "%.${places}f", v)
        // JSON numbers as JavaScript prints them: no trailing zeros
        val trimmed = if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
        return if (trimmed == "-0") "0" else trimmed
    }

    private fun q(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
