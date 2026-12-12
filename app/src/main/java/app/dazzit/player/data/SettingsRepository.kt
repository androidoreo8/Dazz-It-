package app.dazzit.player.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dazzitDataStore: DataStore<Preferences> by preferencesDataStore(name = "dazzit_settings")

/**
 * Three selectable library UI themes over one shared data layer (BRIEF.md section 4).
 * Default is the first one made: [FLICK_XMB].
 */
enum class LibraryTheme(
    val title: String,
    val subtitle: String,
    val badge: String,
) {
    FLICK_XMB(
        title = "Flick / XMB",
        subtitle = "Primary phone UI with silk-wave cards & swiping categories",
        badge = "Default",
    ),
    WATCH_GRID(
        title = "Watch Grid",
        subtitle = "Circular quick-launcher album cluster",
        badge = "Compact",
    ),
    JRIVER_DPAD(
        title = "JRiver D-Pad",
        subtitle = "High-density technical browser for DAPs & keyboard navigation",
        badge = "Audiophile",
    ),
}

/**
 * Player UI seekbar styles. Default is [CENTERED_WAVE] (Poweramp-style fixed center playhead).
 */
enum class SeekbarStyle(
    val title: String,
    val subtitle: String,
    val badge: String,
) {
    CENTERED_WAVE(
        title = "Centered Playhead",
        subtitle = "Fixed center playhead; the waveform seekbar scrolls underneath it",
        badge = "Default",
    ),
    CLASSIC_LINEAR(
        title = "Classic Linear",
        subtitle = "Standard left-to-right progress track with moving thumb",
        badge = "Standard",
    ),
}

data class UserSettings(
    val libraryTheme: LibraryTheme = LibraryTheme.FLICK_XMB,
    val seekbarStyle: SeekbarStyle = SeekbarStyle.CENTERED_WAVE,
    val darkTheme: Boolean = true,
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LIBRARY_THEME = stringPreferencesKey("library_theme")
        val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<UserSettings> = context.dazzitDataStore.data.map { prefs ->
        val themeName = prefs[Keys.LIBRARY_THEME] ?: LibraryTheme.FLICK_XMB.name
        val libraryTheme = LibraryTheme.entries.firstOrNull { it.name == themeName }
            ?: LibraryTheme.FLICK_XMB
        val seekbarName = prefs[Keys.SEEKBAR_STYLE] ?: SeekbarStyle.CENTERED_WAVE.name
        val seekbarStyle = SeekbarStyle.entries.firstOrNull { it.name == seekbarName }
            ?: SeekbarStyle.CENTERED_WAVE
        val darkTheme = prefs[Keys.DARK_THEME] ?: true
        UserSettings(
            libraryTheme = libraryTheme,
            seekbarStyle = seekbarStyle,
            darkTheme = darkTheme,
        )
    }

    suspend fun setLibraryTheme(theme: LibraryTheme) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.LIBRARY_THEME] = theme.name
        }
    }

    suspend fun setSeekbarStyle(style: SeekbarStyle) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SEEKBAR_STYLE] = style.name
        }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = dark
        }
    }
}
