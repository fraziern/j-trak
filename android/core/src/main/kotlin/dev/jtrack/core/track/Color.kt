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

/**
 * A track's learned color: a running average of its samples. Port of `ColorLearner`.
 *
 * [rate] is the weight of a new sample once the average has settled. A sample whose hue is more than [maxHueJumpDeg]
 * from the average, once there are 5, is an outlier and is skipped; if [restartAfter] samples in a row are outliers
 * the average was wrong, and it starts over.
 */
class ColorLearner(
    private val rate: Double = 0.1,
    private val maxHueJumpDeg: Double = 60.0,
    private val restartAfter: Int = 15,
) {
    private var cosAvg = 0.0
    private var sinAvg = 0.0
    private var sat = 0.0
    private var value = 0.0
    private var count = 0
    private var pixelTotal = 0
    private var rejectedInARow = 0

    /** How many samples were accepted. */
    val samples: Int get() = count

    /** Adds a sample; false if it was skipped as an outlier. */
    fun add(sample: ColorSample): Boolean {
        val current = signature
        if (current != null && count >= MIN_SETTLED && hueDistanceDeg(sample.hueDeg, current.hueDeg) > maxHueJumpDeg) {
            rejectedInARow++
            if (rejectedInARow < restartAfter) return false
            cosAvg = 0.0
            sinAvg = 0.0
            sat = 0.0
            value = 0.0
            count = 0
            pixelTotal = 0
        }
        rejectedInARow = 0
        val w = max(1.0 / (count + 1), rate)
        val rad = sample.hueDeg * Math.PI / 180
        cosAvg += w * (cos(rad) - cosAvg)
        sinAvg += w * (sin(rad) - sinAvg)
        sat += w * (sample.saturation - sat)
        value += w * (sample.value - value)
        count++
        pixelTotal += sample.pixels
        return true
    }

    /** The learned color (`pixels` is the total over the accepted samples), or null before any. */
    val signature: ColorSample?
        get() {
            if (count == 0) return null
            var hueDeg = atan2(sinAvg, cosAvg) * 180 / Math.PI
            if (hueDeg < 0) hueDeg += 360
            return ColorSample(hueDeg, sat, value, pixelTotal)
        }
}

private const val MIN_SETTLED = 5
