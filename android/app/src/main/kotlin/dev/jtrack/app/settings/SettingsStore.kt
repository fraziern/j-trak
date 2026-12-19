package dev.jtrack.app.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jtrack.app.pipeline.TOUCH_MAX_RADIUS_FRAC
import dev.jtrack.core.game.Settings
import dev.jtrack.core.game.parseSettings
import dev.jtrack.core.game.serializeSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("jtrak")
private val SETTINGS_KEY = stringPreferencesKey("settings")
private val TEXT_SIZE_KEY = stringPreferencesKey("textSize")
private val HAPTICS_KEY = booleanPreferencesKey("haptics")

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
        )
    }

    suspend fun savePrefs(prefs: AppPrefs) {
        context.dataStore.edit {
            it[TEXT_SIZE_KEY] = prefs.textSize.name
            it[HAPTICS_KEY] = prefs.haptics
        }
    }

    suspend fun save(settings: Settings) {
        context.dataStore.edit { it[SETTINGS_KEY] = serializeSettings(settings) }
    }
}
