package dev.jtrack.core.game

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
import java.text.Collator
import java.util.Locale
import kotlin.math.floor

/**
 * Session history: one record per finished round, kept locally. Port of `src/game/history.ts`. Pure: no storage; the
 * app reads and writes the text. The wall-clock time (`endedAtMs`) only labels a record; no physics uses it. A bad save
 * gives an empty history, never an error. The text is the web app's history file, so a history exported from either app
 * imports into the other.
 *
 * Counts are whole numbers here; the web's reader also accepts fractional ones, which neither app ever writes.
 */
const val HISTORY_VERSION = 1

/** The most rounds kept; the oldest are dropped. */
const val MAX_RECORDS = 1000

/** The longest pattern name kept. */
const val MAX_PATTERN_LENGTH = 24

// The characters of JS `\s`, spelled out: plain `\s` means different sets on the JVM and on Android, and
// Android rejects the `(?U)` flag when the pattern is compiled. `trim()` still differs from JS on a few
// exotic ones (U+0085, U+FEFF, U+001C-1F).
internal val spaceRuns = Regex("""[\t-\r\p{Z}\uFEFF]+""")

/**
 * The player's name for what was juggled, such as "552" or "Mills Mess": trimmed, runs of spaces made one, cut to
 * [MAX_PATTERN_LENGTH]. Empty for none, or for anything but text.
 */
fun parsePattern(v: Any?): String {
    if (v !is String) return ""
    return v
        .replace(spaceRuns, " ")
        .trim()
        .take(MAX_PATTERN_LENGTH)
        .trimEnd()
}

/** Numbers in a name compare by value ("51" before "744"), like `localeCompare(..., { numeric: true })`. */
private val numericCollator: Comparator<String> =
    Comparator { a, b ->
        val chunk = Regex("""\d+|\D+""")
        val x = chunk.findAll(a).map { it.value }.toList()
        val y = chunk.findAll(b).map { it.value }.toList()
        val text = Collator.getInstance(Locale.ENGLISH)
        var result = 0
        var i = 0
        while (result == 0 && i < minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            result =
                if (p[0].isDigit() && q[0].isDigit()) {
                    java.math.BigInteger(p).compareTo(java.math.BigInteger(q))
                } else {
                    text.compare(p, q)
                }
            i++
        }
        if (result != 0) result else x.size.compareTo(y.size)
    }

/** The pattern names in the rounds, each once, in alphabetical (numbers: numeric) order. */
fun patternsOf(records: List<RoundRecord>) = records.mapNotNull { it.pattern }.distinct().sortedWith(numericCollator)

/**
 * What a round's throws say about consistency and endurance, worked out when the round ends (`roundAnalysis`).
 * Null: too few throws to say. Spreads are in target radii.
 */
data class RoundAnalysis(
    /** RMS distance of the peaks from their targets' centers: accuracy and consistency together. */
    val spreadTargetRadii: Double?,
    /** How tightly the peaks cluster about their own means, whatever the targets: consistency alone. */
    val spreadOwnRadii: Double?,
    /** The height part of [spreadOwnRadii] (SD). */
    val heightSdRadii: Double?,
    /** The sideways part of [spreadOwnRadii] (SD). */
    val widthSdRadii: Double?,
    /** Stretches of 2 s or more without a scored throw. */
    val drops: Int,
    val dropsPerMin: Double?,
    /** The most throws in a row without a drop. */
    val longestRun: Int,
    val meanRun: Double?,
    /** Beats per minute, counting only the gaps between throws (drops and pauses left out). */
    val bpm: Double?,
    /** How steady the beat is: the SD of the gaps as a percent of their mean. */
    val bpmSdPct: Double?,
    /** The share (0-1) of the time from the first throw to the end that was not a drop. */
    val activeFrac: Double?,
    /** Accuracy in the last third of the round minus the first third (0-1 scale). */
    val accuracyChange: Double?,
    /** [spreadOwnRadii] in the last third minus the first third: positive means getting looser. */
    val spreadChange: Double?,
)

/** A round played with the metronome: its BPM and the throws scored on tempo, fast and slow. */
data class MetronomeRecord(
    val bpm: Int,
    val onTempo: Int,
    val fast: Int,
    val slow: Int,
)

data class RoundRecord(
    /** When the round ended: `Date.now()`, ms since the epoch. */
    val endedAtMs: Long,
    /** How long it ran, in seconds. */
    val durationSec: Double,
    /** The length it was set to, 0 for an untimed run. */
    val plannedSec: Double,
    val points: Int,
    val hits: Int,
    val throws: Int,
    val bestStreak: Int,
    /** Set only for a round played with the metronome. */
    val metronome: MetronomeRecord? = null,
    /** Rounds saved before the analysis existed have none. */
    val analysis: RoundAnalysis? = null,
    /**
     * The ball count: the pattern's if it is a siteswap, else found from the ball colors; the player can change it.
     * Rounds saved before it was kept have none.
     */
    val balls: Int? = null,
    /** The Pattern setting when the round ended, or as edited since; none if empty. */
    val pattern: String? = null,
    /** Which app played it ([APP_WEB] or [APP_ANDROID]); none means the web app, which never writes it. */
    val app: String? = null,
    /** The stops and drops; the web app never writes it, so it is worked out from the detail when missing. */
    val stops: RoundStops? = null,
    /** Set when the points do not depend on the targets' size (SPEC N12). Older rounds and the web's have none. */
    val steadiness: RoundSteadiness? = null,
)

/** Scores of the two apps are not comparable (SPEC section 2), so a record says where it was played. */
const val APP_WEB = "web"
const val APP_ANDROID = "android"

/** What the player can change on a saved round. */
data class RoundEdit(
    /** Null: no ball count. */
    val balls: Int?,
    /** Empty: no pattern. */
    val pattern: String,
)

/** A copy of the round with the edit made; everything else is as it was. */
fun editRound(
    record: RoundRecord,
    edit: RoundEdit,
): RoundRecord {
    val pattern = parsePattern(edit.pattern)
    return record.copy(balls = edit.balls, pattern = pattern.ifEmpty { null })
}

internal fun JsonElement?.count(): Double? = asFinite()?.takeIf { it >= 0 }

internal fun JsonElement?.wholeCount(): Int? = count()?.takeIf { it == floor(it) && it <= Int.MAX_VALUE }?.toInt()

/** A number or null: the analysis' optional numbers. `undefined` (a missing key) is not allowed. */
private fun JsonObject.maybe(key: String): Pair<Boolean, Double?> {
    val v = this[key] ?: return Pair(false, null)
    if (v is JsonNull) return Pair(true, null)
    val n = v.asFinite() ?: return Pair(false, null)
    return Pair(true, n)
}

private fun parseAnalysis(v: JsonElement?): RoundAnalysis? {
    val o = v as? JsonObject ?: return null
    val drops = o["drops"].wholeCount() ?: return null
    val longestRun = o["longestRun"].wholeCount() ?: return null
    val values = HashMap<String, Double?>()
    for (key in ANALYSIS_MAYBE_KEYS) {
        val (ok, n) = o.maybe(key)
        if (!ok) return null
        values[key] = n
    }
    return RoundAnalysis(
        values["spreadTargetRadii"],
        values["spreadOwnRadii"],
        values["heightSdRadii"],
        values["widthSdRadii"],
        drops,
        values["dropsPerMin"],
        longestRun,
        values["meanRun"],
        values["bpm"],
        values["bpmSdPct"],
        values["activeFrac"],
        values["accuracyChange"],
        values["spreadChange"],
    )
}

private val ANALYSIS_MAYBE_KEYS =
    listOf(
        "spreadTargetRadii",
        "spreadOwnRadii",
        "heightSdRadii",
        "widthSdRadii",
        "dropsPerMin",
        "meanRun",
        "bpm",
        "bpmSdPct",
        "activeFrac",
        "accuracyChange",
        "spreadChange",
    )

private const val MAX_BALLS = 9

private fun parseMetronome(v: JsonElement?): MetronomeRecord? {
    val m = v as? JsonObject ?: return null
    val bpm = m["bpm"].wholeCount() ?: return null
    val onTempo = m["onTempo"].wholeCount() ?: return null
    val fast = m["fast"].wholeCount() ?: return null
    val slow = m["slow"].wholeCount() ?: return null
    return MetronomeRecord(bpm, onTempo, fast, slow)
}

private fun parseApp(v: JsonElement?): String? = v.asString()?.takeIf { it == APP_WEB || it == APP_ANDROID }

private fun parseStops(v: JsonElement?): RoundStops? {
    val o = v as? JsonObject ?: return null
    return RoundStops(o["count"].wholeCount() ?: return null, o["longestRun"].wholeCount() ?: return null)
}

private fun parseSteadiness(v: JsonElement?): RoundSteadiness? {
    val o = v as? JsonObject ?: return null
    val (ok, spreadCm) = o.maybe("spreadCm")
    if (!ok) return null
    val nonstopSec = o["nonstopSec"].count() ?: return null
    return RoundSteadiness(
        spreadCm = spreadCm,
        stops = o["stops"].wholeCount() ?: return null,
        nonstopSec = nonstopSec,
        // The first rounds with these points did not keep it.
        nonstopMultiplier = o["nonstopMultiplier"].wholeCount() ?: multiplierAfter(nonstopSec),
    )
}

private fun steadinessJson(s: RoundSteadiness): JsonObject =
    buildJsonObject {
        put("spreadCm", orNull(s.spreadCm))
        put("stops", s.stops)
        put("nonstopSec", jsonNumber(s.nonstopSec))
        put("nonstopMultiplier", s.nonstopMultiplier)
    }

/** One saved round, or null when it is not one. */
@Suppress("ReturnCount")
internal fun parseRound(v: JsonElement?): RoundRecord? {
    val o = v as? JsonObject ?: return null
    val endedAtMs = o["endedAtMs"].count() ?: return null
    val durationSec = o["durationSec"].count() ?: return null
    val plannedSec = o["plannedSec"].count() ?: return null
    val points = o["points"].wholeCount() ?: return null
    val hits = o["hits"].wholeCount() ?: return null
    val throws = o["throws"].wholeCount() ?: return null
    val bestStreak = o["bestStreak"].wholeCount() ?: return null
    if (hits > throws) return null
    val ballsRaw = o["balls"].asNumber()
    val balls = ballsRaw?.takeIf { it == floor(it) && it >= 1 && it <= MAX_BALLS }?.toInt()
    val pattern = parsePattern((o["pattern"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
    return RoundRecord(
        endedAtMs = endedAtMs.toLong(),
        durationSec = durationSec,
        plannedSec = plannedSec,
        points = points,
        hits = hits,
        throws = throws,
        bestStreak = bestStreak,
        metronome = parseMetronome(o["metronome"]),
        analysis = parseAnalysis(o["analysis"]),
        balls = balls,
        pattern = pattern.ifEmpty { null },
        app = parseApp(o["app"]),
        stops = parseStops(o["stops"]),
        steadiness = parseSteadiness(o["steadiness"]),
    )
}

/** The saved rounds, oldest first. Unreadable text, another version or a bad record is skipped. */
fun parseHistory(text: String?): List<RoundRecord> {
    if (text == null) return emptyList()
    val raw =
        try {
            Json.parseToJsonElement(text)
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
    val o = raw as? JsonObject ?: return emptyList()
    if (o["version"].asNumber() != HISTORY_VERSION.toDouble()) return emptyList()
    val items = o["records"] as? JsonArray ?: return emptyList()
    return items.mapNotNull { parseRound(it) }.takeLast(MAX_RECORDS)
}

private fun analysisJson(a: RoundAnalysis): JsonObject =
    buildJsonObject {
        put("spreadTargetRadii", orNull(a.spreadTargetRadii))
        put("spreadOwnRadii", orNull(a.spreadOwnRadii))
        put("heightSdRadii", orNull(a.heightSdRadii))
        put("widthSdRadii", orNull(a.widthSdRadii))
        put("drops", a.drops)
        put("dropsPerMin", orNull(a.dropsPerMin))
        put("longestRun", a.longestRun)
        put("meanRun", orNull(a.meanRun))
        put("bpm", orNull(a.bpm))
        put("bpmSdPct", orNull(a.bpmSdPct))
        put("activeFrac", orNull(a.activeFrac))
        put("accuracyChange", orNull(a.accuracyChange))
        put("spreadChange", orNull(a.spreadChange))
    }

private fun orNull(x: Double?): JsonElement = if (x == null) JsonNull else jsonNumber(x)

internal fun roundJson(r: RoundRecord): JsonObject =
    buildJsonObject {
        put("endedAtMs", r.endedAtMs)
        put("durationSec", jsonNumber(r.durationSec))
        put("plannedSec", jsonNumber(r.plannedSec))
        put("points", r.points)
        put("hits", r.hits)
        put("throws", r.throws)
        put("bestStreak", r.bestStreak)
        r.metronome?.let {
            put(
                "metronome",
                buildJsonObject {
                    put("bpm", it.bpm)
                    put("onTempo", it.onTempo)
                    put("fast", it.fast)
                    put("slow", it.slow)
                },
            )
        }
        r.balls?.let { put("balls", it) }
        r.pattern?.let { put("pattern", it) }
        r.app?.let { put("app", it) }
        r.analysis?.let { put("analysis", analysisJson(it)) }
        r.stops?.let {
            put(
                "stops",
                buildJsonObject {
                    put("count", it.count)
                    put("longestRun", it.longestRun)
                },
            )
        }
        r.steadiness?.let { put("steadiness", steadinessJson(it)) }
    }

/** The history file's text for [records] (the newest [MAX_RECORDS]). */
fun serializeHistory(records: List<RoundRecord>): String {
    val file =
        buildJsonObject {
            put("version", HISTORY_VERSION)
            put("records", JsonArray(records.takeLast(MAX_RECORDS).map { roundJson(it) }))
        }
    return file.toString()
}

/** A new list with the round added at the end (the newest), the oldest dropped past the limit. */
fun addRecord(
    records: List<RoundRecord>,
    record: RoundRecord,
): List<RoundRecord> = (records + record).takeLast(MAX_RECORDS)

/** hits / throws in 0-1, or null before the first throw. */
fun accuracyOf(record: RoundRecord): Double? = if (record.throws > 0) record.hits.toDouble() / record.throws else null

/** How many of the newest rounds make the "recent" side of the trend, and as many before them. */
const val TREND_WINDOW = 5

class HistorySummary(
    val rounds: Int,
    val bestPoints: Int,
    /** Mean points per round over all of them. */
    val meanPoints: Double,
    /** Mean accuracy (0-1) over the rounds that had throws; null if none did. */
    val meanAccuracy: Double?,
    /** Mean points of the newest [TREND_WINDOW] rounds. */
    val recentPoints: Double,
    /** Recent mean points minus the mean of the [TREND_WINDOW] rounds before them; null until there are more. */
    val pointsTrend: Double?,
)

/** The totals and trend over the rounds (oldest first); null for none. */
fun summarizeHistory(records: List<RoundRecord>): HistorySummary? {
    if (records.isEmpty()) return null
    val points = records.map { it.points.toDouble() }
    val accuracies = records.mapNotNull { accuracyOf(it) }
    val recent = points.takeLast(TREND_WINDOW)
    val before = points.dropLast(TREND_WINDOW).takeLast(TREND_WINDOW)
    val beforeMean = meanOrNull(before)
    val recentMean = meanOrNull(recent) ?: 0.0
    return HistorySummary(
        rounds = records.size,
        bestPoints = records.maxOf { it.points },
        meanPoints = meanOrNull(points) ?: 0.0,
        meanAccuracy = meanOrNull(accuracies),
        recentPoints = recentMean,
        pointsTrend = if (beforeMean == null) null else recentMean - beforeMean,
    )
}
