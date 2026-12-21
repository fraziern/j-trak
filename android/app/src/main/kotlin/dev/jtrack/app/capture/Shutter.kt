package dev.jtrack.app.capture

import kotlin.math.roundToInt

/** The shutter choices of the settings sheet: 0 is auto exposure, else the denominator of the exposure (1/100 s). */
val SHUTTER_CHOICES: List<Int> = listOf(0, 100, 250, 500)

/** The choice [by] steps after [denominator] (-1 slower, +1 faster), or null past either end. */
fun shutterStep(
    denominator: Int,
    by: Int,
): Int? = SHUTTER_CHOICES.getOrNull(SHUTTER_CHOICES.indexOf(denominator).coerceAtLeast(0) + by)

/** "Auto" or "1/100". */
fun shutterText(denominator: Int): String = if (denominator <= 0) "Auto" else "1/$denominator"

/** The exposure time of a shutter choice, in nanoseconds; null for auto. */
fun shutterNs(denominator: Int): Long? = if (denominator <= 0) null else NS_PER_SEC / denominator

/**
 * The ISO that keeps the picture as bright at [shutterNs] as auto exposure had it at [autoExposureNs] and [autoIso]
 * (brightness goes with exposure time times ISO), within the sensor's [isoMin]..[isoMax]: past the top it is darker.
 */
fun matchedIso(
    autoExposureNs: Long,
    autoIso: Int,
    shutterNs: Long,
    isoMin: Int,
    isoMax: Int,
): Int = (autoIso.toDouble() * autoExposureNs / shutterNs).roundToInt().coerceIn(isoMin, isoMax)

/** What the camera exposed the last frame with, from its capture results. */
data class Exposure(
    val exposureNs: Long,
    val iso: Int,
    /** False when the app set them (a fixed shutter). */
    val auto: Boolean,
) {
    /** "1/58 s ISO 800 auto". */
    fun text(): String = "1/${(NS_PER_SEC.toDouble() / exposureNs).roundToInt()} s ISO $iso ${if (auto) "auto" else "fixed"}"
}

private const val NS_PER_SEC = 1_000_000_000L
