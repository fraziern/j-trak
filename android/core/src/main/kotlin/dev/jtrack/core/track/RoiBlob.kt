package dev.jtrack.core.track

import dev.jtrack.core.util.jsHypot
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A piece of a video frame: RGBA pixels (4 bytes each) and where its top-left corner sits in the frame. */
class RoiImage(
    val rgba: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    /** Frame pixel coordinates of the image's top-left pixel. */
    val originXPx: Int,
    val originYPx: Int,
)

/** Options of [findBlob]; the same names, meanings and defaults as the web app's `BlobOptions`. */
data class BlobOptions(
    /** How far a pixel's hue may be from the track's, in degrees. */
    val hueToleranceDeg: Double = 20.0,
    /** Pixels below this saturation (core, white, gray) don't count. */
    val minSaturation: Double = 0.35,
    /** Pixels below this value (background) don't count. */
    val minValue: Double = 0.45,
    /**
     * Minimum value for a track whose hue is in one of [brightHueRangesDeg]: orange-red is skin's hue and blue is the
     * ball's own glow cast on a shirt or wall, both dimmer than the ball. It combines with [minValue] by taking the
     * larger. 0 turns it off.
     */
    val brightMinValue: Double = 0.8,
    /** Inclusive ranges that do not wrap past 360 degrees. */
    val brightHueRangesDeg: List<Pair<Double, Double>> = listOf(8.0 to 45.0, 190.0 to 260.0),
    /** Pixels at least this bright and not saturated are the white-hot core. */
    val whiteMinValue: Double = 0.9,
    /** Fewest pixels of the track's color for a result (the white core alone is not a ball). */
    val minPixels: Int = 6,
    /** Radius of the narrowed window around the ball, in frame pixels. */
    val windowRadiusPx: Double = 14.0,
)

/**
 * Finds a ball by its learned LED color inside a small region of a frame. Port of `findBlob` in `roiBlob.ts`: a mean
 * shift that starts at the prediction, widens a ball-sized circle until something matches, then settles on that
 * blob's center (colored and white-hot pixels together). Pure: pixels in, a position out.
 *
 * The blob of [hueDeg] nearest `(startXPx, startYPx)` in [img] (frame coordinates), or null if too few pixels match.
 */
fun findBlob(
    img: RoiImage,
    hueDeg: Double,
    startXPx: Double,
    startYPx: Double,
    opts: BlobOptions = BlobOptions(),
): Blob? {
    val hueMod = ((hueDeg % 360) + 360) % 360
    val inBrightRange = opts.brightHueRangesDeg.any { (lo, hi) -> hueMod >= lo && hueMod <= hi }
    val minV = if (inBrightRange) max(opts.minValue, opts.brightMinValue) else opts.minValue
    val whiteMin = opts.whiteMinValue * MAX_BYTE
    val windowPx = opts.windowRadiusPx
    val widthPx = img.widthPx
    val heightPx = img.heightPx

    /** Centroid of the matching pixels within [radiusPx] of `(cx, cy)` (image coordinates). */
    fun pass(
        cx: Double,
        cy: Double,
        radiusPx: Double,
    ): Blob? {
        val r2 = radiusPx * radiusPx
        val x1 = max(0.0, floor(cx - radiusPx)).toInt()
        val x2 = min((widthPx - 1).toDouble(), ceil(cx + radiusPx)).toInt()
        val y1 = max(0.0, floor(cy - radiusPx)).toInt()
        val y2 = min((heightPx - 1).toDouble(), ceil(cy + radiusPx)).toInt()
        var sx = 0.0
        var sy = 0.0
        var n = 0 // pixels of the ball: color and white core
        var nColor = 0
        for (y in y1..y2) {
            val dy = y - cy
            for (x in x1..x2) {
                val dx = x - cx
                if (dx * dx + dy * dy > r2) continue
                val i = (y * widthPx + x) * 4
                val r = (img.rgba[i].toInt() and 0xFF).toDouble()
                val g = (img.rgba[i + 1].toInt() and 0xFF).toDouble()
                val b = (img.rgba[i + 2].toInt() and 0xFF).toDouble()
                val mx = max(r, max(g, b))
                val d = mx - min(r, min(g, b))
                if (mx < minV * MAX_BYTE) continue // dark
                if (d < opts.minSaturation * mx) {
                    // Not saturated: part of the ball only if it is the white-hot core.
                    if (mx >= whiteMin) {
                        sx += x
                        sy += y
                        n++
                    }
                    continue
                }
                var h =
                    when (mx) {
                        r -> ((g - b) / d) % 6
                        g -> (b - r) / d + 2
                        else -> (r - g) / d + 4
                    }
                h *= 60
                var dh = abs(h - hueDeg) % 360
                if (dh > 180) dh = 360 - dh
                if (dh > opts.hueToleranceDeg) continue
                sx += x
                sy += y
                n++
                nColor++
            }
        }
        if (nColor < opts.minPixels) return null
        return Blob(sx / n, sy / n, nColor)
    }

    // Widen the search from the prediction until something matches: the nearest ball wins.
    var cx = startXPx - img.originXPx
    var cy = startYPx - img.originYPx
    val wholePx = jsHypot(widthPx.toDouble(), heightPx.toDouble())
    var blob: Blob? = null
    var r = windowPx
    while (blob == null && r < wholePx * 2) {
        blob = pass(cx, cy, r)
        r *= 2
    }
    // Then settle on its center with a ball-sized window.
    var i = 0
    while (i < SETTLE_PASSES && blob != null) {
        cx = blob.xPx
        cy = blob.yPx
        blob = pass(cx, cy, windowPx)
        if (blob != null && jsHypot(blob.xPx - cx, blob.yPx - cy) < SETTLED_PX) break
        i++
    }
    if (blob == null) return null
    return Blob(blob.xPx + img.originXPx, blob.yPx + img.originYPx, blob.pixels)
}

private const val MAX_BYTE = 255.0
private const val SETTLE_PASSES = 3
private const val SETTLED_PX = 0.25
