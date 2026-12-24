package dev.jtrack.app.capture

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraErrorsTest {
    @Test
    fun aCameraInUseReadsTheSameHoweverItIsReported() {
        assertEquals("another app is using the camera", cameraErrorText(CameraDevice.StateCallback.ERROR_CAMERA_IN_USE))
        assertEquals("another app is using the camera", cameraErrorText(CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE))
        assertEquals("another app is using the camera", cameraAccessText(CameraAccessException.CAMERA_IN_USE))
        assertEquals("another app is using the camera", cameraAccessText(CameraAccessException.MAX_CAMERAS_IN_USE))
    }

    @Test
    fun aDisabledCameraSaysSo() {
        assertEquals("the phone has the camera switched off", cameraErrorText(CameraDevice.StateCallback.ERROR_CAMERA_DISABLED))
        assertEquals("the phone has the camera switched off", cameraAccessText(CameraAccessException.CAMERA_DISABLED))
    }

    @Test
    fun otherErrorsKeepTheirNumber() {
        assertEquals("the camera failed (error 4)", cameraErrorText(CameraDevice.StateCallback.ERROR_CAMERA_DEVICE))
        assertEquals("the camera failed (reason 3)", cameraAccessText(CameraAccessException.CAMERA_ERROR))
    }
}
