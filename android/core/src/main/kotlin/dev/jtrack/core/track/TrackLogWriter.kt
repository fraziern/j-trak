package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import kotlin.math.ceil
import kotlin.math.floor

/** What a log says about where it came from; see `TrackLogMeta` in the web `src/track/trackLog.ts`. */
data class TrackLogMeta(
    val clip: String,
    val widthPx: Int,
    val heightPx: Int,
    val app: String,
    val detectorModel: String,
    val detectorInputSizePx: Int,
    val detectorBackend: String,
    /** The tracker options in force as a JSON object (see [trackerOptionsJson]), so the run can be reproduced. */
    val optionsJson: String = "{}",
)

/** What scoring did with a peak: hit, miss, ignored as a low pass, or not scored (targets off). */
enum class PeakOutcome(
    val json: String,
) {
    HIT("hit"),
    MISS("miss"),
    LOW("low"),
    OFF("off"),
}

/** The circle a peak was scored against, and the peak's distance to its center. */
data class ScoredTarget(
    val xPx: Double,
    val yPx: Double,
    val radiusPx: Double,
    val distPx: Double,
)

/** One record of the log: its kind letter (`f`, `d`, `b`, `e`, `n`, `z`, `p`) and its JSON. */
class LogRecord internal constructor(
    internal val kind: Char,
    internal var json: String,
)

/**
 * Writes the web app's track log (`format: juggle-targets-track-log`, version 1), the same records in the same order
 * with the same rounding as `TrackLog` in `src/track/trackLog.ts`, so the web eval tools score native runs unchanged.
 * Pure: times are media times in seconds, positions are unmirrored upright video pixels. Like the web log it keeps the
 * most recent [maxRecords], dropping the oldest in blocks (the zone in force survives).
 */
class TrackLogWriter(
    private val maxRecords: Int = DEFAULT_MAX_RECORDS,
) {
    private val records = ArrayList<LogRecord>()

    /** The zone last recorded, as JSON; null before the first. */
    private var lastZone: String? = null

    val length: Int get() = records.size

    fun clear() {
        records.clear()
        lastZone = null
    }

    /** The tracks after advancing to the frame at [tSec]. */
    fun frame(
        tSec: Double,
        tracks: List<Track> = emptyList(),
    ) {
        val list =
            tracks.joinToString(",", "[", "]") { t ->
                val letter =
                    when (t.status) {
                        TrackStatus.TENTATIVE -> "t"
                        TrackStatus.ACTIVE -> "a"
                        TrackStatus.DORMANT -> "h"
                    }
                "[${t.id},${num(t.xPx, 0)},${num(t.yPx, 0)},${num(t.vxPxPerS, 0)},${num(t.vyPxPerS, 0)}," +
                    "\"$letter\",${sec(t.coastSec)}]"
            }
        add('f', """{"k":"f","t":${sec(tSec)},"tracks":$list}""")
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
                    arrayListOf(num(b.x1, 0), num(b.y1, 0), num(b.x2, 0), num(b.y2, 0), num(d.score, 2))
                // The box's LED color, when it has one: hue in degrees, saturation 0-1.
                d.color?.let {
                    parts.add(num(it.hueDeg, 0))
                    parts.add(num(it.saturation, 2))
                }
                parts.joinToString(",", "[", "]")
            }
        val cls =
            if (detections.isEmpty()) "" else ""","cls":${detections.joinToString(",", "[", "]") { "${it.classId}" }}"""
        add('d', """{"k":"d","now":${sec(nowSec)},"t":${sec(tSec)},"boxes":$boxes$cls}""")
    }

    /** A color-search answer: the blob found for track [id], or null when it found none. */
    fun blob(
        nowSec: Double,
        tSec: Double,
        id: Int,
        blob: Blob?,
    ) {
        val where =
            if (blob ==
                null
            ) {
                """"x":null,"y":null,"px":null"""
            } else {
                """"x":${num(blob.xPx, 0)},"y":${num(blob.yPx, 0)},"px":${blob.pixels}"""
            }
        add('b', """{"k":"b","now":${sec(nowSec)},"t":${sec(tSec)},"id":$id,$where}""")
    }

    /** A tracker decision, as the web log writes it (numbers rounded: 3 places for `...Sec` fields, else whole). */
    fun event(e: TrackEvent) {
        add('e', eventJson(e))
    }

    /**
     * A throw the peak detector did not report, and why. Written as an `e` record of kind `peakRejected`, which the
     * web tools ignore (they pick `e` records by kind).
     */
    fun peakRejected(r: PeakRejection) {
        val fields = StringBuilder()
        fields.append(""","apexSec":${r.apexSec?.let { sec(it) } ?: "null"}""")
        r.ageSec?.let { fields.append(""","ageSec":${sec(it)}""") }
        r.rmsPx?.let { fields.append(""","rmsPx":${num(it, 1)}""") }
        r.limitPx?.let { fields.append(""","limitPx":${num(it, 1)}""") }
        r.stale?.let { fields.append(""","stale":$it""") }
        r.pointsSinceGap?.let { fields.append(""","pointsSinceGap":$it""") }
        add(
            'e',
            """{"k":"e","kind":"peakRejected","reason":"${r.reason.json}","nowSec":${sec(r.nowSec)},"id":${r.trackId}$fields}""",
        )
    }

    /** A peak that the trail missed and the detector's boxes gave ([BoxPeakFinder]); its `p` record follows. */
    fun peakFromBoxes(p: Peak) {
        add(
            'e',
            """{"k":"e","kind":"peakFromBoxes","nowSec":${sec(p.detectedSec)},"id":${p.trackId},""" +
                """"apexSec":${sec(p.tSec)},"classId":${p.classId},"boxes":${p.samples}}""",
        )
    }

    /** A trail peak the app dropped for being too low to be a throw's apex (`BoxPeakFinder`). */
    fun peakTooLow(p: Peak) {
        add(
            'e',
            """{"k":"e","kind":"peakTooLow","nowSec":${sec(p.detectedSec)},"id":${p.trackId},""" +
                """"apexSec":${sec(p.tSec)},"classId":${p.classId},"x":${num(p.xPx, 1)},"y":${num(p.yPx, 1)}}""",
        )
    }

    /** A peak and its outcome; [target] is the circle it was scored against, if it was. */
    fun peak(
        peak: Peak,
        outcome: PeakOutcome,
        target: ScoredTarget? = null,
    ): LogRecord {
        val record = LogRecord('p', peakJson(peak, outcome, target))
        add(record)
        return record
    }

    /** Rewrites a logged peak that was scored again. */
    fun rescorePeak(
        record: LogRecord,
        peak: Peak,
        outcome: PeakOutcome,
        target: ScoredTarget? = null,
    ) {
        record.json = peakJson(peak, outcome, target)
    }

    fun note(
        tSec: Double,
        what: String,
    ) {
        add('n', """{"k":"n","t":${sec(tSec)},"what":${quote(what)}}""")
    }

    /** The tracking zone in force; recorded only when it changes. */
    fun zone(
        tSec: Double,
        zone: Box?,
    ) {
        val value =
            if (zone == null) {
                "null"
            } else {
                "[${num(zone.x1, 0)},${num(zone.y1, 0)},${num(zone.x2, 0)},${num(zone.y2, 0)}]"
            }
        if (value == lastZone) return
        lastZone = value
        add('z', """{"k":"z","t":${sec(tSec)},"zone":$value}""")
    }

    /** The whole log as JSON text. */
    fun toJson(meta: TrackLogMeta): String {
        val detector =
            """{"model":${quote(meta.detectorModel)},"selected":${quote(meta.detectorModel)},""" +
                """"inputSizePx":${meta.detectorInputSizePx},"backend":${quote(meta.detectorBackend)},""" +
                """"gpu":null,"trial":false,"fallbackReason":null}"""
        val m =
            """{"clip":${quote(meta.clip)},"widthPx":${meta.widthPx},"heightPx":${meta.heightPx},""" +
                """"options":${meta.optionsJson},"app":${quote(meta.app)},"detector":$detector}"""
        val head = """{"format":"juggle-targets-track-log","version":1,"meta":$m,"records":["""
        return head + records.joinToString(",") { it.json } + "]}"
    }

    private fun peakJson(
        p: Peak,
        outcome: PeakOutcome,
        target: ScoredTarget?,
    ): String {
        val head =
            """{"k":"p","t":${sec(p.tSec)},"det":${sec(p.detectedSec)},"id":${p.trackId},"cls":${p.classId},""" +
                """"x":${num(p.xPx, 1)},"y":${num(p.yPx, 1)},"rms":${num(p.rmsPx, 1)},"res":"${outcome.json}""""
        val tail =
            if (target == null) {
                ""
            } else {
                ""","tx":${num(target.xPx, 1)},"ty":${num(target.yPx, 1)},"r":${num(target.radiusPx, 1)},""" +
                    """"d":${num(target.distPx, 1)}"""
            }
        return "$head$tail}"
    }

    private fun eventJson(e: TrackEvent): String =
        when (e) {
            is TrackEvent.Restart ->
                """{"k":"e","kind":"restart","cause":"${e.cause.name.lowercase()}","nowSec":${sec(e.nowSec)},""" +
                    """"tSec":${sec(e.tSec)},"id":${e.id},"fromXPx":${num(e.fromXPx, 0)},""" +
                    """"fromYPx":${num(e.fromYPx, 0)},""" +
                    """"toXPx":${num(e.toXPx, 0)},"toYPx":${num(e.toYPx, 0)},"vxPxPerS":${num(e.vxPxPerS, 0)},""" +
                    """"vyPxPerS":${num(e.vyPxPerS, 0)},"guessedVelocity":${e.guessedVelocity}}"""
            is TrackEvent.BlobIgnored ->
                """{"k":"e","kind":"blobIgnored","reason":"${e.reason.name.lowercase()}","nowSec":${sec(e.nowSec)},""" +
                    """"tSec":${sec(e.tSec)},"id":${e.id},"xPx":${num(e.xPx, 0)},"yPx":${num(e.yPx, 0)},""" +
                    """"offPathPx":${num(e.offPathPx, 0)}}"""
            is TrackEvent.RiseSeed ->
                """{"k":"e","kind":"riseSeed","nowSec":${sec(e.nowSec)},"tSec":${sec(e.tSec)},"id":${e.id},""" +
                    """"classId":${e.classId},"boxes":${e.boxes},"apexSec":${sec(e.apexSec)},"newTrack":${e.newTrack}}"""
            is TrackEvent.Birth ->
                """{"k":"e","kind":"birth","nowSec":${sec(e.nowSec)},"xPx":${num(e.xPx, 0)},"yPx":${num(e.yPx, 0)},""" +
                    """"classId":${e.classId}}"""
            is TrackEvent.Reclaim ->
                """{"k":"e","kind":"reclaim","nowSec":${sec(e.nowSec)},"id":${e.id},"classId":${e.classId},""" +
                    """"parkedSec":${sec(e.parkedSec)}}"""
            is TrackEvent.Death ->
                """{"k":"e","kind":"death","reason":"${e.reason.name.lowercase()}",""" +
                    """"nowSec":${sec(e.nowSec)},"id":${e.id},""" +
                    """"xPx":${num(e.xPx, 0)},"yPx":${num(e.yPx, 0)},"classId":${e.classId},""" +
                    """"speedPxPerS":${num(e.speedPxPerS, 0)},"unseenSec":${sec(e.unseenSec)},""" +
                    """"lastXPx":${num(e.lastXPx, 0)},"lastYPx":${num(e.lastYPx, 0)}}"""
        }

    private fun add(
        kind: Char,
        json: String,
    ) {
        add(LogRecord(kind, json))
    }

    private fun add(record: LogRecord) {
        records.add(record)
        if (records.size > maxRecords) {
            val dropCount = ceil(maxRecords / DROP_FRACTION).toInt()
            val dropped = records.subList(0, dropCount)
            // The zone in force at the new start must survive, or a replay would begin without it.
            val zone = dropped.lastOrNull { it.kind == 'z' }
            dropped.clear()
            if (zone != null) records.add(0, zone)
        }
    }

    private fun sec(t: Double): String = num(t, 3)

    private companion object {
        const val DEFAULT_MAX_RECORDS = 120_000
        const val DROP_FRACTION = 10.0
    }
}

/** A color-search result: where the blob was and how many colored pixels it had. */
data class Blob(
    val xPx: Double,
    val yPx: Double,
    val pixels: Int,
)

/**
 * A number as the web log writes it: rounded to [places] decimals with `Math.round` (halves up), printed as JavaScript
 * prints it (no trailing zeros, no "-0"), or `null` when it is not finite (as `JSON.stringify` does).
 */
internal fun num(
    v: Double,
    places: Int,
): String {
    if (!v.isFinite()) return "null"
    var m = 1.0
    repeat(places) { m *= 10 }
    val r = floor(v * m + 0.5) / m
    val s = String.format(java.util.Locale.US, "%.${places}f", r)
    val trimmed = if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
    return if (trimmed == "-0") "0" else trimmed
}

private fun quote(s: String): String {
    val sb = StringBuilder("\"")
    for (c in s) {
        when {
            c == '\\' -> sb.append("\\\\")
            c == '"' -> sb.append("\\\"")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c == '\b' -> sb.append("\\b")
            c == '\u000C' -> sb.append("\\f")
            c < ' ' -> sb.append("\\u" + c.code.toString(16).padStart(4, '0'))
            else -> sb.append(c)
        }
    }
    return sb.append('"').toString()
}
