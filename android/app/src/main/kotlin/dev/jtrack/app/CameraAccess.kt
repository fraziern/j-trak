package dev.jtrack.app

/** Whether the app may use the camera, which picks what the screen says while it may not. */
enum class CameraAccess {
    GRANTED,

    /** Not asked yet: the reason is given before the system's question. */
    ASK,

    /** Refused, but the system will ask again. */
    DENIED,

    /** Refused for good: the system no longer asks, so only its settings page can turn the camera on. */
    BLOCKED,
}

/** The access after the system's question was answered; [canAskAgain] is what the system says after that answer. */
fun accessAfterAnswer(
    granted: Boolean,
    canAskAgain: Boolean,
): CameraAccess =
    when {
        granted -> CameraAccess.GRANTED
        canAskAgain -> CameraAccess.DENIED
        else -> CameraAccess.BLOCKED
    }

/** The access when the app comes to the front, where it was [before]: the system's settings may have changed it. */
fun accessOnStart(
    granted: Boolean,
    canAskAgain: Boolean,
    before: CameraAccess,
): CameraAccess =
    when {
        granted -> CameraAccess.GRANTED
        canAskAgain -> CameraAccess.DENIED
        before == CameraAccess.BLOCKED -> CameraAccess.BLOCKED
        else -> CameraAccess.ASK
    }
