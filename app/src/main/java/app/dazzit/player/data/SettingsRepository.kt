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

/**
 * Customizable vertical swipe actions for the Now Playing Play/Pause button.
 * Default for both directions is [UNASSIGNED].
 */
enum class PlaySwipeAction(
    val title: String,
    val subtitle: String,
) {
    UNASSIGNED(
        title = "Unassigned",
        subtitle = "No action on vertical swipe",
    ),
    TOGGLE_LYRICS(
        title = "Toggle Lyrics",
        subtitle = "Switch between artwork and synced lyrics view",
    ),
    STOP_AND_RESET(
        title = "Stop & Reset",
        subtitle = "Stop playback and rewind to 00:00",
    ),
    RESTART_TRACK(
        title = "Restart Track",
        subtitle = "Jump back to 00:00",
    ),
    OPEN_LIBRARY(
        title = "Open Library",
        subtitle = "Jump to the track library & queue",
    ),
    OPEN_EQ(
        title = "Open Equalizer",
        subtitle = "Open Parametric EQ controls",
    ),
    CYCLE_MODE(
        title = "Cycle Mode",
        subtitle = "Advance Shuffle / Repeat playback mode",
    ),
}

/**
 * Customizable horizontal swipe actions for the Now Playing Shuffle / Mode button.
 * Default for both directions is [UNASSIGNED].
 */
enum class ModeSwipeAction(
    val title: String,
    val subtitle: String,
) {
    UNASSIGNED(
        title = "Unassigned",
        subtitle = "No action on horizontal swipe",
    ),
    PREVIOUS_TRACK(
        title = "Previous Track",
        subtitle = "Skip to the previous track",
    ),
    NEXT_TRACK(
        title = "Next Track",
        subtitle = "Skip to the next track",
    ),
    TOGGLE_PLAY_PAUSE(
        title = "Play / Pause",
        subtitle = "Toggle playback state",
    ),
    TOGGLE_LYRICS(
        title = "Toggle Lyrics",
        subtitle = "Switch between artwork and synced lyrics view",
    ),
    STOP_AND_RESET(
        title = "Stop & Reset",
        subtitle = "Stop playback and rewind to 00:00",
    ),
    RESTART_TRACK(
        title = "Restart Track",
        subtitle = "Jump back to 00:00",
    ),
    OPEN_LIBRARY(
        title = "Open Library",
        subtitle = "Jump to the track library & queue",
    ),
    OPEN_EQ(
        title = "Open Equalizer",
        subtitle = "Open Parametric EQ controls",
    ),
    OPEN_PROBE(
        title = "Open DAC Probe",
        subtitle = "Inspect Audio & USB DAC hardware",
    ),
}

data class UserSettings(
    val libraryTheme: LibraryTheme = LibraryTheme.FLICK_XMB,
    val seekbarStyle: SeekbarStyle = SeekbarStyle.CENTERED_WAVE,
    val playSwipeUpAction: PlaySwipeAction = PlaySwipeAction.UNASSIGNED,
    val playSwipeDownAction: PlaySwipeAction = PlaySwipeAction.UNASSIGNED,
    val modeSwipeLeftAction: ModeSwipeAction = ModeSwipeAction.UNASSIGNED,
    val modeSwipeRightAction: ModeSwipeAction = ModeSwipeAction.UNASSIGNED,
    val darkTheme: Boolean = true,
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LIBRARY_THEME = stringPreferencesKey("library_theme")
        val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
        val PLAY_SWIPE_UP = stringPreferencesKey("play_swipe_up_action")
        val PLAY_SWIPE_DOWN = stringPreferencesKey("play_swipe_down_action")
        val MODE_SWIPE_LEFT = stringPreferencesKey("mode_swipe_left_action")
        val MODE_SWIPE_RIGHT = stringPreferencesKey("mode_swipe_right_action")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<UserSettings> = context.dazzitDataStore.data.map { prefs ->
        val themeName = prefs[Keys.LIBRARY_THEME] ?: LibraryTheme.FLICK_XMB.name
        val libraryTheme = LibraryTheme.entries.firstOrNull { it.name == themeName }
            ?: LibraryTheme.FLICK_XMB
        val seekbarName = prefs[Keys.SEEKBAR_STYLE] ?: SeekbarStyle.CENTERED_WAVE.name
        val seekbarStyle = SeekbarStyle.entries.firstOrNull { it.name == seekbarName }
            ?: SeekbarStyle.CENTERED_WAVE
        val swipeUpName = prefs[Keys.PLAY_SWIPE_UP] ?: PlaySwipeAction.UNASSIGNED.name
        val playSwipeUpAction = PlaySwipeAction.entries.firstOrNull { it.name == swipeUpName }
            ?: PlaySwipeAction.UNASSIGNED
        val swipeDownName = prefs[Keys.PLAY_SWIPE_DOWN] ?: PlaySwipeAction.UNASSIGNED.name
        val playSwipeDownAction = PlaySwipeAction.entries.firstOrNull { it.name == swipeDownName }
            ?: PlaySwipeAction.UNASSIGNED
        val modeLeftName = prefs[Keys.MODE_SWIPE_LEFT] ?: ModeSwipeAction.UNASSIGNED.name
        val modeSwipeLeftAction = ModeSwipeAction.entries.firstOrNull { it.name == modeLeftName }
            ?: ModeSwipeAction.UNASSIGNED
        val modeRightName = prefs[Keys.MODE_SWIPE_RIGHT] ?: ModeSwipeAction.UNASSIGNED.name
        val modeSwipeRightAction = ModeSwipeAction.entries.firstOrNull { it.name == modeRightName }
            ?: ModeSwipeAction.UNASSIGNED
        val darkTheme = prefs[Keys.DARK_THEME] ?: true
        UserSettings(
            libraryTheme = libraryTheme,
            seekbarStyle = seekbarStyle,
            playSwipeUpAction = playSwipeUpAction,
            playSwipeDownAction = playSwipeDownAction,
            modeSwipeLeftAction = modeSwipeLeftAction,
            modeSwipeRightAction = modeSwipeRightAction,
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

    suspend fun setPlaySwipeUpAction(action: PlaySwipeAction) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.PLAY_SWIPE_UP] = action.name
        }
    }

    suspend fun setPlaySwipeDownAction(action: PlaySwipeAction) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.PLAY_SWIPE_DOWN] = action.name
        }
    }

    suspend fun setModeSwipeLeftAction(action: ModeSwipeAction) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.MODE_SWIPE_LEFT] = action.name
        }
    }

    suspend fun setModeSwipeRightAction(action: ModeSwipeAction) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.MODE_SWIPE_RIGHT] = action.name
        }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = dark
        }
    }
}
