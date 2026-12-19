package dev.jtrack.core.detect

import dev.jtrack.core.track.SampleOptions
import dev.jtrack.core.track.sampleBoxColor
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Packed ARGB of the raw pixel (rx, ry) (nearest sample, chroma at half resolution). */
private fun rawArgb(
    frame: YuvFrame,
    rx: Int,
    ry: Int,
    cs: YuvColorSpace,
): Int {
    val yv =
        (
            frame.y.buffer
                .get(ry * frame.y.rowStride + rx * frame.y.pixelStride)
                .toInt() and 0xFF
        ).toDouble()
    val u =
        (
            frame.u.buffer
                .get((ry / 2) * frame.u.rowStride + (rx / 2) * frame.u.pixelStride)
                .toInt() and 0xFF
        ) - 128.0
    val v =
        (
            frame.v.buffer
                .get((ry / 2) * frame.v.rowStride + (rx / 2) * frame.v.pixelStride)
                .toInt() and 0xFF
        ) - 128.0
    val yy: Double
    val cu: Double
    val cv: Double
    if (cs.limitedRange) {
        yy = (yv - 16.0) * (255.0 / 219.0)
        cu = u * (255.0 / 224.0)
        cv = v * (255.0 / 224.0)
    } else {
        yy = yv
        cu = u
        cv = v
    }
    val r = clampByte(yy + cs.rv * cv)
    val g = clampByte(yy - cs.gu * cu - cs.gv * cv)
    val b = clampByte(yy + cs.bu * cu)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

private fun clampByte(x: Double): Int = min(max(Math.round(x).toInt(), 0), 255)

/** Raw pixel for the upright pixel (ux, uy), for a frame turned clockwise by [rotationDeg]. */
private fun uprightToRawX(
    ux: Int,
    uy: Int,
    rawW: Int,
    rotationDeg: Int,
): Int =
    when (rotationDeg) {
        0 -> ux
        90 -> uy
        180 -> rawW - 1 - ux
        else -> rawW - 1 - uy
    }

private fun uprightToRawY(
    ux: Int,
    uy: Int,
    rawH: Int,
    rotationDeg: Int,
): Int =
    when (rotationDeg) {
        0 -> uy
        90 -> rawH - 1 - ux
        180 -> rawH - 1 - uy
        else -> ux
    }

/**
 * An upright ARGB picture of the frame at [outW] x [outH] (nearest sampling), for the preview. Not mirrored: the
 * display flips it. Write into [out] (size outW * outH) to reuse a buffer.
 */
fun yuvToUprightArgb(
    frame: YuvFrame,
    rotationDeg: Int,
    outW: Int,
    outH: Int,
    colorSpace: YuvColorSpace = YuvColorSpace.BT601_FULL,
    out: IntArray = IntArray(outW * outH),
): IntArray {
    val uw = uprightWidth(frame.widthPx, frame.heightPx, rotationDeg)
    val uh = uprightHeight(frame.widthPx, frame.heightPx, rotationDeg)
    require(out.size == outW * outH) { "output buffer has the wrong size" }
    for (oy in 0 until outH) {
        val uy = min(uh - 1, (oy * uh) / outH)
        for (ox in 0 until outW) {
            val ux = min(uw - 1, (ox * uw) / outW)
            val rx = uprightToRawX(ux, uy, frame.widthPx, rotationDeg)
            val ry = uprightToRawY(ux, uy, frame.heightPx, rotationDeg)
            out[oy * outW + ox] = rawArgb(frame, rx, ry, colorSpace)
        }
    }
    return out
}

/**
 * The color of a detection's box, read from the camera frame: [box] is in upright (unmirrored) source pixels, like
 * every detection. Crops the box to RGBA and takes [sampleBoxColor] of it.
 */
fun sampleYuvBoxColor(
    frame: YuvFrame,
    rotationDeg: Int,
    box: Box,
    colorSpace: YuvColorSpace = YuvColorSpace.BT601_FULL,
    opts: SampleOptions = SampleOptions(),
): ColorSample? {
    val uw = uprightWidth(frame.widthPx, frame.heightPx, rotationDeg)
    val uh = uprightHeight(frame.widthPx, frame.heightPx, rotationDeg)
    val x1 = max(0, floor(box.x1).toInt())
    val y1 = max(0, floor(box.y1).toInt())
    val x2 = min(uw, ceil(box.x2).toInt())
    val y2 = min(uh, ceil(box.y2).toInt())
    val w = x2 - x1
    val h = y2 - y1
    if (w <= 0 || h <= 0) return null
    val rgba = ByteArray(w * h * 4)
    for (y in 0 until h) {
        for (x in 0 until w) {
            val rx = uprightToRawX(x1 + x, y1 + y, frame.widthPx, rotationDeg)
            val ry = uprightToRawY(x1 + x, y1 + y, frame.heightPx, rotationDeg)
            val argb = rawArgb(frame, rx, ry, colorSpace)
            val i = (y * w + x) * 4
            rgba[i] = (argb shr 16).toByte()
            rgba[i + 1] = (argb shr 8).toByte()
            rgba[i + 2] = argb.toByte()
            rgba[i + 3] = 0xFF.toByte()
        }
    }
    return sampleBoxColor(rgba, w, h, Box(0.0, 0.0, w.toDouble(), h.toDouble()), opts)
}
