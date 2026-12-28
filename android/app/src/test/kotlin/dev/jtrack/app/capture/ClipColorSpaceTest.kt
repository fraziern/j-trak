package dev.jtrack.app.capture

import android.media.MediaFormat
import dev.jtrack.core.detect.YuvColorSpace
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipColorSpaceTest {
    @Test
    fun followsTheClipsMetadata() {
        assertEquals(
            YuvColorSpace.BT709_LIMITED,
            clipColorSpace(MediaFormat.COLOR_STANDARD_BT709, MediaFormat.COLOR_RANGE_LIMITED),
        )
        assertEquals(
            YuvColorSpace.BT601_FULL,
            clipColorSpace(MediaFormat.COLOR_STANDARD_BT601_NTSC, MediaFormat.COLOR_RANGE_FULL),
        )
    }

    @Test
    fun aClipThatDoesNotSayIsHdVideo() {
        assertEquals(YuvColorSpace.BT709_LIMITED, clipColorSpace(null, null))
    }
}
