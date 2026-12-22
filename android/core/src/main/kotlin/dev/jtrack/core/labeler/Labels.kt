package dev.jtrack.core.labeler

import dev.jtrack.core.detect.ballColorNames
import dev.jtrack.core.util.asFinite
import dev.jtrack.core.util.asString
import dev.jtrack.core.util.jsonNumber
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.floor

/*
 * Label data for the ball labeler (web SPEC 4.1), a port of `src/labeler/labels.ts`: the same JSON file, so a clip
 * labeled on the phone opens in the web labeler and feeds `training/build_dataset.py`, and the other way round. Boxes
 * are in upright, unmirrored source-video pixels. One file per clip: `labels/<clip stem>.json`.
 */

/** One ball's box: [ball] is a name from [ballColorNames]. */
data class LabelBox(
    val ball: String,
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
)

/** An accepted frame. Zero boxes is a valid label: a frame with no visible ball (a negative example). */
data class FrameLabel(
    /** The frame's presentation time (the web's rVFC mediaTime), seconds. */
    val tSec: Double,
    val boxes: List<LabelBox>,
)

data class ClipLabels(
    val clip: String,
    val videoWidthPx: Double,
    val videoHeightPx: Double,
    /** Accepted frames, sorted by tSec, unique by [frameKey]. */
    val frames: List<FrameLabel>,
)

/** Stable id for a frame: its presentation time in whole microseconds, zero-padded (the JPEG's file name). */
fun frameKey(tSec: Double): String = keyMicros(tSec).toString().padStart(FRAME_KEY_DIGITS, '0')

/** JavaScript's `Math.round(tSec * 1e6)` for the times we see (never negative). */
internal fun keyMicros(tSec: Double): Long = floor(tSec * MICROS_PER_SEC + HALF).toLong()

/** True when both times are the same frame (the same [frameKey]). */
fun sameFrame(
    aSec: Double,
    bSec: Double,
): Boolean = keyMicros(aSec) == keyMicros(bSec)

fun emptyLabels(
    clip: String,
    videoWidthPx: Double,
    videoHeightPx: Double,
) = ClipLabels(clip, videoWidthPx, videoHeightPx, emptyList())

fun ClipLabels.findFrame(tSec: Double): FrameLabel? {
    val key = keyMicros(tSec)
    return frames.firstOrNull { keyMicros(it.tSec) == key }
}

/** Adds or replaces the label for this frame, keeping frames sorted. */
fun ClipLabels.upsertFrame(frame: FrameLabel): ClipLabels {
    val key = keyMicros(frame.tSec)
    val kept = frames.filter { keyMicros(it.tSec) != key }
    return copy(frames = (kept + frame.copy(boxes = frame.boxes.toList())).sortedBy { it.tSec })
}

fun ClipLabels.removeFrame(tSec: Double): ClipLabels {
    val key = keyMicros(tSec)
    return copy(frames = frames.filter { keyMicros(it.tSec) != key })
}

/** The two closest accepted frames before tSec, nearest first. */
fun ClipLabels.previousFrames(tSec: Double): List<FrameLabel> {
    val key = keyMicros(tSec)
    return frames.filter { keyMicros(it.tSec) < key }.takeLast(2).reversed()
}

/** Validates a parsed labels file; throws [IllegalArgumentException] with a readable message if it isn't one. */
fun parseLabels(json: JsonElement): ClipLabels {
    fun bad(what: String): Nothing = throw IllegalArgumentException("Invalid labels file: $what")
    val o = json as? JsonObject ?: bad("not an object")
    if (o["version"].asFinite() != 1.0) bad("unsupported version")
    val clip = o["clip"].asString() ?: bad("clip")
    val w = o["videoWidthPx"].asFinite() ?: bad("size")
    val h = o["videoHeightPx"].asFinite() ?: bad("size")
    val frames = o["frames"] as? JsonArray ?: bad("frames")
    val parsed =
        frames.map { f ->
            val fr = f as? JsonObject ?: bad("frame")
            val tSec = fr["tSec"].asFinite() ?: bad("frame fields")
            val boxes = fr["boxes"] as? JsonArray ?: bad("frame fields")
            FrameLabel(
                tSec,
                boxes.map { b ->
                    val bx = b as? JsonObject ?: bad("box")
                    val ball = bx["ball"].asString()?.takeIf { it in ballColorNames } ?: bad("box ball")
                    val c = listOf("x1", "y1", "x2", "y2").map { bx[it].asFinite() ?: bad("box coordinates") }
                    LabelBox(ball, c[0], c[1], c[2], c[3])
                },
            )
        }
    return ClipLabels(clip, w, h, parsed.sortedBy { it.tSec })
}

fun parseLabels(text: String): ClipLabels = parseLabels(Json.parseToJsonElement(text))

fun labelsJson(labels: ClipLabels): JsonObject =
    JsonObject(
        mapOf(
            "version" to JsonPrimitive(1),
            "clip" to JsonPrimitive(labels.clip),
            "videoWidthPx" to jsonNumber(labels.videoWidthPx),
            "videoHeightPx" to jsonNumber(labels.videoHeightPx),
            "frames" to
                JsonArray(
                    labels.frames.map { f ->
                        JsonObject(
                            mapOf(
                                "tSec" to jsonNumber(f.tSec),
                                "boxes" to
                                    JsonArray(
                                        f.boxes.map { b ->
                                            JsonObject(
                                                mapOf(
                                                    "ball" to JsonPrimitive(b.ball),
                                                    "x1" to jsonNumber(b.x1),
                                                    "y1" to jsonNumber(b.y1),
                                                    "x2" to jsonNumber(b.x2),
                                                    "y2" to jsonNumber(b.y2),
                                                ),
                                            )
                                        },
                                    ),
                            ),
                        )
                    },
                ),
        ),
    )

/** The file's text, laid out like the web labeler's `JSON.stringify(labels, null, 1)`. */
fun serializeLabels(labels: ClipLabels): String = toFileText(labelsJson(labels))

/** Pretty JSON with a final newline, as the web's dev server writes its files. */
internal fun toFileText(json: JsonElement): String = labelerJson.encodeToString(JsonElement.serializer(), json) + "\n"

/** The file's stem: the clip name without its extension (`labels/<stem>.json`, `peaks/<stem>.json`). */
fun clipStem(clip: String): String = clip.substringBeforeLast('.')

@OptIn(ExperimentalSerializationApi::class)
internal val labelerJson =
    Json {
        prettyPrint = true
        prettyPrintIndent = " "
    }

private const val FRAME_KEY_DIGITS = 10
private const val MICROS_PER_SEC = 1e6
private const val HALF = 0.5
