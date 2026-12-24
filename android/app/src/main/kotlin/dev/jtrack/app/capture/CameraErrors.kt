package dev.jtrack.app.capture

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice

/** The camera closed by itself while it was being opened; the message says why, for the player. */
class CameraClosedException(
    why: String,
    cause: Throwable,
) : IllegalStateException(why, cause)

/** What the player reads for an error a camera reports ([CameraDevice.StateCallback.onError]). */
internal fun cameraErrorText(error: Int): String =
    when (error) {
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE,
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE,
        -> IN_USE
        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> DISABLED
        else -> "the camera failed (error $error)"
    }

/** What the player reads when opening the camera fails with a [CameraAccessException] of this [reason]. */
internal fun cameraAccessText(reason: Int): String =
    when (reason) {
        CameraAccessException.CAMERA_IN_USE,
        CameraAccessException.MAX_CAMERAS_IN_USE,
        -> IN_USE
        CameraAccessException.CAMERA_DISABLED -> DISABLED
        CameraAccessException.CAMERA_DISCONNECTED -> "the camera was disconnected"
        else -> "the camera failed (reason $reason)"
    }

private const val IN_USE = "another app is using the camera"
private const val DISABLED = "the phone has the camera switched off"
