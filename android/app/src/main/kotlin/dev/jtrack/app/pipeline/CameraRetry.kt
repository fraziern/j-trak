package dev.jtrack.app.pipeline

/** What the screen says while a camera lost because of [why] is not open. [inUse]: see [LivePipeline.inUse]. */
internal fun lostCameraText(
    why: String,
    inUse: Boolean,
): String = if (inUse) "$why; trying again" else "$why; touch J-Trak to use it here"

/** A lost camera may be opened again: the wait is over and the player is not using the app beside this one. */
internal fun mayReopen(
    inUse: Boolean,
    nowNs: Long,
    untilNs: Long,
): Boolean = inUse && nowNs >= untilNs
