package app.dazzit.player.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dazzitDataStore: DataStore<Preferences> by preferencesDataStore(name = "dazzit_settings")

/**
 * Selectable library UI interfaces over one shared data layer.
 * Default is [DEFAULT] (curved XMB track wheel with quick-jump rail).
 */
enum class LibraryTheme(
    val title: String,
    val subtitle: String,
    val badge: String,
) {
    DEFAULT(
        title = "Default",
        subtitle = "Curved XMB track wheel with quick-jump rail & angle views",
        badge = "Default",
    ),
    CARD_DECK(
        title = "Card Deck",
        subtitle = "Stacked physical deck with peel-away shuffle",
        badge = "Tactile",
    ),
    CLUSTER(
        title = "Cluster",
        subtitle = "Honeycomb fisheye quick-launcher",
        badge = "Compact",
    ),
    DOOR_FLIP(
        title = "Door Flip",
        subtitle = "1-point perspective hallway with hinged doors",
        badge = "3D",
    ),
    WALL_3D(
        title = "3D Wall",
        subtitle = "Endless perspective album wall with pinch zoom & pickup hover",
        badge = "Showroom",
    );

    companion object {
        fun fromStoredName(raw: String?): LibraryTheme {
            return when (raw) {
                null -> DEFAULT
                "FLICK_XMB" -> DEFAULT
                "WATCH_GRID" -> CLUSTER
                "JRIVER_DPAD" -> WALL_3D
                else -> entries.firstOrNull { it.name == raw } ?: DEFAULT
            }
        }
    }
}

/**
 * Modifications nested under the Default library interface.
 * Default is [LEFT_ARC].
 */
enum class DefaultLibraryStyle(
    val title: String,
    val subtitle: String,
    val badge: String,
) {
    LEFT_ARC(
        title = "Left Arc",
        subtitle = "Vertical left-anchored curve with right A–Z rail",
        badge = "Default",
    ),
    RIGHT_ARC(
        title = "Right Arc",
        subtitle = "Mirrored vertical right-anchored curve",
        badge = "Mod",
    ),
    TOP_ARC(
        title = "Top Arc",
        subtitle = "Horizontal carousel curved downward from top",
        badge = "Mod",
    ),
    BOTTOM_ARC(
        title = "Bottom Arc",
        subtitle = "Horizontal carousel curved upward from bottom",
        badge = "Mod",
    ),
    POV_HORIZONTAL(
        title = "POV Azimuth",
        subtitle = "First-person 360° concave horizontal cylinder",
        badge = "Mod",
    ),
    POV_VERTICAL(
        title = "POV Pitch",
        subtitle = "First-person 360° concave vertical drum",
        badge = "Mod",
    );

    companion object {
        fun fromStoredName(raw: String?): DefaultLibraryStyle {
            return entries.firstOrNull { it.name == raw } ?: LEFT_ARC
        }
    }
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

enum class PlayerNavButtonTarget(val title: String) {
    HOME("Home"),
    LIBRARY("Library"),
    ;

    companion object {
        fun fromStoredName(raw: String?): PlayerNavButtonTarget {
            return entries.firstOrNull { it.name == raw } ?: HOME
        }
    }
}

enum class LibraryScrollMode(
    val title: String,
    val badge: String?,
) {
    EXPONENTIAL(title = "Exponential", badge = "Default"),
    FIXED(title = "Fixed", badge = null),
    ONE_STEP(title = "One Step", badge = null),
    LINEAR(title = "Linear", badge = null),
    ;

    companion object {
        fun fromStoredName(raw: String?): LibraryScrollMode {
            return entries.firstOrNull { it.name == raw } ?: EXPONENTIAL
        }
    }
}

enum class LibraryScanDepth(
    val title: String,
    val subtitle: String,
) {
    QUICK(
        title = "Quick",
        subtitle = "Changed files",
    ),
    FULL(
        title = "Full",
        subtitle = "Deep tag scan",
    ),
}

enum class RescanIntervalUnit(
    val title: String,
    val singular: String,
    val plural: String,
    val millisPerUnit: Long,
) {
    HOURS(title = "Hours", singular = "hour", plural = "hours", millisPerUnit = 3_600_000L),
    DAYS(title = "Days", singular = "day", plural = "days", millisPerUnit = 86_400_000L),
    WEEKS(title = "Weeks", singular = "week", plural = "weeks", millisPerUnit = 7 * 86_400_000L),
    ;

    companion object {
        fun fromStoredName(raw: String?): RescanIntervalUnit {
            return entries.firstOrNull { it.name == raw } ?: DAYS
        }
    }
}

fun formatFadeSeconds(seconds: Int): String = if (seconds <= 0) "Never" else "${seconds}s"

fun formatRescanInterval(value: Int, unit: RescanIntervalUnit): String {
    if (value <= 0) return "Manual only"
    val label = if (value == 1) unit.singular else unit.plural
    return "Every $value $label"
}

fun rescanIntervalMillis(value: Int, unit: RescanIntervalUnit): Long {
    if (value <= 0) return 0L
    return value.toLong() * unit.millisPerUnit
}

data class UserSettings(
    val libraryTheme: LibraryTheme = LibraryTheme.DEFAULT,
    val defaultLibraryStyle: DefaultLibraryStyle = DefaultLibraryStyle.LEFT_ARC,
    val seekbarStyle: SeekbarStyle = SeekbarStyle.CENTERED_WAVE,
    val playSwipeUpAction: PlaySwipeAction = PlaySwipeAction.UNASSIGNED,
    val playSwipeDownAction: PlaySwipeAction = PlaySwipeAction.UNASSIGNED,
    val modeSwipeLeftAction: ModeSwipeAction = ModeSwipeAction.UNASSIGNED,
    val modeSwipeRightAction: ModeSwipeAction = ModeSwipeAction.UNASSIGNED,
    val controlsFadeSeconds: Int = 5,
    val fadeSeekbar: Boolean = true,
    val fadeBottomButtons: Boolean = true,
    val fadeTopButtons: Boolean = true,
    val fadeActionDock: Boolean = true,
    val textFadeSeconds: Int = 5,
    val hudFadeSeconds: Int = 2,
    val fadeGhostOpacity: Boolean = false,
    val showRemainingTime: Boolean = false,
    val showArtworkWaveOverlay: Boolean = true,
    val playerNavButtonTarget: PlayerNavButtonTarget = PlayerNavButtonTarget.HOME,
    val animationsEnabled: Boolean = true,
    val animationSpeed: Float = 1.0f,
    val hideStatusBar: Boolean = false,
    val libraryScrollMode: LibraryScrollMode = LibraryScrollMode.EXPONENTIAL,
    val autoPlayOnLibrarySelect: Boolean = false,
    val rescanIntervalValue: Int = 1,
    val rescanIntervalUnit: RescanIntervalUnit = RescanIntervalUnit.DAYS,
    val smartTransitions: Boolean = true,
    val smartDjVoice: Boolean = true,
    val mergeListeningStats: Boolean = true,
    val darkTheme: Boolean = true,
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LIBRARY_THEME = stringPreferencesKey("library_theme")
        val DEFAULT_LIBRARY_STYLE = stringPreferencesKey("default_library_style")
        val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
        val PLAY_SWIPE_UP = stringPreferencesKey("play_swipe_up_action")
        val PLAY_SWIPE_DOWN = stringPreferencesKey("play_swipe_down_action")
        val MODE_SWIPE_LEFT = stringPreferencesKey("mode_swipe_left_action")
        val MODE_SWIPE_RIGHT = stringPreferencesKey("mode_swipe_right_action")
        val CONTROLS_FADE_SECONDS = intPreferencesKey("controls_fade_seconds")
        val FADE_SEEKBAR = booleanPreferencesKey("fade_seekbar")
        val FADE_BOTTOM_BUTTONS = booleanPreferencesKey("fade_bottom_buttons")
        val FADE_TOP_BUTTONS = booleanPreferencesKey("fade_top_buttons")
        val FADE_ACTION_DOCK = booleanPreferencesKey("fade_action_dock")
        val TEXT_FADE_SECONDS = intPreferencesKey("text_fade_seconds")
        val HUD_FADE_SECONDS = intPreferencesKey("hud_fade_seconds")
        val FADE_GHOST_OPACITY = booleanPreferencesKey("fade_ghost_opacity")
        val SHOW_REMAINING_TIME = booleanPreferencesKey("show_remaining_time")
        val SHOW_ARTWORK_WAVE_OVERLAY = booleanPreferencesKey("show_artwork_wave_overlay")
        val PLAYER_NAV_BUTTON_TARGET = stringPreferencesKey("player_nav_button_target")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val ANIMATION_SPEED = floatPreferencesKey("animation_speed")
        val HIDE_STATUS_BAR = booleanPreferencesKey("hide_status_bar")
        val LIBRARY_SCROLL_MODE = stringPreferencesKey("library_scroll_mode")
        val AUTO_PLAY_ON_LIBRARY_SELECT = booleanPreferencesKey("auto_play_on_library_select")
        val RESCAN_INTERVAL_VALUE = intPreferencesKey("rescan_interval_value")
        val RESCAN_INTERVAL_UNIT = stringPreferencesKey("rescan_interval_unit")
        val SMART_TRANSITIONS = booleanPreferencesKey("smart_transitions")
        val SMART_DJ_VOICE = booleanPreferencesKey("smart_dj_voice")
        val MERGE_LISTENING_STATS = booleanPreferencesKey("merge_listening_stats")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<UserSettings> = context.dazzitDataStore.data.map { prefs ->
        val libraryTheme = LibraryTheme.fromStoredName(prefs[Keys.LIBRARY_THEME])
        val defaultLibraryStyle = DefaultLibraryStyle.fromStoredName(prefs[Keys.DEFAULT_LIBRARY_STYLE])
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
        UserSettings(
            libraryTheme = libraryTheme,
            defaultLibraryStyle = defaultLibraryStyle,
            seekbarStyle = seekbarStyle,
            playSwipeUpAction = playSwipeUpAction,
            playSwipeDownAction = playSwipeDownAction,
            modeSwipeLeftAction = modeSwipeLeftAction,
            modeSwipeRightAction = modeSwipeRightAction,
            controlsFadeSeconds = (prefs[Keys.CONTROLS_FADE_SECONDS] ?: 5).coerceAtLeast(0),
            fadeSeekbar = prefs[Keys.FADE_SEEKBAR] ?: true,
            fadeBottomButtons = prefs[Keys.FADE_BOTTOM_BUTTONS] ?: true,
            fadeTopButtons = prefs[Keys.FADE_TOP_BUTTONS] ?: true,
            fadeActionDock = prefs[Keys.FADE_ACTION_DOCK] ?: true,
            textFadeSeconds = (prefs[Keys.TEXT_FADE_SECONDS] ?: 5).coerceAtLeast(0),
            hudFadeSeconds = (prefs[Keys.HUD_FADE_SECONDS] ?: 2).coerceAtLeast(0),
            fadeGhostOpacity = prefs[Keys.FADE_GHOST_OPACITY] ?: false,
            showRemainingTime = prefs[Keys.SHOW_REMAINING_TIME] ?: false,
            showArtworkWaveOverlay = prefs[Keys.SHOW_ARTWORK_WAVE_OVERLAY] ?: true,
            playerNavButtonTarget = PlayerNavButtonTarget.fromStoredName(prefs[Keys.PLAYER_NAV_BUTTON_TARGET]),
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            animationSpeed = (prefs[Keys.ANIMATION_SPEED] ?: 1.0f).coerceIn(0.4f, 2.0f),
            hideStatusBar = prefs[Keys.HIDE_STATUS_BAR] ?: false,
            libraryScrollMode = LibraryScrollMode.fromStoredName(prefs[Keys.LIBRARY_SCROLL_MODE]),
            autoPlayOnLibrarySelect = prefs[Keys.AUTO_PLAY_ON_LIBRARY_SELECT] ?: false,
            rescanIntervalValue = (prefs[Keys.RESCAN_INTERVAL_VALUE] ?: 1).coerceIn(0, 365),
            rescanIntervalUnit = RescanIntervalUnit.fromStoredName(prefs[Keys.RESCAN_INTERVAL_UNIT]),
            smartTransitions = prefs[Keys.SMART_TRANSITIONS] ?: true,
            smartDjVoice = prefs[Keys.SMART_DJ_VOICE] ?: true,
            mergeListeningStats = prefs[Keys.MERGE_LISTENING_STATS] ?: true,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
        )
    }

    suspend fun setLibraryTheme(theme: LibraryTheme) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LIBRARY_THEME] = theme.name }
    }

    suspend fun setDefaultLibraryStyle(style: DefaultLibraryStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DEFAULT_LIBRARY_STYLE] = style.name }
    }

    suspend fun setSeekbarStyle(style: SeekbarStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SEEKBAR_STYLE] = style.name }
    }

    suspend fun setPlaySwipeUpAction(action: PlaySwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAY_SWIPE_UP] = action.name }
    }

    suspend fun setPlaySwipeDownAction(action: PlaySwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAY_SWIPE_DOWN] = action.name }
    }

    suspend fun setModeSwipeLeftAction(action: ModeSwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.MODE_SWIPE_LEFT] = action.name }
    }

    suspend fun setModeSwipeRightAction(action: ModeSwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.MODE_SWIPE_RIGHT] = action.name }
    }

    suspend fun setControlsFadeSeconds(seconds: Int) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.CONTROLS_FADE_SECONDS] = seconds.coerceAtLeast(0) }
    }

    suspend fun setFadeSeekbar(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.FADE_SEEKBAR] = enabled }
    }

    suspend fun setFadeBottomButtons(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.FADE_BOTTOM_BUTTONS] = enabled }
    }

    suspend fun setFadeTopButtons(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.FADE_TOP_BUTTONS] = enabled }
    }

    suspend fun setFadeActionDock(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.FADE_ACTION_DOCK] = enabled }
    }

    suspend fun setTextFadeSeconds(seconds: Int) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.TEXT_FADE_SECONDS] = seconds.coerceAtLeast(0) }
    }

    suspend fun setHudFadeSeconds(seconds: Int) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.HUD_FADE_SECONDS] = seconds.coerceAtLeast(0) }
    }

    suspend fun setFadeGhostOpacity(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.FADE_GHOST_OPACITY] = enabled }
    }

    suspend fun setShowRemainingTime(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SHOW_REMAINING_TIME] = enabled }
    }

    suspend fun setShowArtworkWaveOverlay(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SHOW_ARTWORK_WAVE_OVERLAY] = enabled }
    }

    suspend fun setPlayerNavButtonTarget(target: PlayerNavButtonTarget) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_NAV_BUTTON_TARGET] = target.name }
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.ANIMATIONS_ENABLED] = enabled }
    }

    suspend fun setAnimationSpeed(speed: Float) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.ANIMATION_SPEED] = speed.coerceIn(0.4f, 2.0f)
        }
    }

    suspend fun setHideStatusBar(hidden: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.HIDE_STATUS_BAR] = hidden }
    }

    suspend fun setLibraryScrollMode(mode: LibraryScrollMode) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LIBRARY_SCROLL_MODE] = mode.name }
    }

    suspend fun setAutoPlayOnLibrarySelect(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.AUTO_PLAY_ON_LIBRARY_SELECT] = enabled }
    }

    suspend fun setRescanInterval(value: Int, unit: RescanIntervalUnit) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.RESCAN_INTERVAL_VALUE] = value.coerceIn(0, 365)
            prefs[Keys.RESCAN_INTERVAL_UNIT] = unit.name
        }
    }

    suspend fun setSmartTransitions(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SMART_TRANSITIONS] = enabled }
    }

    suspend fun setSmartDjVoice(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SMART_DJ_VOICE] = enabled }
    }

    suspend fun setMergeListeningStats(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.MERGE_LISTENING_STATS] = enabled }
    }

    suspend fun setDarkTheme(dark: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DARK_THEME] = dark }
    }
}
