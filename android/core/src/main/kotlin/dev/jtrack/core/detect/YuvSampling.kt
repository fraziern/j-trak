package dev.jtrack.core.detect

import dev.jtrack.core.track.SampleOptions
import dev.jtrack.core.track.sampleBoxColor
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Packed ARGB of the raw pixel (rx, ry) (nearest sample, chroma at half resolution). */
internal fun rawArgb(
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
internal fun uprightToRawX(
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

internal fun uprightToRawY(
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

/** The products of [rawArgb] for each byte of Y, U and V, so a whole picture needs only sums. */
private class ColorTables(
    cs: YuvColorSpace,
) {
    val y = DoubleArray(BYTES) { if (cs.limitedRange) (it - 16.0) * (255.0 / 219.0) else it.toDouble() }
    val rv = chroma(cs) { cs.rv * it }
    val gu = chroma(cs) { cs.gu * it }
    val gv = chroma(cs) { cs.gv * it }
    val bu = chroma(cs) { cs.bu * it }

    private fun chroma(
        cs: YuvColorSpace,
        times: (Double) -> Double,
    ) = DoubleArray(BYTES) { times(if (cs.limitedRange) (it - 128.0) * (255.0 / 224.0) else it - 128.0) }
}

private const val BYTES = 256
private val colorTables = YuvColorSpace.entries.map { ColorTables(it) }

/** [clampByte] for the inner loop: the same number without a call to round. */
private fun toByteRange(x: Double): Int =
    when {
        x <= 0.0 -> 0
        x >= 255.0 -> 255
        else -> (x + 0.5).toInt()
    }

/** One line of a plane from byte [start], as many bytes as [line] holds or as the plane still has. */
private fun ByteBuffer.readLine(
    start: Int,
    line: ByteArray,
) {
    position(start)
    get(line, 0, min(line.size, remaining()))
}

/**
 * An upright ARGB picture of the frame at [outW] x [outH] (nearest sampling), for the preview. Not mirrored: the
 * display flips it. Write into [out] (size outW * outH) to reuse a buffer. Made for every frame shown, so it reads the
 * frame a line at a time and looks the colors' products up; each pixel is exactly [rawArgb]'s.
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
    val uxOf = IntArray(outW) { min(uw - 1, (it * uw) / outW) }
    val uyOf = IntArray(outH) { min(uh - 1, (it * uh) / outH) }
    // The picture's lines are the frame's lines, or its columns after a quarter turn. Either way a frame line gives a
    // run of pixels: [along] picks them in the line, [step] apart in the output.
    val quarterTurn = rotationDeg == 90 || rotationDeg == 270
    val lines = if (quarterTurn) outW else outH
    val along =
        if (quarterTurn) {
            IntArray(outH) { uprightToRawX(0, uyOf[it], frame.widthPx, rotationDeg) }
        } else {
            IntArray(outW) { uprightToRawX(uxOf[it], 0, frame.widthPx, rotationDeg) }
        }
    val step = if (quarterTurn) outW else 1

    val yStride = frame.y.pixelStride
    val uStride = frame.u.pixelStride
    val vStride = frame.v.pixelStride
    // Copies, so reading does not move the position of a buffer the detector may be reading.
    val yBuf =
        frame.y.buffer
            .duplicate()
            .apply { clear() }
    val uBuf =
        frame.u.buffer
            .duplicate()
            .apply { clear() }
    val vBuf =
        frame.v.buffer
            .duplicate()
            .apply { clear() }
    val yLine = ByteArray((frame.widthPx - 1) * yStride + 1)
    val uLine = ByteArray((frame.widthPx - 1) / 2 * uStride + 1)
    val vLine = ByteArray((frame.widthPx - 1) / 2 * vStride + 1)
    val c = colorTables[colorSpace.ordinal]
    for (line in 0 until lines) {
        val ry =
            if (quarterTurn) {
                uprightToRawY(uxOf[line], 0, frame.heightPx, rotationDeg)
            } else {
                uprightToRawY(0, uyOf[line], frame.heightPx, rotationDeg)
            }
        yBuf.readLine(ry * frame.y.rowStride, yLine)
        uBuf.readLine(ry / 2 * frame.u.rowStride, uLine)
        vBuf.readLine(ry / 2 * frame.v.rowStride, vLine)
        var o = if (quarterTurn) line else line * outW
        for (rx in along) {
            val yy = c.y[yLine[rx * yStride].toInt() and 0xFF]
            val u = uLine[(rx shr 1) * uStride].toInt() and 0xFF
            val v = vLine[(rx shr 1) * vStride].toInt() and 0xFF
            val r = toByteRange(yy + c.rv[v])
            val g = toByteRange(yy - c.gu[u] - c.gv[v])
            val b = toByteRange(yy + c.bu[u])
            out[o] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            o += step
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
