package app.dazzit.player.ui

import app.dazzit.player.stream.dacit.*
import app.dazzit.player.stream.*
import app.dazzit.player.stream.spotify.SpotifySyncedPlaylist
import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.EarmaginationState
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.Uac2VolumeRange
import app.dazzit.player.core.UsbDacInfo
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.core.dsp.Dazzmosphere
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.LibraryFolderEntry
import app.dazzit.player.data.ModuleSecuritySnapshot
import app.dazzit.player.integrations.DiscordStatusSnapshot
import app.dazzit.player.integrations.ScrobbleStatusSnapshot
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.DuplicateGroup
import app.dazzit.player.hardware.MetadataCoverConflict
import app.dazzit.player.hardware.OnlineMetadataCandidate
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.components.PrimaryNavTab

enum class PlaybackMode(val label: String) {
    SMART_SHUFFLE("Smart Shuffle"),
    SMART_DJ("Smart DJ"),
    SHUFFLE("Shuffle"),
    REPEAT_ALL("Repeat All"),
    REPEAT_ONE("Repeat One"),
    SEQUENTIAL("Sequential"),
}

data class LibraryTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val codec: LocalCodec,
    val format: AudioFormat,
    val durationMs: Long,
    val bitrateKbps: Int,
    val uri: Uri? = null,
    val isReferenceTone: Boolean = false,
    val videoId: String? = null,
    val coverUrl: String = "",
    val albumArtist: String = "",
    val addedAtMs: Long = 0L,
    val cueStartMs: Long = 0L,
    val cueEndMs: Long = 0L,
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val replayGainAlbumPeak: Float? = null,
    val needsTagFix: Boolean = false,
    val streamUnavailable: Boolean = false,
    val genres: List<String> = emptyList(),
    val releaseDate: String = "",
    val musicVideoType: String = "",
)

data class AppUpdateState(
    val updateAvailable: Boolean = false,
    val latestVersion: String? = null,
    val downloadUrl: String? = null,
    val releaseNotes: String? = null,
    val publishedAt: String? = null,
)

data class BatchEnrichProgress(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val lyricsWritten: Int = 0,
    val coverWritten: Int = 0,
    val metadataWritten: Int = 0,
    val conflictsFound: Int = 0,
    val summaryMessage: String? = null,
)

// Each refusal owns one action, even if two tracks produce the same message.
class YouTubeOffer internal constructor(val videoId: String, val message: String)

// Identity is intentional. Even two consecutive posts of the same string are distinct events.
// Ordinary state copies keep the event, including its optional action, intact.
// A note is routine news nobody asked for, so it only shows when Playback Notes is on.
class StatusEvent internal constructor(
    val text: String,
    val offer: YouTubeOffer? = null,
    val note: Boolean = false,
    internal val rejectedLyrics: LyricsRejection? = null,
)

internal fun statusMessage(text: String?): StatusEvent? = text?.let { StatusEvent(it) }

internal fun playbackNote(text: String?): StatusEvent? = text?.let { StatusEvent(it, note = true) }

data class DazzitUiState(
    val streaming: StreamSettings = StreamSettings(),
    val opusReport: String = "Awaiting playback",
    val activeTrack: LibraryTrack? = null,
    val queue: List<LibraryTrack> = emptyList(),
    val playbackState: PlaybackState = PlaybackState.Stopped,
    val outputStatus: OutputStatus = OutputStatus.IDLE,
    val outputFacts: OutputFacts? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 0.68f,
    val playbackMode: PlaybackMode = PlaybackMode.SMART_SHUFFLE,
    val showLyrics: Boolean = false,
    val xmbDockIndex: Int = 2,
    val statusEvent: StatusEvent? = null,
    val eqEnabled: Boolean = false,
    val eqPreset: PeqPreset = PeqEngine.flatDefault(),
    /** Heard instead of the saved EQ and effects while a listening test runs. Never saved. */
    val eqAudition: PeqPreset? = null,
    val roomPreview: Dazzmosphere? = null,
    val noiseSession: app.dazzit.player.core.dsp.DazzhhhLive? = null,
    val headphoneKey: String? = null,
    val casting: Boolean = false,
    val eqError: String? = null,
    val earmagination: EarmaginationState = EarmaginationState(),
    val settings: UserSettings = UserSettings(),
    val isMiniplayerVisible: Boolean = true,
    val smartDjActive: Boolean = false,
    val smartDjChapterTitle: String? = null,
    val smartDjNote: String? = null,
    val smartDjUpcoming: List<LibraryTrack> = emptyList(),
    val upNextQueue: List<LibraryTrack> = emptyList(),
    val playOrder: List<LibraryTrack> = emptyList(),
    /** The whole library is the queue: Shuffle all, or playback carried on by itself after a queue ended. */
    val libraryRun: Boolean = false,
    val customPlaylists: List<CustomPlaylist> = emptyList(),
    val activeLyrics: TrackLyrics? = null,
    val activeTrackLyricsOffsetMs: Int = 0,
    val isLoadingLyrics: Boolean = false,
    val lyricsLookupFailedPromptToken: Int = 0,
    val cassetteSimulationPositionsMs: Map<String, Long> = emptyMap(),
    val listeningStatsData: ListeningStatsData = ListeningStatsData(),
    val dazzWazzItSummary: DazzWazzItSummary = DazzWazzItSummary(),
    val libraryFolders: List<LibraryFolderEntry> = emptyList(),
    val includeAllStorageInIndex: Boolean = false,
    val isScanningLibrary: Boolean = false,
    val scanProgressLabel: String? = null,
    val lastScanEpochMs: Long = 0L,
    val probeLog: String = "",
    val activeOutputDeviceType: OutputDeviceType = OutputDeviceType.SPEAKER,
    val activeOutputDeviceName: String = "Device Speaker",
    val usbDacInfo: UsbDacInfo? = null,
    val usbDacName: String? = null,
    /** The connected DAC gets its level from the app during Direct USB. */
    val dacAppVolume: Boolean = false,
    val usbHardwareVolumeRange: Uac2VolumeRange? = null,
    val usbHardwareVolumeDb: Float = 0f,
    val usbHardwareMuted: Boolean = false,
    val allowDopFallback: Boolean = false,
    val nativePrompt: Boolean = false,
    val directDsdPath: String? = null,
    val dsdReport: String? = null,
    val usbTakeoverEnabled: Boolean = false,
    val usbSupportedRatesHz: List<Int> = emptyList(),
    val usbLockedRateHz: Int? = null,
    val usbSelectedAltSummary: String? = null,
    val streamBufferMs: Int = 0,
    val outputUnderruns: Int = 0,
    val longestPacketGapMs: Long = 0L,
    val streamUnderruns: Int = 0,
    val streamTargetBufferMs: Int = 240,
    val streamSequenceGaps: Int = 0,
    val sendingTrack: String? = null,
    val senderPaused: Boolean = false,
    val senderIdle: Boolean = false,
    val senderHasNext: Boolean = false,
    val offlineRoom: String? = null,
    val widditPlayback: WidditPlayback = WidditPlayback.SOLO,
    val widditNext: WidditNext? = null,
    val muteHost: Boolean = false,
    val guestControl: Boolean = false,
    val dacItStatus: String? = null,
    val reconnectStatus: String? = null,
    val dacItSending: Boolean = false,
    val wireFormat: String? = null,
    val dacItRtt: Long? = null,
    val receiverSnapshot: Bpa1ReceiverSnapshot = Bpa1ReceiverSnapshot(),
    val rustFidelityActive: Boolean = false,
    val rustCoreHello: String = "",
    val savedSongCount: Int = 0,
    val savedTracks: List<LibraryTrack> = emptyList(),
    /** Online songs that playlists and pins refer to (see LinkedTrackStore). */
    val linkedTracks: List<LibraryTrack> = emptyList(),
    val youtubeLikedTracks: List<LibraryTrack> = emptyList(),
    val appUpdate: AppUpdateState = AppUpdateState(),
    val metadataConflicts: List<MetadataCoverConflict> = emptyList(),
    val isScanningConflicts: Boolean = false,
    val potentialDuplicates: List<DuplicateGroup> = emptyList(),
    val isScanningDuplicates: Boolean = false,
    val batchEnrichProgress: BatchEnrichProgress? = null,
    val isStartupReady: Boolean = false,
    val previousNavTab: PrimaryNavTab? = null,
    val mechanicalGateToken: Long = 0L,
    val mechanicalGateKind: MechanicalGateKind = MechanicalGateKind.NONE,
    val isMechanicalGatePending: Boolean = false,
    val activeSpotifyCanvasUrl: String? = null,
    /** A silent clip shown in place of the cover, or null to show the cover. */
    val artworkVideo: app.dazzit.player.hardware.ArtworkAttempt? = null,
    val spotifyPlaylists: List<SpotifySyncedPlaylist> = emptyList(),
    val sleepTimerRemainingMinutes: Int? = null,
    val moduleSecurity: ModuleSecuritySnapshot = ModuleSecuritySnapshot(),
    val scrobbleStatus: ScrobbleStatusSnapshot = ScrobbleStatusSnapshot(),
    val discordStatus: DiscordStatusSnapshot = DiscordStatusSnapshot(),
    val storageSummary: app.dazzit.player.hardware.StorageLocationsSummary? = null,
    val activeDownloadLabel: String? = null,
    val isSyncingYoutubePlaylists: Boolean = false,
    val lastYoutubeSyncSummary: String? = null,
    val lastSpotifySyncSummary: String? = null,
    val youtubeMusicPlaylists: List<app.dazzit.player.stream.YoutubeMusicSyncedPlaylist> = emptyList(),
    val playCountsById: Map<String, Int> = emptyMap(),
    val qualityUpgradeStatus: app.dazzit.player.ui.components.QualityUpgradeUiStatus =
        app.dazzit.player.ui.components.QualityUpgradeUiStatus(),
    val smartLyricSyncStatus: String? = null,
    val smartLyricSyncProgress: Float? = null,
    val trackTransitionEvent: TrackTransitionEvent = TrackTransitionEvent(),
    val automixStatus: app.dazzit.player.core.AutomixStatus = app.dazzit.player.core.AutomixStatus(),
    val stopAfterTrackId: String? = null,
) {
    val transientStatus: String? get() = statusEvent?.takeIf { !it.note || settings.showPlaybackNotes }?.text
    val currentYouTubeOffer: YouTubeOffer? get() = statusEvent?.offer

    internal fun clearStatusIfCurrent(expected: StatusEvent): DazzitUiState =
        if (statusEvent === expected) copy(statusEvent = null) else this

    /**
     * Liked tracks imported from Spotify when the unofficial Spotify integration toggle is enabled.
     * Strictly empty whenever Spotify is disabled.
     */
    val spotifyLikedTracks: List<LibraryTrack>
        get() = if (!settings.spotifyUnofficialEnabled) {
            emptyList()
        } else {
            spotifyPlaylists
                .firstOrNull { it.isLikedSongs }
                ?.tracks
                ?.map { it.toLibraryTrack() }
                .orEmpty()
        }

    /** True when at most the song position moved. Screens that never show it can skip such an update. */
    internal fun sameExceptPosition(other: DazzitUiState): Boolean {
        val here = playbackState
        val there = other.playbackState
        val sameExceptTime = (here is PlaybackState.Playing && there is PlaybackState.Playing &&
            here.durationMs == there.durationMs) ||
            (here is PlaybackState.Paused && there is PlaybackState.Paused)
        return this == other.copy(
            positionMs = positionMs,
            playbackState = if (sameExceptTime) here else there,
        )
    }

    fun dspExtras(): DspToneAndGraphicState =
        dspExtras(if (eqAudition != null) settings.withoutEffects() else settings)

    val roomKey: String get() = headphoneKey ?: activeOutputDeviceType.name

    fun isHeadphoneOutput(): Boolean =
        activeOutputDeviceType == OutputDeviceType.HEADSET ||
            activeOutputDeviceType == OutputDeviceType.BLUETOOTH ||
            activeOutputDeviceType == OutputDeviceType.USB_DAC

    fun roomAvailable(track: LibraryTrack? = activeTrack): Boolean =
        rustFidelityActive && !casting && track?.codec?.isDsd() != true && track?.format?.bitDepth != 1 &&
            (track?.format?.channels ?: 2) in 1..2 && isHeadphoneOutput()

    internal fun noiseRoute(): String? {
        if (!isPlaying || activeTrack == null || !roomAvailable() || settings.pureMode || eqAudition != null ||
            outputFacts?.deviceType != activeOutputDeviceType || !settings.headphoneRooms[roomKey].compensation.enabled
        ) return null
        return roomKey
    }

    internal fun dspExtras(saved: UserSettings, track: LibraryTrack? = activeTrack): DspToneAndGraphicState {
        val settings = saved.audible()
        val room = if (!settings.pureMode && eqAudition == null && roomAvailable(track)) {
            roomPreview ?: settings.headphoneRooms[roomKey]
        } else Dazzmosphere.Off
        return DspToneAndGraphicState(
            graphicEqEnabled = settings.graphicEqEnabled,
            graphicEqBandsDb = settings.graphicEqBandsDb,
            toneEnabled = settings.toneEnabled,
            bassDb = settings.bassDb,
            trebleDb = settings.trebleDb,
            ditherMode = settings.ditherMode,
            ditherSettings = settings.ditherSettings,
            tuning432 = widditPlayback.tuning(settings.tuning432),
            tubeAmp = settings.tubeAmp,
            r2rDac = settings.r2rDac,
            replayGain = settings.replayGainProfile(),
            dazzmosphere = room,
            dazzhhh = noiseSession?.takeIf {
                it.key == noiseRoute() && roomAvailable(track) && settings.headphoneRooms[it.key].compensation.enabled
            },
            crossfeed = if (room.enabled) CrossfeedLevel.OFF else crossfeedFor(settings),
            impulseActive = settings.impulseEnabled && settings.impulseName.isNotEmpty(),
        )
    }

    /** Speakers already mix left and right in the room, so crossfeed waits for headphones. */
    private fun crossfeedFor(settings: UserSettings): CrossfeedLevel =
        if (activeOutputDeviceType == OutputDeviceType.SPEAKER) CrossfeedLevel.OFF else settings.crossfeed
}

enum class MechanicalGateKind {
    NONE,
    TRACK_LOAD,
    RESUME,
}

enum class TrackTransitionReason {
    MANUAL_SKIP,
    AUTO_ADVANCE,
    QUEUE_SELECT,
}

data class TrackTransitionEvent(
    val eventId: Long = 0L,
    val direction: Int = 1,
    val reason: TrackTransitionReason = TrackTransitionReason.MANUAL_SKIP,
)

/** A live USB connection path or an Android audio port ID, never a guessed route. */
data class PreDazzMain(val usbPath: String? = null, val androidId: Int? = null)
