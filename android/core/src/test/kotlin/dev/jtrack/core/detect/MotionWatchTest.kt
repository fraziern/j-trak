package dev.jtrack.core.detect

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun ball(
    x: Double,
    y: Double,
) = Detection(Box(x - 20, y - 20, x + 20, y + 20), 0.9, 0)

class MotionWatchTest {
    private val watch = MotionWatch()

    @Test
    fun heldBallsAndEmptyPicturesAreNotMotion() {
        for (i in 0..20) watch.onDetections(i * 0.2, listOf(ball(100.0 + i % 2 * 10, 300.0), ball(400.0, 300.0)))
        assertFalse(watch.moving(4.0))
        for (i in 21..40) watch.onDetections(i * 0.2, emptyList())
        assertFalse(watch.moving(8.0))
    }

    @Test
    fun aThrownBallIsMotionAtTheRestingRate() {
        val y = listOf(600.0, 400.0, 250.0)
        y.forEachIndexed { i, yPx -> watch.onDetections(i * 0.2, listOf(ball(100.0, yPx), ball(400.0, 600.0))) }
        assertTrue(watch.moving(0.4))
        assertTrue(watch.moving(0.4 + MOTION_HOLD_SEC - 0.1))
        assertFalse(watch.moving(0.4 + MOTION_HOLD_SEC))
    }

    @Test
    fun fastDetectionsAreComparedOverALongerTime() {
        // 20 per second, 25 px each: less than a ball between detections, more over 0.15 s.
        for (i in 0..8) watch.onDetections(i * 0.05, listOf(ball(100.0, 600.0 - 25 * i)))
        assertTrue(watch.moving(0.4))
    }

    @Test
    fun oneFalseBoxOrAPauseIsNotMotion() {
        watch.onDetections(0.0, listOf(ball(100.0, 600.0)))
        watch.onDetections(0.2, listOf(ball(100.0, 600.0), ball(900.0, 100.0)))
        watch.onDetections(0.4, listOf(ball(100.0, 600.0)))
        assertFalse(watch.moving(0.4))
        watch.onDetections(5.0, listOf(ball(500.0, 200.0)))
        watch.onDetections(10.0, listOf(ball(100.0, 600.0)))
        assertFalse(watch.moving(10.0))
    }

    @Test
    fun resetForgetsTheMotion() {
        for (i in 0..2) watch.onDetections(i * 0.2, listOf(ball(100.0, 600.0 - 150 * i)))
        assertTrue(watch.moving(0.4))
        watch.reset()
        assertFalse(watch.moving(0.4))
    }
}
