package dev.jtrack.app.capture

import dev.jtrack.core.detect.YuvColorSpace

/** Where the live pipeline's frames come from: the camera, or in the demo build a recorded clip. One start and stop each. */
interface FrameSource {
    /** What it streams, or null until it does. */
    val info: CameraInfo?

    /** The exposure of the latest frame, if known. */
    val exposure: Exposure?

    /** The app may set the shutter. */
    val canSetShutter: Boolean

    /** It can feed a [FrameRecorder] too. */
    val canRecord: Boolean

    /** How its YUV frames turn into RGB. */
    val colorSpace: YuvColorSpace

    /** Clockwise degrees that turn its frames upright, with the display turned by [displayRotationDeg]. */
    fun uprightRotationDeg(displayRotationDeg: Int): Int

    /** Opens it and starts streaming. Blocks, so call it off the main thread. */
    fun start()

    fun setShutter(ns: Long?)

    /** Starts or stops feeding the recorder; false if it cannot. */
    fun setRecording(on: Boolean): Boolean

    fun stop()
}
