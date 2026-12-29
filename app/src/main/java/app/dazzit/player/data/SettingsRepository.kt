package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import app.dazzit.player.core.BackupPreference
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.integrations.DiscordPresenceConfig
import app.dazzit.player.integrations.ScrobbleConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.buffer
import okio.source
import java.util.concurrent.ConcurrentHashMap

enum class StreamQuality(val label: String, val maxBitrateKbps: Int) {
    AUTO("Auto", 0),
    DATA_SAVER("Low", 64),
    STANDARD("Med", 128),
    HIGH("High", 256),
    BEST("Best", 1411);

    companion object {
        fun fromStoredName(raw: String?): StreamQuality =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

@Serializable
data class DeviceEqBinding(
    val presetName: String,
    val apoText: String,
    val enabled: Boolean = false,
)

@Serializable
data class PersistedPlaybackCheckpoint(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val codecName: String,
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
    val durationMs: Long,
    val bitrateKbps: Int,
    val uriString: String? = null,
    val videoId: String? = null,
    val coverUrl: String = "",
    val albumArtist: String = "",
    val positionMs: Long = 0L,
    val savedAtMs: Long = 0L,
    val cueStartMs: Long = 0L,
    val cueEndMs: Long = 0L,
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val replayGainAlbumPeak: Float? = null,
)

@Serializable
data class LyricsProvidersConfig(
    val lrclibEnabled: Boolean = true,
    val karalyrEnabled: Boolean = true,
    val neteaseEnabled: Boolean = true,
    val kugouEnabled: Boolean = true,
    val qqMusicEnabled: Boolean = true,
    val lyricsOvhEnabled: Boolean = true,
    val providerOrder: List<String> = BuiltInLyricProviders.DEFAULT_ORDER,
    val customProviders: List<CustomLyricProvider> = emptyList(),
) {
    fun normalized(): LyricsProvidersConfig {
        val validCustomIds = customProviders
            .filter { it.id.isNotBlank() && it.baseUrl.isNotBlank() }
            .map { it.id }
            .toSet()
        val allKnownIds = BuiltInLyricProviders.DEFAULT_ORDER + validCustomIds
        val mergedOrder = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        providerOrder.forEach { id ->
            if (id in allKnownIds && seen.add(id)) mergedOrder += id
        }
        allKnownIds.forEach { id ->
            if (seen.add(id)) mergedOrder += id
        }
        return copy(
            providerOrder = mergedOrder,
            customProviders = customProviders.filter { it.id.isNotBlank() && it.baseUrl.isNotBlank() },
        )
    }

    fun isProviderEnabled(id: String): Boolean = when (id) {
        BuiltInLyricProviders.LRCLIB -> lrclibEnabled
        BuiltInLyricProviders.KARALYR -> karalyrEnabled
        BuiltInLyricProviders.NETEASE -> neteaseEnabled
        BuiltInLyricProviders.KUGOU -> kugouEnabled
        BuiltInLyricProviders.QQ_MUSIC -> qqMusicEnabled
        BuiltInLyricProviders.LYRICS_OVH -> lyricsOvhEnabled
        else -> customProviders.firstOrNull { it.id == id }?.enabled ?: false
    }

    fun withProviderEnabled(id: String, enabled: Boolean): LyricsProvidersConfig {
        val norm = normalized()
        return when (id) {
            BuiltInLyricProviders.LRCLIB -> norm.copy(lrclibEnabled = enabled)
            BuiltInLyricProviders.KARALYR -> norm.copy(karalyrEnabled = enabled)
            BuiltInLyricProviders.NETEASE -> norm.copy(neteaseEnabled = enabled)
            BuiltInLyricProviders.KUGOU -> norm.copy(kugouEnabled = enabled)
            BuiltInLyricProviders.QQ_MUSIC -> norm.copy(qqMusicEnabled = enabled)
            BuiltInLyricProviders.LYRICS_OVH -> norm.copy(lyricsOvhEnabled = enabled)
            else -> norm.copy(
                customProviders = norm.customProviders.map {
                    if (it.id == id) it.copy(enabled = enabled) else it
                },
            )
        }
    }

    fun moveProvider(id: String, delta: Int): LyricsProvidersConfig {
        val norm = normalized()
        val list = norm.providerOrder.toMutableList()
        val idx = list.indexOf(id)
        if (idx < 0) return norm
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return norm
        list.removeAt(idx)
        list.add(target, id)
        return norm.copy(providerOrder = list)
    }

    fun addCustomProvider(name: String, rawUrl: String): LyricsProvidersConfig {
        val norm = normalized()
        val trimmedUrl = rawUrl.trim().trimEnd('/')
        if (trimmedUrl.isBlank()) return norm
        val existing = norm.customProviders.firstOrNull { it.baseUrl.equals(trimmedUrl, ignoreCase = true) }
        if (existing != null) {
            return norm.withProviderEnabled(existing.id, true)
        }
        val cleanName = name.trim().ifBlank {
            trimmedUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')
        }
        val id = "custom_${cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')}_${trimmedUrl.hashCode().toUInt().toString(16)}"
        val entry = CustomLyricProvider(id = id, name = cleanName, baseUrl = trimmedUrl, enabled = true)
        return norm.copy(
            customProviders = norm.customProviders + entry,
            providerOrder = norm.providerOrder + id,
        ).normalized()
    }

    fun removeCustomProvider(id: String): LyricsProvidersConfig {
        val norm = normalized()
        return norm.copy(
            customProviders = norm.customProviders.filterNot { it.id == id },
            providerOrder = norm.providerOrder.filterNot { it == id },
        ).normalized()
    }

    fun orderedEnabledIds(): List<String> {
        val norm = normalized()
        return norm.providerOrder.filter { norm.isProviderEnabled(it) }
    }

    fun anyEnabled(): Boolean = orderedEnabledIds().isNotEmpty()

    fun enabledCount(): Int = orderedEnabledIds().size
}

private val dazzitSettingsDataStores = ConcurrentHashMap<String, DataStore<Preferences>>()

internal val Context.dazzitDataStore: DataStore<Preferences>
    get() {
        val appCtx = applicationContext ?: this
        val file = appCtx.preferencesDataStoreFile("dazzit_settings_v2")
        val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return dazzitSettingsDataStores.getOrPut(key) {
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                migrations = listOf(SettingsRepository.LegacySettings(appCtx)),
                produceFile = { file },
            )
        }
    }

enum class StorageVisibilityMode(
    val title: String,
    val subtitle: String,
) {
    HIDDEN_APP_DATA(
        title = "Hidden (App Data)",
        subtitle = "Private to Dazzit — hidden from system media scanners",
    ),
    PUBLIC_STORAGE(
        title = "Shown in Storage",
        subtitle = "Visible in Music/Dazzit or your selected device folder",
    );

    companion object {
        fun fromStoredName(raw: String?): StorageVisibilityMode =
            entries.firstOrNull { it.name == raw } ?: HIDDEN_APP_DATA
    }
}

/**
 * Selectable library UI interfaces over one shared data layer.
 * Default is [DEFAULT] (curved XMB track wheel with quick-jump rail).
 */
enum class LibraryTheme(
    val title: String,
    val subtitle: String,
    val badge: String? = null,
) {
    DEFAULT(
        title = "Default",
        subtitle = "Curved wheel",
    ),
    CARD_DECK(
        title = "Card Deck",
        subtitle = "Shuffle cards",
    ),
    CLUSTER(
        title = "Cluster",
        subtitle = "Hex grid",
    ),
    DOOR_FLIP(
        title = "Door Flip",
        subtitle = "Album doors",
    ),
    WALL_3D(
        title = "3D Wall",
        subtitle = "Album wall",
    ),
    COVER_FLOW(
        title = "Flow",
        subtitle = "Covers or discs",
    );

    companion object {
        fun fromStoredName(raw: String?): LibraryTheme {
            return when (raw) {
                null -> DEFAULT
                "FLICK_XMB" -> DEFAULT
                "PHYSICAL_BOOK" -> DEFAULT
                "WATCH_GRID" -> CLUSTER
                "JRIVER_DPAD" -> WALL_3D
                else -> entries.firstOrNull { it.name == raw } ?: DEFAULT
            }
        }
    }
}

/**
 * Modifications nested under the Default library interface.
 * Default is [RIGHT_ARC] (called "Default").
 */
enum class DefaultLibraryStyle(
    val title: String,
    val subtitle: String,
    val badge: String? = null,
) {
    RIGHT_ARC(
        title = "Default",
        subtitle = "Right curve",
    ),
    LEFT_ARC(
        title = "Left Arc",
        subtitle = "Left curve",
    ),
    TOP_ARC(
        title = "Top Arc",
        subtitle = "Downward curve",
    ),
    BOTTOM_ARC(
        title = "Bottom Arc",
        subtitle = "Upward curve",
    ),
    POV_HORIZONTAL(
        title = "POV Azimuth",
        subtitle = "Horizontal view",
    ),
    POV_VERTICAL(
        title = "POV Pitch",
        subtitle = "Vertical view",
    );

    companion object {
        fun fromStoredName(raw: String?): DefaultLibraryStyle {
            return entries.firstOrNull { it.name == raw } ?: RIGHT_ARC
        }
    }
}

/**
 * Player UI seekbar styles. Default is [CENTERED_WAVE] (Poweramp-style fixed center playhead).
 */
enum class SeekbarStyle(
    val title: String,
    val subtitle: String,
    val badge: String? = null,
) {
    CENTERED_WAVE(
        title = "Waveform",
        subtitle = "Bar waveform track",
    ),
    CLASSIC_LINEAR(
        title = "Capsule",
        subtitle = "Smooth minimal bar",
    ),
    GLOW_BEAM(
        title = "Glow Beam",
        subtitle = "Luminous gradient line",
    ),
    TAPE_SPOOL(
        title = "Tape Ruler",
        subtitle = "Analog tick marks",
    ),
    DOT_MATRIX(
        title = "Dot Matrix",
        subtitle = "Minimal LED dots",
    ),
    ARC_RIBBON(
        title = "Curve Arc",
        subtitle = "Gentle curved arc",
    ),
    DAZZLE(
        title = "Dazzle",
        subtitle = "Thick bar that swells under your finger",
    ),
    GROOVE(
        title = "Groove",
        subtitle = "Slim bar that takes your theme colour",
    ),
    PULSE(
        title = "Pulse",
        subtitle = "Hairline with a round handle",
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
        title = "Default",
        subtitle = "Left/Right skip tracks · Up/Down none",
    ),
    TOGGLE_LYRICS(
        title = "Toggle Lyrics",
        subtitle = "Artwork or lyrics",
    ),
    STOP_AND_RESET(
        title = "Stop & Reset",
        subtitle = "Stop and rewind",
    ),
    RESTART_TRACK(
        title = "Restart Track",
        subtitle = "Return to start",
    ),
    OPEN_LIBRARY(
        title = "Open Library",
        subtitle = "Tracks and queue",
    ),
    OPEN_EQ(
        title = "Open Equalizer",
        subtitle = "Parametric EQ",
    ),
    CYCLE_MODE(
        title = "Cycle Mode",
        subtitle = "Shuffle or repeat",
    ),
    OPEN_DIXXIT(
        title = "Open Dixxit!",
        subtitle = "Custom automix designer",
    ),
    PIDAZZ_IT(
        title = "Pidazz It!",
        subtitle = "Upgrade track quality",
    ),
}

/**
 * Customizable horizontal swipe actions for the Now Playing Shuffle / Mode button.
 * Default for both directions is [UNASSIGNED].
 */
/**
 * Customizable 4-direction swipe actions for the Now Playing Queue button.
 * Default for every direction is [UNASSIGNED].
 */
/**
 * Customizable tap actions for the Queue and Shuffle transport buttons.
 * Play/Pause tap remains hard-wired and is intentionally not remappable.
 */
enum class TransportTapAction(
    val title: String,
    val subtitle: String,
) {
    DEFAULT("Default", "Open Queue / Cycle Mode"),
    OPEN_QUEUE("Open Queue", "Up Next & History"),
    OPEN_HISTORY("Open History", "Recently played"),
    CYCLE_MODE("Cycle Mode", "Shuffle or repeat"),
    TOGGLE_LYRICS("Toggle Lyrics", "Artwork or lyrics"),
    OPEN_LIBRARY("Open Library", "Browse tracks"),
    OPEN_EQ("Open Equalizer", "Parametric EQ"),
    OPEN_AB_COMPARE("Open A/B Compare", "Blind & format A/B"),
    NONE("None", "Ignore tap"),
}

enum class QueueSwipeAction(
    val title: String,
    val subtitle: String,
) {
    UNASSIGNED(
        title = "None",
        subtitle = "Ignore swipe",
    ),
    OPEN_QUEUE(
        title = "Open Queue",
        subtitle = "Up Next list",
    ),
    OPEN_HISTORY(
        title = "Open History",
        subtitle = "Recently played",
    ),
    CLEAR_QUEUE(
        title = "Clear Queue",
        subtitle = "Remove upcoming tracks",
    ),
    SHUFFLE_QUEUE(
        title = "Shuffle Queue",
        subtitle = "Randomize upcoming order",
    ),
    PREVIOUS_TRACK(
        title = "Previous Track",
        subtitle = "Skip back",
    ),
    NEXT_TRACK(
        title = "Next Track",
        subtitle = "Skip ahead",
    ),
    TOGGLE_LYRICS(
        title = "Toggle Lyrics",
        subtitle = "Artwork or lyrics",
    ),
    OPEN_LIBRARY(
        title = "Open Library",
        subtitle = "Tracks and queue",
    ),
    OPEN_EQ(
        title = "Open Equalizer",
        subtitle = "Parametric EQ",
    ),
}

enum class ModeSwipeAction(
    val title: String,
    val subtitle: String,
) {
    UNASSIGNED(
        title = "Unassigned",
        subtitle = "Ignore horizontal swipes",
    ),
    PREVIOUS_TRACK(
        title = "Previous Track",
        subtitle = "Skip back",
    ),
    NEXT_TRACK(
        title = "Next Track",
        subtitle = "Skip ahead",
    ),
    TOGGLE_PLAY_PAUSE(
        title = "Play / Pause",
        subtitle = "Toggle playback state",
    ),
    TOGGLE_LYRICS(
        title = "Toggle Lyrics",
        subtitle = "Artwork or lyrics",
    ),
    STOP_AND_RESET(
        title = "Stop & Reset",
        subtitle = "Stop and rewind",
    ),
    RESTART_TRACK(
        title = "Restart Track",
        subtitle = "Return to start",
    ),
    OPEN_LIBRARY(
        title = "Open Library",
        subtitle = "Tracks and queue",
    ),
    OPEN_EQ(
        title = "Open Equalizer",
        subtitle = "Parametric EQ",
    ),
    OPEN_PROBE(
        title = "Open DAC Probe",
        subtitle = "Inspect USB audio",
    ),
    OPEN_DIXXIT(
        title = "Open Dixxit!",
        subtitle = "Custom automix designer",
    ),
    PIDAZZ_IT(
        title = "Pidazz It!",
        subtitle = "Upgrade track quality",
    ),
}

enum class PlayerNavButtonTarget(val title: String) {
    HOME("Home"),
    LIBRARY("Library"),
    EXPLORE("Explore"),
    EQ("EQ"),
    OUTPUT("Output"),
    PROBE("DAC Probe"),
    STATS("Stats"),
    SETTINGS("Settings"),
    OFF("Off"),
    ;

    companion object {
        fun fromStoredName(raw: String?): PlayerNavButtonTarget {
            return entries.firstOrNull { it.name == raw } ?: HOME
        }
    }
}

enum class StartupPageMode(val title: String) {
    LAST_OPENED("Last Opened"),
    HOME("Home"),
    LIBRARY("Library"),
    SETTINGS("Settings"),
    LIBRARY_PLACE("Choose a place"),
    ;

    companion object {
        fun fromStoredName(raw: String?): StartupPageMode {
            return entries.firstOrNull { it.name == raw } ?: LAST_OPENED
        }
    }
}

/** A list in the Library, or one playlist, folder, album or artist in it. */
@Serializable
data class StartPlace(val category: String, val itemId: String? = null, val title: String = "") {
    companion object {
        fun decode(raw: String?): StartPlace? =
            raw?.let { runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<StartPlace>(it) }.getOrNull() }
    }
}

enum class HomeFeedMode(
    val title: String,
    val subtitle: String,
) {
    MIXED("Mixed", "Local + Streamed"),
    ONLINE("Online", "Streamed music"),
    LOCAL("Local", "On-device library"),
    ;

    companion object {
        fun fromStoredName(raw: String?): HomeFeedMode {
            return entries.firstOrNull { it.name == raw } ?: MIXED
        }
    }
}

enum class LyricsSaveDestination(
    val title: String,
    val subtitle: String,
) {
    SEPARATE_LRC("Separate .lrc", "Sidecar file beside song"),
    EMBEDDED_TAG("Embedded in song", "Written inside audio tags"),
    ;

    companion object {
        fun fromStoredName(raw: String?): LyricsSaveDestination {
            return entries.firstOrNull { it.name == raw } ?: SEPARATE_LRC
        }
    }
}

enum class SettingsCategory(val label: String) {
    PLAYER_UI("Player UI"),
    LIBRARY_UI("Library Interface"),
    WIDGETS_UI("Widgets UI"),
    AUDIO_DAC("Audio"),
    DSP_PEQ("DSP"),
    STREAMING("Streaming"),
    ADVANCED("Advanced"),
    ;

    companion object {
        fun fromStoredName(raw: String?): SettingsCategory {
            return entries.firstOrNull { it.name == raw } ?: PLAYER_UI
        }
    }
}

enum class LibraryScrollMode(
    val title: String,
    val badge: String? = null,
) {
    EXPONENTIAL(title = "Exponential"),
    FIXED(title = "Fixed"),
    ONE_STEP(title = "One Step"),
    LINEAR(title = "Linear"),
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
        subtitle = "Check missing & tags",
    ),
    FORCE_REBUILD(
        title = "Force Rebuild",
        subtitle = "Bypass cache & rescan",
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
    val defaultLibraryStyle: DefaultLibraryStyle = DefaultLibraryStyle.RIGHT_ARC,
    val seekbarStyle: SeekbarStyle = SeekbarStyle.CENTERED_WAVE,
    val playSwipeUpAction: PlaySwipeAction = PlaySwipeAction.UNASSIGNED,
    val playSwipeDownAction: PlaySwipeAction = PlaySwipeAction.UNASSIGNED,
    val modeSwipeLeftAction: ModeSwipeAction = ModeSwipeAction.UNASSIGNED,
    val modeSwipeRightAction: ModeSwipeAction = ModeSwipeAction.UNASSIGNED,
    val queueSwipeUpAction: QueueSwipeAction = QueueSwipeAction.UNASSIGNED,
    val queueSwipeDownAction: QueueSwipeAction = QueueSwipeAction.UNASSIGNED,
    val queueSwipeLeftAction: QueueSwipeAction = QueueSwipeAction.UNASSIGNED,
    val queueSwipeRightAction: QueueSwipeAction = QueueSwipeAction.UNASSIGNED,
    val shuffleTapAction: TransportTapAction = TransportTapAction.DEFAULT,
    val queueTapAction: TransportTapAction = TransportTapAction.DEFAULT,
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
    val startupPageMode: StartupPageMode = StartupPageMode.LAST_OPENED,
    val startPlace: StartPlace? = null,
    val lastNavTab: String = "HOME",
    val lastSettingsCategory: SettingsCategory = SettingsCategory.PLAYER_UI,
    val animationsEnabled: Boolean = true,
    val animationSpeed: Float = 1.0f,
    val hideStatusBar: Boolean = false,
    val libraryScrollMode: LibraryScrollMode = LibraryScrollMode.EXPONENTIAL,
    val autoPlayOnLibrarySelect: Boolean = false,
    val firstTapInstaPlay: Boolean = false,
    val playerUiStyle: PlayerUiStyle = PlayerUiStyle.DEFAULT,
    val miniplayerTransitionStyle: MiniplayerTransitionStyle = MiniplayerTransitionStyle.PAINT_DROPLET,
    val miniplayerManualToggleEnabled: Boolean = false,
    val performanceTelemetryEnabled: Boolean = !app.dazzit.player.core.AppPowerPolicy.state.value.weakChipset,
    val rescanIntervalValue: Int = 1,
    val rescanIntervalUnit: RescanIntervalUnit = RescanIntervalUnit.DAYS,
    val smartTransitions: Boolean = true,
    val smartDjVoice: Boolean = true,
    val mergeListeningStats: Boolean = true,
    val darkTheme: Boolean = true,
    val arcConfig: ArcLibraryConfig = ArcLibraryConfig(),
    val cardDeckConfig: CardDeckConfig = CardDeckConfig(),
    val clusterConfig: ClusterConfig = ClusterConfig(),
    val doorFlipConfig: DoorFlipConfig = DoorFlipConfig(),
    val wall3DConfig: Wall3DConfig = Wall3DConfig(),
    val coverFlowConfig: CoverFlowConfig = CoverFlowConfig(),
    val defaultPlayerConfig: DefaultPlayerConfig = DefaultPlayerConfig(),
    val coverFlowPlayerConfig: CoverFlowPlayerConfig = CoverFlowPlayerConfig(),
    val cassettePlayerConfig: CassettePlayerConfig = CassettePlayerConfig(),
    val vinylPlayerConfig: VinylPlayerConfig = VinylPlayerConfig(),
    val cdPlayerConfig: CdPlayerConfig = CdPlayerConfig(),
    val cdTrayPlayerConfig: CdTrayPlayerConfig = CdTrayPlayerConfig(),
    val dazuVisualizerConfig: DazuVisualizerConfig = DazuVisualizerConfig(),
    val dazhuVisualizerConfig: DazhuVisualizerConfig = DazhuVisualizerConfig(),
    val uiSoundsEnabled: Boolean = true,
    val interfaceSoundsEnabled: Boolean = false,
    val libraryUiSoundsEnabled: Boolean = uiSoundsEnabled,
    val libraryUiSoundChannel: UiSoundOutputChannel = UiSoundOutputChannel.NOTIFICATION_SYSTEM,
    val playerUiSoundsEnabled: Boolean = true,
    val playerUiSoundChannel: UiSoundOutputChannel = UiSoundOutputChannel.MEDIA,
    val uiSoundPreset: UiSoundPreset = UiSoundPreset.DECK_CLICK,
    val uiSoundVolume: Float = 0.65f,
    val muteUiSoundsWhilePlaying: Boolean = false,
    val customUiSoundName: String? = null,
    val showBottomLyricsCaption: Boolean = true,
    val lyricsCanvasBackdrop: Boolean = true,
    val onlineLyricsEnabled: Boolean = true,
    val translateLyrics: Boolean = false,
    val lyricLanguage: String = "en",
    val translationOnTop: Boolean = false,
    val downloadFolders: Boolean = false,
    val preferCdQuality: Boolean = false,
    val autoRomanizeLyrics: Boolean = true,
    val lyricsAnimationStyle: LyricsAnimationStyle = LyricsAnimationStyle.SPOTLIGHT,
    val lyricsWindowStyle: LyricsWindowStyle = LyricsWindowStyle.APPLE_MUSIC,
    val lyricsBehavior: LyricsBehaviorConfig = LyricsBehaviorConfig(),
    val lyricsOffsetMs: Int = 0,
    val lyricsFontScale: Float = 1.0f,
    val lyricsCenterAligned: Boolean = true,
    val customLrcUris: Map<String, String> = emptyMap(),
    val autoSwitchEqByDevice: Boolean = false,
    val deviceEqBindings: Map<String, DeviceEqBinding> = emptyMap(),
    val tierABitPerfectEnabled: Boolean = true,
    val usbPolicy: UsbPolicy = UsbPolicy(),
    val tierBUsbExclusiveEnabled: Boolean = false,
    val dsdOutputMode: DsdOutputMode = DsdOutputMode.PCM_DECIMATE,
    val graphicEqEnabled: Boolean = false,
    val graphicEqBandsDb: List<Float> = DspToneAndGraphicState.DEFAULT_GRAPHIC_GAINS,
    val toneEnabled: Boolean = false,
    val bassDb: Float = 0.0f,
    val trebleDb: Float = 0.0f,
    val channelBalance: Float = 0.0f,
    val pureMode: Boolean = false,
    val crossfeed: app.dazzit.player.core.dsp.CrossfeedLevel = app.dazzit.player.core.dsp.CrossfeedLevel.OFF,
    val impulseEnabled: Boolean = false,
    val impulseName: String = "",
    val ditherMode: DitherMode = DitherMode.OFF,
    val ditherSettings: DitherSettings = DitherSettings(),
    val tuning432: Tuning432Settings = Tuning432Settings(),
    val tubeAmp: TubeAmpSettings = TubeAmpSettings(),
    val r2rDac: app.dazzit.player.core.dsp.R2rDacSettings = app.dazzit.player.core.dsp.R2rDacSettings(),
    val appThemeStyle: AppThemeStyle = AppThemeStyle.STANDARD,
    val xmbColorTheme: app.dazzit.player.ui.theme.XmbColorTheme = app.dazzit.player.ui.theme.XmbColorTheme.DEFAULT,
    val xmbGradientVariant: app.dazzit.player.ui.theme.XmbGradientVariant = app.dazzit.player.ui.theme.XmbGradientVariant.PS3_SILK_HORIZON,
    val appUiShell: app.dazzit.player.ui.components.AppUiShell = app.dazzit.player.ui.components.AppUiShell.XROSS_MEDIA_BAR,
    val librarySortBy: LibrarySortBy = LibrarySortBy.TITLE,
    val verificationChecklist: Map<String, String> = emptyMap(),
    val homeFeedMode: HomeFeedMode = HomeFeedMode.MIXED,
    val localRecentlyAddedLimit: Int = 50,
    val streamingRecentlyAddedLimit: Int = 50,
    val batteryBarIndicatorEnabled: Boolean = true,
    val likedTrackIds: Set<String> = emptySet(),
    val onlineMetadataAndArtEnabled: Boolean = true,
    val lyricsSaveDestination: LyricsSaveDestination = LyricsSaveDestination.SEPARATE_LRC,
    val lyricsProviders: LyricsProvidersConfig = LyricsProvidersConfig(),
    val addonSources: AddonSourcesConfig = AddonSourcesConfig(),
    val allowLocalHttpForModules: Boolean = false,
    val scrobbleConfig: ScrobbleConfig = ScrobbleConfig(),
    val discordPresenceConfig: DiscordPresenceConfig = DiscordPresenceConfig(),
    val spotifyCanvasEnabled: Boolean = true,
    val spotifyCanvasMatchAllTracks: Boolean = true,
    val spotifyCanvasOpacity: Float = 0.45f,
    val canvasOnNowPlayingPoster: Boolean = false,
    val canvasOnHomeHero: Boolean = false,
    val trackArtworkVideoEnabled: Boolean = false,
    val artworkVideoOnMobileData: Boolean = false,
    val artworkVideoOnMeteredWifi: Boolean = false,
    val playAlongsideOtherApps: Boolean = false,
    val seekbarFollowPlayhead: Boolean = true,
    val streamQualityWifi: StreamQuality = StreamQuality.HIGH,
    val streamQualityCellular: StreamQuality = StreamQuality.STANDARD,
    val spotifyAutoSyncPlaylists: Boolean = false,
    val youtubeMusicAutoSyncPlaylists: Boolean = false,
    val showAudioCodecBadge: Boolean = false,
    val storageVisibilityMode: StorageVisibilityMode = StorageVisibilityMode.HIDDEN_APP_DATA,
    val customDownloadFolderUri: String? = null,
    val customCacheFolderUri: String? = null,
    val downloadIncludeArt: Boolean = true,
    val downloadIncludeMetadata: Boolean = true,
    val downloadIncludeLyrics: Boolean = true,
    val playerDockActionIds: List<String> = PlayerDockAction.DEFAULT_IDS,
    val playerDockButtonScale: Float = 1.0f,
    val queueAutoContinueEnabled: Boolean = true,
    val recentSearches: List<String> = emptyList(),
    val gaplessPlaybackEnabled: Boolean = true,
    val replayGainMode: String = "OFF",
    val replayGainPreampDb: Float = 0.0f,
    val replayGainFallbackDb: Float = 0.0f,
    val replayGainPreventClipping: Boolean = true,
    val spotifyUnofficialEnabled: Boolean = false,
    val webModulesEnabled: Boolean = false,
    val subsonicServersJson: String = "[]",
    val jellyfinServersJson: String = "[]",
    val networkSharesJson: String = "[]",
    val appleMusicPlayerConfig: AppleMusicPlayerConfig = AppleMusicPlayerConfig(),
    val playerElementColorStyle: PlayerElementColorStyle = PlayerElementColorStyle.DEFAULT,
    val playerBackgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.DEFAULT,
    val playerBackdropStyle: PlayerBackdropStyle = PlayerBackdropStyle.CIDER,
    val miniLyricsStyle: MiniLyricsStyle = MiniLyricsStyle.SEAMLESS_BORDERLESS,
    val swapRomanizationAsMain: Boolean = true,
    val displayRefreshRateTarget: DisplayRefreshRateTarget = DisplayRefreshRateTarget.AUTO,
    val playlistCoverOverrides: Map<String, String> = emptyMap(),
    val detailSortOption: DetailSortOption = DetailSortOption.ALPHABET,
    val librarySourceFilter: LibrarySourceFilter = LibrarySourceFilter.ALL,
    val activeThemePackName: String? = null,
    val previousThemeSnapshotJson: String? = null,
    val widditDisplayName: String = "",
    val deepPerformanceMode: Boolean = false,
    val lockscreenPlayer: Boolean = false,
    val surfaceFinish: SurfaceFinish = SurfaceFinish.LIQUID,
    val woodSpecies: WoodSpecies = WoodSpecies.WALNUT,
    val woodGrain: WoodGrain = WoodGrain.MEDIUM,
    val woodTint: WoodTint = WoodTint.NATURAL,
    val liquidGlassEnabled: Boolean = false,
    val glassTransparency: Float = 0.7f,
    val cardTransparency: Float = app.dazzit.player.ui.hig.DEFAULT_CARD_TRANSPARENCY,
    val seamlessQualityUpgradeEnabled: Boolean = false,
    val directSourceStreamEnabled: Boolean = false,
    val smartLyricSyncEnabled: Boolean = false,
    val smartLyricEnabledModels: Set<String> = emptySet(),
    val githubUpdaterRepoSlug: String = "androidoreo8/Dazz-It-",
    val updaterNeverRemindVersion: String = "",
    val updaterSnoozedUntilMs: Long = 0L,
) {
    // Server settings contain sign-in data. State dumps must never expand them.
    override fun toString() = "UserSettings(homeFeedMode=$homeFeedMode)"
}

private val ConfigJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private inline fun <reified T> decodeOrDefault(raw: String?, fallback: () -> T): T {
    if (raw.isNullOrBlank()) return fallback()
    return try {
        ConfigJson.decodeFromString<T>(raw)
    } catch (_: Exception) {
        fallback()
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys : BackupPreferenceSchema() {
        val LIBRARY_THEME = stringPreferencesKey("library_theme")
        val DEFAULT_LIBRARY_STYLE = stringPreferencesKey("default_library_style")
        val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
        val PLAY_SWIPE_UP = stringPreferencesKey("play_swipe_up_action")
        val PLAY_SWIPE_DOWN = stringPreferencesKey("play_swipe_down_action")
        val MODE_SWIPE_LEFT = stringPreferencesKey("mode_swipe_left_action")
        val MODE_SWIPE_RIGHT = stringPreferencesKey("mode_swipe_right_action")
        val QUEUE_SWIPE_UP = stringPreferencesKey("queue_swipe_up_action")
        val QUEUE_SWIPE_DOWN = stringPreferencesKey("queue_swipe_down_action")
        val QUEUE_SWIPE_LEFT = stringPreferencesKey("queue_swipe_left_action")
        val QUEUE_SWIPE_RIGHT = stringPreferencesKey("queue_swipe_right_action")
        val SHUFFLE_TAP_ACTION = stringPreferencesKey("shuffle_tap_action")
        val QUEUE_TAP_ACTION = stringPreferencesKey("queue_tap_action")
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
        val STARTUP_PAGE_MODE = stringPreferencesKey("startup_page_mode")
        val START_PLACE = stringPreferencesKey("start_place")
        val LAST_NAV_TAB = stringPreferencesKey("last_nav_tab")
        val LAST_SETTINGS_CATEGORY = stringPreferencesKey("last_settings_category")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val ANIMATION_SPEED = floatPreferencesKey("animation_speed")
        val HIDE_STATUS_BAR = booleanPreferencesKey("hide_status_bar")
        val LIBRARY_SCROLL_MODE = stringPreferencesKey("library_scroll_mode")
        val AUTO_PLAY_ON_LIBRARY_SELECT = booleanPreferencesKey("auto_play_on_library_select")
        val FIRST_TAP_INSTA_PLAY = booleanPreferencesKey("first_tap_insta_play")
        val PLAYER_UI_STYLE = stringPreferencesKey("player_ui_style")
        val MINIPLAYER_TRANSITION_STYLE = stringPreferencesKey("miniplayer_transition_style")
        val MINIPLAYER_MANUAL_TOGGLE_ENABLED = booleanPreferencesKey("miniplayer_manual_toggle_enabled")
        val PERFORMANCE_TELEMETRY_ENABLED = booleanPreferencesKey("performance_telemetry_enabled")
        val RESCAN_INTERVAL_VALUE = intPreferencesKey("rescan_interval_value")
        val RESCAN_INTERVAL_UNIT = stringPreferencesKey("rescan_interval_unit")
        val SMART_TRANSITIONS = booleanPreferencesKey("smart_transitions")
        val SMART_DJ_VOICE = booleanPreferencesKey("smart_dj_voice")
        val MERGE_LISTENING_STATS = booleanPreferencesKey("merge_listening_stats")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val ARC_CONFIG_JSON = stringPreferencesKey("arc_config_json")
        val CARD_DECK_CONFIG_JSON = stringPreferencesKey("card_deck_config_json")
        val CLUSTER_CONFIG_JSON = stringPreferencesKey("cluster_config_json")
        val DOOR_FLIP_CONFIG_JSON = stringPreferencesKey("door_flip_config_json")
        val WALL_3D_CONFIG_JSON = stringPreferencesKey("wall_3d_config_json")
        val COVER_FLOW_CONFIG_JSON = stringPreferencesKey("cover_flow_config_json")
        val DEFAULT_PLAYER_CONFIG_JSON = stringPreferencesKey("default_player_config_json")
        val COVERFLOW_PLAYER_CONFIG_JSON = stringPreferencesKey("coverflow_player_config_json")
        val CASSETTE_PLAYER_CONFIG_JSON = stringPreferencesKey("cassette_player_config_json")
        val VINYL_PLAYER_CONFIG_JSON = stringPreferencesKey("vinyl_player_config_json")
        val CD_PLAYER_CONFIG_JSON = stringPreferencesKey("cd_player_config_json")
        val CD_TRAY_PLAYER_CONFIG_JSON = stringPreferencesKey("cd_tray_player_config_json")
        val UI_SOUNDS_ENABLED = booleanPreferencesKey("ui_sounds_enabled")
        val INTERFACE_SOUNDS_ENABLED = booleanPreferencesKey("interface_sounds_enabled")
        val LIBRARY_UI_SOUNDS_ENABLED = booleanPreferencesKey("library_ui_sounds_enabled")
        val LIBRARY_UI_SOUND_CHANNEL = stringPreferencesKey("library_ui_sound_channel")
        val PLAYER_UI_SOUNDS_ENABLED = booleanPreferencesKey("player_ui_sounds_enabled")
        val PLAYER_UI_SOUND_CHANNEL = stringPreferencesKey("player_ui_sound_channel")
        val UI_SOUND_PRESET = stringPreferencesKey("ui_sound_preset")
        val UI_SOUND_VOLUME = floatPreferencesKey("ui_sound_volume")
        val MUTE_UI_SOUNDS_WHILE_PLAYING = booleanPreferencesKey("mute_ui_sounds_while_playing")
        val CUSTOM_UI_SOUND_NAME = stringPreferencesKey("custom_ui_sound_name")
        val SHOW_BOTTOM_LYRICS_CAPTION = booleanPreferencesKey("show_bottom_lyrics_caption")
        val LYRICS_CANVAS_BACKDROP = booleanPreferencesKey("lyrics_canvas_backdrop")
        val ONLINE_LYRICS_ENABLED = booleanPreferencesKey("online_lyrics_enabled")
        val TRANSLATE_LYRICS = booleanPreferencesKey("translate_lyrics")
        val LYRIC_LANGUAGE = stringPreferencesKey("lyric_language")
        val AUTO_ROMANIZE_LYRICS = booleanPreferencesKey("auto_romanize_lyrics")
        val LYRICS_ANIMATION_STYLE = stringPreferencesKey("lyrics_animation_style")
        val LYRICS_FONT_SCALE = floatPreferencesKey("lyrics_font_scale")
        val LYRICS_CENTER_ALIGNED = booleanPreferencesKey("lyrics_center_aligned")
        val CUSTOM_LRC_URIS_JSON = stringPreferencesKey("custom_lrc_uris_json")
        val AUTO_SWITCH_EQ_BY_DEVICE = booleanPreferencesKey("auto_switch_eq_by_device")
        val DEVICE_EQ_BINDINGS_JSON = stringPreferencesKey("device_eq_bindings_json")
        val TIER_A_BIT_PERFECT_ENABLED = booleanPreferencesKey("tier_a_bit_perfect_enabled")
        val TIER_B_USB_EXCLUSIVE_ENABLED = booleanPreferencesKey("tier_b_usb_exclusive_enabled")
        val USB_AUTO_OPEN = booleanPreferencesKey("usb_auto_open")
        val USB_PROMPT = stringPreferencesKey("usb_prompt")
        val USB_ASK_OPEN = booleanPreferencesKey("usb_ask_open")
        val USB_RELEASE = stringPreferencesKey("usb_release")
        val USB_DELAY = intPreferencesKey("usb_release_delay")
        val DSD_OUTPUT_MODE = stringPreferencesKey("dsd_output_mode")
        val GRAPHIC_EQ_ENABLED = booleanPreferencesKey("graphic_eq_enabled")
        val GRAPHIC_EQ_BANDS_JSON = stringPreferencesKey("graphic_eq_bands_json")
        val TONE_ENABLED = booleanPreferencesKey("tone_enabled")
        val BASS_DB = floatPreferencesKey("bass_db")
        val TREBLE_DB = floatPreferencesKey("treble_db")
        val CHANNEL_BALANCE = floatPreferencesKey("channel_balance")
        val PURE_MODE = booleanPreferencesKey("pure_mode")
        val CROSSFEED = stringPreferencesKey("crossfeed")
        val IMPULSE_ENABLED = booleanPreferencesKey("impulse_enabled")
        val IMPULSE_NAME = stringPreferencesKey("impulse_name")
        val TRANSLATION_ON_TOP = booleanPreferencesKey("translation_on_top")
        val DOWNLOAD_FOLDERS = booleanPreferencesKey("download_folders")
        val PREFER_CD_QUALITY = booleanPreferencesKey("prefer_cd_quality")
        val DITHER_MODE = stringPreferencesKey("dither_mode")
        val VERIFICATION_CHECKLIST_JSON = stringPreferencesKey("verification_checklist_json")
        val HOME_FEED_MODE = stringPreferencesKey("home_feed_mode")
        val LOCAL_RECENTLY_ADDED_LIMIT = intPreferencesKey("local_recently_added_limit")
        val STREAMING_RECENTLY_ADDED_LIMIT = intPreferencesKey("streaming_recently_added_limit")
        val BATTERY_BAR_INDICATOR_ENABLED = booleanPreferencesKey("battery_bar_indicator_enabled")
        val LIKED_TRACK_IDS_JSON = stringPreferencesKey("liked_track_ids_json")
        val ONLINE_METADATA_AND_ART_ENABLED = booleanPreferencesKey("online_metadata_and_art_enabled")
        val LYRICS_SAVE_DESTINATION = stringPreferencesKey("lyrics_save_destination")
        val LYRICS_PROVIDERS_JSON = stringPreferencesKey("lyrics_providers_json")
        val SPOTIFY_CANVAS_ENABLED = booleanPreferencesKey("spotify_canvas_enabled")
        val SPOTIFY_CANVAS_MATCH_ALL_TRACKS = booleanPreferencesKey("spotify_canvas_match_all_tracks")
        val SPOTIFY_CANVAS_OPACITY = floatPreferencesKey("spotify_canvas_opacity")
        val SPOTIFY_AUTO_SYNC_PLAYLISTS = booleanPreferencesKey("spotify_auto_sync_playlists")
        val LYRICS_WINDOW_STYLE = stringPreferencesKey("lyrics_window_style")
        val LYRICS_BEHAVIOR_JSON = stringPreferencesKey("lyrics_behavior_json")
        val LYRICS_OFFSET_MS = intPreferencesKey("lyrics_offset_ms")
        val ADDON_SOURCES_JSON = stringPreferencesKey("addon_sources_json")
        val ALLOW_LOCAL_HTTP_FOR_MODULES = booleanPreferencesKey("allow_local_http_for_modules")
        val SCROBBLE_CONFIG_JSON = stringPreferencesKey("scrobble_config_json")
        val DISCORD_PRESENCE_CONFIG_JSON = stringPreferencesKey("discord_presence_config_json")
        val DITHER_SETTINGS_JSON = stringPreferencesKey("dither_settings_json")
        val TUNING_432_JSON = stringPreferencesKey("tuning_432_json")
        val TUBE_AMP_JSON = stringPreferencesKey("tube_amp_json")
        val APP_THEME_STYLE = stringPreferencesKey("app_theme_style")
        val PLAYER_DOCK_ACTIONS_JSON = stringPreferencesKey("player_dock_actions_json")
        val PLAYER_DOCK_BUTTON_SCALE = floatPreferencesKey("player_dock_button_scale")
        val QUEUE_AUTO_CONTINUE_ENABLED = booleanPreferencesKey("queue_auto_continue_enabled")
        val RECENT_SEARCHES_JSON = stringPreferencesKey("recent_searches_json")
        val YOUTUBE_MUSIC_AUTO_SYNC_PLAYLISTS = booleanPreferencesKey("youtube_music_auto_sync_playlists")
        val SHOW_AUDIO_CODEC_BADGE = booleanPreferencesKey("show_audio_codec_badge")
        val STORAGE_VISIBILITY_MODE = stringPreferencesKey("storage_visibility_mode")
        val CUSTOM_DOWNLOAD_FOLDER_URI = stringPreferencesKey("custom_download_folder_uri")
        val CUSTOM_CACHE_FOLDER_URI = stringPreferencesKey("custom_cache_folder_uri")
        val DOWNLOAD_INCLUDE_ART = booleanPreferencesKey("download_include_art")
        val DOWNLOAD_INCLUDE_METADATA = booleanPreferencesKey("download_include_metadata")
        val DOWNLOAD_INCLUDE_LYRICS = booleanPreferencesKey("download_include_lyrics")
        val R2R_DAC_JSON = stringPreferencesKey("r2r_dac_json")
        val XMB_COLOR_THEME = stringPreferencesKey("xmb_color_theme")
        val XMB_GRADIENT_VARIANT = stringPreferencesKey("xmb_gradient_variant")
        val APP_UI_SHELL = stringPreferencesKey("app_ui_shell")
        val LIBRARY_SORT_BY = stringPreferencesKey("library_sort_by")
        val CANVAS_ON_NOW_PLAYING_POSTER = booleanPreferencesKey("canvas_on_now_playing_poster")
        val CANVAS_ON_HOME_HERO = booleanPreferencesKey("canvas_on_home_hero")
        val TRACK_ARTWORK_VIDEO_ENABLED = booleanPreferencesKey("track_artwork_video_enabled")
        val ARTWORK_VIDEO_ON_MOBILE_DATA = booleanPreferencesKey("artwork_video_on_mobile_data")
        val ARTWORK_VIDEO_ON_METERED_WIFI = booleanPreferencesKey("artwork_video_on_metered_wifi")
        val PLAY_ALONGSIDE_OTHER_APPS = booleanPreferencesKey("play_alongside_other_apps")
        val SEEKBAR_FOLLOW_PLAYHEAD = booleanPreferencesKey("seekbar_follow_playhead")
        val STREAM_QUALITY_WIFI = stringPreferencesKey("stream_quality_wifi")
        val STREAM_QUALITY_CELLULAR = stringPreferencesKey("stream_quality_cellular")
        val DAZU_VISUALIZER_CONFIG_JSON = stringPreferencesKey("dazu_visualizer_config_json")
        val DAZHU_VISUALIZER_CONFIG_JSON = stringPreferencesKey("dazhu_visualizer_config_json")
        val GAPLESS_PLAYBACK_ENABLED = booleanPreferencesKey("gapless_playback_enabled")
        val REPLAY_GAIN_MODE = stringPreferencesKey("replay_gain_mode")
        val REPLAY_GAIN_PREAMP_DB = floatPreferencesKey("replay_gain_preamp_db")
        val REPLAY_GAIN_FALLBACK_DB = floatPreferencesKey("replay_gain_fallback_db")
        val REPLAY_GAIN_PREVENT_CLIPPING = booleanPreferencesKey("replay_gain_prevent_clipping")
        val SPOTIFY_UNOFFICIAL_ENABLED = booleanPreferencesKey("spotify_unofficial_enabled")
        val WEB_MODULES_ENABLED = booleanPreferencesKey("web_modules_enabled")
        val SUBSONIC_SERVERS_JSON = stringPreferencesKey("subsonic_servers_json")
        val JELLYFIN_SERVERS_JSON = stringPreferencesKey("jellyfin_servers_json")
        val NETWORK_SHARES_JSON = stringPreferencesKey("network_shares_json")
        val APPLE_MUSIC_PLAYER_CONFIG_JSON = stringPreferencesKey("apple_music_player_config_json")
        val PLAYER_ELEMENT_COLOR_STYLE = stringPreferencesKey("player_element_color_style")
        val PLAYER_BACKGROUND_STYLE = stringPreferencesKey("player_background_style")
        val PLAYER_BACKDROP_STYLE = stringPreferencesKey("player_backdrop_style")
        val MINI_LYRICS_STYLE = stringPreferencesKey("mini_lyrics_style")
        val SWAP_ROMANIZATION_AS_MAIN = booleanPreferencesKey("swap_romanization_as_main")
        val DISPLAY_REFRESH_RATE_TARGET = stringPreferencesKey("display_refresh_rate_target")
        val PLAYLIST_COVER_OVERRIDES_JSON = stringPreferencesKey("playlist_cover_overrides_json")
        val DETAIL_SORT_OPTION = stringPreferencesKey("detail_sort_option")
        val LIBRARY_SOURCE_FILTER = stringPreferencesKey("library_source_filter")
        val ACTIVE_THEME_PACK_NAME = stringPreferencesKey("active_theme_pack_name")
        val PREVIOUS_THEME_SNAPSHOT_JSON = stringPreferencesKey("previous_theme_snapshot_json")
        val WIDDIT_DISPLAY_NAME = stringPreferencesKey("widdit_display_name")
        val DEEP_PERFORMANCE_MODE = booleanPreferencesKey("deep_performance_mode")
        val LOCKSCREEN_PLAYER = booleanPreferencesKey("lockscreen_player")
        val FINISH = stringPreferencesKey("surface_finish")
        val WOOD_SPECIES = stringPreferencesKey("wood_species")
        val WOOD_GRAIN = stringPreferencesKey("wood_grain")
        val WOOD_TINT = stringPreferencesKey("wood_tint")
        val LIQUID_GLASS_ENABLED = booleanPreferencesKey("liquid_glass_enabled")
        val GLASS_TRANSPARENCY = floatPreferencesKey("glass_transparency")
        val CARD_TRANSPARENCY = floatPreferencesKey("card_transparency")
        val SEAMLESS_QUALITY_UPGRADE_ENABLED = booleanPreferencesKey("seamless_quality_upgrade_enabled")
        val DIRECT_SOURCE_STREAM_ENABLED = booleanPreferencesKey("direct_source_stream_enabled")
        val SMART_LYRIC_SYNC_ENABLED = booleanPreferencesKey("smart_lyric_sync_enabled")
        val SMART_LYRIC_ENABLED_MODELS_JSON = stringPreferencesKey("smart_lyric_enabled_models_json")
        val GITHUB_UPDATER_REPO_SLUG = stringPreferencesKey("github_updater_repo_slug")
        val UPDATER_NEVER_REMIND_VERSION = stringPreferencesKey("updater_never_remind_version")
        val UPDATER_SNOOZED_UNTIL_MS = longPreferencesKey("updater_snoozed_until_ms")
    }

    internal suspend fun backupPreferences(eq: Boolean) =
        Keys.snapshot(context.dazzitDataStore.data.first(), eq)

    internal suspend fun restorePreferences(values: Map<String, BackupPreference>, eq: Boolean): Boolean {
        var restored = false
        val saved = context.dazzitDataStore.edit { prefs ->
            restored = Keys.restore(prefs, values, eq)
        }
        if (!eq && Keys.STARTUP_PAGE_MODE.name in values) {
            check(bootPrefs.edit().putString(Keys.STARTUP_PAGE_MODE.name, saved[Keys.STARTUP_PAGE_MODE]).commit())
        }
        return restored
    }

    private val serverSecrets = ServerSecrets(context)

    /** Only the old file is excluded from Android backup. Never copy plain sign-ins into its successor. */
    internal class LegacySettings(
        context: Context,
        private val secrets: ServerSecrets = ServerSecrets(context),
    ) : DataMigration<Preferences> {
        private val legacy = context.preferencesDataStoreFile("dazzit_settings")
        private var retry = false

        override suspend fun shouldMigrate(currentData: Preferences) = legacy.isFile

        override suspend fun migrate(currentData: Preferences): Preferences {
            val old = try {
                legacy.source().buffer().use { PreferencesSerializer.readFrom(it) }
            } catch (_: androidx.datastore.core.CorruptionException) {
                return currentData
            }
            val prefs = (if (currentData.asMap().isEmpty()) old else currentData).toMutablePreferences()
            retry = false
            for (key in listOf(Keys.SUBSONIC_SERVERS_JSON, Keys.JELLYFIN_SERVERS_JSON, Keys.NETWORK_SHARES_JSON)) {
                if (key in currentData) continue
                val saved = old[key] ?: continue
                if (!ServerSecrets.mustMove(saved)) {
                    prefs[key] = saved
                    continue
                }
                try {
                    prefs[key] = secrets.put(key.name, saved)
                } catch (_: Exception) {
                    // Keep other settings usable and retry this key on the next launch.
                    prefs.remove(key)
                    retry = true
                }
            }
            return prefs.toPreferences()
        }

        override suspend fun cleanUp() {
            if (!retry) legacy.delete()
        }
    }

    private suspend fun saveServers(key: Preferences.Key<String>, json: String) {
        context.dazzitDataStore.edit { prefs -> prefs[key] = serverSecrets.put(key.name, json) }
    }

    val settingsFlow: Flow<UserSettings> = context.dazzitDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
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
        val queueSwipeUpAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_UP] }
            ?: QueueSwipeAction.UNASSIGNED
        val queueSwipeDownAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_DOWN] }
            ?: QueueSwipeAction.UNASSIGNED
        val queueSwipeLeftAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_LEFT] }
            ?: QueueSwipeAction.UNASSIGNED
        val queueSwipeRightAction = QueueSwipeAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_SWIPE_RIGHT] }
            ?: QueueSwipeAction.UNASSIGNED
        val shuffleTapAction = TransportTapAction.entries.firstOrNull { it.name == prefs[Keys.SHUFFLE_TAP_ACTION] }
            ?: TransportTapAction.DEFAULT
        val queueTapAction = TransportTapAction.entries.firstOrNull { it.name == prefs[Keys.QUEUE_TAP_ACTION] }
            ?: TransportTapAction.DEFAULT
        UserSettings(
            libraryTheme = libraryTheme,
            defaultLibraryStyle = defaultLibraryStyle,
            seekbarStyle = seekbarStyle,
            playSwipeUpAction = playSwipeUpAction,
            playSwipeDownAction = playSwipeDownAction,
            modeSwipeLeftAction = modeSwipeLeftAction,
            modeSwipeRightAction = modeSwipeRightAction,
            queueSwipeUpAction = queueSwipeUpAction,
            queueSwipeDownAction = queueSwipeDownAction,
            queueSwipeLeftAction = queueSwipeLeftAction,
            queueSwipeRightAction = queueSwipeRightAction,
            shuffleTapAction = shuffleTapAction,
            queueTapAction = queueTapAction,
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
            startupPageMode = StartupPageMode.fromStoredName(prefs[Keys.STARTUP_PAGE_MODE]),
            startPlace = StartPlace.decode(prefs[Keys.START_PLACE]),
            lastNavTab = prefs[Keys.LAST_NAV_TAB] ?: "HOME",
            lastSettingsCategory = SettingsCategory.fromStoredName(prefs[Keys.LAST_SETTINGS_CATEGORY]),
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            animationSpeed = (prefs[Keys.ANIMATION_SPEED] ?: 1.0f).coerceIn(0.4f, 2.0f),
            hideStatusBar = prefs[Keys.HIDE_STATUS_BAR] ?: false,
            libraryScrollMode = LibraryScrollMode.fromStoredName(prefs[Keys.LIBRARY_SCROLL_MODE]),
            autoPlayOnLibrarySelect = prefs[Keys.AUTO_PLAY_ON_LIBRARY_SELECT] ?: false,
            firstTapInstaPlay = prefs[Keys.FIRST_TAP_INSTA_PLAY] ?: false,
            playerUiStyle = PlayerUiStyle.fromStoredName(prefs[Keys.PLAYER_UI_STYLE]),
            performanceTelemetryEnabled = prefs[Keys.PERFORMANCE_TELEMETRY_ENABLED] ?: false,
            rescanIntervalValue = (prefs[Keys.RESCAN_INTERVAL_VALUE] ?: 1).coerceIn(0, 365),
            rescanIntervalUnit = RescanIntervalUnit.fromStoredName(prefs[Keys.RESCAN_INTERVAL_UNIT]),
            smartTransitions = prefs[Keys.SMART_TRANSITIONS] ?: true,
            smartDjVoice = prefs[Keys.SMART_DJ_VOICE] ?: true,
            mergeListeningStats = prefs[Keys.MERGE_LISTENING_STATS] ?: true,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            arcConfig = decodeOrDefault(prefs[Keys.ARC_CONFIG_JSON]) { ArcLibraryConfig() }.clamped(),
            cardDeckConfig = decodeOrDefault(prefs[Keys.CARD_DECK_CONFIG_JSON]) { CardDeckConfig() }.clamped(),
            clusterConfig = decodeOrDefault(prefs[Keys.CLUSTER_CONFIG_JSON]) { ClusterConfig() }.clamped(),
            doorFlipConfig = decodeOrDefault(prefs[Keys.DOOR_FLIP_CONFIG_JSON]) { DoorFlipConfig() }.clamped(),
            wall3DConfig = decodeOrDefault(prefs[Keys.WALL_3D_CONFIG_JSON]) { Wall3DConfig() }.clamped(),
            coverFlowConfig = decodeOrDefault(prefs[Keys.COVER_FLOW_CONFIG_JSON]) { CoverFlowConfig() }.clamped(),
            defaultPlayerConfig = decodeOrDefault(prefs[Keys.DEFAULT_PLAYER_CONFIG_JSON]) { DefaultPlayerConfig() }.clamped(),
            coverFlowPlayerConfig = decodeOrDefault(prefs[Keys.COVERFLOW_PLAYER_CONFIG_JSON]) { CoverFlowPlayerConfig() }.clamped(),
            cassettePlayerConfig = decodeOrDefault(prefs[Keys.CASSETTE_PLAYER_CONFIG_JSON]) { CassettePlayerConfig() }.clamped(),
            vinylPlayerConfig = decodeOrDefault(prefs[Keys.VINYL_PLAYER_CONFIG_JSON]) { VinylPlayerConfig() }
                .clamped()
                .let { cfg ->
                    if (prefs[Keys.PLAYER_UI_STYLE] == "VINYL_EDGE") {
                        cfg.copy(deckVariation = VinylDeckVariation.EDGE_ZOOMED)
                    } else {
                        cfg
                    }
                },
            cdPlayerConfig = decodeOrDefault(prefs[Keys.CD_PLAYER_CONFIG_JSON]) { CdPlayerConfig() }.clamped(),
            cdTrayPlayerConfig = decodeOrDefault(prefs[Keys.CD_TRAY_PLAYER_CONFIG_JSON]) { CdTrayPlayerConfig() }.clamped(),
            dazuVisualizerConfig = decodeOrDefault(prefs[Keys.DAZU_VISUALIZER_CONFIG_JSON]) { DazuVisualizerConfig() }.clamped(),
            dazhuVisualizerConfig = decodeOrDefault(prefs[Keys.DAZHU_VISUALIZER_CONFIG_JSON]) { DazhuVisualizerConfig() }.clamped(),
            miniplayerTransitionStyle = MiniplayerTransitionStyle.fromStoredName(prefs[Keys.MINIPLAYER_TRANSITION_STYLE]),
            miniplayerManualToggleEnabled = prefs[Keys.MINIPLAYER_MANUAL_TOGGLE_ENABLED] ?: false,
            uiSoundsEnabled = prefs[Keys.LIBRARY_UI_SOUNDS_ENABLED] ?: prefs[Keys.UI_SOUNDS_ENABLED] ?: true,
            interfaceSoundsEnabled = prefs[Keys.INTERFACE_SOUNDS_ENABLED] ?: false,
            libraryUiSoundsEnabled = prefs[Keys.LIBRARY_UI_SOUNDS_ENABLED] ?: prefs[Keys.UI_SOUNDS_ENABLED] ?: true,
            libraryUiSoundChannel = UiSoundOutputChannel.fromLibraryStoredName(prefs[Keys.LIBRARY_UI_SOUND_CHANNEL]),
            playerUiSoundsEnabled = prefs[Keys.PLAYER_UI_SOUNDS_ENABLED] ?: true,
            playerUiSoundChannel = UiSoundOutputChannel.fromStoredName(prefs[Keys.PLAYER_UI_SOUND_CHANNEL]),
            uiSoundPreset = UiSoundPreset.fromStoredName(prefs[Keys.UI_SOUND_PRESET]),
            uiSoundVolume = (prefs[Keys.UI_SOUND_VOLUME] ?: 0.65f).coerceIn(0.05f, 1.0f),
            muteUiSoundsWhilePlaying = prefs[Keys.MUTE_UI_SOUNDS_WHILE_PLAYING] ?: false,
            customUiSoundName = prefs[Keys.CUSTOM_UI_SOUND_NAME],
            showBottomLyricsCaption = prefs[Keys.SHOW_BOTTOM_LYRICS_CAPTION] ?: true,
            lyricsCanvasBackdrop = prefs[Keys.LYRICS_CANVAS_BACKDROP] ?: true,
            onlineLyricsEnabled = prefs[Keys.ONLINE_LYRICS_ENABLED] ?: true,
            translateLyrics = prefs[Keys.TRANSLATE_LYRICS] ?: false,
            lyricLanguage = prefs[Keys.LYRIC_LANGUAGE] ?: "en",
            autoRomanizeLyrics = prefs[Keys.AUTO_ROMANIZE_LYRICS] ?: true,
            lyricsAnimationStyle = LyricsAnimationStyle.fromStoredName(prefs[Keys.LYRICS_ANIMATION_STYLE]),
            lyricsWindowStyle = LyricsWindowStyle.fromStoredName(prefs[Keys.LYRICS_WINDOW_STYLE]),
            lyricsBehavior = run {
                val rawJson = prefs[Keys.LYRICS_BEHAVIOR_JSON]
                val decoded = decodeOrDefault(rawJson) { LyricsBehaviorConfig() }
                if (rawJson?.contains("SINGLE_LINE_FOCUS") == true) {
                    decoded.copy(mode = LyricsBehaviorMode.LINE_SCROLL, singleLineOnly = true)
                } else {
                    decoded
                }
            },
            lyricsOffsetMs = (prefs[Keys.LYRICS_OFFSET_MS] ?: 0).coerceIn(-5_000, 5_000),
            lyricsFontScale = (prefs[Keys.LYRICS_FONT_SCALE] ?: 1.0f).coerceIn(0.80f, 1.50f),
            lyricsCenterAligned = prefs[Keys.LYRICS_CENTER_ALIGNED] ?: true,
            customLrcUris = decodeOrDefault(prefs[Keys.CUSTOM_LRC_URIS_JSON]) { emptyMap<String, String>() },
            autoSwitchEqByDevice = prefs[Keys.AUTO_SWITCH_EQ_BY_DEVICE] ?: false,
            deviceEqBindings = decodeOrDefault(prefs[Keys.DEVICE_EQ_BINDINGS_JSON]) { emptyMap<String, DeviceEqBinding>() },
            tierABitPerfectEnabled = prefs[Keys.TIER_A_BIT_PERFECT_ENABLED] ?: true,
            tierBUsbExclusiveEnabled = prefs[Keys.TIER_B_USB_EXCLUSIVE_ENABLED] ?: false,
            usbPolicy = UsbPolicy(
                autoOpen = prefs[Keys.USB_AUTO_OPEN] ?: false,
                prompt = UsbPrompt.stored(prefs[Keys.USB_PROMPT], prefs[Keys.USB_ASK_OPEN]),
                release = UsbRelease.entries.find { it.name == prefs[Keys.USB_RELEASE] } ?: UsbRelease.PAUSE,
                delaySeconds = (prefs[Keys.USB_DELAY] ?: 0).coerceIn(0, 120),
            ),
            dsdOutputMode = DsdOutputMode.fromStoredName(prefs[Keys.DSD_OUTPUT_MODE]),
            graphicEqEnabled = prefs[Keys.GRAPHIC_EQ_ENABLED] ?: false,
            graphicEqBandsDb = decodeOrDefault(prefs[Keys.GRAPHIC_EQ_BANDS_JSON]) { DspToneAndGraphicState.DEFAULT_GRAPHIC_GAINS }
                .let { list ->
                    DspToneAndGraphicState.sanitize(list)
                },
            toneEnabled = prefs[Keys.TONE_ENABLED] ?: false,
            bassDb = (prefs[Keys.BASS_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            trebleDb = (prefs[Keys.TREBLE_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            channelBalance = (prefs[Keys.CHANNEL_BALANCE] ?: 0.0f).coerceIn(-1.0f, 1.0f),
            pureMode = prefs[Keys.PURE_MODE] ?: false,
            crossfeed = app.dazzit.player.core.dsp.CrossfeedLevel.fromStoredName(prefs[Keys.CROSSFEED]),
            impulseEnabled = prefs[Keys.IMPULSE_ENABLED] ?: false,
            impulseName = prefs[Keys.IMPULSE_NAME].orEmpty(),
            translationOnTop = prefs[Keys.TRANSLATION_ON_TOP] ?: false,
            downloadFolders = prefs[Keys.DOWNLOAD_FOLDERS] ?: false,
            preferCdQuality = prefs[Keys.PREFER_CD_QUALITY] ?: false,
            ditherSettings = run {
                val rawJson = prefs[Keys.DITHER_SETTINGS_JSON]
                if (!rawJson.isNullOrBlank()) {
                    decodeOrDefault(rawJson) { DitherSettings() }
                } else {
                    val legacyRaw = prefs[Keys.DITHER_MODE]
                    if (legacyRaw != null) {
                        DitherSettings.fromLegacyMode(DitherMode.fromStoredName(legacyRaw))
                    } else {
                        DitherSettings()
                    }
                }
            },
            ditherMode = run {
                val rawJson = prefs[Keys.DITHER_SETTINGS_JSON]
                if (!rawJson.isNullOrBlank()) {
                    decodeOrDefault(rawJson) { DitherSettings() }.toLegacyMode()
                } else {
                    DitherMode.fromStoredName(prefs[Keys.DITHER_MODE])
                }
            },
            tuning432 = decodeOrDefault(prefs[Keys.TUNING_432_JSON]) { Tuning432Settings() }.clamped(),
            tubeAmp = decodeOrDefault(prefs[Keys.TUBE_AMP_JSON]) { TubeAmpSettings() }.clamped(),
            r2rDac = decodeOrDefault(prefs[Keys.R2R_DAC_JSON]) { app.dazzit.player.core.dsp.R2rDacSettings() }.clamped(),
            appThemeStyle = AppThemeStyle.fromStoredName(prefs[Keys.APP_THEME_STYLE]),
            xmbColorTheme = app.dazzit.player.ui.theme.XmbColorTheme.fromStoredName(prefs[Keys.XMB_COLOR_THEME]),
            xmbGradientVariant = app.dazzit.player.ui.theme.XmbGradientVariant.fromStoredName(prefs[Keys.XMB_GRADIENT_VARIANT]),
            appUiShell = app.dazzit.player.ui.components.AppUiShell.fromStoredName(prefs[Keys.APP_UI_SHELL]),
            librarySortBy = LibrarySortBy.fromStoredName(prefs[Keys.LIBRARY_SORT_BY]),
            verificationChecklist = decodeOrDefault(prefs[Keys.VERIFICATION_CHECKLIST_JSON]) {
                emptyMap<String, String>()
            },
            homeFeedMode = HomeFeedMode.fromStoredName(prefs[Keys.HOME_FEED_MODE]),
            localRecentlyAddedLimit = (prefs[Keys.LOCAL_RECENTLY_ADDED_LIMIT] ?: 50).coerceIn(10, 500),
            streamingRecentlyAddedLimit = (prefs[Keys.STREAMING_RECENTLY_ADDED_LIMIT] ?: 50).coerceIn(10, 500),
            batteryBarIndicatorEnabled = prefs[Keys.BATTERY_BAR_INDICATOR_ENABLED] ?: true,
            likedTrackIds = decodeOrDefault(prefs[Keys.LIKED_TRACK_IDS_JSON]) { emptyList<String>() }.toSet(),
            onlineMetadataAndArtEnabled = prefs[Keys.ONLINE_METADATA_AND_ART_ENABLED] ?: true,
            lyricsSaveDestination = LyricsSaveDestination.fromStoredName(prefs[Keys.LYRICS_SAVE_DESTINATION]),
            lyricsProviders = decodeOrDefault(prefs[Keys.LYRICS_PROVIDERS_JSON]) { LyricsProvidersConfig() }.normalized(),
            addonSources = decodeOrDefault(prefs[Keys.ADDON_SOURCES_JSON]) { AddonSourcesConfig() }.normalized(),
            allowLocalHttpForModules = prefs[Keys.ALLOW_LOCAL_HTTP_FOR_MODULES] ?: false,
            scrobbleConfig = decodeOrDefault(prefs[Keys.SCROBBLE_CONFIG_JSON]) { ScrobbleConfig() }.clamped(),
            discordPresenceConfig = decodeOrDefault(prefs[Keys.DISCORD_PRESENCE_CONFIG_JSON]) { DiscordPresenceConfig() },
            spotifyCanvasEnabled = prefs[Keys.SPOTIFY_CANVAS_ENABLED] ?: true,
            spotifyCanvasMatchAllTracks = prefs[Keys.SPOTIFY_CANVAS_MATCH_ALL_TRACKS] ?: true,
            spotifyCanvasOpacity = (prefs[Keys.SPOTIFY_CANVAS_OPACITY] ?: 0.45f).coerceIn(0.10f, 0.90f),
            canvasOnNowPlayingPoster = prefs[Keys.CANVAS_ON_NOW_PLAYING_POSTER] ?: false,
            canvasOnHomeHero = prefs[Keys.CANVAS_ON_HOME_HERO] ?: false,
            trackArtworkVideoEnabled = prefs[Keys.TRACK_ARTWORK_VIDEO_ENABLED] ?: false,
            artworkVideoOnMobileData = prefs[Keys.ARTWORK_VIDEO_ON_MOBILE_DATA] ?: false,
            artworkVideoOnMeteredWifi = prefs[Keys.ARTWORK_VIDEO_ON_METERED_WIFI] ?: false,
            playAlongsideOtherApps = prefs[Keys.PLAY_ALONGSIDE_OTHER_APPS] ?: false,
            seekbarFollowPlayhead = prefs[Keys.SEEKBAR_FOLLOW_PLAYHEAD] ?: true,
            streamQualityWifi = prefs[Keys.STREAM_QUALITY_WIFI]?.let { StreamQuality.fromStoredName(it) } ?: StreamQuality.HIGH,
            streamQualityCellular = prefs[Keys.STREAM_QUALITY_CELLULAR]?.let { StreamQuality.fromStoredName(it) } ?: StreamQuality.STANDARD,
            spotifyAutoSyncPlaylists = prefs[Keys.SPOTIFY_AUTO_SYNC_PLAYLISTS] ?: false,
            youtubeMusicAutoSyncPlaylists = prefs[Keys.YOUTUBE_MUSIC_AUTO_SYNC_PLAYLISTS] ?: false,
            showAudioCodecBadge = prefs[Keys.SHOW_AUDIO_CODEC_BADGE] ?: false,
            storageVisibilityMode = StorageVisibilityMode.fromStoredName(prefs[Keys.STORAGE_VISIBILITY_MODE]),
            customDownloadFolderUri = prefs[Keys.CUSTOM_DOWNLOAD_FOLDER_URI]?.takeIf { it.isNotBlank() },
            customCacheFolderUri = prefs[Keys.CUSTOM_CACHE_FOLDER_URI]?.takeIf { it.isNotBlank() },
            downloadIncludeArt = prefs[Keys.DOWNLOAD_INCLUDE_ART] ?: true,
            downloadIncludeMetadata = prefs[Keys.DOWNLOAD_INCLUDE_METADATA] ?: true,
            downloadIncludeLyrics = prefs[Keys.DOWNLOAD_INCLUDE_LYRICS] ?: true,
            playerDockActionIds = PlayerDockAction.normalizeDockIds(
                decodeOrDefault(prefs[Keys.PLAYER_DOCK_ACTIONS_JSON]) { PlayerDockAction.DEFAULT_IDS },
            ),
            playerDockButtonScale = (prefs[Keys.PLAYER_DOCK_BUTTON_SCALE] ?: 1.0f).coerceIn(0.75f, 1.40f),
            queueAutoContinueEnabled = prefs[Keys.QUEUE_AUTO_CONTINUE_ENABLED] ?: true,
            recentSearches = decodeOrDefault(prefs[Keys.RECENT_SEARCHES_JSON]) { emptyList<String>() }.take(12),
            gaplessPlaybackEnabled = prefs[Keys.GAPLESS_PLAYBACK_ENABLED] ?: true,
            replayGainMode = prefs[Keys.REPLAY_GAIN_MODE] ?: "OFF",
            replayGainPreampDb = (prefs[Keys.REPLAY_GAIN_PREAMP_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            replayGainFallbackDb = (prefs[Keys.REPLAY_GAIN_FALLBACK_DB] ?: 0.0f).coerceIn(-12.0f, 12.0f),
            replayGainPreventClipping = prefs[Keys.REPLAY_GAIN_PREVENT_CLIPPING] ?: true,
            spotifyUnofficialEnabled = prefs[Keys.SPOTIFY_UNOFFICIAL_ENABLED] ?: false,
            webModulesEnabled = prefs[Keys.WEB_MODULES_ENABLED] ?: false,
            subsonicServersJson = serverSecrets.read(Keys.SUBSONIC_SERVERS_JSON.name, prefs[Keys.SUBSONIC_SERVERS_JSON]),
            jellyfinServersJson = serverSecrets.read(Keys.JELLYFIN_SERVERS_JSON.name, prefs[Keys.JELLYFIN_SERVERS_JSON]),
            networkSharesJson = serverSecrets.read(Keys.NETWORK_SHARES_JSON.name, prefs[Keys.NETWORK_SHARES_JSON]),
            appleMusicPlayerConfig = decodeOrDefault(prefs[Keys.APPLE_MUSIC_PLAYER_CONFIG_JSON]) { AppleMusicPlayerConfig() }.clamped(),
            playerElementColorStyle = PlayerElementColorStyle.fromStoredName(prefs[Keys.PLAYER_ELEMENT_COLOR_STYLE]),
            playerBackgroundStyle = PlayerBackgroundStyle.fromStoredName(prefs[Keys.PLAYER_BACKGROUND_STYLE]),
            playerBackdropStyle = PlayerBackdropStyle.fromStoredName(prefs[Keys.PLAYER_BACKDROP_STYLE]),
            miniLyricsStyle = MiniLyricsStyle.fromStoredName(prefs[Keys.MINI_LYRICS_STYLE]),
            swapRomanizationAsMain = prefs[Keys.SWAP_ROMANIZATION_AS_MAIN] ?: true,
            displayRefreshRateTarget = DisplayRefreshRateTarget.fromStoredName(prefs[Keys.DISPLAY_REFRESH_RATE_TARGET]),
            playlistCoverOverrides = decodeOrDefault(prefs[Keys.PLAYLIST_COVER_OVERRIDES_JSON]) { emptyMap<String, String>() },
            detailSortOption = DetailSortOption.fromStoredName(prefs[Keys.DETAIL_SORT_OPTION]),
            librarySourceFilter = LibrarySourceFilter.fromStoredName(prefs[Keys.LIBRARY_SOURCE_FILTER]),
            activeThemePackName = prefs[Keys.ACTIVE_THEME_PACK_NAME]?.takeIf { it.isNotBlank() },
            previousThemeSnapshotJson = prefs[Keys.PREVIOUS_THEME_SNAPSHOT_JSON]?.takeIf { it.isNotBlank() },
            widditDisplayName = prefs[Keys.WIDDIT_DISPLAY_NAME]?.trim()?.take(32).orEmpty(),
            deepPerformanceMode = prefs[Keys.DEEP_PERFORMANCE_MODE] ?: false,
            lockscreenPlayer = prefs[Keys.LOCKSCREEN_PLAYER] ?: false,
            surfaceFinish = SurfaceFinish.fromName(prefs[Keys.FINISH]),
            woodSpecies = WoodSpecies.fromName(prefs[Keys.WOOD_SPECIES]),
            woodGrain = WoodGrain.fromName(prefs[Keys.WOOD_GRAIN]),
            woodTint = WoodTint.fromName(prefs[Keys.WOOD_TINT]),
            liquidGlassEnabled = prefs[Keys.LIQUID_GLASS_ENABLED] ?: false,
            glassTransparency = (prefs[Keys.GLASS_TRANSPARENCY] ?: 0.7f).coerceIn(0.2f, 1.0f),
            cardTransparency = (prefs[Keys.CARD_TRANSPARENCY] ?: app.dazzit.player.ui.hig.DEFAULT_CARD_TRANSPARENCY)
                .coerceIn(0f, app.dazzit.player.ui.hig.MAX_CARD_TRANSPARENCY),
            seamlessQualityUpgradeEnabled = prefs[Keys.SEAMLESS_QUALITY_UPGRADE_ENABLED] ?: false,
            directSourceStreamEnabled = prefs[Keys.DIRECT_SOURCE_STREAM_ENABLED] ?: false,
            smartLyricSyncEnabled = prefs[Keys.SMART_LYRIC_SYNC_ENABLED] ?: false,
            smartLyricEnabledModels = decodeOrDefault(prefs[Keys.SMART_LYRIC_ENABLED_MODELS_JSON]) { emptyList<String>() }.toSet(),
            githubUpdaterRepoSlug = prefs[Keys.GITHUB_UPDATER_REPO_SLUG]?.trim()?.takeIf { it.isNotBlank() } ?: "androidoreo8/Dazz-It-",
            updaterNeverRemindVersion = prefs[Keys.UPDATER_NEVER_REMIND_VERSION].orEmpty().trim(),
            updaterSnoozedUntilMs = prefs[Keys.UPDATER_SNOOZED_UNTIL_MS] ?: 0L,
        )
    }.flowOn(Dispatchers.Default)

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

    suspend fun setQueueSwipeUpAction(action: QueueSwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.QUEUE_SWIPE_UP] = action.name }
    }

    suspend fun setQueueSwipeDownAction(action: QueueSwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.QUEUE_SWIPE_DOWN] = action.name }
    }

    suspend fun setQueueSwipeLeftAction(action: QueueSwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.QUEUE_SWIPE_LEFT] = action.name }
    }

    suspend fun setQueueSwipeRightAction(action: QueueSwipeAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.QUEUE_SWIPE_RIGHT] = action.name }
    }

    suspend fun setShuffleTapAction(action: TransportTapAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SHUFFLE_TAP_ACTION] = action.name }
    }

    suspend fun setQueueTapAction(action: TransportTapAction) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.QUEUE_TAP_ACTION] = action.name }
    }

    suspend fun setWidditDisplayName(name: String) {
        val clean = name.trim().take(32)
        context.dazzitDataStore.edit { prefs -> prefs[Keys.WIDDIT_DISPLAY_NAME] = clean }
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

    private val bootPrefs: SharedPreferences by lazy {
        context.getSharedPreferences("dazzit_boot_nav", Context.MODE_PRIVATE)
    }

    fun readInitialBootTabName(): String {
        val mode = StartupPageMode.fromStoredName(bootPrefs.getString("startup_page_mode", null))
        return when (mode) {
            StartupPageMode.LAST_OPENED -> bootPrefs.getString("last_nav_tab", "HOME") ?: "HOME"
            StartupPageMode.HOME -> "HOME"
            StartupPageMode.LIBRARY, StartupPageMode.LIBRARY_PLACE -> "LIBRARY"
            StartupPageMode.SETTINGS -> "SETTINGS"
        }
    }

    fun recordStartupPageModeSync(mode: StartupPageMode) {
        bootPrefs.edit().putString("startup_page_mode", mode.name).apply()
    }

    fun recordLastNavTabSync(tabName: String) {
        bootPrefs.edit().putString("last_nav_tab", tabName).apply()
    }

    // Shared by successive player owners. A slow write cannot finish after its replacement.
    private object CheckpointWriter {
        val pending = Channel<() -> Unit>(Channel.CONFLATED)
        init {
            CoroutineScope(Dispatchers.IO).launch {
                for (write in pending) runCatching { write() }
                    .onFailure { android.util.Log.w("DazzIt", "Checkpoint save failed", it) }
            }
        }
    }

    fun savePlaybackCheckpoint(checkpoint: PersistedPlaybackCheckpoint?) {
        CheckpointWriter.pending.trySend { writePlaybackCheckpoint(checkpoint) }
    }

    private fun writePlaybackCheckpoint(checkpoint: PersistedPlaybackCheckpoint?) {
        val editor = bootPrefs.edit()
        if (checkpoint == null) {
            editor.remove("last_playback_checkpoint_json")
        } else {
            runCatching { ConfigJson.encodeToString(checkpoint) }.getOrNull()?.let { json ->
                editor.putString("last_playback_checkpoint_json", json)
            }
        }
        editor.apply()
    }

    fun readPlaybackCheckpointSync(): PersistedPlaybackCheckpoint? {
        val raw = bootPrefs.getString("last_playback_checkpoint_json", null) ?: return null
        return runCatching { ConfigJson.decodeFromString<PersistedPlaybackCheckpoint>(raw) }.getOrNull()
    }

    suspend fun setPlayerNavButtonTarget(target: PlayerNavButtonTarget) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_NAV_BUTTON_TARGET] = target.name }
    }

    suspend fun setStartupPageMode(mode: StartupPageMode) {
        recordStartupPageModeSync(mode)
        context.dazzitDataStore.edit { prefs -> prefs[Keys.STARTUP_PAGE_MODE] = mode.name }
    }

    suspend fun setStartPlace(place: StartPlace) {
        recordStartupPageModeSync(StartupPageMode.LIBRARY_PLACE)
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.STARTUP_PAGE_MODE] = StartupPageMode.LIBRARY_PLACE.name
            prefs[Keys.START_PLACE] = Json.encodeToString(place)
        }
    }

    suspend fun setLastNavTab(tabName: String) {
        recordLastNavTabSync(tabName)
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LAST_NAV_TAB] = tabName }
    }

    suspend fun setLastSettingsCategory(category: SettingsCategory) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LAST_SETTINGS_CATEGORY] = category.name }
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

    suspend fun setFirstTapInstaPlay(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.FIRST_TAP_INSTA_PLAY] = enabled }
    }

    suspend fun setPlayerUiStyle(style: PlayerUiStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_UI_STYLE] = style.name }
    }

    suspend fun setMiniplayerTransitionStyle(style: MiniplayerTransitionStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.MINIPLAYER_TRANSITION_STYLE] = style.name }
    }

    suspend fun setMiniplayerManualToggleEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.MINIPLAYER_MANUAL_TOGGLE_ENABLED] = enabled }
    }

    suspend fun setPerformanceTelemetryEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PERFORMANCE_TELEMETRY_ENABLED] = enabled }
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

    suspend fun setArcConfig(config: ArcLibraryConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.ARC_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCardDeckConfig(config: CardDeckConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.CARD_DECK_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setClusterConfig(config: ClusterConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.CLUSTER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setDoorFlipConfig(config: DoorFlipConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DOOR_FLIP_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setWall3DConfig(config: Wall3DConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.WALL_3D_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCoverFlowConfig(config: CoverFlowConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.COVER_FLOW_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetArcConfig() = setArcConfig(ArcLibraryConfig())
    suspend fun resetCardDeckConfig() = setCardDeckConfig(CardDeckConfig())
    suspend fun resetClusterConfig() = setClusterConfig(ClusterConfig())
    suspend fun resetDoorFlipConfig() = setDoorFlipConfig(DoorFlipConfig())
    suspend fun resetWall3DConfig() = setWall3DConfig(Wall3DConfig())
    suspend fun resetCoverFlowConfig() = setCoverFlowConfig(CoverFlowConfig())

    suspend fun setDefaultPlayerConfig(config: DefaultPlayerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DEFAULT_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCoverFlowPlayerConfig(config: CoverFlowPlayerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.COVERFLOW_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCassettePlayerConfig(config: CassettePlayerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.CASSETTE_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setVinylPlayerConfig(config: VinylPlayerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.VINYL_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCdPlayerConfig(config: CdPlayerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.CD_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setCdTrayPlayerConfig(config: CdTrayPlayerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.CD_TRAY_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetDefaultPlayerConfig() = setDefaultPlayerConfig(DefaultPlayerConfig())
    suspend fun resetCoverFlowPlayerConfig() = setCoverFlowPlayerConfig(CoverFlowPlayerConfig())
    suspend fun resetCassettePlayerConfig() = setCassettePlayerConfig(CassettePlayerConfig())
    suspend fun resetVinylPlayerConfig() = setVinylPlayerConfig(VinylPlayerConfig())
    suspend fun resetCdPlayerConfig() = setCdPlayerConfig(CdPlayerConfig())
    suspend fun resetCdTrayPlayerConfig() = setCdTrayPlayerConfig(CdTrayPlayerConfig())

    suspend fun setUiSoundsEnabled(enabled: Boolean) {
        setLibraryUiSoundsEnabled(enabled)
    }

    suspend fun setInterfaceSoundsEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { it[Keys.INTERFACE_SOUNDS_ENABLED] = enabled }
    }

    suspend fun setLibraryUiSoundsEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.LIBRARY_UI_SOUNDS_ENABLED] = enabled
            prefs[Keys.UI_SOUNDS_ENABLED] = enabled
        }
    }

    suspend fun setLibraryUiSoundChannel(channel: UiSoundOutputChannel) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LIBRARY_UI_SOUND_CHANNEL] = channel.name }
    }

    suspend fun setPlayerUiSoundsEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_UI_SOUNDS_ENABLED] = enabled }
    }

    suspend fun setPlayerUiSoundChannel(channel: UiSoundOutputChannel) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_UI_SOUND_CHANNEL] = channel.name }
    }

    suspend fun setUiSoundPreset(preset: UiSoundPreset) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.UI_SOUND_PRESET] = preset.name }
    }

    suspend fun setUiSoundVolume(volume: Float) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.UI_SOUND_VOLUME] = volume.coerceIn(0.05f, 1.0f) }
    }

    suspend fun setMuteUiSoundsWhilePlaying(muted: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.MUTE_UI_SOUNDS_WHILE_PLAYING] = muted }
    }

    suspend fun setCustomUiSoundName(name: String?) {
        context.dazzitDataStore.edit { prefs ->
            if (name.isNullOrBlank()) prefs.remove(Keys.CUSTOM_UI_SOUND_NAME)
            else prefs[Keys.CUSTOM_UI_SOUND_NAME] = name
        }
    }

    suspend fun setShowBottomLyricsCaption(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SHOW_BOTTOM_LYRICS_CAPTION] = enabled }
    }

    suspend fun setLyricsCanvasBackdrop(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LYRICS_CANVAS_BACKDROP] = enabled }
    }

    suspend fun setOnlineLyricsEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.ONLINE_LYRICS_ENABLED] = enabled }
    }

    suspend fun setLyricTranslation(enabled: Boolean, language: String) {
        context.dazzitDataStore.edit {
            it[Keys.TRANSLATE_LYRICS] = enabled
            it[Keys.LYRIC_LANGUAGE] = language
        }
    }

    suspend fun setAutoRomanizeLyrics(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.AUTO_ROMANIZE_LYRICS] = enabled }
    }

    suspend fun setLyricsAnimationStyle(style: LyricsAnimationStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LYRICS_ANIMATION_STYLE] = style.name }
    }

    suspend fun setLyricsFontScale(scale: Float) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LYRICS_FONT_SCALE] = scale.coerceIn(0.80f, 1.50f) }
    }

    suspend fun setLyricsCenterAligned(centered: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LYRICS_CENTER_ALIGNED] = centered }
    }

    suspend fun saveCustomLrcUri(trackId: String, uriString: String) {
        context.dazzitDataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.CUSTOM_LRC_URIS_JSON]) { emptyMap<String, String>() }.toMutableMap()
            current[trackId] = uriString
            prefs[Keys.CUSTOM_LRC_URIS_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun setAutoSwitchEqByDevice(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.AUTO_SWITCH_EQ_BY_DEVICE] = enabled }
    }

    suspend fun saveDeviceEqBinding(deviceTypeKey: String, binding: DeviceEqBinding) {
        context.dazzitDataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.DEVICE_EQ_BINDINGS_JSON]) { emptyMap<String, DeviceEqBinding>() }.toMutableMap()
            current[deviceTypeKey] = binding
            prefs[Keys.DEVICE_EQ_BINDINGS_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun removeDeviceEqBinding(deviceTypeKey: String) {
        context.dazzitDataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.DEVICE_EQ_BINDINGS_JSON]) { emptyMap<String, DeviceEqBinding>() }.toMutableMap()
            current.remove(deviceTypeKey)
            prefs[Keys.DEVICE_EQ_BINDINGS_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun setTierABitPerfectEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.TIER_A_BIT_PERFECT_ENABLED] = enabled }
    }

    suspend fun setTierBUsbExclusiveEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.TIER_B_USB_EXCLUSIVE_ENABLED] = enabled }
    }

    suspend fun setUsbPolicy(policy: UsbPolicy) {
        context.dazzitDataStore.edit {
            it[Keys.USB_AUTO_OPEN] = policy.autoOpen
            it[Keys.USB_PROMPT] = policy.prompt.name
            it[Keys.USB_RELEASE] = policy.release.name
            it[Keys.USB_DELAY] = policy.delaySeconds
        }
    }

    suspend fun setDsdOutputMode(mode: DsdOutputMode) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DSD_OUTPUT_MODE] = mode.name }
    }

    suspend fun setGraphicEqEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.GRAPHIC_EQ_ENABLED] = enabled }
    }

    suspend fun setGraphicEqBandsDb(bandsDb: List<Float>) {
        val clamped = DspToneAndGraphicState.sanitize(bandsDb)
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.GRAPHIC_EQ_BANDS_JSON] = ConfigJson.encodeToString(clamped)
        }
    }

    suspend fun setToneEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.TONE_ENABLED] = enabled }
    }

    suspend fun setBassDb(bassDb: Float) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.BASS_DB] = bassDb.coerceIn(-12.0f, 12.0f) }
    }

    suspend fun setTrebleDb(trebleDb: Float) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.TREBLE_DB] = trebleDb.coerceIn(-12.0f, 12.0f) }
    }

    suspend fun setChannelBalance(balance: Float) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.CHANNEL_BALANCE] = balance.coerceIn(-1.0f, 1.0f) }
    }

    suspend fun setPureMode(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PURE_MODE] = enabled }
    }

    suspend fun setCrossfeed(level: app.dazzit.player.core.dsp.CrossfeedLevel) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.CROSSFEED] = level.name }
    }

    suspend fun setImpulse(enabled: Boolean, name: String) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.IMPULSE_ENABLED] = enabled
            prefs[Keys.IMPULSE_NAME] = name
        }
    }

    suspend fun setTranslationOnTop(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.TRANSLATION_ON_TOP] = enabled }
    }

    suspend fun setDownloadFolders(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DOWNLOAD_FOLDERS] = enabled }
    }

    suspend fun setPreferCdQuality(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PREFER_CD_QUALITY] = enabled }
    }

    suspend fun setDitherMode(mode: DitherMode) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DITHER_MODE] = mode.name }
    }

    suspend fun setVerificationCheckResult(itemId: String, result: CheckResult) {
        context.dazzitDataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.VERIFICATION_CHECKLIST_JSON]) {
                emptyMap<String, String>()
            }.toMutableMap()
            if (result == CheckResult.PENDING) {
                current.remove(itemId)
            } else {
                current[itemId] = result.name
            }
            prefs[Keys.VERIFICATION_CHECKLIST_JSON] = ConfigJson.encodeToString(current)
        }
    }

    suspend fun resetVerificationChecklist() {
        context.dazzitDataStore.edit { prefs ->
            prefs.remove(Keys.VERIFICATION_CHECKLIST_JSON)
        }
    }

    suspend fun setHomeFeedMode(mode: HomeFeedMode) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.HOME_FEED_MODE] = mode.name }
    }

    suspend fun setLocalRecentlyAddedLimit(limit: Int) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LOCAL_RECENTLY_ADDED_LIMIT] = limit.coerceIn(10, 500) }
    }

    suspend fun setStreamingRecentlyAddedLimit(limit: Int) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.STREAMING_RECENTLY_ADDED_LIMIT] = limit.coerceIn(10, 500) }
    }

    suspend fun setBatteryBarIndicatorEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.BATTERY_BAR_INDICATOR_ENABLED] = enabled }
    }

    suspend fun toggleTrackLiked(trackId: String): Boolean {
        var nowLiked = false
        context.dazzitDataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.LIKED_TRACK_IDS_JSON]) { emptyList<String>() }.toMutableSet()
            nowLiked = if (trackId in current) {
                current.remove(trackId)
                false
            } else {
                current.add(trackId)
                true
            }
            prefs[Keys.LIKED_TRACK_IDS_JSON] = ConfigJson.encodeToString(current.toList())
        }
        return nowLiked
    }

    suspend fun addLikedTracks(trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        context.dazzitDataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.LIKED_TRACK_IDS_JSON]) { emptyList<String>() }.toMutableSet()
            current.addAll(trackIds)
            prefs[Keys.LIKED_TRACK_IDS_JSON] = ConfigJson.encodeToString(current.toList())
        }
    }

    suspend fun setOnlineMetadataAndArtEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.ONLINE_METADATA_AND_ART_ENABLED] = enabled
        }
    }

    suspend fun setLyricsSaveDestination(destination: LyricsSaveDestination) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.LYRICS_SAVE_DESTINATION] = destination.name
        }
    }

    suspend fun setLyricsProviders(config: LyricsProvidersConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.LYRICS_PROVIDERS_JSON] = ConfigJson.encodeToString(config)
        }
    }

    suspend fun setSpotifyCanvasEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SPOTIFY_CANVAS_ENABLED] = enabled
        }
    }

    suspend fun setSpotifyCanvasMatchAllTracks(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SPOTIFY_CANVAS_MATCH_ALL_TRACKS] = enabled
        }
    }

    suspend fun setSpotifyCanvasOpacity(opacity: Float) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SPOTIFY_CANVAS_OPACITY] = opacity.coerceIn(0.10f, 0.90f)
        }
    }

    suspend fun setSpotifyAutoSyncPlaylists(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SPOTIFY_AUTO_SYNC_PLAYLISTS] = enabled
        }
    }

    suspend fun setLyricsWindowStyle(style: LyricsWindowStyle) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.LYRICS_WINDOW_STYLE] = style.name
        }
    }

    suspend fun setLyricsBehavior(behavior: LyricsBehaviorConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.LYRICS_BEHAVIOR_JSON] = ConfigJson.encodeToString(behavior)
        }
    }

    suspend fun setLyricsOffsetMs(offsetMs: Int) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.LYRICS_OFFSET_MS] = offsetMs.coerceIn(-5_000, 5_000)
        }
    }

    suspend fun setAddonSources(config: AddonSourcesConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.ADDON_SOURCES_JSON] = ConfigJson.encodeToString(config.normalized())
        }
    }

    suspend fun setAllowLocalHttpForModules(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.ALLOW_LOCAL_HTTP_FOR_MODULES] = enabled
        }
    }

    suspend fun setScrobbleConfig(config: ScrobbleConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SCROBBLE_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun setDiscordPresenceConfig(config: DiscordPresenceConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DISCORD_PRESENCE_CONFIG_JSON] = ConfigJson.encodeToString(config)
        }
    }

    suspend fun setDitherSettings(settings: DitherSettings) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DITHER_SETTINGS_JSON] = ConfigJson.encodeToString(settings)
            prefs[Keys.DITHER_MODE] = settings.toLegacyMode().name
        }
    }

    suspend fun setTuning432(settings: Tuning432Settings) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.TUNING_432_JSON] = ConfigJson.encodeToString(settings.clamped())
        }
    }

    suspend fun setTubeAmp(settings: TubeAmpSettings) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.TUBE_AMP_JSON] = ConfigJson.encodeToString(settings.clamped())
        }
    }

    suspend fun setAppThemeStyle(style: AppThemeStyle) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.APP_THEME_STYLE] = style.name
        }
    }

    suspend fun setPlayerDockActionIds(ids: List<String>) {
        val normalized = PlayerDockAction.normalizeDockIds(ids)
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.PLAYER_DOCK_ACTIONS_JSON] = ConfigJson.encodeToString(normalized)
        }
    }

    suspend fun setPlayerDockButtonScale(scale: Float) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.PLAYER_DOCK_BUTTON_SCALE] = scale.coerceIn(0.75f, 1.40f)
        }
    }

    suspend fun setQueueAutoContinueEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.QUEUE_AUTO_CONTINUE_ENABLED] = enabled
        }
    }

    suspend fun setRecentSearches(queries: List<String>) {
        val cleaned = queries.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.RECENT_SEARCHES_JSON] = ConfigJson.encodeToString(cleaned)
        }
    }

    suspend fun setShowAudioCodecBadge(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SHOW_AUDIO_CODEC_BADGE] = enabled }
    }

    suspend fun setStorageVisibilityMode(mode: StorageVisibilityMode) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.STORAGE_VISIBILITY_MODE] = mode.name }
    }

    suspend fun setCustomDownloadFolderUri(uri: String?) {
        context.dazzitDataStore.edit { prefs ->
            if (uri.isNullOrBlank()) prefs.remove(Keys.CUSTOM_DOWNLOAD_FOLDER_URI)
            else prefs[Keys.CUSTOM_DOWNLOAD_FOLDER_URI] = uri
        }
    }

    suspend fun setCustomCacheFolderUri(uri: String?) {
        context.dazzitDataStore.edit { prefs ->
            if (uri.isNullOrBlank()) prefs.remove(Keys.CUSTOM_CACHE_FOLDER_URI)
            else prefs[Keys.CUSTOM_CACHE_FOLDER_URI] = uri
        }
    }

    suspend fun setDownloadIncludeArt(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DOWNLOAD_INCLUDE_ART] = enabled }
    }

    suspend fun setDownloadIncludeMetadata(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DOWNLOAD_INCLUDE_METADATA] = enabled }
    }

    suspend fun setDownloadIncludeLyrics(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DOWNLOAD_INCLUDE_LYRICS] = enabled }
    }

    suspend fun setYoutubeMusicAutoSyncPlaylists(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.YOUTUBE_MUSIC_AUTO_SYNC_PLAYLISTS] = enabled }
    }

    suspend fun setR2rDac(settings: app.dazzit.player.core.dsp.R2rDacSettings) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.R2R_DAC_JSON] = ConfigJson.encodeToString(settings.clamped())
        }
    }

    suspend fun setXmbColorTheme(theme: app.dazzit.player.ui.theme.XmbColorTheme) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.XMB_COLOR_THEME] = theme.name }
    }

    suspend fun setXmbGradientVariant(variant: app.dazzit.player.ui.theme.XmbGradientVariant) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.XMB_GRADIENT_VARIANT] = variant.name }
    }

    suspend fun setAppUiShell(shell: app.dazzit.player.ui.components.AppUiShell) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.APP_UI_SHELL] = shell.name }
    }

    suspend fun setLibrarySortBy(sortBy: LibrarySortBy) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LIBRARY_SORT_BY] = sortBy.name }
    }

    suspend fun setCanvasOnNowPlayingPoster(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.CANVAS_ON_NOW_PLAYING_POSTER] = enabled }
    }

    suspend fun setCanvasOnHomeHero(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.CANVAS_ON_HOME_HERO] = enabled }
    }

    suspend fun setTrackArtworkVideoEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.TRACK_ARTWORK_VIDEO_ENABLED] = enabled }
    }

    suspend fun setArtworkVideoNetworks(mobileData: Boolean, meteredWifi: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.ARTWORK_VIDEO_ON_MOBILE_DATA] = mobileData
            prefs[Keys.ARTWORK_VIDEO_ON_METERED_WIFI] = meteredWifi
        }
    }

    suspend fun setPlayAlongsideOtherApps(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAY_ALONGSIDE_OTHER_APPS] = enabled }
    }

    suspend fun setSeekbarFollowPlayhead(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SEEKBAR_FOLLOW_PLAYHEAD] = enabled }
    }

    suspend fun setStreamQualityWifi(quality: StreamQuality) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.STREAM_QUALITY_WIFI] = quality.name }
    }

    suspend fun setStreamQualityCellular(quality: StreamQuality) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.STREAM_QUALITY_CELLULAR] = quality.name }
    }

    suspend fun setDazuVisualizerConfig(config: DazuVisualizerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DAZU_VISUALIZER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetDazuVisualizerConfig() = setDazuVisualizerConfig(DazuVisualizerConfig())

    suspend fun setDazhuVisualizerConfig(config: DazhuVisualizerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DAZHU_VISUALIZER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetDazhuVisualizerConfig() = setDazhuVisualizerConfig(DazhuVisualizerConfig())

    suspend fun setGaplessPlaybackEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.GAPLESS_PLAYBACK_ENABLED] = enabled }
    }

    suspend fun setReplayGain(
        mode: String,
        preampDb: Float,
        fallbackDb: Float,
        preventClipping: Boolean,
    ) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.REPLAY_GAIN_MODE] = mode
            prefs[Keys.REPLAY_GAIN_PREAMP_DB] = preampDb.coerceIn(-12.0f, 12.0f)
            prefs[Keys.REPLAY_GAIN_FALLBACK_DB] = fallbackDb.coerceIn(-12.0f, 12.0f)
            prefs[Keys.REPLAY_GAIN_PREVENT_CLIPPING] = preventClipping
        }
    }

    suspend fun setSpotifyUnofficialEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SPOTIFY_UNOFFICIAL_ENABLED] = enabled }
    }

    suspend fun setWebModulesEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.WEB_MODULES_ENABLED] = enabled }
    }

    suspend fun setSubsonicServersJson(json: String) {
        saveServers(Keys.SUBSONIC_SERVERS_JSON, json)
    }

    suspend fun setJellyfinServersJson(json: String) {
        saveServers(Keys.JELLYFIN_SERVERS_JSON, json)
    }

    suspend fun setNetworkSharesJson(json: String) {
        saveServers(Keys.NETWORK_SHARES_JSON, json)
    }

    suspend fun setAppleMusicPlayerConfig(config: AppleMusicPlayerConfig) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.APPLE_MUSIC_PLAYER_CONFIG_JSON] = ConfigJson.encodeToString(config.clamped())
        }
    }

    suspend fun resetAppleMusicPlayerConfig() = setAppleMusicPlayerConfig(AppleMusicPlayerConfig())

    suspend fun setPlayerElementColorStyle(style: PlayerElementColorStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_ELEMENT_COLOR_STYLE] = style.name }
    }

    suspend fun setPlayerBackgroundStyle(style: PlayerBackgroundStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_BACKGROUND_STYLE] = style.name }
    }

    suspend fun setPlayerBackdropStyle(style: PlayerBackdropStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.PLAYER_BACKDROP_STYLE] = style.name }
    }

    suspend fun setMiniLyricsStyle(style: MiniLyricsStyle) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.MINI_LYRICS_STYLE] = style.name }
    }

    suspend fun setSwapRomanizationAsMain(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SWAP_ROMANIZATION_AS_MAIN] = enabled }
    }

    suspend fun setDisplayRefreshRateTarget(target: DisplayRefreshRateTarget) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DISPLAY_REFRESH_RATE_TARGET] = target.name }
    }

    suspend fun setPlaylistCoverOverride(playlistId: String, uriString: String?) {
        if (playlistId.isBlank()) return
        context.dazzitDataStore.edit { prefs ->
            val current = decodeOrDefault(prefs[Keys.PLAYLIST_COVER_OVERRIDES_JSON]) { emptyMap<String, String>() }
            val next = current.toMutableMap()
            if (uriString.isNullOrBlank()) next.remove(playlistId) else next[playlistId] = uriString
            prefs[Keys.PLAYLIST_COVER_OVERRIDES_JSON] = ConfigJson.encodeToString(next)
        }
    }

    suspend fun setDetailSortOption(option: DetailSortOption) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DETAIL_SORT_OPTION] = option.name }
    }

    suspend fun setLibrarySourceFilter(filter: LibrarySourceFilter) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LIBRARY_SOURCE_FILTER] = filter.name }
    }

    suspend fun setActiveThemePackMeta(name: String?, previousSnapshotJson: String?) {
        context.dazzitDataStore.edit { prefs ->
            if (name.isNullOrBlank()) prefs.remove(Keys.ACTIVE_THEME_PACK_NAME)
            else prefs[Keys.ACTIVE_THEME_PACK_NAME] = name
            if (previousSnapshotJson.isNullOrBlank()) prefs.remove(Keys.PREVIOUS_THEME_SNAPSHOT_JSON)
            else prefs[Keys.PREVIOUS_THEME_SNAPSHOT_JSON] = previousSnapshotJson
        }
    }

    suspend fun setLockscreenPlayer(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LOCKSCREEN_PLAYER] = enabled }
    }

    suspend fun setDeepPerformanceMode(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.DEEP_PERFORMANCE_MODE] = enabled }
    }

    suspend fun setSurfaceFinish(finish: SurfaceFinish) {
        context.dazzitDataStore.edit { it[Keys.FINISH] = finish.name }
    }

    suspend fun setWoodSpecies(species: WoodSpecies) {
        context.dazzitDataStore.edit { it[Keys.WOOD_SPECIES] = species.name }
    }

    suspend fun setWoodGrain(grain: WoodGrain) {
        context.dazzitDataStore.edit { it[Keys.WOOD_GRAIN] = grain.name }
    }

    suspend fun setWoodTint(tint: WoodTint) {
        context.dazzitDataStore.edit { it[Keys.WOOD_TINT] = tint.name }
    }

    suspend fun setLiquidGlassEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.LIQUID_GLASS_ENABLED] = enabled }
    }

    suspend fun setCardTransparency(value: Float) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.CARD_TRANSPARENCY] = value }
    }

    suspend fun setGlassTransparency(value: Float) {
        val clamped = value.coerceIn(0.2f, 1.0f)
        context.dazzitDataStore.edit { prefs -> prefs[Keys.GLASS_TRANSPARENCY] = clamped }
    }

    suspend fun setSeamlessQualityUpgradeEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SEAMLESS_QUALITY_UPGRADE_ENABLED] = enabled
        }
    }

    suspend fun setDirectSourceStreamEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.DIRECT_SOURCE_STREAM_ENABLED] = enabled
        }
    }

    suspend fun setSmartLyricSyncEnabled(enabled: Boolean) {
        context.dazzitDataStore.edit { prefs -> prefs[Keys.SMART_LYRIC_SYNC_ENABLED] = enabled }
    }

    suspend fun setSmartLyricEnabledModels(modelIds: Set<String>) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.SMART_LYRIC_ENABLED_MODELS_JSON] =
                ConfigJson.encodeToString(modelIds.toList().sorted())
        }
    }

    suspend fun setGithubUpdaterRepoSlug(slug: String) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.GITHUB_UPDATER_REPO_SLUG] = slug.trim().take(128)
        }
    }

    suspend fun setUpdaterNeverRemindVersion(version: String) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.UPDATER_NEVER_REMIND_VERSION] = version.trim().take(64)
        }
    }

    suspend fun setUpdaterSnoozedUntilMs(epochMs: Long) {
        context.dazzitDataStore.edit { prefs ->
            prefs[Keys.UPDATER_SNOOZED_UNTIL_MS] = epochMs.coerceAtLeast(0L)
        }
    }
}
