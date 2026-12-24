package dev.jtrack.app.pipeline

import android.media.AudioManager

/** Longest wait for the next picture: well over any pause of a working camera, also on a slow emulator. */
private const val STALL_NS = 5_000_000_000L

/**
 * The camera is open but has stopped sending pictures without reporting an error. The round's clock runs on the
 * pictures, so it would stand still without a word. [lastFrameNs]: when the last one came, or the camera began
 * streaming; 0 before that.
 */
internal fun cameraStalled(
    lastFrameNs: Long,
    nowNs: Long,
): Boolean = lastFrameNs != 0L && nowNs - lastFrameNs >= STALL_NS

/**
 * Notices a call by the phone's audio mode, which needs no permission: a call taken in a pop-up leaves the app on the
 * screen, so nothing else ends the round. Ringing is not a call yet: one that is declined costs no round.
 */
internal class CallWatch {
    /** Null until the first look, so a call that was already going when the camera started ends nothing. */
    private var inCall: Boolean? = null

    /** True once, when a call (phone or internet) has started since the last look. */
    fun started(audioMode: Int): Boolean {
        val now = audioMode == AudioManager.MODE_IN_CALL || audioMode == AudioManager.MODE_IN_COMMUNICATION
        val before = inCall
        inCall = now
        return now && before == false
    }
}
