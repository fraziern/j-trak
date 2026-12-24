package dev.jtrack.core.detect

import kotlin.math.hypot
import kotlin.math.max

/** Detections closer together than this are not compared: a ball near its apex hardly moves between them. */
private const val COMPARE_SEC = 0.15

/** A gap longer than this is a pause, not motion. */
private const val MAX_GAP_SEC = 1.0

/** Slack for frame times that fall just short of a whole interval. */
private const val SLACK_SEC = 0.01

/** This many comparisons in a row must show motion, so one false box does not count. */
private const val MOVES_NEEDED = 2

/** Balls count as moving for this long after the last motion seen (a drop, a short pause). */
const val MOTION_HOLD_SEC = 5.0

/**
 * Says whether balls are being juggled, from the detector's boxes alone, so it also works with too few detections for
 * the tracker. A ball moved when no box of the previous comparison was within its own size of it. Android only: the
 * detector rests between rounds while nothing moves. Pure; times are frame times in seconds.
 */
class MotionWatch {
    private var previous: List<Detection> = emptyList()
    private var previousSec = Double.NaN
    private var moves = 0
    private var lastMotionSec = Double.NEGATIVE_INFINITY

    fun onDetections(
        tSec: Double,
        detections: List<Detection>,
    ) {
        val gapSec = tSec - previousSec
        if (gapSec >= 0 && gapSec < COMPARE_SEC - SLACK_SEC) return
        val comparable = gapSec >= 0 && gapSec <= MAX_GAP_SEC && previous.isNotEmpty()
        moves = if (comparable && detections.any(::moved)) moves + 1 else 0
        if (moves >= MOVES_NEEDED) lastMotionSec = tSec
        previous = detections
        previousSec = tSec
    }

    private fun moved(d: Detection): Boolean {
        val reachPx = max(d.box.x2 - d.box.x1, d.box.y2 - d.box.y1)
        return previous.none { p ->
            val dxPx = (d.box.x1 + d.box.x2 - p.box.x1 - p.box.x2) / 2
            val dyPx = (d.box.y1 + d.box.y2 - p.box.y1 - p.box.y2) / 2
            hypot(dxPx, dyPx) <= reachPx
        }
    }

    /** Balls moved within the last [MOTION_HOLD_SEC]. */
    fun moving(nowSec: Double): Boolean = nowSec - lastMotionSec < MOTION_HOLD_SEC

    fun reset() {
        previous = emptyList()
        previousSec = Double.NaN
        moves = 0
        lastMotionSec = Double.NEGATIVE_INFINITY
    }
}
