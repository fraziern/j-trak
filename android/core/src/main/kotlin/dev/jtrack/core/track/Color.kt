package dev.jtrack.core.track

import dev.jtrack.core.detect.Box
import dev.jtrack.core.detect.ColorSample
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * LED color signature of a ball (web SPEC 2.4); port of the pixel half of `src/track/color.ts`. `sampleBoxColor`
 * keeps the bright, saturated pixels of a detection box (the glow, not the background or a hand) and summarizes them
 * as an HSV signature. Hue is an angle, so it is averaged as a vector. `ColorLearner` comes with the tracker (N3).
 */

data class SampleOptions(
    /** Pixels below this saturation are core, white or gray and ignored. */
    val minSaturation: Double = 0.35,
    /** Pixels below this value are background and ignored. */
    val minValue: Double = 0.45,
    /** Fewest qualifying pixels for a sample. */
    val minPixels: Int = 6,
)

/** HSV: hue in degrees [0, 360), saturation and value in [0, 1]. */
data class Hsv(
    val hueDeg: Double,
    val saturation: Double,
    val value: Double,
)

/** RGB 0 to 255 to HSV. */
fun rgbToHsv(
    r: Int,
    g: Int,
    b: Int,
): Hsv {
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val d = (mx - mn).toDouble()
    var h = 0.0
    if (d > 0) {
        h =
            when (mx) {
                r -> ((g - b) / d) % 6
                g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            }
        h *= 60
        if (h < 0) h += 360
    }
    return Hsv(h, if (mx == 0) 0.0 else d / mx, mx / 255.0)
}

/** Smallest angle between two hues, 0 to 180. */
fun hueDistanceDeg(
    a: Double,
    b: Double,
): Double {
    val d = Math.abs(a - b) % 360
    return if (d > 180) 360 - d else d
}

private const val DEG_PER_RAD = 180.0 / Math.PI

/**
 * The color of the bright, saturated pixels inside [box] (pixel coordinates of the image, which is RGBA bytes,
 * [widthPx] by [heightPx]). Null when too few pixels qualify (a dim or white ball).
 */
fun sampleBoxColor(
    rgba: ByteArray,
    widthPx: Int,
    heightPx: Int,
    box: Box,
    opts: SampleOptions = SampleOptions(),
): ColorSample? {
    val x1 = max(0, floor(box.x1).toInt())
    val y1 = max(0, floor(box.y1).toInt())
    val x2 = min(widthPx, ceil(box.x2).toInt())
    val y2 = min(heightPx, ceil(box.y2).toInt())
    var cosSum = 0.0
    var sinSum = 0.0
    var weight = 0.0
    var sSum = 0.0
    var vSum = 0.0
    var n = 0
    for (y in y1 until y2) {
        for (x in x1 until x2) {
            val i = (y * widthPx + x) * 4
            val hsv = rgbToHsv(rgba[i].toInt() and 0xFF, rgba[i + 1].toInt() and 0xFF, rgba[i + 2].toInt() and 0xFF)
            if (hsv.saturation < opts.minSaturation || hsv.value < opts.minValue) continue
            val w = hsv.saturation * hsv.value
            val rad = hsv.hueDeg / DEG_PER_RAD
            cosSum += w * cos(rad)
            sinSum += w * sin(rad)
            weight += w
            sSum += hsv.saturation
            vSum += hsv.value
            n++
        }
    }
    if (n < opts.minPixels || weight == 0.0) return null
    var hueDeg = atan2(sinSum, cosSum) * DEG_PER_RAD
    if (hueDeg < 0) hueDeg += 360
    return ColorSample(hueDeg, sSum / n, vSum / n, n)
}
