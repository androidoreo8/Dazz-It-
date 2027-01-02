package app.dazzit.player.data

import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.integrations.DiscordPresenceConfig
import app.dazzit.player.integrations.ScrobbleConfig
import kotlinx.serialization.Serializable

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
    ),
    BOOK(
        title = "Book",
        subtitle = "Turning pages",
    ),
    MIXTAPE(
        title = "Mixtape",
        subtitle = "Ten songs for you",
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
    ),
    WHEEL(
        title = "Wheel",
        subtitle = "Titles and artists",
    );

    companion object {
        /** Wheel used to be a library of its own, so a stored [theme] can still name it. */
        fun fromStoredName(raw: String?, theme: String? = null): DefaultLibraryStyle {
            if (theme == WHEEL.name) return WHEEL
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
        subtitle = "Left and right skip songs",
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
    DEFAULT("Default", "Opens the queue or changes the mode"),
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
        title = "Play or pause",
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
            raw?.let { runCatching { ConfigJson.decodeFromString<StartPlace>(it) }.getOrNull() }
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
    PLAYER_UI("Player"),
    LIBRARY_UI("Library"),
    WIDGETS_UI("Widgets"),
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

const val MIN_WAVE_STRENGTH = 0.1f
const val MAX_WAVE_STRENGTH = 1.5f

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
    /** The faint outline that marks the tonearm as the way out of the immersive view. */
    val hintHighlights: Boolean = true,
    val showRemainingTime: Boolean = false,
    /** Routine notes such as the format a song locked to. Problems and replies to a tap always show. */
    val showPlaybackNotes: Boolean = false,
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
    val performanceTelemetryEnabled: Boolean = false,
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
    val uiSoundsEnabled: Boolean = false,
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
    val stemAnyTime: Boolean = false,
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
    val headphoneRooms: app.dazzit.player.core.dsp.HeadphoneRooms = app.dazzit.player.core.dsp.HeadphoneRooms(),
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
    /** ARGB of the user's own accent; 0 while a preset is chosen. */
    val customAccent: Long = 0L,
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
    val preferMusicVideo: Boolean = false,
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
    val uiSizeMode: app.dazzit.player.ui.theme.UiSizeMode? = null,
    val startupVolumeEnabled: Boolean = false,
    val startupVolumePercent: Int = 10,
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
    val coverColoursEnabled: Boolean = true,
    val liquidGlassEnabled: Boolean = false,
    val glassTransparency: Float = 0.7f,
    /** Strength of the background waves, where 1 is the designed look. */
    val waveStrength: Float = 1f,
    /** The background waves follow the beat and energy of the song. */
    val wavesFollowMusic: Boolean = true,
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
