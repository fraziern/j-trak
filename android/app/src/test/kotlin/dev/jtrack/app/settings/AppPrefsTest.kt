package dev.jtrack.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPrefsTest {
    @Test
    fun theBeepDelayStartsAt150Ms() {
        assertEquals(150, AppPrefs().beepDelayMs)
    }

    @Test
    fun thePreviewIsCappedLowerWhileTheDetectorRests() {
        assertEquals(DEFAULT_PREVIEW_PER_SEC, previewCap(AppPrefs(), resting = false))
        assertEquals(REST_PREVIEW_PER_SEC, previewCap(AppPrefs(), resting = true))
        assertEquals(15, previewCap(AppPrefs(previewPerSec = 15), resting = true))
        assertEquals("no cap at all, as before", 0, previewCap(AppPrefs(previewPerSec = 0), resting = true))
    }

    @Test
    fun theHiddenSettingsStayShownUntilAllAreAtTheirDefaults() {
        assertFalse(AppPrefs(haptics = false).heatTest)
        assertTrue(AppPrefs(previewPerSec = 0).heatTest)
        assertTrue(AppPrefs(detectPerSec = 15).heatTest)
        assertTrue(AppPrefs(detectThreads = 2).heatTest)
    }
}
