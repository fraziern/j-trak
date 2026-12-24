package dev.jtrack.app.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.jtrack.core.game.DEFAULT_HISTORY_CHARTS
import dev.jtrack.core.game.HistoryChartId
import dev.jtrack.core.game.defaultSettings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The setup comes back from the device's DataStore as it was saved. */
@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    private val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)

    @After
    fun restoreDefaults() =
        runBlocking {
            store.save(defaultSettings)
            store.savePrefs(AppPrefs())
        }

    @Test
    fun settingsComeBackAsSaved() =
        runBlocking {
            val changed = defaultSettings.copy(mirror = false, ballCount = 4, drillSec = 0, hudVisible = true, autoCorrect = false)
            store.save(changed)
            assertEquals(changed, store.load())
        }

    @Test
    fun appPrefsComeBackAsSaved() =
        runBlocking {
            val changed = AppPrefs(TextSize.HUGE, haptics = false, countdownSec = 10, spoken = false, doubleTapStart = true)
            store.savePrefs(changed)
            assertEquals(changed, store.loadPrefs())
        }

    @Test
    fun theHeatTestSettingsComeBackAsSaved() =
        runBlocking {
            val changed = AppPrefs(previewPerSec = 0, detectPerSec = 15, detectThreads = 2)
            store.savePrefs(changed)
            assertEquals(changed, store.loadPrefs())
        }

    @Test
    fun theChosenHistoryChartsComeBackAsSaved() =
        runBlocking {
            for (charts in listOf(setOf(HistoryChartId.TEMPO, HistoryChartId.PRACTICE), emptySet())) {
                store.savePrefs(AppPrefs(historyCharts = charts))
                assertEquals(charts, store.loadPrefs().historyCharts)
            }
            assertEquals(DEFAULT_HISTORY_CHARTS, historyChartsOf(null))
            assertEquals(setOf(HistoryChartId.BEAT), historyChartsOf(setOf("BEAT", "DROPS", "A_LATER_CHART")))
        }

    @Test
    fun theHistoryThumbnailsSwitchComesBackAsSaved() =
        runBlocking {
            for (on in listOf(false, true)) {
                store.savePrefs(AppPrefs(historyThumbnails = on))
                assertEquals(on, store.loadPrefs().historyThumbnails)
            }
        }
}
