package dev.jtrack.app.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jtrack.app.capture.SHUTTER_CHOICES
import dev.jtrack.app.detect.OnnxDetector
import dev.jtrack.app.pipeline.TOUCH_MAX_RADIUS_FRAC
import dev.jtrack.core.game.DEFAULT_HISTORY_CHARTS
import dev.jtrack.core.game.HistoryChartId
import dev.jtrack.core.game.Settings
import dev.jtrack.core.game.parseSettings
import dev.jtrack.core.game.serializeSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("jtrak")
private val SETTINGS_KEY = stringPreferencesKey("settings")
private val TEXT_SIZE_KEY = stringPreferencesKey("textSize")
private val HAPTICS_KEY = booleanPreferencesKey("haptics")
private val COUNTDOWN_KEY = intPreferencesKey("countdownSec")
private val SPOKEN_KEY = booleanPreferencesKey("spoken")
private val DOUBLE_TAP_KEY = booleanPreferencesKey("doubleTapStart")
private val BEEP_DELAY_KEY = intPreferencesKey("beepDelayMs")
private val RECORD_CAMERA_KEY = booleanPreferencesKey("recordCamera")
private val SHUTTER_KEY = intPreferencesKey("shutter")
private val PREVIEW_RATE_KEY = intPreferencesKey("previewPerSec")
private val DETECT_RATE_KEY = intPreferencesKey("detectPerSec")
private val DETECT_THREADS_KEY = intPreferencesKey("detectThreads")
private val HISTORY_CHARTS_KEY = stringSetPreferencesKey("historyCharts")
private val HISTORY_THUMBNAILS_KEY = booleanPreferencesKey("historyThumbnails")

/** The saved charts: the default ones when none were ever saved; a name this version does not know is left out. */
internal fun historyChartsOf(names: Set<String>?): Set<HistoryChartId> =
    if (names == null) DEFAULT_HISTORY_CHARTS else HistoryChartId.entries.filter { it.name in names }.toSet()

/**
 * The saved setup, kept in a DataStore as the web app's settings JSON text (core `parseSettings` and
 * `serializeSettings`: same keys and version rules, and a bad save gives the defaults, never an error).
 */
class SettingsStore(
    private val context: Context,
) {
    suspend fun load(): Settings =
        parseSettings(
            context.dataStore.data
                .map { it[SETTINGS_KEY] }
                .first(),
            TOUCH_MAX_RADIUS_FRAC,
        )

    suspend fun loadPrefs(): AppPrefs {
        val p = context.dataStore.data.first()
        return AppPrefs(
            textSize = TextSize.entries.firstOrNull { it.name == p[TEXT_SIZE_KEY] } ?: TextSize.NORMAL,
            haptics = p[HAPTICS_KEY] ?: true,
            countdownSec = p[COUNTDOWN_KEY]?.takeIf { it in COUNTDOWN_CHOICES_S } ?: DEFAULT_COUNTDOWN_S,
            spoken = p[SPOKEN_KEY] ?: true,
            doubleTapStart = p[DOUBLE_TAP_KEY] ?: false,
            beepDelayMs = p[BEEP_DELAY_KEY]?.coerceIn(0, MAX_BEEP_DELAY_MS) ?: DEFAULT_BEEP_DELAY_MS,
            recordCamera = p[RECORD_CAMERA_KEY] ?: false,
            shutter = p[SHUTTER_KEY]?.takeIf { it in SHUTTER_CHOICES } ?: 0,
            previewPerSec = p[PREVIEW_RATE_KEY]?.takeIf { it in PREVIEW_CHOICES_PER_SEC } ?: DEFAULT_PREVIEW_PER_SEC,
            detectPerSec = p[DETECT_RATE_KEY]?.takeIf { it in DETECT_CHOICES_PER_SEC } ?: 0,
            detectThreads = p[DETECT_THREADS_KEY]?.takeIf { it in THREAD_CHOICES } ?: OnnxDetector.DEFAULT_THREADS,
            historyCharts = historyChartsOf(p[HISTORY_CHARTS_KEY]),
            historyThumbnails = p[HISTORY_THUMBNAILS_KEY] ?: true,
        )
    }

    suspend fun savePrefs(prefs: AppPrefs) {
        context.dataStore.edit {
            it[TEXT_SIZE_KEY] = prefs.textSize.name
            it[HAPTICS_KEY] = prefs.haptics
            it[COUNTDOWN_KEY] = prefs.countdownSec
            it[SPOKEN_KEY] = prefs.spoken
            it[DOUBLE_TAP_KEY] = prefs.doubleTapStart
            it[BEEP_DELAY_KEY] = prefs.beepDelayMs
            it[RECORD_CAMERA_KEY] = prefs.recordCamera
            it[SHUTTER_KEY] = prefs.shutter
            it[PREVIEW_RATE_KEY] = prefs.previewPerSec
            it[DETECT_RATE_KEY] = prefs.detectPerSec
            it[DETECT_THREADS_KEY] = prefs.detectThreads
            it[HISTORY_CHARTS_KEY] = prefs.historyCharts.map { c -> c.name }.toSet()
            it[HISTORY_THUMBNAILS_KEY] = prefs.historyThumbnails
        }
    }

    suspend fun save(settings: Settings) {
        context.dataStore.edit { it[SETTINGS_KEY] = serializeSettings(settings) }
    }
}
