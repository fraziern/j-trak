package dev.jtrack.app.capture

import android.media.Image
import dev.jtrack.core.detect.YuvFrame
import dev.jtrack.core.detect.YuvPlane
import java.nio.ByteBuffer

/** A camera frame copied out of the camera's buffers, with the times and rotation it was taken with. */
class CapturedFrame(
    val yuv: YuvFrame,
    /** Sensor timestamp in nanoseconds (the time base is the camera's; see Camera2Source). */
    val sensorTimestampNs: Long,
    /** Clockwise degrees that turn the raw frame upright. */
    val rotationDeg: Int,
    /** Wall-clock time the frame arrived, for the cadence and round-trip times only. */
    val arrivedAtNs: Long,
)

/**
 * A one-frame hand-off between the camera thread and a consumer thread: [offer] copies a frame in only when the
 * slot is empty (otherwise the frame is counted as dropped by the caller, never queued), [take] waits for one, and
 * [release] empties the slot once the consumer is done with the buffers.
 */
class FrameSlot {
    private val lock = Object()
    private var full = false
    private var width = 0
    private var height = 0
    private var yBuf = ByteArray(0)
    private var uBuf = ByteArray(0)
    private var vBuf = ByteArray(0)
    private var yRow = 0
    private var uRow = 0
    private var uPix = 0
    private var vRow = 0
    private var vPix = 0
    private var timestampNs = 0L
    private var rotationDeg = 0
    private var arrivedAtNs = 0L
    private var closed = false

    /** Copies [image] in if the slot is empty; false (nothing copied) if the consumer still holds the last one. */
    fun offer(
        image: Image,
        rotationDeg: Int,
        arrivedAtNs: Long,
    ): Boolean {
        synchronized(lock) {
            if (full || closed) return false
            val p = image.planes
            width = image.width
            height = image.height
            yRow = p[0].rowStride
            uRow = p[1].rowStride
            uPix = p[1].pixelStride
            vRow = p[2].rowStride
            vPix = p[2].pixelStride
            yBuf = copy(p[0].buffer, yBuf)
            uBuf = copy(p[1].buffer, uBuf)
            vBuf = copy(p[2].buffer, vBuf)
            timestampNs = image.timestamp
            this.rotationDeg = rotationDeg
            this.arrivedAtNs = arrivedAtNs
            full = true
            lock.notifyAll()
            return true
        }
    }

    /** Waits up to [timeoutMs] for a frame; null on timeout or after [close]. Call [release] when done with it. */
    fun take(timeoutMs: Long): CapturedFrame? {
        synchronized(lock) {
            val deadline = System.nanoTime() + timeoutMs * 1_000_000
            while (!full && !closed) {
                val leftMs = (deadline - System.nanoTime()) / 1_000_000
                if (leftMs <= 0) return null
                lock.wait(leftMs)
            }
            if (!full) return null
            val yuv =
                YuvFrame(
                    width,
                    height,
                    YuvPlane(ByteBuffer.wrap(yBuf), yRow, 1),
                    YuvPlane(ByteBuffer.wrap(uBuf), uRow, uPix),
                    YuvPlane(ByteBuffer.wrap(vBuf), vRow, vPix),
                )
            return CapturedFrame(yuv, timestampNs, rotationDeg, arrivedAtNs)
        }
    }

    fun release() {
        synchronized(lock) { full = false }
    }

    /** Makes the slot usable again after [close] (a restart). */
    fun reopen() {
        synchronized(lock) {
            closed = false
            full = false
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            lock.notifyAll()
        }
    }

    private fun copy(
        src: ByteBuffer,
        dst: ByteArray,
    ): ByteArray {
        val b = src.duplicate()
        b.rewind()
        val n = b.remaining()
        val out = if (dst.size == n) dst else ByteArray(n)
        b.get(out, 0, n)
        return out
    }
}
