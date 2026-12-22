package dev.jtrack.core.labeler

import dev.jtrack.core.util.asFinite
import dev.jtrack.core.util.asString
import dev.jtrack.core.util.jsToFixed
import dev.jtrack.core.util.jsonNumber
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.hypot

/*
 * Ground-truth peaks for a clip (web SPEC 3.7), a port of `src/peaks/peakLabels.ts`: where and when each throw really
 * reached its apex, marked by hand. The same file as the web peak labeler writes (`peaks/<clip stem>.json`), so
 * `eval:peaks` and `tools/scoreLiveRound.py` read marks made on the phone. Positions are upright, unmirrored video px;
 * times are frame presentation times in seconds.
 */

data class PeakLabel(
    /** Presentation time of the frame the apex was marked on, seconds. */
    val tSec: Double,
    /** The ball's center at the apex, video px. */
    val xPx: Double,
    val yPx: Double,
)

data class ClipPeaks(
    val clip: String,
    val videoWidthPx: Double,
    val videoHeightPx: Double,
    /** Sorted by tSec, then xPx. */
    val peaks: List<PeakLabel>,
)

/** Two labels on one frame closer than this are the same apex marked twice. */
const val DUPLICATE_RADIUS_PX = 20.0

/** A tap this close to a label (video px) selects it, e.g. to delete it. */
const val PICK_RADIUS_PX = 40.0

fun emptyPeaks(
    clip: String,
    videoWidthPx: Double,
    videoHeightPx: Double,
) = ClipPeaks(clip, videoWidthPx, videoHeightPx, emptyList())

private val byTime = compareBy<PeakLabel>({ it.tSec }, { it.xPx })

private fun same(
    p: PeakLabel,
    label: PeakLabel,
) = keyMicros(p.tSec) == keyMicros(label.tSec) && p.xPx == label.xPx && p.yPx == label.yPx

/** Adds a label. One already on the same frame within [DUPLICATE_RADIUS_PX] is replaced (a re-tap to correct it). */
fun ClipPeaks.addPeak(label: PeakLabel): ClipPeaks {
    val kept =
        peaks.filter {
            keyMicros(it.tSec) != keyMicros(label.tSec) ||
                hypot(it.xPx - label.xPx, it.yPx - label.yPx) >= DUPLICATE_RADIUS_PX
        }
    return copy(peaks = (kept + label).sortedWith(byTime))
}

/** True if a label with exactly these values is in the data. */
fun ClipPeaks.hasPeak(label: PeakLabel): Boolean = peaks.any { same(it, label) }

/** The labels of [added] (in order) that are still in the data: undo bookkeeping after edits. */
fun ClipPeaks.pruneAdded(added: List<PeakLabel>): List<PeakLabel> = added.filter { hasPeak(it) }

/** Removes one label (matched by value). Returns the data unchanged if it isn't there. */
fun ClipPeaks.removePeak(label: PeakLabel): ClipPeaks {
    val i = peaks.indexOfFirst { same(it, label) }
    if (i < 0) return this
    return copy(peaks = peaks.filterIndexed { j, _ -> j != i })
}

/** The label on frame [tSec] nearest to (xPx, yPx) within [maxPx], or null. */
fun ClipPeaks.pickPeak(
    tSec: Double,
    xPx: Double,
    yPx: Double,
    maxPx: Double = PICK_RADIUS_PX,
): PeakLabel? {
    var best: PeakLabel? = null
    var bestPx = maxPx
    for (p in peaks) {
        if (keyMicros(p.tSec) != keyMicros(tSec)) continue
        val d = hypot(p.xPx - xPx, p.yPx - yPx)
        if (d <= bestPx) {
            best = p
            bestPx = d
        }
    }
    return best
}

/** Labels within [windowSec] of [tSec] (either side), for drawing the neighbors. */
fun ClipPeaks.peaksNear(
    tSec: Double,
    windowSec: Double,
): List<PeakLabel> = peaks.filter { abs(it.tSec - tSec) <= windowSec }

/** The first label strictly after (direction 1) or before (-1) [tSec], or null. */
fun ClipPeaks.neighborPeak(
    tSec: Double,
    direction: Int,
): PeakLabel? {
    val t = keyMicros(tSec)
    return if (direction >
        0
    ) {
        peaks.firstOrNull { keyMicros(it.tSec) > t }
    } else {
        peaks.lastOrNull { keyMicros(it.tSec) < t }
    }
}

/** Validates a parsed peaks file; throws [IllegalArgumentException] with the reason. Sorts the labels. */
fun parsePeaks(json: JsonElement): ClipPeaks {
    fun bad(what: String): Nothing = throw IllegalArgumentException("Invalid peaks file: $what")
    val o = json as? JsonObject ?: bad("not an object")
    if (o["version"].asFinite() != 1.0) bad("unsupported version")
    val clip = o["clip"].asString() ?: bad("clip")
    val w = o["videoWidthPx"].asFinite() ?: bad("size")
    val h = o["videoHeightPx"].asFinite() ?: bad("size")
    val peaks = o["peaks"] as? JsonArray ?: bad("peaks")
    val parsed =
        peaks.map { p ->
            val po = p as? JsonObject ?: bad("peak")
            val t = po["tSec"].asFinite()
            val x = po["xPx"].asFinite()
            val y = po["yPx"].asFinite()
            if (t == null || x == null || y == null) bad("peak fields")
            PeakLabel(t, x, y)
        }
    return ClipPeaks(clip, w, h, parsed.sortedWith(byTime))
}

fun parsePeaks(text: String): ClipPeaks = parsePeaks(Json.parseToJsonElement(text))

fun peaksJson(data: ClipPeaks): JsonObject =
    JsonObject(
        mapOf(
            "version" to JsonPrimitive(1),
            "clip" to JsonPrimitive(data.clip),
            "videoWidthPx" to jsonNumber(data.videoWidthPx),
            "videoHeightPx" to jsonNumber(data.videoHeightPx),
            "peaks" to
                JsonArray(
                    data.peaks.map {
                        JsonObject(
                            mapOf(
                                "tSec" to jsonNumber(it.tSec),
                                "xPx" to jsonNumber(it.xPx),
                                "yPx" to jsonNumber(it.yPx),
                            ),
                        )
                    },
                ),
        ),
    )

/** The file's text, laid out like the web's `JSON.stringify(data, null, 1)`. */
fun serializePeaks(data: ClipPeaks): String = toFileText(peaksJson(data))

/** "37 peaks, 3.0 s – 44.0 s": what the labeler's status line says. */
fun peaksSummary(data: ClipPeaks): String {
    val first = data.peaks.firstOrNull() ?: return "no peaks yet"
    val last = data.peaks.last()
    val n = data.peaks.size
    return "$n peak${if (n == 1) "" else "s"}, ${jsToFixed(first.tSec, 1)} s – ${jsToFixed(last.tSec, 1)} s"
}
