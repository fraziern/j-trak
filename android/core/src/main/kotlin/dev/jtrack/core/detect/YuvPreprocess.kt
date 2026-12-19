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
private const val FIXED_ONE = 256
private const val FIXED_SHIFT = 8

/** The bytes of a plane as an array: the backing array when there is one, else a copy. */
private fun bytesOf(plane: YuvPlane): ByteArray {
    val b = plane.buffer
    if (b.hasArray() && b.arrayOffset() == 0) return b.array()
    val copy = ByteArray(b.capacity())
    b.duplicate().also { it.rewind() }.get(copy, 0, copy.size)
    return copy
}

/**
 * Turns camera frames into the model input [1, 3, S, S]: rotated upright by a quarter-turn count (clockwise, to make
 * the scene upright), scaled into the letterbox with bilinear sampling, gray 114 padding, planar RGB scaled to 0 to 1.
 * The native counterpart of the web app's canvas draw plus `rgbaToChw`. Not mirrored: the data stays in unmirrored
 * upright pixels, like every detection.
 *
 * The sampling positions depend only on the frame size and strides, the rotation and the letterbox, so they are
 * tabulated once (rebuilt when any of them changes) and each frame is then a few integer operations per pixel.
 * Not thread-safe: use one per thread.
 */
class YuvLetterboxer(
    private val colorSpace: YuvColorSpace = YuvColorSpace.BT601_FULL,
) {
    private var key = ""
    private var size = 0
    private var scaledW = 0
    private var scaledH = 0
    private var padX = 0
    private var padY = 0
    private var i00 = IntArray(0)
    private var i01 = IntArray(0)
    private var i10 = IntArray(0)
    private var i11 = IntArray(0)
    private var wx = IntArray(0)
    private var wy = IntArray(0)
    private var uIdx = IntArray(0)
    private var vIdx = IntArray(0)
    private val toUnit = FloatArray(256) { it / 255f }

    fun convert(
        frame: YuvFrame,
        rotationDeg: Int,
        lb: Letterbox,
        out: FloatArray = FloatArray(3 * lb.sizePx * lb.sizePx),
    ): FloatArray {
        require(rotationDeg == 0 || rotationDeg == 90 || rotationDeg == 180 || rotationDeg == 270) {
            "rotation must be 0, 90, 180 or 270, got $rotationDeg"
        }
        val plane = lb.sizePx * lb.sizePx
        require(out.size == plane * 3) { "output buffer has the wrong size" }
        prepare(frame, rotationDeg, lb)
        out.fill(PAD_GRAY)
        val yb = bytesOf(frame.y)
        val ub = bytesOf(frame.u)
        val vb = bytesOf(frame.v)
        val rv = Math.round(colorSpace.rv * FIXED_ONE).toInt()
        val gu = Math.round(colorSpace.gu * FIXED_ONE).toInt()
        val gv = Math.round(colorSpace.gv * FIXED_ONE).toInt()
        val bu = Math.round(colorSpace.bu * FIXED_ONE).toInt()
        val limited = colorSpace.limitedRange
        var n = 0
        for (oy in 0 until scaledH) {
            var o = (padY + oy) * size + padX
            for (ox in 0 until scaledW) {
                val fx = wx[n]
                val fy = wy[n]
                val top = (yb[i00[n]].toInt() and 0xFF) * (FIXED_ONE - fx) + (yb[i01[n]].toInt() and 0xFF) * fx
                val bottom = (yb[i10[n]].toInt() and 0xFF) * (FIXED_ONE - fx) + (yb[i11[n]].toInt() and 0xFF) * fx
                var luma = (top * (FIXED_ONE - fy) + bottom * fy) shr (2 * FIXED_SHIFT)
                var u = (ub[uIdx[n]].toInt() and 0xFF) - 128
                var v = (vb[vIdx[n]].toInt() and 0xFF) - 128
                if (limited) {
                    luma = ((luma - 16) * LIMITED_LUMA + HALF) shr FIXED_SHIFT
                    u = (u * LIMITED_CHROMA + HALF) shr FIXED_SHIFT
                    v = (v * LIMITED_CHROMA + HALF) shr FIXED_SHIFT
                }
                out[o] = toUnit[clamp255(luma + ((rv * v) shr FIXED_SHIFT))]
                out[plane + o] = toUnit[clamp255(luma - ((gu * u + gv * v) shr FIXED_SHIFT))]
                out[2 * plane + o] = toUnit[clamp255(luma + ((bu * u) shr FIXED_SHIFT))]
                o++
                n++
            }
        }
        return out
    }

    private fun prepare(
        frame: YuvFrame,
        rotationDeg: Int,
        lb: Letterbox,
    ) {
        val k =
            listOf(
                frame.widthPx,
                frame.heightPx,
                rotationDeg,
                lb.sizePx,
                lb.scaledWidthPx,
                lb.scaledHeightPx,
                frame.y.rowStride,
                frame.u.rowStride,
                frame.u.pixelStride,
                frame.v.rowStride,
                frame.v.pixelStride,
            ).joinToString(":")
        if (k == key) return
        key = k
        size = lb.sizePx
        scaledW = lb.scaledWidthPx
        scaledH = lb.scaledHeightPx
        padX = lb.padXPx
        padY = lb.padYPx
        val count = scaledW * scaledH
        i00 = IntArray(count)
        i01 = IntArray(count)
        i10 = IntArray(count)
        i11 = IntArray(count)
        wx = IntArray(count)
        wy = IntArray(count)
        uIdx = IntArray(count)
        vIdx = IntArray(count)
        val rawW = frame.widthPx
        val rawH = frame.heightPx
        val maxX = rawW - 1
        val maxY = rawH - 1
        var n = 0
        for (oy in 0 until scaledH) {
            val uy = (oy + 0.5) / lb.scaleY
            for (ox in 0 until scaledW) {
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
                val fx = rx - 0.5
                val fy = ry - 0.5
                val x0 = Math.floor(fx).toInt()
                val y0 = Math.floor(fy).toInt()
                val xa = min(max(x0, 0), maxX)
                val xb = min(max(x0 + 1, 0), maxX)
                val ya = min(max(y0, 0), maxY)
                val yb = min(max(y0 + 1, 0), maxY)
                val r = frame.y.rowStride
                i00[n] = ya * r + xa
                i01[n] = ya * r + xb
                i10[n] = yb * r + xa
                i11[n] = yb * r + xb
                wx[n] = Math.round((fx - x0) * FIXED_ONE).toInt()
                wy[n] = Math.round((fy - y0) * FIXED_ONE).toInt()
                val cx = min(max(Math.floor(rx).toInt(), 0), maxX) / 2
                val cy = min(max(Math.floor(ry).toInt(), 0), maxY) / 2
                uIdx[n] = cy * frame.u.rowStride + cx * frame.u.pixelStride
                vIdx[n] = cy * frame.v.rowStride + cx * frame.v.pixelStride
                n++
            }
        }
    }

    private fun clamp255(x: Int): Int =
        if (x < 0) {
            0
        } else if (x > 255) {
            255
        } else {
            x
        }

    private companion object {
        const val HALF = 128
        const val LIMITED_LUMA = 298
        const val LIMITED_CHROMA = 291
    }
}

/** One-shot [YuvLetterboxer.convert] for tests and tools; per-frame callers keep a [YuvLetterboxer]. */
fun yuvToLetterboxChw(
    frame: YuvFrame,
    rotationDeg: Int,
    lb: Letterbox,
    colorSpace: YuvColorSpace = YuvColorSpace.BT601_FULL,
    out: FloatArray = FloatArray(3 * lb.sizePx * lb.sizePx),
): FloatArray = YuvLetterboxer(colorSpace).convert(frame, rotationDeg, lb, out)
