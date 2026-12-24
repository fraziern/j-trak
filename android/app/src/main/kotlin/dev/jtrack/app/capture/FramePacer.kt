package dev.jtrack.app.capture

/** A frame this much early still counts: camera timestamps jitter. */
private const val SLACK_NS = 4_000_000L
private const val NS_PER_SEC = 1_000_000_000L

/**
 * Picks frames at no more than a set rate, evenly spaced (30 per second of a 60 fps camera is every second frame).
 * Pure; times are the frames' sensor timestamps.
 */
class FramePacer {
    private var nextNs = Long.MIN_VALUE

    /** The frame at [tNs] is due at [perSec] frames per second (0: every frame). Call [taken] if it is used. */
    fun due(
        tNs: Long,
        perSec: Int,
    ): Boolean {
        if (perSec <= 0 || nextNs == Long.MIN_VALUE) return true
        // Farther ahead than one spacing: the rate was raised, or the clock started over.
        return tNs >= nextNs - SLACK_NS || nextNs - tNs > NS_PER_SEC / perSec
    }

    fun taken(
        tNs: Long,
        perSec: Int,
    ) {
        if (perSec <= 0) {
            nextNs = Long.MIN_VALUE
            return
        }
        val spacingNs = NS_PER_SEC / perSec
        // On from the planned time, so the jitter does not add up; from this frame after a pause or a jump.
        val onPlan = nextNs != Long.MIN_VALUE && tNs - nextNs in -SLACK_NS..spacingNs
        nextNs = (if (onPlan) nextNs else tNs) + spacingNs
    }
}
