package dev.jtrack.core.detect

import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/** One plane of a YUV_420_888 image, as Camera2 delivers it (absolute indexing, no position needed). */
class YuvPlane(
    val buffer: ByteBuffer,
    val rowStride: Int,
    val pixelStride: Int,
)

/** A camera frame in YUV_420_888: full-size Y, half-size U and V; [widthPx] and [heightPx] are the raw size. */
class YuvFrame(
    val widthPx: Int,
    val heightPx: Int,
    val y: YuvPlane,
    val u: YuvPlane,
    val v: YuvPlane,
)

/** How YUV maps to RGB. Camera2 output is usually BT.601 full range; the on-device color check confirms it. */
enum class YuvColorSpace(
    val rv: Double,
    val gu: Double,
    val gv: Double,
    val bu: Double,
    val limitedRange: Boolean,
) {
    BT601_FULL(1.402, 0.344136, 0.714136, 1.772, false),
    BT601_LIMITED(1.402, 0.344136, 0.714136, 1.772, true),
    BT709_FULL(1.5748, 0.1873, 0.4681, 1.8556, false),
    BT709_LIMITED(1.5748, 0.1873, 0.4681, 1.8556, true),
}

/** Upright size of a raw frame turned by [rotationDeg] (0, 90, 180 or 270, clockwise). */
fun uprightWidth(
    rawWidthPx: Int,
    rawHeightPx: Int,
    rotationDeg: Int,
): Int = if (rotationDeg == 90 || rotationDeg == 270) rawHeightPx else rawWidthPx

fun uprightHeight(
    rawWidthPx: Int,
    rawHeightPx: Int,
    rotationDeg: Int,
): Int = if (rotationDeg == 90 || rotationDeg == 270) rawWidthPx else rawHeightPx

private const val PAD_GRAY = LETTERBOX_PAD_VALUE / 255f

/**
 * Turns a camera frame into the model input [1, 3, S, S]: rotated upright by [rotationDeg] (clockwise, to make the
 * scene upright), scaled into the letterbox [lb] with bilinear sampling, gray 114 padding, planar RGB scaled to 0 to 1.
 * The native counterpart of the web app's canvas draw plus `rgbaToChw`. Not mirrored: the data stays in unmirrored
 * upright pixels, like every detection. Pass [out] (size 3 * S * S) to reuse a buffer across frames.
 */
fun yuvToLetterboxChw(
    frame: YuvFrame,
    rotationDeg: Int,
    lb: Letterbox,
    colorSpace: YuvColorSpace = YuvColorSpace.BT601_FULL,
    out: FloatArray = FloatArray(3 * lb.sizePx * lb.sizePx),
): FloatArray {
    require(rotationDeg == 0 || rotationDeg == 90 || rotationDeg == 180 || rotationDeg == 270) {
        "rotation must be 0, 90, 180 or 270, got $rotationDeg"
    }
    val size = lb.sizePx
    val plane = size * size
    require(out.size == plane * 3) { "output buffer has the wrong size" }
    out.fill(PAD_GRAY)
    val rawW = frame.widthPx
    val rawH = frame.heightPx
    for (oy in 0 until lb.scaledHeightPx) {
        // Continuous upright coordinates of the output pixel's center
        val uy = (oy + 0.5) / lb.scaleY
        for (ox in 0 until lb.scaledWidthPx) {
            val ux = (ox + 0.5) / lb.scaleX
            val rx: Double
            val ry: Double
            when (rotationDeg) {
                0 -> {
                    rx = ux
                    ry = uy
                }
                90 -> {
                    rx = uy
                    ry = rawH - ux
                }
                180 -> {
                    rx = rawW - ux
                    ry = rawH - uy
                }
                else -> {
                    rx = rawW - uy
                    ry = ux
                }
            }
            val o = (lb.padYPx + oy) * size + lb.padXPx + ox
            writePixel(frame, rx, ry, colorSpace, out, o, plane)
        }
    }
    return out
}

private fun writePixel(
    frame: YuvFrame,
    rx: Double,
    ry: Double,
    cs: YuvColorSpace,
    out: FloatArray,
    o: Int,
    plane: Int,
) {
    val fx = rx - 0.5
    val fy = ry - 0.5
    val x0 = Math.floor(fx).toInt()
    val y0 = Math.floor(fy).toInt()
    val tx = fx - x0
    val ty = fy - y0
    val maxX = frame.widthPx - 1
    val maxY = frame.heightPx - 1
    val xa = min(max(x0, 0), maxX)
    val xb = min(max(x0 + 1, 0), maxX)
    val ya = min(max(y0, 0), maxY)
    val yb = min(max(y0 + 1, 0), maxY)
    val top = lerp(sample(frame.y, xa, ya), sample(frame.y, xb, ya), tx)
    val bottom = lerp(sample(frame.y, xa, yb), sample(frame.y, xb, yb), tx)
    val luma = lerp(top, bottom, ty)
    // Chroma is half resolution: take the nearest chroma sample of the pixel the center falls in.
    val cx = min(max(Math.floor(rx).toInt(), 0), maxX) / 2
    val cy = min(max(Math.floor(ry).toInt(), 0), maxY) / 2
    val u = sample(frame.u, cx, cy) - 128.0
    val v = sample(frame.v, cx, cy) - 128.0
    val yy: Double
    val cu: Double
    val cv: Double
    if (cs.limitedRange) {
        yy = (luma - 16.0) * (255.0 / 219.0)
        cu = u * (255.0 / 224.0)
        cv = v * (255.0 / 224.0)
    } else {
        yy = luma
        cu = u
        cv = v
    }
    out[o] = clamp255(yy + cs.rv * cv) / 255f
    out[plane + o] = clamp255(yy - cs.gu * cu - cs.gv * cv) / 255f
    out[2 * plane + o] = clamp255(yy + cs.bu * cu) / 255f
}

private fun sample(
    p: YuvPlane,
    x: Int,
    y: Int,
): Double = (p.buffer.get(y * p.rowStride + x * p.pixelStride).toInt() and 0xFF).toDouble()

private fun lerp(
    a: Double,
    b: Double,
    t: Double,
): Double = a + (b - a) * t

private fun clamp255(x: Double): Float = min(max(x, 0.0), 255.0).toFloat()
