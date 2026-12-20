package dev.jtrack.core.game

import dev.jtrack.core.track.Peak
import dev.jtrack.core.util.asBoolean
import dev.jtrack.core.util.asFinite
import dev.jtrack.core.util.asNumber
import dev.jtrack.core.util.asString
import dev.jtrack.core.util.jsonNumber
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What is kept of a finished round besides its record (SPEC 8.3 of the web app): its throws, trail arcs, the start
 * still and the numbers the round dashboard shows, so the dashboard can be opened again from the history. Also the
 * export file of the history. Port of `src/game/roundDetail.ts`. Pure: no storage. The text is the web app's export
 * file, so a history exported from either app imports into the other.
 */
data class RoundDetail(
    val throws: List<RoundThrow>,
    /** Seconds of footage the round covered. */
    val endSec: Double,
    val mode: ScoreMode,
    val mirrored: Boolean,
    val targets: TargetPair?,
    val frameWidthPx: Double,
    val frameHeightPx: Double,
    /** A data URL of the frame at the start of the round, or null. */
    val stillUrl: String?,
    val arcs: List<Arc>,
    val summary: StatsSummary,
    val metronomeBpm: Double? = null,
)

/** A round as stored and exported: its record, and its detail when it was kept. */
data class StoredRound(
    val record: RoundRecord,
    val detail: RoundDetail?,
)

const val EXPORT_VERSION = 1

private fun JsonElement?.sideOf(): Side? =
    when (asString()) {
        "left" -> Side.LEFT
        "right" -> Side.RIGHT
        else -> null
    }

@Suppress("ReturnCount")
internal fun parseThrow(v: JsonElement): RoundThrow? {
    val o = v as? JsonObject ?: return null
    return RoundThrow(
        tSec = o["tSec"].asFinite() ?: return null,
        segment = o["segment"].asFinite()?.toInt() ?: return null,
        side = o["side"].sideOf() ?: return null,
        hit = o["hit"].asBoolean() ?: return null,
        score = o["score"].asFinite()?.toInt() ?: return null,
        xPx = o["xPx"].asFinite() ?: return null,
        yPx = o["yPx"].asFinite() ?: return null,
        upRadii = o["upRadii"].asFinite() ?: return null,
        outRadii = o["outRadii"].asFinite() ?: return null,
    )
}

private fun parseCircle(v: JsonElement?): Circle? {
    val o = v as? JsonObject ?: return null
    val r = o["radiusPx"].asFinite() ?: return null
    if (r <= 0) return null
    return Circle(o["xPx"].asFinite() ?: return null, o["yPx"].asFinite() ?: return null, r)
}

private fun JsonElement?.maybe(): Pair<Boolean, Double?> =
    if (this is JsonNull) Pair(true, null) else asFinite().let { Pair(it != null, it) }

private fun parseSide(v: JsonElement?): SideSummary? {
    val o = v as? JsonObject ?: return null
    val (ok, accuracy) = o["accuracy"].maybe()
    if (!ok) return null
    return SideSummary(
        scored = o["scored"].asFinite()?.toInt() ?: return null,
        hits = o["hits"].asFinite()?.toInt() ?: return null,
        score = o["score"].asFinite()?.toInt() ?: return null,
        accuracy = accuracy,
    )
}

/** Every field of a [StatsSummary]: the dashboard reads them all. */
@Suppress("ReturnCount")
internal fun parseSummary(v: JsonElement?): StatsSummary? {
    val o = v as? JsonObject ?: return null
    val (okA, accuracy) = o["accuracy"].maybe()
    val (okM, meanScore) = o["meanScore"].maybe()
    val (okS, heightStd) = o["heightStdPx"].maybe()
    val (okB, heightBias) = o["heightBiasPx"].maybe()
    val optionalsOk = okA && okM && okS && okB
    if (!optionalsOk) return null

    fun whole(key: String) = o[key].asFinite()?.toInt()
    return StatsSummary(
        scored = whole("scored") ?: return null,
        hits = whole("hits") ?: return null,
        misses = whole("misses") ?: return null,
        accuracy = accuracy,
        meanScore = meanScore,
        totalScore = whole("totalScore") ?: return null,
        streak = whole("streak") ?: return null,
        bestStreak = whole("bestStreak") ?: return null,
        left = parseSide(o["left"]) ?: return null,
        right = parseSide(o["right"]) ?: return null,
        heightStdPx = heightStd,
        heightBiasPx = heightBias,
        onTempo = whole("onTempo") ?: return null,
        fast = whole("fast") ?: return null,
        slow = whole("slow") ?: return null,
    )
}

private fun parsePeak(v: JsonElement?): Peak? {
    val o = v as? JsonObject ?: return null
    return Peak(
        trackId = o["trackId"].asFinite()?.toInt() ?: 0,
        classId = o["classId"].asFinite()?.toInt() ?: 0,
        tSec = o["tSec"].asFinite() ?: return null,
        xPx = o["xPx"].asFinite() ?: 0.0,
        yPx = o["yPx"].asFinite() ?: 0.0,
        detectedSec = o["detectedSec"].asFinite() ?: 0.0,
        rmsPx = o["rmsPx"].asFinite() ?: 0.0,
        samples = o["samples"].asFinite()?.toInt() ?: 0,
    )
}

@Suppress("ReturnCount")
private fun parseArc(v: JsonElement): Arc? {
    val o = v as? JsonObject ?: return null
    val direction =
        when (o["direction"].asString()) {
            "ltr" -> ArcDirection.LTR
            "rtl" -> ArcDirection.RTL
            else -> return null
        }
    val points =
        (o["points"] as? JsonArray)?.map {
            val p = it as? JsonObject ?: return null
            Pt(p["xPx"].asFinite() ?: return null, p["yPx"].asFinite() ?: return null)
        } ?: return null
    return Arc(
        peak = parsePeak(o["peak"]) ?: return null,
        direction = direction,
        points = points,
        startSec = o["startSec"].asFinite() ?: return null,
        endSec = o["endSec"].asFinite() ?: return null,
    )
}

/**
 * A stored or imported detail if it has the shape the dashboard needs, else null. The check is for the fields the
 * dashboard reads; a file from elsewhere must not be able to break it.
 */
@Suppress("ReturnCount")
fun parseDetail(v: JsonElement?): RoundDetail? {
    val o = v as? JsonObject ?: return null
    val throwsRaw = o["throws"] as? JsonArray ?: return null
    val arcsRaw = o["arcs"] as? JsonArray ?: return null
    val throws = throwsRaw.map { parseThrow(it) ?: return null }
    val arcs = arcsRaw.map { parseArc(it) ?: return null }
    val endSec = o["endSec"].asFinite() ?: return null
    val mode = ScoreMode.fromCode(o["mode"].asString()) ?: return null
    val mirrored = o["mirrored"].asBoolean() ?: return null
    val frame = o["frame"] as? JsonObject ?: return null
    val w = frame["widthPx"].asFinite() ?: return null
    val h = frame["heightPx"].asFinite() ?: return null
    if (w <= 0 || h <= 0) return null
    val targets =
        when (val t = o["targets"]) {
            is JsonNull -> null
            is JsonObject -> TargetPair(parseCircle(t["left"]) ?: return null, parseCircle(t["right"]) ?: return null)
            else -> return null
        }
    val still =
        when (val s = o["stillUrl"]) {
            is JsonNull -> null
            else -> s.asString()?.takeIf { it.startsWith("data:image/") } ?: return null
        }
    val bpm =
        when (val b = o["metronomeBpm"]) {
            null -> null
            else -> b.asFinite() ?: return null
        }
    return RoundDetail(
        throws = throws,
        endSec = endSec,
        mode = mode,
        mirrored = mirrored,
        targets = targets,
        frameWidthPx = w,
        frameHeightPx = h,
        stillUrl = still,
        arcs = arcs,
        summary = parseSummary(o["summary"]) ?: return null,
        metronomeBpm = bpm,
    )
}

private fun orNull(x: Double?): JsonElement = if (x == null) JsonNull else jsonNumber(x)

private fun throwJson(t: RoundThrow) =
    buildJsonObject {
        put("tSec", jsonNumber(t.tSec))
        put("segment", t.segment)
        put("side", if (t.side == Side.LEFT) "left" else "right")
        put("hit", t.hit)
        put("score", t.score)
        put("xPx", jsonNumber(t.xPx))
        put("yPx", jsonNumber(t.yPx))
        put("upRadii", jsonNumber(t.upRadii))
        put("outRadii", jsonNumber(t.outRadii))
    }

private fun circleJson(c: Circle) =
    buildJsonObject {
        put("xPx", jsonNumber(c.xPx))
        put("yPx", jsonNumber(c.yPx))
        put("radiusPx", jsonNumber(c.radiusPx))
    }

private fun sideJson(s: SideSummary) =
    buildJsonObject {
        put("scored", s.scored)
        put("hits", s.hits)
        put("score", s.score)
        put("accuracy", orNull(s.accuracy))
    }

private fun summaryJson(s: StatsSummary) =
    buildJsonObject {
        put("scored", s.scored)
        put("hits", s.hits)
        put("misses", s.misses)
        put("accuracy", orNull(s.accuracy))
        put("meanScore", orNull(s.meanScore))
        put("totalScore", s.totalScore)
        put("streak", s.streak)
        put("bestStreak", s.bestStreak)
        put("left", sideJson(s.left))
        put("right", sideJson(s.right))
        put("heightStdPx", orNull(s.heightStdPx))
        put("heightBiasPx", orNull(s.heightBiasPx))
        put("onTempo", s.onTempo)
        put("fast", s.fast)
        put("slow", s.slow)
    }

private fun arcJson(a: Arc) =
    buildJsonObject {
        put(
            "peak",
            buildJsonObject {
                put("trackId", a.peak.trackId)
                put("classId", a.peak.classId)
                put("tSec", jsonNumber(a.peak.tSec))
                put("xPx", jsonNumber(a.peak.xPx))
                put("yPx", jsonNumber(a.peak.yPx))
                put("detectedSec", jsonNumber(a.peak.detectedSec))
                put("rmsPx", jsonNumber(a.peak.rmsPx))
                put("samples", a.peak.samples)
            },
        )
        put("direction", if (a.direction == ArcDirection.LTR) "ltr" else "rtl")
        put(
            "points",
            JsonArray(
                a.points.map {
                    buildJsonObject {
                        put("xPx", jsonNumber(it.xPx))
                        put("yPx", jsonNumber(it.yPx))
                    }
                },
            ),
        )
        put("startSec", jsonNumber(a.startSec))
        put("endSec", jsonNumber(a.endSec))
    }

/** A detail as JSON, in the web app's field order. */
fun detailJson(d: RoundDetail): JsonObject =
    buildJsonObject {
        put("throws", JsonArray(d.throws.map { throwJson(it) }))
        put("endSec", jsonNumber(d.endSec))
        put("mode", d.mode.code)
        put("mirrored", d.mirrored)
        put(
            "targets",
            d.targets?.let {
                buildJsonObject {
                    put("left", circleJson(it.left))
                    put("right", circleJson(it.right))
                }
            } ?: JsonNull,
        )
        put(
            "frame",
            buildJsonObject {
                put("widthPx", jsonNumber(d.frameWidthPx))
                put("heightPx", jsonNumber(d.frameHeightPx))
            },
        )
        put("stillUrl", d.stillUrl?.let { JsonPrimitive(it) } ?: JsonNull)
        put("arcs", JsonArray(d.arcs.map { arcJson(it) }))
        put("summary", summaryJson(d.summary))
        d.metronomeBpm?.let { put("metronomeBpm", jsonNumber(it)) }
    }

/** The start of an export file, up to the first round (so a file can be written a round at a time). */
fun exportHeader(): String = """{"version":$EXPORT_VERSION,"rounds":["""

/** One round of an export file as text. */
fun exportEntryText(round: StoredRound): String =
    buildJsonObject {
        put("record", roundJson(round.record))
        put("detail", round.detail?.let { detailJson(it) } ?: JsonNull)
    }.toString()

/** The export file's text: every round with its detail, oldest first. */
fun serializeExport(rounds: List<StoredRound>): String {
    val entries = rounds.joinToString(",") { exportEntryText(it) }
    return exportHeader() + entries + "]}"
}

/** The rounds in an export file; unreadable text or another version gives none, a bad round is skipped. */
fun parseExport(text: String): List<StoredRound> {
    val raw =
        try {
            Json.parseToJsonElement(text)
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
    val o = raw as? JsonObject ?: return emptyList()
    if (o["version"].asNumber() != EXPORT_VERSION.toDouble()) return emptyList()
    val items = o["rounds"] as? JsonArray ?: return emptyList()
    return items.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val record = parseRound(obj["record"]) ?: return@mapNotNull null
        StoredRound(record, parseDetail(obj["detail"]))
    }
}

private fun parseText(text: String): JsonElement? = runCatching { Json.parseToJsonElement(text) }.getOrNull()

/** A record as JSON text, for storage. */
fun recordText(record: RoundRecord): String = roundJson(record).toString()

/** A stored record's text, or null if it is not one. */
fun parseRecordText(text: String): RoundRecord? = parseRound(parseText(text))

/** A detail as JSON text, for storage. */
fun detailText(detail: RoundDetail): String = detailJson(detail).toString()

/** A stored detail's text, or null if it is not one the dashboard can draw. */
fun parseDetailText(text: String): RoundDetail? = parseDetail(parseText(text))
