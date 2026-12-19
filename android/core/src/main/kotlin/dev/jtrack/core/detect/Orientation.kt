package dev.jtrack.core.detect

private const val FULL_TURN = 360

/**
 * Clockwise degrees that turn a camera's sensor frame upright, from the sensor orientation and the display's rotation
 * (0, 90, 180 or 270): front camera (sensor + display), back camera (sensor - display).
 */
fun uprightRotationDeg(
    sensorOrientationDeg: Int,
    displayRotationDeg: Int,
    isFront: Boolean,
): Int =
    if (isFront) {
        (sensorOrientationDeg + displayRotationDeg) % FULL_TURN
    } else {
        (sensorOrientationDeg - displayRotationDeg + FULL_TURN) % FULL_TURN
    }
