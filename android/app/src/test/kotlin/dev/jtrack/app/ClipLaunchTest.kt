package dev.jtrack.app

import dev.jtrack.core.detect.YuvColorSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipLaunchTest {
    private fun launch(
        debug: Boolean,
        vararg extras: Pair<String, String>,
    ) = clipLaunch(debug, mapOf(*extras)::get)

    @Test
    fun aReleaseBuildIgnoresTheExtras() {
        assertNull(launch(false, "clip" to "a.mp4", "cs" to "BT709_LIMITED"))
    }

    @Test
    fun aDebugBuildRunsTheClip() {
        assertEquals(ClipLaunch("a.mp4", YuvColorSpace.BT601_FULL), launch(true, "clip" to "a.mp4"))
        assertEquals(ClipLaunch("a.mp4", YuvColorSpace.BT709_LIMITED), launch(true, "clip" to "a.mp4", "cs" to "bt709_limited"))
        assertEquals(ClipLaunch("a.mp4", YuvColorSpace.BT601_FULL), launch(true, "clip" to "a.mp4", "cs" to "no such"))
        assertNull(launch(true, "cs" to "BT709_LIMITED"))
    }
}
