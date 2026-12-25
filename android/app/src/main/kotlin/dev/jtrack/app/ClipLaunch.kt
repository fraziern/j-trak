package dev.jtrack.app

import dev.jtrack.core.detect.YuvColorSpace

/** A clip to run through the detector instead of the camera, with the color space of its video. */
internal data class ClipLaunch(
    val file: String,
    val colorSpace: YuvColorSpace,
)

/**
 * The clip the app was started with, for development: `am start ... --es clip <file name in the app's external files dir>
 * [--es cs BT709_LIMITED]` (docs/android.md). Only a [debug] build takes one, because any app on the phone can start
 * this one with such extras.
 */
internal fun clipLaunch(
    debug: Boolean,
    extra: (String) -> String?,
): ClipLaunch? {
    if (!debug) return null
    val file = extra("clip") ?: return null
    val space = extra("cs")?.let { name -> YuvColorSpace.entries.firstOrNull { it.name.equals(name, true) } }
    return ClipLaunch(file, space ?: YuvColorSpace.BT601_FULL)
}
