package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.Detection
import dev.jtrack.core.util.jsHypot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Replays a recorded web track log through [TrackManager] and [PeakDetector], the way `tools/replayPeaks.ts` does, and
 * writes the peaks it finds, for `tools/scorePeakList.ts` to score and to compare with the TypeScript run. Runs only
 * when `JTRACK_REPLAY_LOG` names a log (the logs are private, in `fixtures-private/logs/`; several are separated by
 * `|`); `JTRACK_REPLAY_OUT` names the peak list to write, or with several logs a directory that gets one file per log
 * (same name). `JTRACK_REPLAY_BOX_PEAKS=1` adds the app's [BoxPeakFinder], which the web app does not have (off by
 * default, so the peaks can be compared with the TypeScript run); `JTRACK_REPLAY_RISE_SEED=1` turns on the tracker's
 * rise seed ([RiseSeedOptions], also Android only). See `docs/android.md`.
 */
class ReplayLogTest {
    /** The rise seeds of the log being replayed, written next to its peaks. */
    private val seeds = mutableListOf<TrackEvent.RiseSeed>()

    /** The peaks of the log being replayed that the box finder added (the rest are the trail's). */
    private val fromBoxes = mutableListOf<Peak>()

    @Test
    fun `replays a recorded track log into a peak list`() {
        val logPath = System.getenv("JTRACK_REPLAY_LOG")
        assumeTrue("JTRACK_REPLAY_LOG is not set", logPath != null)
        val outPath = checkNotNull(System.getenv("JTRACK_REPLAY_OUT")) { "JTRACK_REPLAY_OUT is not set" }
        for (path in checkNotNull(logPath).split('|')) {
            val log = Json.parseToJsonElement(File(path).readText()).jsonObject
            val meta = log.getValue("meta").jsonObject
            val heightPx = meta.getValue("heightPx").jsonPrimitive.double
            val rejected = mutableListOf<PeakRejection>()
            val peaks = replay(heightPx, applyZone(log.getValue("records").jsonArray), rejected)
            val out = File(outPath)
            val peaksFile = if (out.isDirectory) File(out, File(path).name) else out
            peaksFile.writeText(peaksJson(peaks))
            fromBoxes.clear()
            // Why throws were not reported, as the app writes them into its log (`peakRejected` event records).
            File(peaksFile.path.removeSuffix(".json") + ".rejections.json").writeText(rejectionsJson(rejected))
            if (seeds.isNotEmpty()) {
                File(peaksFile.path.removeSuffix(".json") + ".seeds.json").writeText(
                    seeds.joinToString(",", "[", "]") {
                        """{"nowSec":${it.nowSec},"tSec":${it.tSec},"id":${it.id},"classId":${it.classId},""" +
                            """"boxes":${it.boxes},"apexSec":${it.apexSec},"newTrack":${it.newTrack}}"""
                    },
                )
                seeds.clear()
            }
        }
    }

    private fun replay(
        heightPx: Double,
        records: List<JsonObject>,
        rejected: MutableList<PeakRejection> = mutableListOf(),
    ): List<Peak> {
        // "1", or "<minBoxes>:<minLeadSec>" to try other settings.
        val seedEnv = System.getenv("JTRACK_REPLAY_RISE_SEED")
        val seed =
            when {
                seedEnv == "1" -> riseSeedOptionsForFrame(heightPx)
                seedEnv != null && ':' in seedEnv ->
                    seedEnv.split(':').let { (boxes, lead) ->
                        riseSeedOptionsForFrame(heightPx).copy(minBoxes = boxes.toInt(), minLeadSec = lead.toDouble())
                    }
                else -> null
            }
        val mgr =
            TrackManager(
                trackerOptionsForFrame(heightPx).copy(
                    riseSeed = seed,
                    onEvent = { e -> if (e is TrackEvent.RiseSeed) seeds.add(e) },
                ),
            )
        val boxPeaks =
            if (System.getenv("JTRACK_REPLAY_BOX_PEAKS") == "1") {
                BoxPeakFinder(boxOptions(heightPx), onAdded = { fromBoxes.add(it) })
            } else {
                null
            }
        // As the app does, unless JTRACK_REPLAY_LOW_HOOK=0: the finder's height rule tells the trail what is too low.
        val lowHook = boxPeaks?.takeIf { System.getenv("JTRACK_REPLAY_LOW_HOOK") != "0" }
        val detector =
            PeakDetector(
                peakOptionsForFrame(heightPx),
                onRejected = { rejected.add(it) },
                isTooLow = lowHook?.let { f -> { y: Double -> f.trailTooLow(y) } },
            )
        val found = mutableListOf<Peak>()
        // The live tracks (id, x, y) of the latest frame record: where a blob's live track was.
        var liveTracks: List<List<Double>> = emptyList()
        for (r in records) {
            when (r.str("k")) {
                "f" -> {
                    val t = r.num("t")
                    liveTracks =
                        r.getValue("tracks").jsonArray.map { tr ->
                            tr.jsonArray.take(3).map { it.jsonPrimitive.double }
                        }
                    mgr.advance(t)
                    val tracks = mgr.tracks
                    val g = mgr.gravityPxPerS2
                    val trailPeaks = detector.update(t, tracks, g)
                    found.addAll(boxPeaks?.update(t, trailPeaks, tracks, g) ?: trailPeaks)
                }
                "d" -> {
                    val balls = detectionsOf(r)
                    mgr.ingest(r.num("t"), balls)
                    boxPeaks?.detections(r.num("t"), balls)
                }
                "b" -> applyLiveBlob(mgr, r, liveTracks, heightPx)
            }
        }
        return found
    }

    /** The replay's IDs differ from the live ones once the tracker changes: give the blob to the nearest track. */
    private fun applyLiveBlob(
        mgr: TrackManager,
        r: JsonObject,
        liveTracks: List<List<Double>>,
        heightPx: Double,
    ) {
        val id = r.getValue("id").jsonPrimitive.int
        val x = r["x"]?.jsonPrimitive?.doubleOrNull ?: return
        val y = r["y"]?.jsonPrimitive?.doubleOrNull ?: return
        val live = liveTracks.firstOrNull { it[0].toInt() == id } ?: return
        var best: Pair<Int, Double>? = null
        for (t in mgr.tracks) {
            val d = jsHypot(t.xPx - live[1], t.yPx - live[2])
            val closest = best == null || d < best.second
            if (t.id > 0 && d < 0.06 * heightPx && closest) best = Pair(t.id, d)
        }
        best?.let { mgr.applyBlob(it.first, x, y, r.num("t")) }
    }

    /** The finder's options; `JTRACK_REPLAY_BOX_OPTS=<waitSec>:<minSideSec>` tries others. */
    private fun boxOptions(heightPx: Double): BoxPeakOptions {
        val o = boxPeakOptionsForFrame(heightPx)
        val v = System.getenv("JTRACK_REPLAY_BOX_OPTS")?.split(':') ?: return o
        return o.copy(waitSec = v[0].toDouble(), minSideSec = v[1].toDouble())
    }

    private fun detectionsOf(r: JsonObject): List<Detection> {
        val cls = r["cls"]?.jsonArray
        return r.getValue("boxes").jsonArray.mapIndexed { i, b ->
            val v = b.jsonArray.map { it.jsonPrimitive.double }
            Detection(Box(v[0], v[1], v[2], v[3]), v.getOrElse(4) { 0.0 }, cls?.getOrNull(i)?.jsonPrimitive?.int ?: 0)
        }
    }

    /**
     * The records as the tracker saw them live: boxes outside the zone in force are removed and blobs outside it read
     * as not found. Port of `applyZone` in `src/track/trackLog.ts`.
     */
    private fun applyZone(records: JsonArray): List<JsonObject> {
        var zone: Box? = null
        return records.map { e ->
            val r = e.jsonObject
            val z = zone
            when {
                r.str("k") == "z" -> {
                    zone = (r["zone"] as? JsonArray)?.let { a -> boxFromLog(a.map { it.jsonPrimitive.double }) }
                    r
                }
                z != null && r.str("k") == "d" && r.containsKey("boxes") -> zoneFilteredBoxes(z, r)
                z != null && r.str("k") == "b" -> {
                    val x = r["x"]?.jsonPrimitive?.doubleOrNull
                    val y = r["y"]?.jsonPrimitive?.doubleOrNull
                    if (x != null && y != null && !inZone(z, x, y)) {
                        JsonObject(r + mapOf("x" to JsonNull, "y" to JsonNull))
                    } else {
                        r
                    }
                }
                else -> r
            }
        }
    }

    private fun zoneFilteredBoxes(
        zone: Box,
        r: JsonObject,
    ): JsonObject {
        val boxes = r.getValue("boxes").jsonArray
        val cls = r["cls"] as? JsonArray
        val keep =
            boxes.indices.filter { i ->
                val b = boxFromLog(boxes[i].jsonArray.map { it.jsonPrimitive.double })
                inZone(zone, (b.x1 + b.x2) / 2, (b.y1 + b.y2) / 2)
            }
        val out = r.toMutableMap()
        out["boxes"] = JsonArray(keep.map { boxes[it] })
        if (cls != null) out["cls"] = JsonArray(keep.map { cls.getOrElse(it) { JsonPrimitive(0) } })
        return JsonObject(out)
    }

    private fun boxFromLog(v: List<Double>) =
        Box(
            v.getOrElse(0) {
                0.0
            },
            v.getOrElse(1) { 0.0 },
            v.getOrElse(2) { 0.0 },
            v.getOrElse(3) { 0.0 },
        )

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.num(key: String): Double = getValue(key).jsonPrimitive.double

    private fun rejectionsJson(list: List<PeakRejection>): String =
        list.joinToString(",", "[", "]") {
            """{"reason":"${it.reason.json}","nowSec":${it.nowSec},"id":${it.trackId},"apexSec":${it.apexSec},""" +
                """"ageSec":${it.ageSec},"rmsPx":${it.rmsPx},"limitPx":${it.limitPx},"stale":${it.stale},""" +
                """"pointsSinceGap":${it.pointsSinceGap}}"""
        }

    private fun peaksJson(peaks: List<Peak>): String =
        peaks.joinToString(",", "[", "]") {
            """{"tSec":${it.tSec},"detSec":${it.detectedSec},"xPx":${it.xPx},"yPx":${it.yPx},"trackId":${it.trackId},""" +
                """"classId":${it.classId},""" +
                """"fromBoxes":${fromBoxes.any { b -> b === it }}}"""
        }
}
