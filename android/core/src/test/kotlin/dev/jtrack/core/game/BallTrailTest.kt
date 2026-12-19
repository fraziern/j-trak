package dev.jtrack.core.game

import dev.jtrack.core.track.Track
import dev.jtrack.core.track.TrackStatus
import dev.jtrack.core.track.TrailPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BallTrailTest {
    /** A ball moving right at 600 px/s for 30 frames at 60 fps, now at x = 290. */
    private fun track(
        status: TrackStatus = TrackStatus.ACTIVE,
        coastSec: Double = 0.0,
        gapAt: Int = -1,
        sizePx: Double = 50.0,
    ): Track {
        val trail = List(30) { TrailPoint(it / 60.0, it * 10.0, 100.0, it == gapAt) }
        return Track(1, status, 0, 290.0, 100.0, 600.0, 0.0, null, 9, 9, 0, coastSec, 0.0, trail, sizePx)
    }

    @Test
    fun endsBehindTheBallAndTapersToNothing() {
        val t = checkNotNull(ballTrail(track(), 720.0))
        assertEquals(290.0 - 31.0, t.head.xPx, 1e-6)
        assertEquals(
            0.0,
            t.ribbon.left
                .first()
                .yPx -
                t.ribbon.right
                    .first()
                    .yPx,
            1e-6,
        )
        assertEquals(
            25.0,
            kotlin.math.abs(
                t.ribbon.left
                    .last()
                    .yPx -
                    t.ribbon.right
                        .last()
                        .yPx,
            ),
            1e-6,
        )
        assertNull(t.hueDeg)
    }

    @Test
    fun onlyABallInFlightHasOne() {
        assertNull(ballTrail(track(TrackStatus.DORMANT), 720.0))
        assertNull(ballTrail(track(TrackStatus.TENTATIVE), 720.0))
        assertNull(ballTrail(track(coastSec = 0.2), 720.0))
    }

    @Test
    fun startsAtARestartAndIsNotDrawnWhileTooShort() {
        assertEquals(200.0, checkNotNull(ballTrail(track(gapAt = 20), 720.0)).tail.xPx, 1e-6)
        assertNull(ballTrail(track(gapAt = 28), 720.0))
    }

    @Test
    fun unknownSizeUsesTheFrameHeight() {
        assertNotNull(ballTrail(track(sizePx = 0.0), 720.0))
    }
}
