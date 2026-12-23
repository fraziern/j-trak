package dev.jtrack.core.game

import dev.jtrack.core.util.asBoolean
import dev.jtrack.core.util.asFinite
import dev.jtrack.core.util.asNumber
import dev.jtrack.core.util.asString
import dev.jtrack.core.util.jsonNumber
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs

/**
 * The setup that survives a reload. Port of `src/game/settings.ts`. Pure: no storage; the app reads and writes the
 * text, which is the web app's settings JSON (same keys and version rules). Everything is in unmirrored video pixels or
 * fractions of the box, as elsewhere; the box also records the frame it was drawn on, so another frame size scales it.
 *
 * Bump [SETTINGS_VERSION] when the default of a key advanced tracking or detection setting changes and users should get
 * it even if they saved another value: settings saved under an older version (down to [OLDEST_SETTINGS_VERSION]) keep
 * everything except the fields in `resetOnNewVersion`, which take the new defaults.
 *
 * - 2 (2026-12-07): `colorSearch` is off by default. The detector model is not saved, so it always starts at the
 *   default and needs no migration.
 *
 * A new field with a default needs no bump: an older save lacks it and parses to the default.
 */
const val SETTINGS_VERSION = 2
private const val OLDEST_SETTINGS_VERSION = 1

/** A saved target farther than this many box widths/heights from the box is not believed. */
private const val MAX_TARGET_FRAC = 50.0

enum class SourceKind(
    val code: String,
) {
    FILE("file"),
    CAMERA("camera"),
}

/** The box and the frame it was in. */
data class SavedBox(
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
    val frameWidthPx: Double,
    val frameHeightPx: Double,
) {
    /** The box without its frame. */
    fun toPatternBox() = PatternBox(x1, y1, x2, y2)
}

data class Settings(
    val mirror: Boolean = true,
    /** The source in use when last saved. A clip cannot be reopened by itself; the camera can. */
    val source: SourceKind? = null,
    val boxVisible: Boolean = false,
    val targetsVisible: Boolean = false,
    val box: SavedBox? = null,
    /**
     * The target without the radius: half-box widths from the center line, box heights from the top. Null while it was
     * never made or moved (the default is then rebuilt from the box).
     */
    val target: Place? = null,
    /** The target radius, in box widths: set by dragging a circle's edge or with the slider. */
    val radiusFrac: Double = DEFAULT_RADIUS_FRAC,
    /** The feedback trail look, OFF for none. */
    val trailStyle: TrailStyle = DEFAULT_TRAIL_STYLE,
    /** The timed drill's length in seconds, 0 for none. */
    val drillSec: Int = DEFAULT_DRILL_SEC,
    /** What the big score counts. */
    val scoreMode: ScoreMode = ScoreMode.POINTS,
    /** The tracker HUD is shown. */
    val hudVisible: Boolean = false,
    /** How many balls the player juggles: the tracker is stricter about new tracks once it knows this many. */
    val ballCount: Int = DEFAULT_BALL_COUNT,
    /** The pattern saved with each round, such as "552"; empty for none. */
    val pattern: String = "",
    /** The color search refines each ball's position between detections; off (the default): only the detector. */
    val colorSearch: Boolean = false,
    /** How long the dot of a throw between rounds stays, in seconds. */
    val trailFadeSec: Double = DEFAULT_FADE_SEC,
    /** The targets are shifted to fit the throws early in each run. */
    val autoCorrect: Boolean = true,
    /** Basic, beat (the metronome) or sniper (shrinking targets). */
    val roundMode: RoundMode = RoundMode.BASIC,
    val bpm: Double = DEFAULT_BPM,
    /** The targets pulse with each tick (on the web the trails do too). */
    val metronomePulse: Boolean = true,
    /** A ripple on hits scored on tempo. */
    val metronomeRipple: Boolean = true,
    /** The ticks get a soft reverb tail while the throw rate is on tempo. */
    val metronomeTail: Boolean = true,
    /** Arcade-style popups and sounds. */
    val arcadePopups: Boolean = true,
    /** Keep the arc of each scored throw on screen during a round; off by default. */
    val visibleTrails: Boolean = false,
    /** A low thud for each scored miss; off by default. */
    val missSound: Boolean = false,
)

val defaultSettings = Settings()

private fun boxJson(b: SavedBox): JsonObject =
    buildJsonObject {
        put("x1", jsonNumber(b.x1))
        put("y1", jsonNumber(b.y1))
        put("x2", jsonNumber(b.x2))
        put("y2", jsonNumber(b.y2))
        put("frameWidthPx", jsonNumber(b.frameWidthPx))
        put("frameHeightPx", jsonNumber(b.frameHeightPx))
    }

/** The settings as the web app's JSON text (the keys in the web's order). */
fun serializeSettings(settings: Settings): String =
    buildJsonObject {
        put("version", SETTINGS_VERSION)
        put("mirror", settings.mirror)
        put("source", settings.source?.code?.let { JsonPrimitive(it) } ?: JsonNull)
        put("boxVisible", settings.boxVisible)
        put("targetsVisible", settings.targetsVisible)
        put("box", settings.box?.let { boxJson(it) } ?: JsonNull)
        put(
            "target",
            settings.target?.let {
                buildJsonObject {
                    put("xFrac", jsonNumber(it.xFrac))
                    put("yFrac", jsonNumber(it.yFrac))
                }
            } ?: JsonNull,
        )
        put("radiusFrac", jsonNumber(settings.radiusFrac))
        put("trailStyle", settings.trailStyle.value)
        put("drillSec", settings.drillSec)
        put("scoreMode", settings.scoreMode.code)
        put("hudVisible", settings.hudVisible)
        put("ballCount", settings.ballCount)
        put("pattern", settings.pattern)
        put("colorSearch", settings.colorSearch)
        put("trailFadeSec", jsonNumber(settings.trailFadeSec))
        put("autoCorrect", settings.autoCorrect)
        put("roundMode", settings.roundMode.code)
        put("bpm", jsonNumber(settings.bpm))
        put("metronomePulse", settings.metronomePulse)
        put("metronomeRipple", settings.metronomeRipple)
        put("metronomeTail", settings.metronomeTail)
        put("arcadePopups", settings.arcadePopups)
        put("visibleTrails", settings.visibleTrails)
        put("missSound", settings.missSound)
    }.toString()

@Suppress("ReturnCount")
private fun parseBox(v: JsonElement?): SavedBox? {
    val o = v as? JsonObject ?: return null
    val x1 = o["x1"].asFinite() ?: return null
    val y1 = o["y1"].asFinite() ?: return null
    val x2 = o["x2"].asFinite() ?: return null
    val y2 = o["y2"].asFinite() ?: return null
    val frameWidthPx = o["frameWidthPx"].asFinite() ?: return null
    val frameHeightPx = o["frameHeightPx"].asFinite() ?: return null
    if (!(frameWidthPx > 0) || !(frameHeightPx > 0)) return null
    return SavedBox(x1, y1, x2, y2, frameWidthPx, frameHeightPx)
}

/**
 * The saved radius. Setups from before the difficulty presets went away kept one radius per preset: take the selected
 * preset's, or the one `radiusFrac` of the oldest saves.
 */
private fun savedRadius(raw: JsonObject): Double? {
    if (raw.containsKey("radiusFrac")) return raw["radiusFrac"].asNumber()
    val radii = raw["presetRadii"] as? JsonObject
    val difficulty = raw["difficulty"].asString()
    return if (radii != null && difficulty != null) radii[difficulty].asNumber() else null
}

private fun parseTarget(v: JsonElement?): Place? {
    val o = v as? JsonObject ?: return null
    val xFrac = o["xFrac"].asFinite() ?: return null
    val yFrac = o["yFrac"].asFinite() ?: return null
    return if (xFrac >= 0 && xFrac <= MAX_TARGET_FRAC && abs(yFrac) <= MAX_TARGET_FRAC) Place(xFrac, yFrac) else null
}

/** The fields of an older save that take the new defaults when the version moves on. */
private val resetOnNewVersion = listOf("colorSearch")

/**
 * Settings from stored text. Anything unreadable (bad JSON, another version, a field of the wrong type) gives the
 * defaults for that field, never an error: a bad save must not stop the app.
 */
fun parseSettings(
    text: String?,
    maxRadiusFrac: Double = MAX_RADIUS_FRAC,
): Settings {
    if (text == null) return defaultSettings
    val parsed =
        try {
            Json.parseToJsonElement(text)
        } catch (_: IllegalArgumentException) {
            return defaultSettings
        }
    val o = parsed as? JsonObject ?: return defaultSettings
    val version = o["version"].asNumber() ?: return defaultSettings
    if (version < OLDEST_SETTINGS_VERSION || version > SETTINGS_VERSION) return defaultSettings
    // An older save: the user's layout and preferences stay, the key defaults are renewed.
    val raw = if (version < SETTINGS_VERSION) JsonObject(o.filterKeys { it !in resetOnNewVersion }) else o
    val d = defaultSettings
    return Settings(
        mirror = raw["mirror"].asBoolean() ?: d.mirror,
        source = SourceKind.entries.firstOrNull { it.code == raw["source"].asString() },
        boxVisible = raw["boxVisible"].asBoolean() == true,
        targetsVisible = raw["targetsVisible"].asBoolean() == true,
        box = parseBox(raw["box"]),
        target = parseTarget(raw["target"]),
        radiusFrac = clampRadiusFrac(savedRadius(raw), DEFAULT_RADIUS_FRAC, maxRadiusFrac),
        trailStyle = TrailStyle.fromValue(raw["trailStyle"].asNumber()) ?: DEFAULT_TRAIL_STYLE,
        drillSec = parseDrillSec(raw["drillSec"].asNumber()),
        scoreMode = ScoreMode.fromCode(raw["scoreMode"].asString()) ?: d.scoreMode,
        hudVisible = raw["hudVisible"].asBoolean() == true,
        ballCount = parseSavedBallCount(raw["ballCount"].asNumber()),
        pattern = parsePattern(raw["pattern"].asString()),
        colorSearch = raw["colorSearch"].asBoolean() == true,
        trailFadeSec = raw["trailFadeSec"].asFinite()?.let { clampFadeSec(it) } ?: DEFAULT_FADE_SEC,
        autoCorrect = raw["autoCorrect"].asBoolean() != false,
        // Saves from before the modes had a metronome switch: on is beat mode.
        roundMode =
            RoundMode.fromCode(raw["roundMode"].asString())
                ?: if (raw["metronomeOn"].asBoolean() == true) RoundMode.BEAT else RoundMode.BASIC,
        bpm = raw["bpm"].asFinite()?.let { clampBpm(it) } ?: DEFAULT_BPM,
        metronomePulse = raw["metronomePulse"].asBoolean() != false,
        metronomeRipple = raw["metronomeRipple"].asBoolean() != false,
        metronomeTail = raw["metronomeTail"].asBoolean() != false,
        arcadePopups = raw["arcadePopups"].asBoolean() != false,
        visibleTrails = raw["visibleTrails"].asBoolean() == true,
        missSound = raw["missSound"].asBoolean() == true,
    )
}

/** A saved ball count must be a number that is a ball count; text is rejected. */
private fun parseSavedBallCount(n: Double?): Int =
    if (n != null && n == Math.rint(n) && isBallCount(n.toInt())) n.toInt() else DEFAULT_BALL_COUNT
