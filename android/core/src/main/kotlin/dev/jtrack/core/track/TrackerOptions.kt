package dev.jtrack.core.track

import dev.jtrack.core.detect.ColorSample
import dev.jtrack.core.detect.identityClassIds
import dev.jtrack.core.util.jsNumberToString
import dev.jtrack.core.util.requireNumber

/**
 * Options of [TrackManager]: the same names, meanings and defaults as the web app's `TrackManagerOptions` (see
 * `src/track/trackManager.ts` for the long explanations). The defaults are for a 720 px high frame;
 * [trackerOptionsForFrame] scales the pixel ones and turns on what the app uses.
 */
data class TrackManagerOptions(
    val gatePx: Double = 60.0,
    val dormantGatePx: Double = 80.0,
    val maxMissedRounds: Int = 10,
    val minBirthScore: Double = 0.5,
    val confirmHits: Int = 3,
    val tentativeReachPxPerS: Double = 0.0,
    val expectedBalls: Int? = null,
    val fullBirthBoost: Double = 0.0,
    val heldSpeedPxPerS: Double = 150.0,
    val dormantTimeoutSec: Double = 5.0,
    val maxCoastSec: Double = 0.5,
    val coastTrailSec: Double = 0.2,
    val blobReachSizes: Double = 2.5,
    val colorFreeHueDeg: Double = 25.0,
    val colorAssociation: Boolean = true,
    val colorRejectHueDeg: Double = 70.0,
    val onEvent: ((TrackEvent) -> Unit)? = null,
    val maxSpeedPxPerS: Double = 2200.0,
    val maxFlightSpeedPxPerS: Double = 3300.0,
    val maxYPx: Double = Double.POSITIVE_INFINITY,
    val reachSpeedPxPerS: Double = 900.0,
    val restartVelocitySigmaPxPerS: Double = 400.0,
    val identityClasses: List<Int> = emptyList(),
    val classGate: Boolean = false,
    val classVetoScore: Double = 0.5,
    val classMismatchCostPx: Double = Double.POSITIVE_INFINITY,
    val parkSec: Double = 5.0,
    val firstId: Int = 1,
    /** Default: 6 x [dormantGatePx]. */
    val maxReachPx: Double? = null,
    val holdRadiusPx: Double = 5.0,
    val resetRadiusPx: Double = 12.0,
    /** Default: [resetRadiusPx]. */
    val blobResetRadiusPx: Double? = null,
    val restartSigmas: Double = 3.0,
    val trailBreakPx: Double = 100.0,
    val holdWindowSec: Double = 0.15,
    val trailSec: Double = 1.0,
    val roiSigmaPx: Double = 3.0,
    val filter: GravityKalmanOptions = GravityKalmanOptions(),
    val learnGravity: Boolean = false,
    val gravityFit: GravityFitOptions = GravityFitOptions(),
    val gravityWindowSec: Double = 0.35,
    val gravityEverySec: Double = 0.1,
    val gravityEstimate: GravityEstimatorOptions = GravityEstimatorOptions(),
    /** Android only (the web app has no such option): null turns the rise seed off. See [RiseSeedOptions]. */
    val riseSeed: RiseSeedOptions? = null,
)

private val defaults = TrackManagerOptions()

/**
 * Options for a frame of the given height. The defaults suit a 720 px high frame; everything measured in pixels scales
 * with the height, and gravity starts at 10 frame heights per second squared. Port of `trackerOptionsForFrame`.
 */
fun trackerOptionsForFrame(heightPx: Double): TrackManagerOptions {
    requireNumber("heightPx", heightPx)
    val s = heightPx / 720
    return TrackManagerOptions(
        gatePx = defaults.gatePx * s,
        dormantGatePx = defaults.dormantGatePx * s,
        heldSpeedPxPerS = defaults.heldSpeedPxPerS * s,
        maxSpeedPxPerS = defaults.maxSpeedPxPerS * s,
        maxFlightSpeedPxPerS = defaults.maxFlightSpeedPxPerS * s,
        reachSpeedPxPerS = defaults.reachSpeedPxPerS * s,
        restartVelocitySigmaPxPerS = defaults.restartVelocitySigmaPxPerS * s,
        holdRadiusPx = defaults.holdRadiusPx * s,
        resetRadiusPx = defaults.resetRadiusPx * s,
        trailBreakPx = defaults.trailBreakPx * s,
        roiSigmaPx = defaults.roiSigmaPx * s,
        blobResetRadiusPx = defaults.resetRadiusPx * s,
        tentativeReachPxPerS = 900 * s,
        maxYPx = 1.3 * heightPx,
        restartSigmas = 0.0,
        minBirthScore = 0.7,
        colorAssociation = false,
        identityClasses = identityClassIds,
        parkSec = defaults.parkSec,
        classGate = true,
        learnGravity = true,
        gravityFit = GravityFitOptions(maxRmsPx = 4 * s),
        filter =
            GravityKalmanOptions(
                gPxPerS2 = 10 * heightPx,
                measurementSigmaPx = 2 * s,
                accelSigmaPxPerS2 = 400 * s,
            ),
    )
}

/** One point of a track's trail; the filter restarted at a [gap] (do not draw a line from the previous point). */
class TrailPoint(
    val tSec: Double,
    var xPx: Double,
    var yPx: Double,
    var gap: Boolean = false,
)

enum class TrackStatus { TENTATIVE, ACTIVE, DORMANT }

/** Why a filter restarted. */
enum class RestartCause { BLOB, DETECTION, DORMANT, SPEED }

/** Why a track ended (see the web app's `DeathReason`). */
enum class DeathReason { COAST, FELL, TENTATIVE, MISSED, DORMANT }

/** Why a color-search blob was ignored. */
enum class BlobIgnoreReason { REACH, SPEED }

/** Something the tracker decided, for the track log (`onEvent`). Times are media seconds. */
sealed interface TrackEvent {
    data class Restart(
        val cause: RestartCause,
        val nowSec: Double,
        /** The frame the measurement is of. */
        val tSec: Double,
        val id: Int,
        val fromXPx: Double,
        val fromYPx: Double,
        val toXPx: Double,
        val toYPx: Double,
        val vxPxPerS: Double,
        val vyPxPerS: Double,
        /** True when the restart guessed a velocity from the previous measurement. */
        val guessedVelocity: Boolean,
    ) : TrackEvent

    data class BlobIgnored(
        val reason: BlobIgnoreReason,
        val nowSec: Double,
        val tSec: Double,
        val id: Int,
        val xPx: Double,
        val yPx: Double,
        val offPathPx: Double,
    ) : TrackEvent

    /** Android only: track [id] was put on the rising parabola of its color's last [boxes] boxes (`riseSeed`). */
    data class RiseSeed(
        val nowSec: Double,
        /** The frame of the newest box. */
        val tSec: Double,
        val id: Int,
        val classId: Int,
        val boxes: Int,
        val apexSec: Double,
        /** True when the seed confirmed a new track, false when it moved a confirmed one. */
        val newTrack: Boolean,
    ) : TrackEvent

    data class Birth(
        val nowSec: Double,
        val xPx: Double,
        val yPx: Double,
        val classId: Int,
    ) : TrackEvent

    /** A newly confirmed track took the ID of a parked one of the same class. */
    data class Reclaim(
        val nowSec: Double,
        val id: Int,
        val classId: Int,
        val parkedSec: Double,
    ) : TrackEvent

    data class Death(
        val reason: DeathReason,
        val nowSec: Double,
        val id: Int,
        val xPx: Double,
        val yPx: Double,
        val classId: Int,
        val speedPxPerS: Double,
        val unseenSec: Double,
        val lastXPx: Double,
        val lastYPx: Double,
    ) : TrackEvent
}

/** A track as the outside sees it. */
data class Track(
    /** 0 while tentative; a confirmed track keeps its ID for life. */
    val id: Int,
    val status: TrackStatus,
    val classId: Int,
    val xPx: Double,
    val yPx: Double,
    val vxPxPerS: Double,
    val vyPxPerS: Double,
    val color: ColorSample?,
    val sinceRestart: Int,
    val hits: Int,
    val missedRounds: Int,
    val coastSec: Double,
    /** Last frame time the filter's velocity was clearly upward; negative infinity if never. */
    val lastRisingSec: Double,
    val trail: List<TrailPoint>,
    val sizePx: Double,
    /** The color class most of its recent boxes had (`unknown` never counts); null before any. For display only. */
    val colorClassId: Int? = null,
)

/** The balls that are known for sure: in flight or caught (active), or held (dormant). */
fun confirmedTracks(tracks: List<Track>): List<Track> = tracks.filter { it.status != TrackStatus.TENTATIVE }

/**
 * The options as JSON for a log's `meta.options`, so a run can be reproduced: the web app writes the same fields
 * (`JSON.stringify` of the options object). Infinite numbers are `null`, as JSON.stringify writes them; the callback,
 * the ball count and the first ID are left out.
 */
fun trackerOptionsJson(o: TrackManagerOptions): String {
    val fields = linkedMapOf<String, String>()

    fun put(
        name: String,
        value: Double,
    ) {
        fields[name] = if (value.isFinite()) jsNumberToString(value) else "null"
    }
    put("gatePx", o.gatePx)
    put("dormantGatePx", o.dormantGatePx)
    put("maxMissedRounds", o.maxMissedRounds.toDouble())
    put("minBirthScore", o.minBirthScore)
    put("confirmHits", o.confirmHits.toDouble())
    put("tentativeReachPxPerS", o.tentativeReachPxPerS)
    put("fullBirthBoost", o.fullBirthBoost)
    put("heldSpeedPxPerS", o.heldSpeedPxPerS)
    put("dormantTimeoutSec", o.dormantTimeoutSec)
    put("maxCoastSec", o.maxCoastSec)
    put("coastTrailSec", o.coastTrailSec)
    put("blobReachSizes", o.blobReachSizes)
    put("colorFreeHueDeg", o.colorFreeHueDeg)
    fields["colorAssociation"] = o.colorAssociation.toString()
    put("colorRejectHueDeg", o.colorRejectHueDeg)
    put("maxSpeedPxPerS", o.maxSpeedPxPerS)
    put("maxFlightSpeedPxPerS", o.maxFlightSpeedPxPerS)
    put("maxYPx", o.maxYPx)
    put("reachSpeedPxPerS", o.reachSpeedPxPerS)
    put("restartVelocitySigmaPxPerS", o.restartVelocitySigmaPxPerS)
    fields["identityClasses"] = o.identityClasses.joinToString(",", "[", "]")
    fields["classGate"] = o.classGate.toString()
    put("classVetoScore", o.classVetoScore)
    put("classMismatchCostPx", o.classMismatchCostPx)
    put("parkSec", o.parkSec)
    put("maxReachPx", o.maxReachPx ?: (6 * o.dormantGatePx))
    put("holdRadiusPx", o.holdRadiusPx)
    put("resetRadiusPx", o.resetRadiusPx)
    put("blobResetRadiusPx", o.blobResetRadiusPx ?: o.resetRadiusPx)
    put("restartSigmas", o.restartSigmas)
    put("trailBreakPx", o.trailBreakPx)
    put("holdWindowSec", o.holdWindowSec)
    put("trailSec", o.trailSec)
    put("roiSigmaPx", o.roiSigmaPx)
    fields["filter"] =
        """{"gPxPerS2":${jsNumberToString(o.filter.gPxPerS2)},""" +
        """"measurementSigmaPx":${jsNumberToString(o.filter.measurementSigmaPx)},""" +
        """"accelSigmaPxPerS2":${jsNumberToString(o.filter.accelSigmaPxPerS2)},""" +
        """"initialVelocitySigmaPxPerS":${jsNumberToString(o.filter.initialVelocitySigmaPxPerS)},""" +
        """"knownVelocitySigmaPxPerS":${jsNumberToString(o.filter.knownVelocitySigmaPxPerS)}}"""
    fields["learnGravity"] = o.learnGravity.toString()
    fields["gravityFit"] =
        """{"minSamples":${o.gravityFit.minSamples},"minSpanSec":${jsNumberToString(o.gravityFit.minSpanSec)},""" +
        """"maxRmsPx":${jsNumberToString(o.gravityFit.maxRmsPx)}}"""
    put("gravityWindowSec", o.gravityWindowSec)
    put("gravityEverySec", o.gravityEverySec)
    // Android only: written only when on, so a log of the web app's options stays the same.
    o.riseSeed?.let { r ->
        fields["riseSeed"] =
            """{"windowSec":${jsNumberToString(r.windowSec)},"minBoxes":${r.minBoxes},""" +
            """"minSpanSec":${jsNumberToString(r.minSpanSec)},"maxRmsPx":${jsNumberToString(r.maxRmsPx)},""" +
            """"maxRmsBallFrac":${jsNumberToString(r.maxRmsBallFrac)},"minLeadSec":${jsNumberToString(r.minLeadSec)},""" +
            """"velocitySigmaPxPerS":${jsNumberToString(r.velocitySigmaPxPerS)}}"""
    }
    return fields.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
}
