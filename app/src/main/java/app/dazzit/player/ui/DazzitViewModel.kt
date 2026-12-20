package app.dazzit.player.ui

import app.dazzit.player.stream.dacit.*
import app.dazzit.player.stream.*
import app.dazzit.player.stream.spotify.SpotifyManager
import app.dazzit.player.stream.spotify.SpotifySyncedPlaylist
import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import app.dazzit.player.data.UsbPrompt
import app.dazzit.player.data.UsbPolicy
import app.dazzit.player.data.UsbRelease
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.GaplessPolicy
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackObserver
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.RenegotiationStateMachine
import app.dazzit.player.core.TrackSource
import app.dazzit.player.core.TrackTransitionPlan
import app.dazzit.player.core.Uac2VolumeRange
import app.dazzit.player.core.UsbDacInfo
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.PcmDither
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartPlaylist
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.hardware.StreamDownloadManager
import android.content.Intent
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.data.AppThemeStyle
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.DeviceEqBinding
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibraryFolderEntry
import app.dazzit.player.data.LibraryIndexRepository
import app.dazzit.player.data.LibraryIndexState
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.data.LyricsSaveDestination
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.data.ModuleSecuritySnapshot
import app.dazzit.player.integrations.DiscordPresenceClient
import app.dazzit.player.integrations.DiscordPresenceConfig
import app.dazzit.player.integrations.DiscordStatusSnapshot
import app.dazzit.player.integrations.ScrobbleConfig
import app.dazzit.player.integrations.ScrobbleManager
import app.dazzit.player.integrations.ScrobbleServiceType
import app.dazzit.player.integrations.ScrobbleStatusSnapshot
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PersistedLibraryTrack
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.updateCassetteSimulationHistory
import app.dazzit.player.data.PlaylistCodec
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.data.RescanIntervalUnit
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.StartupPageMode
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.data.folderLabelFromTreeUri
import app.dazzit.player.data.rescanIntervalMillis
import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.hardware.AudioProbe
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.DismissedDiagnosticsState
import app.dazzit.player.hardware.DuplicateGroup
import app.dazzit.player.hardware.GaplessQueueBridge
import app.dazzit.player.hardware.GaplessTrackCandidate
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.MetadataCoverConflict
import app.dazzit.player.hardware.OnlineMetadataCandidate
import app.dazzit.player.hardware.PcmReceiverOutput
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.hardware.PlaybackSessionTransport
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.hardware.SmartDjVoice
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.hardware.UiSoundEngine
import app.dazzit.player.hardware.UsbDirectPcmSink
import app.dazzit.player.hardware.UsbProbe
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.PrimaryNavTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime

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
)

private fun LibraryTrack.recording() = Recording(title, artist, album, durationMs)

data class AppUpdateState(
    val updateAvailable: Boolean = false,
    val latestVersion: String? = null,
    val downloadUrl: String? = null,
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

data class DazzitUiState(
    val streaming: StreamSettings = StreamSettings(),
    val opusReport: String = "Awaiting playback",
    val activeTrack: LibraryTrack? = null,
    val queue: List<LibraryTrack> = emptyList(),
    val homePlaylists: List<SmartPlaylist> = emptyList(),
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
    val transientStatus: String? = null,
    val eqEnabled: Boolean = false,
    val eqPreset: PeqPreset = PeqEngine.flatDefault(),
    val eqError: String? = null,
    val settings: UserSettings = UserSettings(),
    val isMiniplayerVisible: Boolean = true,
    val smartDjActive: Boolean = false,
    val smartDjChapterTitle: String? = null,
    val smartDjNote: String? = null,
    val smartDjUpcoming: List<LibraryTrack> = emptyList(),
    val upNextQueue: List<LibraryTrack> = emptyList(),
    val customPlaylists: List<CustomPlaylist> = emptyList(),
    val activeLyrics: TrackLyrics? = null,
    val isLoadingLyrics: Boolean = false,
    val lyricsLookupFailedPromptToken: Int = 0,
    val cassetteSimulationPositionsMs: Map<String, Long> = emptyMap(),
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
    val muteHost: Boolean = false,
    val guestControl: Boolean = false,
    val dacItStatus: String? = null,
    val dacItSending: Boolean = false,
    val wireFormat: String? = null,
    val dacItRtt: Long? = null,
    val receiverSnapshot: Bpa1ReceiverSnapshot = Bpa1ReceiverSnapshot(),
    val rustFidelityActive: Boolean = false,
    val rustCoreHello: String = "",
    val savedSongCount: Int = 0,
    val savedTracks: List<LibraryTrack> = emptyList(),
    val youtubeLikedTracks: List<LibraryTrack> = emptyList(),
    val appUpdate: AppUpdateState = AppUpdateState(),
    val metadataConflicts: List<MetadataCoverConflict> = emptyList(),
    val isScanningConflicts: Boolean = false,
    val potentialDuplicates: List<DuplicateGroup> = emptyList(),
    val isScanningDuplicates: Boolean = false,
    val repairSearchResults: List<OnlineMetadataCandidate> = emptyList(),
    val isSearchingRepairMetadata: Boolean = false,
    val batchEnrichProgress: BatchEnrichProgress? = null,
    val isStartupReady: Boolean = false,
    val previousNavTab: PrimaryNavTab? = null,
    val mechanicalGateToken: Long = 0L,
    val mechanicalGateKind: MechanicalGateKind = MechanicalGateKind.NONE,
    val isMechanicalGatePending: Boolean = false,
    val activeSpotifyCanvasUrl: String? = null,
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
) {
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

    fun dspExtras(): DspToneAndGraphicState = DspToneAndGraphicState(
        graphicEqEnabled = settings.graphicEqEnabled,
        graphicEqBandsDb = settings.graphicEqBandsDb,
        toneEnabled = settings.toneEnabled,
        bassDb = settings.bassDb,
        trebleDb = settings.trebleDb,
        ditherMode = settings.ditherMode,
        ditherSettings = settings.ditherSettings,
        tuning432 = settings.tuning432,
        tubeAmp = settings.tubeAmp,
        r2rDac = settings.r2rDac,
    )
}

enum class MechanicalGateKind {
    NONE,
    TRACK_LOAD,
    RESUME,
}

class DazzitViewModel(application: Application) : AndroidViewModel(application) {

    private val corePlayer = DazzitCorePlayer()
    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audioProbe = AudioProbe(audioManager)
    private val localEngine = LocalAudioEngine(application, audioManager)
    private val smartDjVoice = SmartDjVoice(application)
    private val settingsRepo = SettingsRepository(application)
    val initialBootTab: PrimaryNavTab =
        PrimaryNavTab.entries.firstOrNull { it.name == settingsRepo.readInitialBootTabName() } ?: PrimaryNavTab.HOME
    private val statsRepo = ListeningStatsRepository(application)
    private val libraryIndexRepo = LibraryIndexRepository(application)
    private val playlistRepo = PlaylistRepository(application)
    private val moduleSecurityRepo = ModuleSecurityRepository(application)
    private val scrobbleManager = ScrobbleManager(application)
    private val discordClient = DiscordPresenceClient(application)
    val audioOutputController = app.dazzit.player.hardware.AudioOutputController(application)
    val widditController = app.dazzit.player.integrations.widdit.WidditSessionController(
        context = application,
        scope = viewModelScope,
        getCurrentTrack = { _uiState.value.activeTrack },
        getIsPlaying = { _uiState.value.isPlaying },
        getPositionMs = { _uiState.value.positionMs },
        snapshotPersonalQueue = {
            val st = _uiState.value
            val curId = st.activeTrack?.id
            val idx = if (curId != null) st.upNextQueue.indexOfFirst { it.id == curId } else -1
            st.upNextQueue to idx
        },
        restorePersonalQueue = { savedQueue, savedIdx ->
            if (savedQueue.isNotEmpty()) {
                _uiState.update { it.copy(upNextQueue = savedQueue) }
                if (savedIdx in savedQueue.indices) {
                    setTransientStatus("Restored your personal queue (${savedQueue.size} tracks)")
                }
            }
        },
        applyRemoteSync = { room ->
            applyWidditRoomSync(room)
        },
    )
    private val scanMutex = Mutex()
    private var scanJob: Job? = null
    private var lyricsJob: Job? = null
    private var spotifyCanvasJob: Job? = null
    private var renegotiationJob: Job? = null
    private var conflictScanJob: Job? = null
    private var duplicateScanJob: Job? = null
    private var batchEnrichJob: Job? = null
    private var repairSearchJob: Job? = null
    private var autoEnrichJob: Job? = null
    private var mechanicalGateJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var nextMechanicalGateToken: Long = 1L
    private var isPlayerScreenExpanded: Boolean = false
    private var restoredCheckpointPendingStartMs: Long? = null
    private var lastCheckpointPersistMs: Long = 0L
    private var dismissedDiagnosticsState: DismissedDiagnosticsState =
        MetadataAndArtResolver.loadDismissedState(application)
    private val customLrcUris = mutableMapOf<String, Uri>()
    private var indexState = LibraryIndexState()
    private val statsPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var approvedDac: Int? = null
    private var pendingNative: Pair<LibraryTrack?, Int>? = null
    private var visible = false
    private var settingsReady = false
    private var libraryIndexReady = false
    private var playlistsReady = false
    private var currentActiveNavTab: PrimaryNavTab? = null
    private var askedOnOpen = false
    private var awaitingPermission = false
    private var permissionGeneration = 0
    private var initialUsbScanDone = false
    private val usbProbe = UsbProbe(
        ctx = application,
        onReport = { line -> appendProbeLog(line) },
        onHotPlugChange = { attached, deviceName, dacInfo ->
            mainHandler.post {
                if (!attached) {
                    connectedDac = null
                    pendingConnect = false
                    approvedDac = null
                    pendingNative = null
                    permissionGeneration++
                    awaitingPermission = false
                    askedOnOpen = false
                    localEngine.releaseIdleUsb()
                    _uiState.update { it.copy(nativePrompt = false) }
                }
                if (attached) {
                    _uiState.update { st ->
                        st.copy(
                            usbDacName = deviceName ?: st.usbDacName ?: "USB Audio DAC",
                            usbDacInfo = dacInfo ?: st.usbDacInfo,
                            transientStatus = if (initialUsbScanDone && st.usbDacName == null) {
                                "USB DAC attached · ${deviceName ?: "UAC2"}"
                            } else {
                                st.transientStatus
                            },
                        )
                    }
                    refreshActiveOutputDevice(autoApplyEq = true)
                    checkDacConnection()
                } else {
                    renegotiationJob?.cancel()
                    if (corePlayer.currentPlaybackState() is PlaybackState.RenegotiatingHardware) {
                        corePlayer.abortRenegotiation()
                    }
                    _uiState.update { st ->
                        st.copy(
                            usbDacName = null,
                            usbTakeoverEnabled = false,
                            allowDopFallback = false,
                            directDsdPath = null,
                            usbDacInfo = null,
                            usbHardwareVolumeRange = null,
                            usbHardwareMuted = false,
                            usbSupportedRatesHz = emptyList(),
                            usbLockedRateHz = null,
                            usbSelectedAltSummary = null,
                            transientStatus = "USB DAC detached",
                        )
                    }
                    refreshActiveOutputDevice(autoApplyEq = true)
                }
            }
        },
        onRatesDiscovered = { rates ->
            mainHandler.post {
                _uiState.update { it.copy(usbSupportedRatesHz = rates) }
            }
        },
    )

    private var smartMemory = SmartSessionMemory()
    private val playHistory = mutableListOf<LibraryTrack>()
    private var smartDjMoodPivot = 0
    private var lastTrackedTrackId: String? = null
    private var lastTrackedPosMs: Long = 0L
    private var bufferedTrack: LibraryTrack? = null
    private var bufferedListenMs: Long = 0L
    private var lastAppliedDeviceType: OutputDeviceType? = null
    private var lastSessionSyncMs: Long = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    // Ignore the initial device snapshot. An explicit USB launch is an attach event.
    private var connectedDac: Int? = usbProbe.playbackDeviceId()
    private var pendingConnect = false

    fun onUsbLaunch() {
        pendingConnect = true
        maybePromptForUsb()
    }

    private fun checkDacConnection() {
        val id = usbProbe.playbackDeviceId()
        if (id != connectedDac) {
            connectedDac = id
            pendingConnect = id != null
            askedOnOpen = false
            maybePromptForUsb()
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            checkDacConnection()
            refreshActiveOutputDevice(autoApplyEq = true)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            checkDacConnection()
            refreshActiveOutputDevice(autoApplyEq = true)
        }
    }

    private val sessionTransport = object : PlaybackSessionTransport {
        override fun onPlayFromSession() {
            mainHandler.post {
                val st = _uiState.value
                if (st.isMechanicalGatePending) {
                    commitMechanicalPlayback(st.mechanicalGateToken)
                } else if (!st.isPlaying) {
                    togglePlayPause(bypassMechanicalGate = true)
                }
            }
        }

        override fun onPauseFromSession() {
            mainHandler.post {
                val st = _uiState.value
                if (st.isPlaying || st.isMechanicalGatePending) {
                    togglePlayPause(bypassMechanicalGate = true)
                }
            }
        }

        override fun onSkipNextFromSession() {
            mainHandler.post { skipNext(bypassMechanicalGate = true) }
        }

        override fun onSkipPreviousFromSession() {
            mainHandler.post { skipPrevious(bypassMechanicalGate = true) }
        }

        override fun onSeekToFromSession(positionMs: Long) {
            mainHandler.post { seekTo(positionMs) }
        }

        override fun onStopFromSession() {
            mainHandler.post { stopAndReset() }
        }

        override fun onFocusLost() {
            mainHandler.post {
                val state = _uiState.value
                if (state.settings.usbPolicy.release == UsbRelease.FOCUS) {
                    localEngine.focusLost = true
                    if (state.isPlaying && state.activeTrack?.codec?.isDsd() == true) togglePlayPause()
                }
            }
        }

        override fun onAudioFocusDuck(duck: Boolean) {
            localEngine.setDuckGain(if (duck) 0.25f else 1.0f)
        }

        override fun onBecomingNoisy() {
            mainHandler.post {
                if (_uiState.value.isPlaying) {
                    togglePlayPause()
                    setTransientStatus("Paused · Output disconnected")
                }
            }
        }

        override fun onPersistPlaybackState() {
            persistPlaybackCheckpoint(force = true)
        }
    }

    internal val musicLogin = app.dazzit.player.stream.MusicLogin(application, viewModelScope)
    internal val muzoConnect = app.dazzit.player.stream.MuzoConnect(application, viewModelScope)
    val songs = SongCache(application) { refreshSavedSongCount() }
    private val exploreSearchController = ExploreSearchSessionController()
    val exploreSearchState: StateFlow<ExploreSearchSessionState> = exploreSearchController.state
    private var exploreSearchJob: Job? = null
    @Volatile private var dacItTx: DacItSender? = null
    private val dacItRx = java.util.concurrent.atomic.AtomicReference<DacItReceiver?>(null)
    private val outgoing = java.util.concurrent.atomic.AtomicReference<DacSession?>(null)
    private val _uiState = MutableStateFlow(
        DazzitUiState(
            streaming = songs.settings,
            probeLog = corePlayer.helloFromCore() + "\nReady. Open a local audio file or run a hardware probe.",
            rustFidelityActive = corePlayer.isRustFidelityActive,
            rustCoreHello = corePlayer.helloFromCore(),
            spotifyPlaylists = emptyList(),
        )
    )
    internal val spotify = SpotifyManager(
        context = application,
        scope = viewModelScope,
        isEnabled = { _uiState.value.settings.spotifyUnofficialEnabled },
    )
    val uiState: StateFlow<DazzitUiState> = _uiState.asStateFlow()

    private val observer = object : PlaybackObserver {
        override fun onStateChanged(state: PlaybackState) {
            _uiState.update { it.copy(playbackState = state) }
            appendProbeLog("Core state: ${state.describe()}")
        }

        override fun onTrackEnded() {
            appendProbeLog("Core: track ended")
            _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
        }

        override fun onOutputStatusChanged(status: OutputStatus) {
            _uiState.update { it.copy(outputStatus = status) }
            appendProbeLog("Fidelity label: $status")
        }

        override fun onStreamStats(bufferMs: Int, underruns: Int) {
            val prevUnderruns = _uiState.value.streamUnderruns
            _uiState.update {
                it.copy(
                    streamBufferMs = bufferMs,
                    streamUnderruns = underruns,
                )
            }
            if (underruns > prevUnderruns) {
                appendProbeLog("Stream underrun detected (count=$underruns, buffer=${bufferMs}ms)")
            }
        }

        override fun onError(message: String) {
            appendProbeLog("ERROR: $message")
            _uiState.update { it.copy(transientStatus = message) }
        }
    }

    private var songReader: ReadAhead? = null
    private val catalogs by lazy {
        app.dazzit.player.stream.CatalogAudio(moduleSecurityRepo, getApplication<Application>().cacheDir) { entry ->
            val settings = _uiState.value.settings
            settings.webModulesEnabled && settings.addonSources.sources.any {
                it.enabled && it.id == entry.id && it.url == entry.url
            }
        }
    }

    private suspend fun refreshCatalog(entry: AddonSourceEntry): String {
        val tracks = withContext(Dispatchers.IO) { catalogs.load(entry) }
        val prefix = "byos:${entry.id}:"
        _uiState.update { state ->
            state.copy(queue = state.queue.filterNot { it.id.startsWith(prefix) } + tracks)
        }
        return "${tracks.size} tracks available in Library"
    }

    private fun dropCatalog(id: String) {
        val prefix = "byos:$id:"
        if (_uiState.value.activeTrack?.id?.startsWith(prefix) == true) stopAndReset()
        catalogs.forget(id)
        _uiState.update { state ->
            state.copy(
                queue = state.queue.filterNot { it.id.startsWith(prefix) },
                upNextQueue = state.upNextQueue.filterNot { it.id.startsWith(prefix) },
                smartDjUpcoming = state.smartDjUpcoming.filterNot { it.id.startsWith(prefix) },
            )
        }
    }

    private var streamJob: Job? = null
    private var resumeSource: Pair<String, Long>? = null

    private val pcmReceiverOutput by lazy {
        PcmReceiverOutput(getApplication(), audioManager, audioProbe, usbProbe)
    }

    private val receiverListener = object : Bpa1ReceiverServer.Listener {
        override fun onTrackStart(
            track: Bpa1IncomingTrack,
            peerName: String,
            transport: Bpa1TransportMode,
        ) {
            renegotiationJob?.cancel()
            streamJob?.cancel()
            flushListeningBuffer()
            songReader?.close()
            songReader = null
            localEngine.stop()

            val peerTrack = LibraryTrack(
                id = "peer:${peerName}:${track.startingSequence}",
                title = track.title,
                artist = track.artist,
                album = "${track.album} · ${transport.label}",
                codec = LocalCodec.FLAC,
                format = track.format,
                durationMs = track.durationMs,
                bitrateKbps = ((track.format.sampleRate * track.format.bitDepth * track.format.channels) / 1000),
            )
            val rx = dacItRx.get()
            val offset = rx?.offsetMs ?: 0L
            val sourceId = when {
                rx?.lossy == true || rx?.sourceKind == 2 -> "adpcm:$peerName"
                rx?.sourceKind == 1 -> "unverified:$peerName"
                rx != null && (!rx.enhanced || transport == Bpa1TransportMode.DACIT_BT) -> "unverified:$peerName"
                else -> peerName
            }
            corePlayer.loadSource(TrackSource.PeerStream(sourceId), track.format)
            corePlayer.setDsdDecimating(false)
            corePlayer.updatePlaybackState(PlaybackState.Buffering)

            val stSnapshot = _uiState.value
            val effectiveEq = DspChainComposer.composeEffectivePreset(
                peqEnabled = stSnapshot.eqEnabled,
                peqPreset = stSnapshot.eqPreset,
                extras = stSnapshot.dspExtras(),
            )
            pcmReceiverOutput.updateSettings(
                tierABitPerfectEnabled = stSnapshot.settings.tierABitPerfectEnabled,
                tierBUsbExclusiveEnabled = stSnapshot.settings.tierBUsbExclusiveEnabled,
                usbTakeoverEnabled = stSnapshot.usbTakeoverEnabled,
                eqPreset = effectiveEq,
                ditherMode = stSnapshot.settings.ditherMode,
                ditherSettings = stSnapshot.settings.ditherSettings,
                tuning432 = stSnapshot.settings.tuning432,
                tubeAmp = stSnapshot.settings.tubeAmp,
                r2rDac = stSnapshot.settings.r2rDac,
            )

            _uiState.update {
                it.copy(
                    activeTrack = peerTrack,
                    durationMs = track.durationMs,
                    positionMs = offset,
                    isPlaying = false,
                    playbackState = PlaybackState.Buffering,
                    outputStatus = corePlayer.currentStatus(),
                    streamBufferMs = 0,
                    streamTargetBufferMs = 480,
                    outputUnderruns = 0,
                    longestPacketGapMs = 0L,
                    streamUnderruns = 0,
                    streamSequenceGaps = 0,
                    isMiniplayerVisible = true,
                    transientStatus = "Receiving ${if (dacItRx.get() != null) "DACIt" else "BPA1"} · ${track.format.formatted()}",
                )
            }

            pcmReceiverOutput.startTrack(
                track = track,
                requireDirectUsb = rx?.exclusive == true,
                preferences = rx?.options?.preferences ?: LinkPreferences(),
                callbacks = object : PcmReceiverOutput.Callbacks {
                    override fun onOutputFactsObserved(
                        facts: OutputFacts,
                        usbLockedRateHz: Int?,
                        usbAltSummary: String?,
                    ) {
                        corePlayer.reportOutputFacts(facts)
                        _uiState.update { cur ->
                            cur.copy(
                                outputFacts = facts,
                                outputStatus = corePlayer.currentStatus(),
                                usbLockedRateHz = usbLockedRateHz ?: cur.usbLockedRateHz,
                                usbSelectedAltSummary = usbAltSummary ?: cur.usbSelectedAltSummary,
                            )
                        }
                        mainHandler.post { syncMediaSession(force = true) }
                    }

                    override fun onStreamTelemetry(
                        bufferedMs: Int,
                        targetMs: Int,
                        underruns: Int,
                        sequenceGaps: Int,
                        outputUnderruns: Int,
                        longestPacketGapMs: Long,
                    ) {
                        corePlayer.reportStreamStats(bufferedMs, underruns)
                        _uiState.update { cur ->
                            cur.copy(
                                streamBufferMs = bufferedMs,
                                streamTargetBufferMs = targetMs,
                                streamUnderruns = underruns,
                                streamSequenceGaps = sequenceGaps,
                                outputUnderruns = outputUnderruns,
                                longestPacketGapMs = longestPacketGapMs,
                            )
                        }
                    }

                    override fun onPlaybackPosition(positionMs: Long, durationMs: Long) {
                        val absolute = positionMs + offset
                        val duration = if (rx != null) _uiState.value.durationMs else durationMs
                        val active = _uiState.value.activeTrack
                        if (active != null && active.id.startsWith("peer:")) {
                            scrobbleManager.onPositionProgress(active, absolute, duration)
                        }
                        val playingState = PlaybackState.Playing(absolute, duration)
                        corePlayer.updatePlaybackState(playingState)
                        _uiState.update { cur ->
                            if (cur.activeTrack?.id?.startsWith("peer:") == true) {
                                cur.copy(
                                    positionMs = absolute,
                                    durationMs = duration,
                                    isPlaying = true,
                                    playbackState = playingState,
                                )
                            } else {
                                cur
                            }
                        }
                    }

                    override fun onPrimedStateChanged(primed: Boolean) {
                        val nextState = if (primed) {
                            PlaybackState.Playing(_uiState.value.positionMs, track.durationMs)
                        } else {
                            PlaybackState.Buffering
                        }
                        corePlayer.updatePlaybackState(nextState)
                        _uiState.update { cur ->
                            if (cur.activeTrack?.id?.startsWith("peer:") == true) {
                                cur.copy(
                                    isPlaying = primed,
                                    playbackState = nextState,
                                )
                            } else {
                                cur
                            }
                        }
                        val activePeer = _uiState.value.activeTrack
                        if (activePeer != null && activePeer.id.startsWith("peer:")) {
                            if (primed) {
                                scrobbleManager.onTrackSelected(activePeer, track.durationMs)
                            }
                            discordClient.onPlaybackChanged(
                                track = activePeer,
                                playing = primed,
                                posMs = _uiState.value.positionMs,
                                durMs = track.durationMs,
                            )
                        }
                    }

                    override fun onError(message: String) {
                        if (rx != null) mainHandler.post {
                            if (dacItRx.get() === rx) stopDacIt()
                        }
                        appendProbeLog("Receiver error: $message")
                        _uiState.update { it.copy(transientStatus = message) }
                    }
                },
            )
        }

        override fun onPacket(bytes: ByteArray, header: Bpa1Protocol.Bpa1Header) {
            check(pcmReceiverOutput.pushFrame(bytes) == header.payloadBytes / header.slotBytes) { "Receiver rejected PCM" }
        }

        override fun awaitDrain(): Boolean = pcmReceiverOutput.awaitDrain()

        override fun onTrackEnd() {
            pcmReceiverOutput.markTrackEnd()
        }

        override fun onPause() {
            pcmReceiverOutput.pause()
            val paused = PlaybackState.Paused(_uiState.value.positionMs)
            corePlayer.updatePlaybackState(paused)
            _uiState.update { it.copy(isPlaying = false, playbackState = paused) }
            discordClient.onPlaybackChanged(
                track = _uiState.value.activeTrack,
                playing = false,
                posMs = _uiState.value.positionMs,
                durMs = _uiState.value.durationMs,
            )
        }

        override fun onResume() {
            pcmReceiverOutput.resume()
            val resumed = PlaybackState.Playing(_uiState.value.positionMs, _uiState.value.durationMs)
            corePlayer.updatePlaybackState(resumed)
            _uiState.update { it.copy(isPlaying = true, playbackState = resumed) }
            discordClient.onPlaybackChanged(
                track = _uiState.value.activeTrack,
                playing = true,
                posMs = _uiState.value.positionMs,
                durMs = _uiState.value.durationMs,
            )
        }

        override fun onFlush() {
            pcmReceiverOutput.flush()
            corePlayer.updatePlaybackState(PlaybackState.Buffering)
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Buffering,
                    streamBufferMs = 0,
                )
            }
        }

        override fun onStop() {
            pcmReceiverOutput.stop()
            corePlayer.clearSource()
            _uiState.update { cur ->
                if (cur.activeTrack?.id?.startsWith("peer:") == true) {
                    cur.copy(
                        isPlaying = false,
                        playbackState = PlaybackState.Stopped,
                        outputStatus = corePlayer.currentStatus(),
                        positionMs = 0L,
                    )
                } else {
                    cur
                }
            }
            if (dacItRx.get() != null) mainHandler.post { syncMediaSession(force = true) }
            discordClient.onPlaybackChanged(
                track = _uiState.value.activeTrack,
                playing = false,
                posMs = 0L,
                durMs = _uiState.value.durationMs,
            )
        }

        override fun onPeerDisconnected(reason: String?) {
            pcmReceiverOutput.stop()
            val wasPeerTrack = _uiState.value.activeTrack?.id?.startsWith("peer:") == true
            if (wasPeerTrack) {
                corePlayer.clearSource()
            }
            _uiState.update { cur ->
                if (wasPeerTrack) {
                    cur.copy(
                        isPlaying = false,
                        playbackState = PlaybackState.Stopped,
                        outputStatus = corePlayer.currentStatus(),
                        transientStatus = reason ?: cur.transientStatus,
                    )
                } else {
                    cur.copy(transientStatus = reason ?: cur.transientStatus)
                }
            }
            if (wasPeerTrack) {
                discordClient.onPlaybackChanged(
                    track = _uiState.value.activeTrack,
                    playing = false,
                    posMs = _uiState.value.positionMs,
                    durMs = _uiState.value.durationMs,
                )
            }
        }

        override fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport? =
            pcmReceiverOutput.queryBufferReport()
    }

    private val receiverServer: Bpa1ReceiverServer by lazy {
        Bpa1ReceiverServer(context = getApplication(), listener = receiverListener)
    }

    private val startupExceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, _ ->
        // Never allow a non-fatal startup background failure to crash the app during splash.
        if (!settingsReady) settingsReady = true
        if (!libraryIndexReady) libraryIndexReady = true
        if (!playlistsReady) playlistsReady = true
        markStartupComponentReady()
    }

    init {
        runCatching { corePlayer.setObserver(observer) }
        runCatching { UiSoundEngine.init(application) }
        runCatching { PlaybackSessionBridge.registerTransport(sessionTransport) }
        runCatching { audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler) }
        runCatching { refreshActiveOutputDevice(autoApplyEq = false) }
        runCatching { usbProbe.startHotPlugMonitor() }
        initialUsbScanDone = true
        runCatching { refreshSavedSongCount() }
        runCatching { restoreLastPlaybackCheckpointIfNeeded() }
        if (runCatching { musicLogin.isSignedIn }.getOrDefault(false)) {
            runCatching { refreshYoutubeLikedTracks() }
        }
        viewModelScope.launch(startupExceptionHandler) {
            var lastUpdate = 0L
            receiverServer.snapshot.collect { snap ->
                val now = android.os.SystemClock.elapsedRealtime()
                val old = _uiState.value.receiverSnapshot
                if (now - lastUpdate < 400 && snap.framesReceived > old.framesReceived &&
                    snap.copy(framesReceived = old.framesReceived, bytesReceived = old.bytesReceived) == old) {
                    return@collect
                }
                lastUpdate = now
                _uiState.update { it.copy(receiverSnapshot = snap) }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            settingsRepo.settingsFlow.collect { settings ->
                PerformanceTelemetry.setEnabled(settings.performanceTelemetryEnabled)
                settings.customLrcUris.forEach { (id, uriStr) ->
                    runCatching { Uri.parse(uriStr) }.getOrNull()?.let { customLrcUris[id] = it }
                }
                moduleSecurityRepo.allowLocalHttp = settings.allowLocalHttpForModules
                settings.addonSources.normalized().sources.forEach { src ->
                    moduleSecurityRepo.ensureModuleRegistered(src.id, src.url)
                }
                runCatching { scrobbleManager.updateConfig(settings.scrobbleConfig) }
                runCatching { discordClient.updateConfig(settings.discordPresenceConfig) }
                _uiState.update { it.copy(settings = settings) }
                localEngine.usbPolicy = settings.usbPolicy
                if (!settingsReady) {
                    settingsReady = true
                    configureUsbLaunch(settings.usbPolicy.autoOpen)
                    maybePromptForUsb()
                    markStartupComponentReady()
                    if (settings.spotifyUnofficialEnabled) {
                        spotify.hydrateIfEnabled()
                        _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
                        if (runCatching { spotify.isSignedIn }.getOrDefault(false) && settings.spotifyAutoSyncPlaylists) {
                            syncSpotifyAccount(silent = true)
                        }
                    }
                    if (runCatching { musicLogin.isSignedIn }.getOrDefault(false) && settings.youtubeMusicAutoSyncPlaylists) {
                        syncYoutubeMusicPlaylists(silent = true)
                    }
                }
                syncDspChain(settings = settings)
                val devType = _uiState.value.activeOutputDeviceType
                if (lastAppliedDeviceType == null && settings.autoSwitchEqByDevice) {
                    applyDeviceEqBindingIfPresent(devType, settings)
                }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            moduleSecurityRepo.snapshot.collect { snap ->
                _uiState.update { it.copy(moduleSecurity = snap) }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            scrobbleManager.status.collect { scrobbleSnap ->
                _uiState.update { it.copy(scrobbleStatus = scrobbleSnap) }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            discordClient.status.collect { discordSnap ->
                _uiState.update { it.copy(discordStatus = discordSnap) }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            statsRepo.statsFlow.collect { stats ->
                val silentCounts = stats.tracks.mapValues { it.value.plays }
                _uiState.update {
                    it.copy(
                        dazzWazzItSummary = computeDazzWazzItSummary(stats),
                        playCountsById = silentCounts,
                    )
                }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            val loaded = runCatching { libraryIndexRepo.load() }.getOrDefault(LibraryIndexState())
            indexState = loaded
            val restoredTracks = loaded.tracks.map { it.toLibraryTrack() }
            libraryIndexReady = true
            _uiState.update {
                it.copy(
                    queue = restoredTracks,
                    homePlaylists = SmartAudioEngine.generateHomePlaylists(restoredTracks),
                    libraryFolders = loaded.folderEntries,
                    includeAllStorageInIndex = loaded.includeAllStorage,
                    lastScanEpochMs = loaded.lastScanEpochMs,
                    isStartupReady = settingsReady && libraryIndexReady && playlistsReady,
                )
            }
            maybeRunScheduledRescan()
        }
        viewModelScope.launch(startupExceptionHandler) {
            val loadedPlaylists = runCatching { playlistRepo.load() }.getOrDefault(emptyList())
            playlistsReady = true
            _uiState.update {
                it.copy(
                    customPlaylists = loadedPlaylists,
                    isStartupReady = settingsReady && libraryIndexReady && playlistsReady,
                )
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            while (true) {
                delay(15 * 60 * 1000L)
                runCatching { maybeRunScheduledRescan() }
            }
        }
    }

    private fun markStartupComponentReady() {
        if (settingsReady && libraryIndexReady && playlistsReady && !_uiState.value.isStartupReady) {
            _uiState.update { it.copy(isStartupReady = true) }
        }
    }

    override fun onCleared() {
        stopDacIt()
        stopStreamSender()
        persistPlaybackCheckpoint(force = true)
        flushListeningBuffer()
        discordClient.disconnect()
        PlaybackSessionBridge.registerTransport(null)
        PlaybackSessionBridge.stopService(getApplication())
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        smartDjVoice.release()
        pcmReceiverOutput.stop()
        receiverServer.stop()
        localEngine.releaseIdleUsb()
        songReader?.close()
        songReader = null
        localEngine.stop()
        usbProbe.stop()
        widditController.leaveOrEndRoom()
        corePlayer.close()
        super.onCleared()
    }

    // ---- Now Playing & Transport ----

    private val gaplessBridge = object : GaplessQueueBridge {
        override fun peekNextCandidate(currentTrackId: String): GaplessTrackCandidate? {
            val next = peekNextAutoPlayTrack(currentTrackId) ?: return null
            val uri = next.uri ?: return null
            if (next.isReferenceTone || next.videoId != null || next.id.startsWith("byos:")) return null
            return GaplessTrackCandidate(
                trackId = next.id,
                uri = uri,
                format = next.format,
                cueStartMs = next.cueStartMs,
                cueEndMs = next.cueEndMs,
            )
        }

        override fun onGaplessTransitioned(trackId: String, durationMs: Long) {
            mainHandler.post {
                handleGaplessTrackStarted(trackId, durationMs)
            }
        }
    }

    private fun peekNextAutoPlayTrack(currentTrackId: String): LibraryTrack? {
        val state = _uiState.value
        val active = state.queue.firstOrNull { it.id == currentTrackId } ?: state.activeTrack
        if (state.playbackMode == PlaybackMode.REPEAT_ONE) {
            return active
        }
        if (!state.smartDjActive && state.upNextQueue.isNotEmpty()) {
            return state.upNextQueue.first()
        }
        return when (state.playbackMode) {
            PlaybackMode.SMART_DJ -> state.smartDjUpcoming.firstOrNull()
            PlaybackMode.SEQUENTIAL -> {
                val idx = state.queue.indexOfFirst { it.id == currentTrackId }
                if (idx in 0 until state.queue.lastIndex) state.queue[idx + 1] else null
            }
            PlaybackMode.REPEAT_ALL -> {
                if (state.queue.size <= 1) null
                else {
                    val idx = state.queue.indexOfFirst { it.id == currentTrackId }
                    val nextIdx = if (idx < 0) 0 else (idx + 1) % state.queue.size
                    state.queue[nextIdx]
                }
            }
            else -> null
        }
    }

    private fun handleGaplessTrackStarted(trackId: String, reportedDurationMs: Long) {
        flushListeningBuffer()
        val state = _uiState.value
        val prevTrack = state.activeTrack
        val nextTrack = state.queue.firstOrNull { it.id == trackId }
            ?: state.upNextQueue.firstOrNull { it.id == trackId }
            ?: state.smartDjUpcoming.firstOrNull { it.id == trackId }
            ?: return

        if (prevTrack != null && prevTrack.id != nextTrack.id) {
            recordPlayHistoryTrack(prevTrack)
            maybeRememberCassetteSimulationPosition(prevTrack, state.positionMs, state.durationMs)
        }

        val effectiveDur = if (reportedDurationMs > 0L) reportedDurationMs else nextTrack.durationMs
        val nextSource = TrackSource.LocalFile(
            path = nextTrack.uri?.toString() ?: nextTrack.title,
            codec = nextTrack.codec,
        )
        corePlayer.loadSource(nextSource, nextTrack.format)
        corePlayer.updatePlaybackState(PlaybackState.Playing(0L, effectiveDur))

        smartMemory = smartMemory.recordPlay(nextTrack)
        lastTrackedTrackId = nextTrack.id
        lastTrackedPosMs = 0L
        bufferedTrack = nextTrack
        bufferedListenMs = 0L
        val playHour = LocalTime.now().hour
        val playDate = LocalDate.now().toString()
        statsPersistScope.launch {
            statsRepo.recordPlayStart(nextTrack, playHour, playDate)
        }

        val popUpNext = state.upNextQueue.firstOrNull()?.id == nextTrack.id
        val popSmartDj = state.smartDjUpcoming.firstOrNull()?.id == nextTrack.id
        val newUpNext = if (popUpNext) state.upNextQueue.drop(1) else state.upNextQueue
        val newSmartDj = if (popSmartDj) state.smartDjUpcoming.drop(1) else state.smartDjUpcoming

        _uiState.update { st ->
            st.copy(
                activeTrack = nextTrack,
                durationMs = effectiveDur,
                positionMs = 0L,
                isPlaying = true,
                playbackState = PlaybackState.Playing(0L, effectiveDur),
                outputStatus = corePlayer.currentStatus(),
                upNextQueue = newUpNext,
                smartDjUpcoming = newSmartDj,
                smartDjNote = if (st.smartDjActive) {
                    "${st.smartDjChapterTitle ?: "Smart DJ"} · Playing ${nextTrack.title}"
                } else st.smartDjNote,
                transientStatus = "Gapless · ${nextTrack.title}",
            )
        }
        appendProbeLog("Gapless transition -> ${nextTrack.title} (${nextTrack.format.formatted()})")
        scrobbleManager.onTrackSelected(nextTrack, effectiveDur)
        discordClient.onPlaybackChanged(
            track = nextTrack,
            playing = true,
            posMs = 0L,
            durMs = effectiveDur,
        )
        resolveLyricsForTrack(nextTrack)
        resolveSpotifyCanvasForTrack(nextTrack)
        syncMediaSession(force = true)
    }

    fun setAppVisible(active: Boolean) {
        if (active && !visible && !awaitingPermission) askedOnOpen = false
        visible = active
        localEngine.backgroundSince = if (active) null else android.os.SystemClock.elapsedRealtime()
        if (!active) persistPlaybackCheckpoint(force = true)
        if (active) maybePromptForUsb()
    }

    private fun maybePromptForUsb() {
        if (!visible || !settingsReady || askedOnOpen || awaitingPermission || pendingNative != null) return
        val state = _uiState.value
        val timing = state.settings.usbPolicy.prompt
        val attached = pendingConnect
        pendingConnect = false
        if (timing == UsbPrompt.PLAYBACK || (timing == UsbPrompt.CONNECT && !attached)) return
        if (!state.settings.tierBUsbExclusiveEnabled) return
        val id = usbProbe.playbackDeviceId() ?: return
        askedOnOpen = true
        if (state.settings.dsdOutputMode != DsdOutputMode.NATIVE_RAW) {
            if (usbProbe.hasPlaybackPermission(id)) return
            // Android permission alone never counts as native DSD volume consent.
            val generation = permissionGeneration
            awaitingPermission = true
            usbProbe.requestPlaybackPermission { granted ->
                if (generation == permissionGeneration) {
                    awaitingPermission = false
                    setTransientStatus(if (granted == id) "USB access approved" else "USB access denied")
                }
            }
            return
        }
        if (id == approvedDac || state.isPlaying) return
        pendingNative = null to id
        _uiState.update { it.copy(nativePrompt = true) }
    }

    private fun configureUsbLaunch(enable: Boolean) {
        runCatching {
            val app = getApplication<Application>()
            val alias = ComponentName(app, "app.dazzit.player.UsbLaunch")
            val mode = if (enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            if (app.packageManager.getComponentEnabledSetting(alias) != mode) {
                app.packageManager.setComponentEnabledSetting(alias, mode, PackageManager.DONT_KILL_APP)
            }
        }
    }

    fun setUsbPolicy(policy: UsbPolicy) {
        val old = _uiState.value.settings.usbPolicy
        if (old.autoOpen != policy.autoOpen) configureUsbLaunch(policy.autoOpen)
        if (old.release == UsbRelease.NEVER && policy.release != old.release &&
            _uiState.value.playbackState is PlaybackState.Stopped) localEngine.releaseIdleUsb()
        localEngine.usbPolicy = policy
        _uiState.update { it.copy(settings = it.settings.copy(usbPolicy = policy)) }
        viewModelScope.launch { settingsRepo.setUsbPolicy(policy) }
    }

    fun releaseUsb() {
        approvedDac = null
        askedOnOpen = true
        awaitingPermission = false
        permissionGeneration++
        localEngine.releaseIdleUsb()
        if (_uiState.value.activeTrack?.codec?.isDsd() == true) stopAndReset()
        _uiState.update { it.copy(usbLockedRateHz = null, usbSelectedAltSummary = null,
            directDsdPath = null, transientStatus = "USB released") }
    }

    fun confirmNative(accepted: Boolean) {
        val (track, expected) = pendingNative ?: return
        pendingNative = null
        _uiState.update { it.copy(nativePrompt = false) }
        if (!accepted) {
            _uiState.update { it.copy(directDsdPath = if (track == null) it.directDsdPath else "Cancelled", transientStatus = "USB request cancelled") }
            return
        }
        val generation = permissionGeneration
        awaitingPermission = true
        usbProbe.requestPlaybackPermission { id ->
            awaitingPermission = false
            if (generation != permissionGeneration) return@requestPlaybackPermission
            if (id == null || id != expected) {
                _uiState.update { it.copy(dsdReport = "USB access denied.", transientStatus = "USB access denied. Retry playback.") }
            } else {
                approvedDac = id
                if (track != null) selectTrackAndPlay(track, recordInHistory = false)
                else setTransientStatus("USB access approved")
            }
        }
    }

    fun streamOptions(options: StreamSettings) {
        songs.settings = options
        _uiState.update { state ->
            val anchor = state.activeTrack ?: state.upNextQueue.firstOrNull()
            val queue = state.upNextQueue.filter { options.mixed || (anchor?.videoId == null) == (it.videoId == null) }
            state.copy(streaming = options, upNextQueue = queue, smartDjUpcoming = queue)
        }
        viewModelScope.launch(Dispatchers.IO) { songs.trim() }
    }

    fun clearSongs() {
        streamJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { songs.trim(0) }
            _uiState.update { it.copy(transientStatus = "Cache cleared", savedSongCount = 0, savedTracks = emptyList()) }
        }
    }

    fun refreshSavedSongCount() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val settingsSnapshot = _uiState.value.settings
            val (saved, summary) = withContext(Dispatchers.IO) {
                val cached = runCatching { songs.saved() }.getOrDefault(emptyList())
                val downloaded = runCatching {
                    StreamDownloadManager.loadHiddenDownloadedTracks(app)
                }.getOrDefault(emptyList())
                val merged = (downloaded + cached).distinctBy { it.videoId ?: it.id }
                val storage = runCatching {
                    StreamDownloadManager.inspectStorageLocations(app, settingsSnapshot)
                }.getOrNull()
                merged to storage
            }
            _uiState.update { state ->
                val combinedSaved = (saved + state.savedTracks).distinctBy { it.videoId ?: it.id }
                state.copy(
                    savedSongCount = combinedSaved.size,
                    savedTracks = combinedSaved,
                    storageSummary = summary ?: state.storageSummary,
                )
            }
        }
    }

    fun refreshYoutubeLikedTracks() {
        val currentSession = musicLogin.session
        if (currentSession == null || !currentSession.hasValidAuth) {
            _uiState.update { it.copy(youtubeLikedTracks = emptyList()) }
            return
        }
        viewModelScope.launch {
            val ytLiked = withContext(Dispatchers.IO) {
                runCatching { likedMusic(currentSession) }.getOrDefault(emptyList())
            }
            _uiState.update { it.copy(youtubeLikedTracks = ytLiked) }
        }
    }

    fun clearYoutubeLikedTracks() {
        _uiState.update { it.copy(youtubeLikedTracks = emptyList()) }
    }

    private fun localMatch(track: LibraryTrack): LibraryTrack? {
        val target = track.recording()
        return _uiState.value.queue.filter { it.uri != null && target.matches(it.recording()) }
            .maxByOrNull { if (it.codec.isLossless()) 1 else 0 }
    }

    fun switchSource() {
        val current = _uiState.value.activeTrack ?: return
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            val alternate = withContext(Dispatchers.IO) {
                if (current.videoId != null) localMatch(current.copy(durationMs = _uiState.value.durationMs))
                else {
                    val target = current.recording()
                    songs.saved().firstOrNull { target.matches(it.recording()) }
                        ?: runCatching { catalogue(current.title + " " + current.artist, musicLogin.session) }
                            .getOrNull()?.firstOrNull { target.matches(it.recording()) }
                }
            }
            if (_uiState.value.activeTrack?.id != current.id) return@launch
            if (alternate == null) _uiState.update { it.copy(transientStatus = "No match found") }
            else choose(alternate, false, true)
        }
    }

    fun setPlayerExpanded(expanded: Boolean) {
        if (isPlayerScreenExpanded == expanded) return
        isPlayerScreenExpanded = expanded
        val st = _uiState.value
        if (expanded) {
            // Defer pending mechanical gate completion to the mounted player screen's closing animation
            mechanicalGateJob?.cancel()
            mechanicalGateJob = null
        } else if (st.isMechanicalGatePending && mechanicalGateJob?.isActive != true) {
            val token = st.mechanicalGateToken
            val style = st.settings.playerUiStyle
            val animEnabled = st.settings.animationsEnabled
            scheduleMiniplayerMechanicalGate(token, style, animEnabled)
        }
    }

    private fun scheduleMiniplayerMechanicalGate(
        token: Long,
        style: PlayerUiStyle,
        animationsEnabled: Boolean,
    ) {
        mechanicalGateJob?.cancel()
        val delayMs = if (animationsEnabled) style.mechanicalMiniplayerLeadInMs() else 0L
        mechanicalGateJob = viewModelScope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!isPlayerScreenExpanded) {
                commitMechanicalPlayback(token)
            }
        }
    }

    fun commitMechanicalPlayback(token: Long? = null) {
        if (outgoing.get() != null) return
        val st = _uiState.value
        if (!st.isMechanicalGatePending) return
        if (token != null && token != st.mechanicalGateToken) return
        mechanicalGateJob?.cancel()
        mechanicalGateJob = null
        val track = st.activeTrack
        _uiState.update {
            it.copy(
                isMechanicalGatePending = false,
                mechanicalGateKind = MechanicalGateKind.NONE,
            )
        }
        if (track == null) return
        if (track.id.startsWith("peer:")) {
            pcmReceiverOutput.resume()
            val resumedState = PlaybackState.Playing(st.positionMs, st.durationMs)
            corePlayer.updatePlaybackState(resumedState)
            _uiState.update { it.copy(isPlaying = true, playbackState = resumedState) }
            if (st.positionMs == 0L) scrobbleManager.onTrackSelected(track, st.durationMs)
            discordClient.onPlaybackChanged(track, playing = true, posMs = st.positionMs, durMs = st.durationMs)
            syncMediaSession(force = true)
            return
        }
        if (track.uri != null || st.playbackState is PlaybackState.Paused) {
            localEngine.resume()
            val playingState = PlaybackState.Playing(st.positionMs, st.durationMs)
            corePlayer.updatePlaybackState(playingState)
            _uiState.update {
                it.copy(
                    isPlaying = true,
                    playbackState = playingState,
                )
            }
            if (st.positionMs == 0L) scrobbleManager.onTrackSelected(track, st.durationMs)
            discordClient.onPlaybackChanged(track, playing = true, posMs = st.positionMs, durMs = st.durationMs)
            syncMediaSession(force = true)
        } else {
            selectTrackAndPlay(track, recordInHistory = false, bypassMechanicalGate = true)
        }
    }

    fun cancelMechanicalGate() {
        mechanicalGateJob?.cancel()
        mechanicalGateJob = null
        _uiState.update { st ->
            if (!st.isMechanicalGatePending && st.mechanicalGateKind == MechanicalGateKind.NONE) st
            else st.copy(
                isMechanicalGatePending = false,
                mechanicalGateKind = MechanicalGateKind.NONE,
            )
        }
    }

    fun selectTrackAndPlay(
        track: LibraryTrack,
        recordInHistory: Boolean = true,
        bypassMechanicalGate: Boolean = false,
    ) {
        choose(track, recordInHistory, false, bypassMechanicalGate)
    }

    private fun choose(
        track: LibraryTrack,
        history: Boolean,
        switching: Boolean,
        bypassMechanicalGate: Boolean = false,
        remotePosition: Long = 0L,
    ) {
        val route = outgoing.get()
        if (route?.closed == true) {
            setTransientStatus("Disconnect the offline receiver first.")
            return
        }
        if (route != null && !route.playerRoute && routeToDac(track)) return
        stopDacIt()
        pcmReceiverOutput.stop()
        if (_uiState.value.receiverSnapshot.connectedPeerName != null) {
            receiverServer.disconnectPeer("Switched to local playback")
        }
        streamJob?.cancel()
        cancelMechanicalGate()
        if (!switching) {
            val pendingRestore = restoredCheckpointPendingStartMs
            if (pendingRestore != null && _uiState.value.activeTrack?.id == track.id) {
                resumeSource = track.id to pendingRestore
                restoredCheckpointPendingStartMs = null
            } else {
                resumeSource = null
                restoredCheckpointPendingStartMs = null
            }
        } else {
            resumeSource = null
            restoredCheckpointPendingStartMs = null
        }
        val settings = _uiState.value.settings
        if (route == null && visible && !track.isReferenceTone && settings.tierBUsbExclusiveEnabled &&
            settings.usbPolicy.prompt == UsbPrompt.PLAYBACK &&
            !(track.codec.isDsd() && settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) &&
            !awaitingPermission && !askedOnOpen
        ) {
            val id = usbProbe.playbackDeviceId()
            if (id != null && !usbProbe.hasPlaybackPermission(id)) {
                askedOnOpen = true
                awaitingPermission = true
                val generation = permissionGeneration
                usbProbe.requestPlaybackPermission {
                    if (generation == permissionGeneration) {
                        awaitingPermission = false
                        askedOnOpen = true
                        choose(track, history, switching, bypassMechanicalGate)
                    }
                }
                return
            }
        }
        val options = _uiState.value.streaming
        fun play(chosen: LibraryTrack, reader: ReadAhead? = null) {
            if (route != null) {
                if (route !== outgoing.get()) { reader?.close(); return }
                routeToDac(chosen, if (switching) _uiState.value.positionMs else remotePosition, reader)
                return
            }
            if (switching) resumeSource = chosen.id to _uiState.value.positionMs
            if (!options.mixed && !switching) {
                _uiState.update { state ->
                    val tail = state.upNextQueue.filter { (it.videoId == null) == (track.videoId == null) }
                    state.copy(upNextQueue = tail, smartDjUpcoming = tail)
                }
            }
            playPrepared(chosen, history, reader, bypassMechanicalGate)
        }
        if (track.id.startsWith("spotify:") && track.uri == null && track.videoId == null) {
            val spotifyTrackId = track.id.removePrefix("spotify:")
            _uiState.update { it.copy(transientStatus = "Matching Spotify track…", smartDjActive = false) }
            streamJob = viewModelScope.launch {
                var reader: ReadAhead? = null
                val matched = try {
                    withContext(Dispatchers.IO) {
                        val local = localMatch(track)
                        if (local != null) {
                            local
                        } else {
                            val query = "${track.title} ${track.artist}".trim()
                            val candidates = catalogue(query, musicLogin.session)
                            val picked = candidates.firstOrNull { cand ->
                                cand.videoId != null &&
                                    cand.title.equals(track.title, ignoreCase = true)
                            } ?: candidates.firstOrNull { it.videoId != null }
                            picked?.let { ytTrack ->
                                songs.prepare(
                                    ytTrack.copy(coverUrl = ytTrack.coverUrl.ifBlank { track.coverUrl }),
                                    options,
                                    coroutineContext,
                                    musicLogin.session,
                                ) { reader = it }
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    reader?.close()
                    throw e
                } catch (_: Exception) {
                    reader?.close()
                    null
                }
                if (matched == null) {
                    reader?.close()
                    _uiState.update { it.copy(transientStatus = "No local or stream match for ${track.title}") }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        transientStatus = if (matched.videoId == null) "Playing local match" else "Streaming match",
                    )
                }
                if (matched.videoId == null) reader?.close()
                if (matched.videoId != null) refreshSavedSongCount()
                play(matched, reader.takeIf { matched.videoId != null })
                resolveSpotifyCanvasForTrack(matched, explicitSpotifyTrackId = spotifyTrackId)
            }
            return
        }
        if (track.id.startsWith("byos:")) {
            streamJob = viewModelScope.launch {
                var pending: ReadAhead? = null
                try {
                    val (prepared, reader) = withContext(Dispatchers.IO) {
                        catalogs.prepare(track).also { pending = it.second }
                    }
                    play(prepared, reader)
                    pending = null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    setTransientStatus(e.message ?: "Catalog track unavailable")
                } finally {
                    pending?.close()
                }
            }
            return
        }
        if (track.videoId == null) return play(track)
        _uiState.update { it.copy(transientStatus = "Loading song…", smartDjActive = false) }
        streamJob = viewModelScope.launch {
            var reader: ReadAhead? = null
            val prepared = try {
                withContext(Dispatchers.IO) {
                    val local = if (options.preferLocal && !switching) localMatch(track) else null
                    local ?: songs.prepare(track, options, coroutineContext, musicLogin.session) { reader = it }.let { ready ->
                        if (options.preferLocal && !switching && track.durationMs <= 0)
                            localMatch(ready) ?: ready else ready
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                reader?.close()
                throw e
            } catch (_: Exception) {
                reader?.close()
                _uiState.update { it.copy(transientStatus = "Stream unavailable") }
                return@launch
            }
            _uiState.update { it.copy(transientStatus = if (prepared.videoId == null) "Playing local" else null) }
            if (prepared.videoId == null) reader?.close()
            if (prepared.videoId != null) refreshSavedSongCount()
            play(prepared, reader.takeIf { prepared.videoId != null })
        }
    }

    private fun playPrepared(
        track: LibraryTrack,
        recordInHistory: Boolean,
        reader: ReadAhead?,
        bypassMechanicalGate: Boolean = false,
    ) {
        permissionGeneration++
        awaitingPermission = false
        pendingNative = null
        _uiState.update { it.copy(nativePrompt = false) }
        val settings = _uiState.value.settings
        if (track.codec.isDsd() && settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) {
            val device = usbProbe.playbackDeviceId()
            if (!settings.tierBUsbExclusiveEnabled || device == null || device != approvedDac || !usbProbe.hasPlaybackPermission(device)) {
                stopAndReset()
                val reason = when {
                    !settings.tierBUsbExclusiveEnabled -> "Enable Direct USB in Settings."
                    device == null -> "Connect one USB DAC or select Automatic."
                    else -> null
                }
                if (reason == null && device != null) pendingNative = track to device
                _uiState.update { it.copy(activeTrack = track, nativePrompt = reason == null,
                    directDsdPath = "Native DSD pending", dsdReport = reason,
                    transientStatus = reason ?: "Confirm exclusive USB") }
                return
            }
        }
        renegotiationJob?.cancel()
        flushListeningBuffer()
        val prevState = _uiState.value
        val prevTrack = prevState.activeTrack
        if (prevTrack != null && prevTrack.id != track.id) {
            if (recordInHistory) {
                recordPlayHistoryTrack(prevTrack)
            }
            maybeRememberCassetteSimulationPosition(prevTrack, prevState.positionMs, prevState.durationMs)
        }

        val prevWasPlayingReal = (prevState.isPlaying || prevState.playbackState is PlaybackState.RenegotiatingHardware) &&
            prevTrack != null &&
            !prevTrack.isReferenceTone &&
            !track.isReferenceTone
        val plan = GaplessPolicy.planTransition(prevTrack?.format, track.format)

        songReader?.close()
        songReader = null
        localEngine.stop()
        songReader = reader

        val source = track.videoId?.let { TrackSource.YouTubeMusic(it) } ?: TrackSource.LocalFile(path = track.uri?.toString() ?: track.title, codec = track.codec)
        corePlayer.loadSource(source, track.format)

        val stateSnapshot = _uiState.value
        val dsdMode = stateSnapshot.settings.dsdOutputMode
        val isDsdSource = track.codec.isDsd() && track.format.bitDepth == 1
        val decimatingRequested = isDsdSource && dsdMode == DsdOutputMode.PCM_DECIMATE
        corePlayer.setDsdDecimating(decimatingRequested)
        val hardwareTargetFormat = hardwareTargetFormatFor(track, stateSnapshot.settings)
        val dspChangesAudio = DspChainComposer.changesAudio(
            peqEnabled = stateSnapshot.eqEnabled,
            peqPreset = stateSnapshot.eqPreset,
            extras = stateSnapshot.dspExtras(),
        )
        val strictNative = isDsdSource && dsdMode == DsdOutputMode.NATIVE_RAW
        val allowTierA = !strictNative && stateSnapshot.settings.tierABitPerfectEnabled &&
            track.codec.isLossless() &&
            !dspChangesAudio &&
            !decimatingRequested &&
            stateSnapshot.volume >= 0.995f

        if (prevWasPlayingReal && plan == TrackTransitionPlan.RENEGOTIATE_FORMAT) {
            corePlayer.beginFormatRenegotiation(hardwareTargetFormat)
            _uiState.update {
                it.copy(
                    activeTrack = track,
                    durationMs = track.durationMs,
                    positionMs = 0L,
                    isPlaying = false,
                    playbackState = PlaybackState.RenegotiatingHardware(hardwareTargetFormat),
                    transientStatus = "Locking ${track.format.formatted()}...",
                    isMiniplayerVisible = true,
                )
            }
            resolveLyricsForTrack(track)
            resolveSpotifyCanvasForTrack(track)
            syncMediaSession(force = true)

            renegotiationJob = viewModelScope.launch {
                val tierBPrep = if (!strictNative && stateSnapshot.settings.tierBUsbExclusiveEnabled &&
                    stateSnapshot.usbDacName != null
                ) {
                    withContext(Dispatchers.IO) {
                        usbProbe.prepareConnectedDacForFormat(
                            wantFormat = track.format,
                            lockClockWithTakeover = stateSnapshot.usbTakeoverEnabled && !isDsdSource,
                            isDsd = isDsdSource,
                            dsdMode = dsdMode,
                        )
                    }
                } else null
                if (tierBPrep != null) {
                    _uiState.update { st ->
                        st.copy(
                            usbDacInfo = tierBPrep.dacInfo,
                            usbSupportedRatesHz = tierBPrep.supportedRatesHz.ifEmpty { st.usbSupportedRatesHz },
                            usbLockedRateHz = tierBPrep.lockedRateHz,
                            usbSelectedAltSummary = tierBPrep.selectedAlt?.let { alt ->
                                "alt ${alt.altSetting} · ${alt.bitResolution}b/${alt.subslotBytes}B"
                            },
                        )
                    }
                }
                val tierA = if (allowTierA) {
                    withTimeoutOrNull(RenegotiationStateMachine.RENEGOTIATION_TIMEOUT_MS) {
                        withContext(Dispatchers.IO) {
                            audioProbe.negotiateTierABitPerfect(hardwareTargetFormat, allowBitPerfect = true)
                        }
                    }
                } else null
                val fallbackFacts = audioProbe.observeActiveOutputFacts(hardwareTargetFormat)
                val observedFacts = if (tierA != null) {
                    corePlayer.completeHardwareLock(tierA.facts)
                    tierA.facts
                } else {
                    if (allowTierA) {
                        corePlayer.failHardwareRenegotiation(
                            fallbackAvailable = true,
                            fallbackFacts = fallbackFacts,
                        )
                    } else {
                        corePlayer.completeHardwareLock(fallbackFacts)
                    }
                    fallbackFacts
                }
                startPreparedTrack(
                    track = track,
                    tierA = tierA,
                    observedFacts = observedFacts,
                    bypassMechanicalGate = bypassMechanicalGate,
                )
            }
            return
        }

        if (!strictNative && !track.isReferenceTone &&
            stateSnapshot.settings.tierBUsbExclusiveEnabled &&
            stateSnapshot.usbDacName != null
        ) {
            val tierBPrep = usbProbe.prepareConnectedDacForFormat(
                wantFormat = track.format,
                lockClockWithTakeover = stateSnapshot.usbTakeoverEnabled && !isDsdSource,
                isDsd = isDsdSource,
                dsdMode = dsdMode,
            )
            if (tierBPrep != null) {
                _uiState.update { st ->
                    st.copy(
                        usbDacInfo = tierBPrep.dacInfo,
                        usbSupportedRatesHz = tierBPrep.supportedRatesHz.ifEmpty { st.usbSupportedRatesHz },
                        usbLockedRateHz = tierBPrep.lockedRateHz,
                        usbSelectedAltSummary = tierBPrep.selectedAlt?.let { alt ->
                            "alt ${alt.altSetting} · ${alt.bitResolution}b/${alt.subslotBytes}B"
                        },
                    )
                }
            }
        }
        val tierA = if (!strictNative && !track.isReferenceTone) {
            audioProbe.negotiateTierABitPerfect(hardwareTargetFormat, allowTierA)
        } else null
        val observedFacts = tierA?.facts ?: audioProbe.observeActiveOutputFacts(hardwareTargetFormat)
        corePlayer.reportOutputFacts(observedFacts)
        resolveLyricsForTrack(track)
        resolveSpotifyCanvasForTrack(track)
        startPreparedTrack(
            track = track,
            tierA = tierA,
            observedFacts = observedFacts,
            bypassMechanicalGate = bypassMechanicalGate,
        )
    }

    private fun hardwareTargetFormatFor(track: LibraryTrack, settings: UserSettings): AudioFormat {
        if (!track.codec.isDsd() || track.format.bitDepth != 1) return track.format
        if (settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) {
            return AudioFormat(track.format.sampleRate / 32, 32, track.format.channels)
        }
        return if (settings.dsdOutputMode == DsdOutputMode.PCM_DECIMATE) {
            AudioFormat(
                sampleRate = if (track.format.sampleRate % 44_100 == 0) 88_200 else 96_000,
                bitDepth = 24,
                channels = track.format.channels,
            )
        } else {
            AudioFormat(
                sampleRate = (track.format.sampleRate / 16).coerceAtLeast(176_400),
                bitDepth = 24,
                channels = track.format.channels,
            )
        }
    }

    private fun startPreparedTrack(
        track: LibraryTrack,
        tierA: AudioProbe.TierANegotiation?,
        observedFacts: OutputFacts,
        bypassMechanicalGate: Boolean = false,
    ) {
        if (outgoing.get() != null) return
        smartMemory = smartMemory.recordPlay(track)
        lastTrackedTrackId = track.id
        lastTrackedPosMs = 0L
        bufferedTrack = track
        bufferedListenMs = 0L
        val playHour = LocalTime.now().hour
        val playDate = LocalDate.now().toString()
        if (track.videoId == null || _uiState.value.settings.mergeListeningStats) statsPersistScope.launch {
            statsRepo.recordPlayStart(track, playHour, playDate)
        }

        val currentSettings = _uiState.value.settings
        val shouldGatePlayback = !bypassMechanicalGate &&
            currentSettings.playerUiStyle.isMechanicalGateStyle &&
            !track.isReferenceTone
        val allocatedGateToken = if (shouldGatePlayback) nextMechanicalGateToken++ else 0L

        _uiState.update {
            it.copy(
                activeTrack = track,
                durationMs = track.durationMs,
                positionMs = 0L,
                outputFacts = observedFacts,
                outputStatus = corePlayer.currentStatus(),
                isMiniplayerVisible = true,
                mechanicalGateToken = if (shouldGatePlayback) allocatedGateToken else it.mechanicalGateToken,
                mechanicalGateKind = if (shouldGatePlayback) MechanicalGateKind.TRACK_LOAD else MechanicalGateKind.NONE,
                isMechanicalGatePending = shouldGatePlayback,
            )
        }

        if (track.uri != null) {
            val initialPlaybackState = if (shouldGatePlayback) {
                PlaybackState.Paused(0L)
            } else {
                PlaybackState.Playing(0L, track.durationMs)
            }
            corePlayer.updatePlaybackState(initialPlaybackState)
            _uiState.update {
                it.copy(
                    isPlaying = !shouldGatePlayback,
                    playbackState = initialPlaybackState,
                )
            }
            if (!shouldGatePlayback) {
                scrobbleManager.onTrackSelected(track, track.durationMs)
            }
            discordClient.onPlaybackChanged(
                track = track,
                playing = !shouldGatePlayback,
                posMs = 0L,
                durMs = track.durationMs,
            )
            syncMediaSession(force = true)
            val current = _uiState.value
            val isDsd = track.codec.isDsd() && track.format.bitDepth == 1
            val dspChangesAudio = DspChainComposer.changesAudio(
                peqEnabled = current.eqEnabled,
                peqPreset = current.eqPreset,
                extras = current.dspExtras(),
            )
            val wantsTierBDirectPcm = !isDsd &&
                !track.isReferenceTone &&
                current.settings.tierBUsbExclusiveEnabled &&
                current.usbDacName != null &&
                !dspChangesAudio &&
                current.volume >= 0.995f
            val nativeId = if (current.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) approvedDac else null
            val directDsd = track.codec.isDsd() && current.settings.tierBUsbExclusiveEnabled &&
                (nativeId != null || current.usbTakeoverEnabled) && current.settings.dsdOutputMode != DsdOutputMode.PCM_DECIMATE
            _uiState.update { it.copy(
                directDsdPath = null,
                dsdReport = null,
                usbLockedRateHz = if (nativeId != null) null else it.usbLockedRateHz,
                outputFacts = observedFacts,
                outputStatus = corePlayer.currentStatus(),
            ) }
            val fadeIn = if (current.settings.smartTransitions && tierA == null && !directDsd) 650L else 0L
            localEngine.playUri(
                uri = track.uri,
                trackId = track.id,
                sourceCodec = track.codec,
                sourceFormat = track.format,
                dsdOutputMode = current.settings.dsdOutputMode,
                directDsd = directDsd,
                approvedDac = nativeId,
                allowDop = current.allowDopFallback,
                startPaused = shouldGatePlayback,
                onDsdReport = { report ->
                    appendProbeLog("DSD · ${track.title} · $report")
                    _uiState.update { if (it.activeTrack?.id == track.id) it.copy(dsdReport = report) else it }
                },
                onUsbDsd = { path, rate, bits ->
                    appendProbeLog("$path · ${track.format.sampleRate} Hz source · $rate Hz USB clock · $bits bit")
                    val facts = observedFacts.copy(
                        deviceType = app.dazzit.player.core.OutputDeviceType.USB_DAC,
                        mixerBehaviorGranted = app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT,
                        actualFormat = AudioFormat(rate, bits, 2),
                        verification = app.dazzit.player.core.Verification.ASSUMED,
                        volumeMode = app.dazzit.player.core.VolumeMode.HARDWARE,
                        effectsActive = false,
                    )
                    corePlayer.setDsdDecimating(false)
                    corePlayer.reportOutputFacts(facts)
                    _uiState.update { it.copy(directDsdPath = "$path · $rate Hz USB", dsdReport = "Checking USB packets…", usbLockedRateHz = rate,
                        usbSelectedAltSummary = path, outputFacts = facts, outputStatus = corePlayer.currentStatus(),
                        transientStatus = "$path · $rate Hz") }
                },
                fadeInMs = fadeIn,
                tierABitPerfectEncoding = tierA?.androidEncoding,
                tierASampleRate = tierA?.negotiatedFormat?.sampleRate ?: 0,
                tierAChannels = tierA?.negotiatedFormat?.channels ?: 0,
                usbDirectOpener = if (wantsTierBDirectPcm) {
                    {
                        when (
                            val opened = UsbDirectPcmSink.open(
                                context = getApplication(),
                                sampleRateHz = track.format.sampleRate,
                                bitDepth = track.format.bitDepth,
                                channels = track.format.channels,
                                useFeedback = true,
                            )
                        ) {
                            is UsbDirectPcmSink.OpenResult.Ready -> {
                                val sink = opened.sink
                                val directFacts = OutputFacts(
                                    deviceId = sink.deviceId,
                                    deviceType = OutputDeviceType.USB_DAC,
                                    mixerBehaviorGranted = app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT,
                                    actualFormat = track.format,
                                    effectsActive = false,
                                    volumeMode = app.dazzit.player.core.VolumeMode.HARDWARE,
                                    verification = app.dazzit.player.core.Verification.VERIFIED,
                                )
                                mainHandler.post {
                                    appendProbeLog("Tier B USB PCM · ${track.format.formatted()} · alt ${sink.activeAltSetting?.altSetting ?: "-"}")
                                    corePlayer.reportOutputFacts(directFacts)
                                    _uiState.update {
                                        if (it.activeTrack?.id == track.id) {
                                            it.copy(
                                                usbLockedRateHz = track.format.sampleRate,
                                                outputFacts = directFacts,
                                                outputStatus = corePlayer.currentStatus(),
                                            )
                                        } else it
                                    }
                                    syncMediaSession(force = true)
                                }
                                sink
                            }
                            is UsbDirectPcmSink.OpenResult.Unavailable -> {
                                if (tierA == null) {
                                    mainHandler.post {
                                        appendProbeLog("Tier B PCM fallback · ${opened.reason}")
                                        _uiState.update {
                                            if (it.activeTrack?.id == track.id) {
                                                it.copy(transientStatus = "Direct USB unavailable (${opened.reason}) — AudioTrack")
                                            } else it
                                        }
                                    }
                                }
                                null
                            }
                        }
                    }
                } else null,
                onUsbFallback = { reason ->
                    mainHandler.post {
                        appendProbeLog("Tier B PCM fallback · $reason")
                        val audioFacts = audioProbe.observeActiveOutputFacts(track.format)
                        corePlayer.reportOutputFacts(audioFacts)
                        _uiState.update {
                            if (it.activeTrack?.id == track.id) {
                                it.copy(
                                    outputFacts = audioFacts,
                                    outputStatus = corePlayer.currentStatus(),
                                    transientStatus = reason,
                                )
                            } else it
                        }
                    }
                },
                gaplessBridge = if (currentSettings.gaplessPlaybackEnabled &&
                    !currentSettings.playerUiStyle.isMechanicalGateStyle &&
                    track.videoId == null && !track.id.startsWith("byos:")
                ) gaplessBridge else null,
                streamSource = songReader?.let { RangeSource(it, true) },
                startPositionMs = track.cueStartMs,
                endPositionMs = track.cueEndMs,
                onOpusDecoded = { rate ->
                    _uiState.update { it.copy(opusReport = "Decoded · $rate Hz") }
                },
                onDsdPathSelected = { decimating, transportFmt ->
                    val route = if (decimating) "Filtered PCM" else "Android DoP"
                    val details = "$route · ${transportFmt.sampleRate} Hz"
                    appendProbeLog("DSD · ${track.title} · $details · Android output")
                    _uiState.update { it.copy(directDsdPath = details, dsdReport = "Android · USB CRC unavailable",
                        usbLockedRateHz = null, usbSelectedAltSummary = null) }
                    corePlayer.setDsdDecimating(decimating)
                    val freshFacts = audioProbe.observeActiveOutputFacts(
                        activeFormat = transportFmt,
                        hardwareVolumeBypassed = !decimating && tierA != null,
                        tierAActiveEncoding = if (!decimating) tierA?.androidEncoding else null,
                    )
                    corePlayer.reportOutputFacts(freshFacts)
                    _uiState.update { st ->
                        st.copy(
                            outputFacts = freshFacts,
                            outputStatus = corePlayer.currentStatus(),
                        )
                    }
                    mainHandler.post { syncMediaSession(force = true) }
                },
                onTierChanged = { isBitPerfect, encoding, sampleRate, channels ->
                    val currentActive = _uiState.value.activeTrack ?: track
                    val reportedFmt = if (currentActive.codec.isDsd() && sampleRate > 0 && channels > 0) {
                        val bits = when (encoding) {
                            android.media.AudioFormat.ENCODING_PCM_16BIT -> 16
                            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            else -> 32
                        }
                        AudioFormat(sampleRate = sampleRate, bitDepth = bits, channels = channels)
                    } else {
                        currentActive.format
                    }
                    val freshFacts = audioProbe.observeActiveOutputFacts(
                        activeFormat = reportedFmt,
                        hardwareVolumeBypassed = isBitPerfect,
                        tierAActiveEncoding = if (isBitPerfect) encoding else null,
                    )
                    corePlayer.reportOutputFacts(freshFacts)
                    _uiState.update { st ->
                        st.copy(
                            outputFacts = freshFacts,
                            outputStatus = corePlayer.currentStatus(),
                        )
                    }
                    syncMediaSession(force = true)
                },
                onStreamStats = { bufMs, underruns ->
                    mainHandler.post {
                        corePlayer.reportStreamStats(bufMs, underruns)
                    }
                },
                onPosition = { pos, dur ->
                    val currentActive = _uiState.value.activeTrack ?: track
                    if (lastTrackedTrackId == currentActive.id) {
                        val delta = pos - lastTrackedPosMs
                        lastTrackedPosMs = pos
                        if (delta in 1L..2_500L) {
                            bufferedListenMs += delta
                            if (bufferedListenMs >= 5_000L) {
                                flushListeningBuffer()
                            }
                        }
                    }
                    val effectiveDur = if (dur > 0) dur else currentActive.durationMs
                    val liveSt = _uiState.value
                    if (liveSt.isPlaying && !liveSt.isMechanicalGatePending) {
                        scrobbleManager.onPositionProgress(currentActive, pos, effectiveDur)
                        val posState = PlaybackState.Playing(pos, effectiveDur)
                        corePlayer.updatePlaybackState(posState)
                        _uiState.update {
                            it.copy(
                                positionMs = pos,
                                durationMs = effectiveDur,
                                playbackState = posState,
                            )
                        }
                        syncMediaSession(force = false)
                        persistPlaybackCheckpoint(force = false)
                    } else if (effectiveDur > 0L && liveSt.durationMs != effectiveDur) {
                        _uiState.update { it.copy(durationMs = effectiveDur) }
                    }
                },
                onCompleted = { mainHandler.post {
                    if (outgoing.get() != null) return@post
                    if (streamJob?.isActive == true) {
                        corePlayer.updatePlaybackState(PlaybackState.Stopped)
                        _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
                        syncMediaSession(force = true)
                    } else onTrackFinished()
                } },
                onError = { msg ->
                    mainHandler.post {
                        appendProbeLog("Playback error: $msg")
                        corePlayer.updatePlaybackState(PlaybackState.Stopped)
                        _uiState.update {
                            it.copy(
                                isPlaying = false,
                                playbackState = PlaybackState.Stopped,
                                directDsdPath = if (track.codec.isDsd()) "Stopped" else null,
                                usbLockedRateHz = null,
                                transientStatus = msg,
                            )
                        }
                        syncMediaSession(force = true)
                    }
                },
            )
            resumeSource?.takeIf { it.first == track.id }?.let { seekTo(it.second) }
            resumeSource = null
            persistPlaybackCheckpoint(force = true)
            prefetchUpcomingStreamTrack()
        } else if (shouldGatePlayback) {
            val pausedState = PlaybackState.Paused(0L)
            corePlayer.updatePlaybackState(pausedState)
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = pausedState,
                )
            }
            syncMediaSession(force = true)
        }
        if (shouldGatePlayback && !isPlayerScreenExpanded) {
            scheduleMiniplayerMechanicalGate(
                token = allocatedGateToken,
                style = currentSettings.playerUiStyle,
                animationsEnabled = currentSettings.animationsEnabled,
            )
        }
    }

    fun addAndPlayUri(uri: Uri) {
        takePersistablePermission(uri)
        val info = localEngine.inspectUri(uri)
        val nowMs = System.currentTimeMillis()
        val track = LibraryTrack(
            id = uri.toString(),
            title = info.title,
            artist = info.artist,
            album = info.album,
            albumArtist = info.albumArtist,
            codec = info.codec,
            format = info.format,
            durationMs = info.durationMs,
            bitrateKbps = info.bitrateKbps,
            uri = uri,
            addedAtMs = nowMs,
        )
        _uiState.update { state ->
            val updated = (listOf(track) + state.queue.filterNot { it.id == track.id })
            state.copy(
                queue = updated,
                homePlaylists = SmartAudioEngine.generateHomePlaylists(updated),
            )
        }
        persistCurrentQueueSnapshot()
        selectTrackAndPlay(track)
    }

    fun addUrisToLibrary(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach(::takePersistablePermission)
        val nowMs = System.currentTimeMillis()
        val added = uris.mapNotNull { uri ->
            val info = localEngine.inspectUri(uri)
            if (!info.audioDetected) return@mapNotNull null
            LibraryTrack(
                id = uri.toString(),
                title = info.title,
                artist = info.artist,
                album = info.album,
                albumArtist = info.albumArtist,
                codec = info.codec,
                format = info.format,
                durationMs = info.durationMs,
                bitrateKbps = info.bitrateKbps,
                uri = uri,
                addedAtMs = nowMs,
            )
        }
        _uiState.update { state ->
            val existingIds = added.map { it.id }.toSet()
            val updated = added + state.queue.filterNot { it.id in existingIds }
            state.copy(
                queue = updated,
                homePlaylists = SmartAudioEngine.generateHomePlaylists(updated),
                transientStatus = "Added ${added.size} file${if (added.size == 1) "" else "s"}",
            )
        }
        persistCurrentQueueSnapshot()
        if (_uiState.value.activeTrack == null && added.isNotEmpty()) {
            selectTrackAndPlay(added.first())
        }
        triggerAutoMetadataEnrichmentIfEnabled(added)
    }

    fun addFolderToLibrary(treeUri: Uri, depth: LibraryScanDepth) {
        takePersistablePermission(treeUri)
        val folderUriStr = treeUri.toString()
        val label = folderLabelFromTreeUri(treeUri)
        val existingFolders = indexState.folderEntries
        val updatedFolders = if (existingFolders.any { it.uriString == folderUriStr }) {
            existingFolders
        } else {
            existingFolders + LibraryFolderEntry(uriString = folderUriStr, displayName = label)
        }
        indexState = indexState.copy(folderEntries = updatedFolders)
        _uiState.update { it.copy(libraryFolders = updatedFolders) }
        runLibraryScan(
            foldersOverride = updatedFolders,
            includeStorageOverride = indexState.includeAllStorage,
            depth = depth,
            reasonLabel = label,
        )
    }

    fun removeFolderFromLibrary(uriString: String) {
        val updatedFolders = indexState.folderEntries.filterNot { it.uriString == uriString }
        indexState = indexState.copy(folderEntries = updatedFolders)
        _uiState.update { it.copy(libraryFolders = updatedFolders) }
        runLibraryScan(
            foldersOverride = updatedFolders,
            includeStorageOverride = indexState.includeAllStorage,
            depth = LibraryScanDepth.QUICK,
            reasonLabel = "Removed folder",
        )
    }

    fun scanLibrary(depth: LibraryScanDepth) {
        val folders = indexState.folderEntries
        val includeStorage = indexState.includeAllStorage
        if (folders.isEmpty() && !includeStorage) {
            val existingTracks = buildPersistedFromCurrentQueue()
            if (existingTracks.none { !it.isReferenceTone }) {
                _uiState.update {
                    it.copy(transientStatus = "Add files, a folder, or scan storage first")
                }
                return
            }
            if (depth == LibraryScanDepth.FULL) {
                runManualTracksRefresh(existingTracks)
            } else {
                val now = System.currentTimeMillis()
                indexState = indexState.copy(lastScanEpochMs = now, tracks = existingTracks)
                statsPersistScope.launch { libraryIndexRepo.save(indexState) }
                _uiState.update {
                    it.copy(
                        lastScanEpochMs = now,
                        transientStatus = "Library checked · ${existingTracks.count { t -> !t.isReferenceTone }} tracks",
                    )
                }
            }
            return
        }
        runLibraryScan(
            foldersOverride = folders,
            includeStorageOverride = includeStorage,
            depth = depth,
            reasonLabel = depth.title,
        )
    }

    fun scanAllStorage(depth: LibraryScanDepth) {
        val app = getApplication<Application>()
        if (!LibraryScanner.hasAllStorageAudioPermission(app)) {
            _uiState.update {
                it.copy(transientStatus = "Audio storage permission required")
            }
            return
        }
        indexState = indexState.copy(includeAllStorage = true)
        _uiState.update { it.copy(includeAllStorageInIndex = true) }
        runLibraryScan(
            foldersOverride = indexState.folderEntries,
            includeStorageOverride = true,
            depth = depth,
            reasonLabel = "All Storage",
        )
    }

    private fun runManualTracksRefresh(existingTracks: List<PersistedLibraryTrack>) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            scanMutex.withLock {
                _uiState.update {
                    it.copy(isScanningLibrary = true, scanProgressLabel = "Inspecting library files...")
                }
                val refreshed = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    val inspectSemaphore = Semaphore(permits = 6)
                    coroutineScope {
                        existingTracks.mapNotNull { rec ->
                            if (rec.isReferenceTone) return@mapNotNull null
                            val uri = rec.uriString?.let { Uri.parse(it) } ?: return@mapNotNull null
                            rec to uri
                        }.map { (rec, uri) ->
                            async {
                                val info = inspectSemaphore.withPermit {
                                    localEngine.inspectUri(uri)
                                }
                                PersistedLibraryTrack.fromLibraryTrack(
                                    track = LibraryTrack(
                                        id = rec.id,
                                        title = info.title,
                                        artist = info.artist,
                                        album = info.album,
                                        albumArtist = info.albumArtist,
                                        codec = info.codec,
                                        format = info.format,
                                        durationMs = info.durationMs,
                                        bitrateKbps = info.bitrateKbps,
                                        uri = uri,
                                        addedAtMs = rec.addedAtMs,
                                        cueStartMs = rec.cueStartMs,
                                        cueEndMs = rec.cueEndMs,
                                    ),
                                    sourceTag = rec.sourceTag,
                                    lastModifiedMs = rec.lastModifiedMs,
                                )
                            }
                        }.awaitAll()
                    }
                }
                val finalRecords = refreshed
                val now = System.currentTimeMillis()
                indexState = indexState.copy(lastScanEpochMs = now, tracks = finalRecords)
                libraryIndexRepo.save(indexState)
                val uiTracks = finalRecords.map { it.toLibraryTrack() }
                _uiState.update {
                    it.copy(
                        queue = uiTracks,
                        homePlaylists = SmartAudioEngine.generateHomePlaylists(uiTracks),
                        isScanningLibrary = false,
                        scanProgressLabel = null,
                        lastScanEpochMs = now,
                        transientStatus = "Full Rescan complete · ${uiTracks.count { t -> !t.isReferenceTone }} tracks",
                    )
                }
                triggerAutoMetadataEnrichmentIfEnabled(uiTracks)
            }
        }
    }

    private fun runLibraryScan(
        foldersOverride: List<LibraryFolderEntry>,
        includeStorageOverride: Boolean,
        depth: LibraryScanDepth,
        reasonLabel: String,
        silent: Boolean = false,
    ) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            scanMutex.withLock {
                _uiState.update {
                    it.copy(
                        isScanningLibrary = true,
                        scanProgressLabel = if (silent) null else "Scanning $reasonLabel...",
                    )
                }
                val scanStartNs = System.nanoTime()
                val currentPersisted = buildPersistedFromCurrentQueue()
                val outcome = LibraryScanner.scanSources(
                    context = getApplication(),
                    localEngine = localEngine,
                    folders = foldersOverride,
                    includeAllStorage = includeStorageOverride,
                    existingTracks = currentPersisted,
                    depth = depth,
                    onProgress = { prog ->
                        if (!silent) {
                            _uiState.update { st -> st.copy(scanProgressLabel = prog.stageLabel) }
                        }
                    },
                )
                PerformanceTelemetry.recordOperation(
                    feature = "Library Scan (${depth.title})",
                    durationMs = (System.nanoTime() - scanStartNs) / 1_000_000f,
                )
                val finalRecords = outcome.tracks
                val now = System.currentTimeMillis()
                indexState = indexState.copy(
                    folderEntries = foldersOverride,
                    includeAllStorage = includeStorageOverride,
                    lastScanEpochMs = now,
                    tracks = finalRecords,
                )
                libraryIndexRepo.save(indexState)

                val uiTracks = finalRecords.map { it.toLibraryTrack() }
                val byId = uiTracks.associateBy { it.id }
                val realCount = uiTracks.count { !it.isReferenceTone }
                val summaryMsg = when {
                    silent -> null
                    outcome.addedCount > 0 -> "$reasonLabel · +${outcome.addedCount} ($realCount tracks)"
                    else -> "$reasonLabel · $realCount tracks"
                }
                _uiState.update { state ->
                    val active = state.activeTrack
                    val refreshSelection = active != null && !state.isPlaying &&
                        state.playbackState is PlaybackState.Stopped && currentPersisted.any { it.id == active.id }
                    val selected = if (refreshSelection) byId[active?.id] else active
                    state.copy(
                        activeTrack = selected,
                        durationMs = if (refreshSelection) selected?.durationMs ?: 0L else state.durationMs,
                        queue = uiTracks,
                        homePlaylists = SmartAudioEngine.generateHomePlaylists(uiTracks),
                        libraryFolders = foldersOverride,
                        includeAllStorageInIndex = includeStorageOverride,
                        isScanningLibrary = false,
                        scanProgressLabel = null,
                        lastScanEpochMs = now,
                        transientStatus = summaryMsg ?: state.transientStatus,
                    )
                }
                if (_uiState.value.activeTrack == null && uiTracks.firstOrNull { !it.isReferenceTone } != null) {
                    val firstReal = uiTracks.first { !it.isReferenceTone }
                    _uiState.update { it.copy(activeTrack = firstReal, durationMs = firstReal.durationMs) }
                }
                triggerAutoMetadataEnrichmentIfEnabled(uiTracks)
            }
        }
    }

    private fun maybeRunScheduledRescan() {
        val settings = _uiState.value.settings
        val intervalMs = rescanIntervalMillis(settings.rescanIntervalValue, settings.rescanIntervalUnit)
        if (intervalMs <= 0L) return
        val hasIndexedSources = indexState.folderEntries.isNotEmpty() || indexState.includeAllStorage
        if (!hasIndexedSources) return
        val last = indexState.lastScanEpochMs
        if (last <= 0L || (System.currentTimeMillis() - last) >= intervalMs) {
            runLibraryScan(
                foldersOverride = indexState.folderEntries,
                includeStorageOverride = indexState.includeAllStorage,
                depth = LibraryScanDepth.QUICK,
                reasonLabel = "Auto-Rescan",
                silent = true,
            )
        }
    }

    private fun persistCurrentQueueSnapshot() {
        val records = buildPersistedFromCurrentQueue()
        indexState = indexState.copy(tracks = records)
        statsPersistScope.launch { libraryIndexRepo.save(indexState) }
    }

    private fun buildPersistedFromCurrentQueue(): List<PersistedLibraryTrack> {
        val prevById = indexState.tracks.associateBy { it.id }
        return _uiState.value.queue.filter { it.uri != null && it.videoId == null && !it.id.startsWith("byos:") }.map { track ->
            val old = prevById[track.id]
            PersistedLibraryTrack.fromLibraryTrack(
                track = track,
                sourceTag = old?.sourceTag ?: "manual",
                lastModifiedMs = old?.lastModifiedMs ?: 0L,
            )
        }
    }

    private fun takePersistablePermission(uri: Uri) {
        try {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: Exception) {
        }
    }

    fun playPlaylist(playlist: SmartPlaylist) {
        val first = playlist.tracks.firstOrNull() ?: return
        val remaining = playlist.tracks.drop(1)
        _uiState.update {
            it.copy(
                smartDjActive = false,
                smartDjChapterTitle = playlist.title,
                smartDjNote = playlist.subtitle,
                smartDjUpcoming = remaining,
                upNextQueue = remaining,
                transientStatus = playlist.title,
            )
        }
        selectTrackAndPlay(first)
    }

    fun playTrackList(tracks: List<LibraryTrack>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        val ordered = if (shuffle) {
            tracks.shuffled()
        } else {
            val safeStart = startIndex.coerceIn(0, tracks.lastIndex)
            tracks.drop(safeStart)
        }
        val first = ordered.firstOrNull() ?: return
        val remaining = ordered.drop(1)
        _uiState.update {
            it.copy(
                smartDjActive = false,
                upNextQueue = remaining,
                smartDjUpcoming = remaining,
            )
        }
        selectTrackAndPlay(first)
    }

    fun playNext(track: LibraryTrack) {
        _uiState.update { state ->
            val anchor = state.activeTrack ?: state.upNextQueue.firstOrNull()
            if (!state.streaming.mixed && anchor != null && (anchor.videoId == null) != (track.videoId == null))
                return@update state.copy(transientStatus = "Enable Mixed Queue")
            val filtered = state.upNextQueue.filterNot { it.id == track.id }
            val nextQueue = listOf(track) + filtered
            state.copy(
                upNextQueue = nextQueue,
                smartDjUpcoming = nextQueue,
                transientStatus = "Playing next",
            )
        }
    }

    fun enqueueTrack(track: LibraryTrack) {
        _uiState.update { state ->
            val anchor = state.activeTrack ?: state.upNextQueue.firstOrNull()
            if (!state.streaming.mixed && anchor != null && (anchor.videoId == null) != (track.videoId == null))
                return@update state.copy(transientStatus = "Enable Mixed Queue")
            val filtered = state.upNextQueue.filterNot { it.id == track.id }
            val nextQueue = filtered + track
            state.copy(
                upNextQueue = nextQueue,
                smartDjUpcoming = nextQueue,
                transientStatus = "Added to queue",
            )
        }
    }

    fun playFromUpNext(index: Int) {
        val current = _uiState.value.upNextQueue
        if (index !in current.indices) return
        val chosen = current[index]
        val remaining = current.drop(index + 1)
        _uiState.update {
            it.copy(
                upNextQueue = remaining,
                smartDjUpcoming = remaining,
            )
        }
        selectTrackAndPlay(chosen)
    }

    fun removeFromUpNext(index: Int) {
        _uiState.update { state ->
            if (index !in state.upNextQueue.indices) return@update state
            val updated = state.upNextQueue.toMutableList().apply { removeAt(index) }
            state.copy(upNextQueue = updated, smartDjUpcoming = updated)
        }
    }

    fun moveUpNext(fromIndex: Int, toIndex: Int) {
        _uiState.update { state ->
            val list = state.upNextQueue.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) {
                return@update state
            }
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            state.copy(upNextQueue = list, smartDjUpcoming = list)
        }
    }

    fun clearUpNext() {
        _uiState.update {
            it.copy(
                upNextQueue = emptyList(),
                smartDjUpcoming = emptyList(),
                smartDjActive = false,
            )
        }
    }

    fun removeTrackFromLibrary(track: LibraryTrack) {
        if (track.isReferenceTone) return
        _uiState.update { state ->
            val updatedQueue = state.queue.filterNot { it.id == track.id }
            val updatedUpNext = state.upNextQueue.filterNot { it.id == track.id }
            val updatedPlaylists = state.customPlaylists.map { pl ->
                pl.copy(trackIds = pl.trackIds.filterNot { it == track.id })
            }
            statsPersistScope.launch { playlistRepo.save(updatedPlaylists) }
            state.copy(
                queue = updatedQueue,
                homePlaylists = SmartAudioEngine.generateHomePlaylists(updatedQueue),
                upNextQueue = updatedUpNext,
                smartDjUpcoming = updatedUpNext,
                customPlaylists = updatedPlaylists,
                transientStatus = "Removed from library",
            )
        }
        persistCurrentQueueSnapshot()
    }

    // ---- Custom Local Playlists ----

    fun createPlaylist(name: String, initialTracks: List<LibraryTrack> = emptyList()) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val newPl = CustomPlaylist(
            id = "pl_${System.currentTimeMillis()}_${clean.hashCode()}",
            name = clean,
            trackIds = initialTracks.map { it.id }.distinct(),
        )
        _uiState.update { state ->
            val updated = listOf(newPl) + state.customPlaylists
            statsPersistScope.launch { playlistRepo.save(updated) }
            state.copy(
                customPlaylists = updated,
                transientStatus = "Created $clean",
            )
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        _uiState.update { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id == playlistId) pl.copy(name = clean) else pl
            }
            statsPersistScope.launch { playlistRepo.save(updated) }
            state.copy(customPlaylists = updated)
        }
    }

    fun toggleLikeTrack(track: LibraryTrack? = _uiState.value.activeTrack) {
        val target = track ?: return
        _uiState.update { state ->
            val currentLikes = state.settings.likedTrackIds
            val nowLiked = target.id !in currentLikes
            val updatedLikes = if (nowLiked) currentLikes + target.id else currentLikes - target.id
            state.copy(
                settings = state.settings.copy(likedTrackIds = updatedLikes),
                transientStatus = if (nowLiked) "Liked · ${target.title}" else "Removed like · ${target.title}",
            )
        }
        viewModelScope.launch { settingsRepo.toggleTrackLiked(target.id) }
    }

    fun deletePlaylist(playlistId: String) {
        _uiState.update { state ->
            val updated = state.customPlaylists.filterNot { it.id == playlistId }
            statsPersistScope.launch { playlistRepo.save(updated) }
            state.copy(customPlaylists = updated, transientStatus = "Deleted playlist")
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: LibraryTrack) {
        _uiState.update { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id == playlistId && track.id !in pl.trackIds) {
                    pl.copy(trackIds = pl.trackIds + track.id)
                } else pl
            }
            statsPersistScope.launch { playlistRepo.save(updated) }
            val plName = updated.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
            state.copy(customPlaylists = updated, transientStatus = "Added to $plName")
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        _uiState.update { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id == playlistId) pl.copy(trackIds = pl.trackIds.filterNot { it == trackId }) else pl
            }
            statsPersistScope.launch { playlistRepo.save(updated) }
            state.copy(customPlaylists = updated)
        }
    }

    fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        _uiState.update { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id != playlistId) pl
                else {
                    val list = pl.trackIds.toMutableList()
                    if (fromIndex in list.indices && toIndex in list.indices && fromIndex != toIndex) {
                        val moved = list.removeAt(fromIndex)
                        list.add(toIndex, moved)
                    }
                    pl.copy(trackIds = list)
                }
            }
            statsPersistScope.launch { playlistRepo.save(updated) }
            state.copy(customPlaylists = updated)
        }
    }

    fun importPlaylistUri(uri: Uri) {
        takePersistablePermission(uri)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val displayName = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment
            }
            val rawText = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (rawText.isNullOrBlank()) {
                setTransientStatus("Could not read playlist file")
                return@launch
            }
            val parsed = PlaylistCodec.parse(rawText, displayName)
            val matched = PlaylistCodec.matchPlaylistTracks(parsed, _uiState.value.queue)
            if (matched.isEmpty()) {
                setTransientStatus("No indexed tracks matched ${parsed.name} (${parsed.format.label})")
                return@launch
            }
            val newPl = CustomPlaylist(
                id = "pl_${System.currentTimeMillis()}_${parsed.name.hashCode()}",
                name = parsed.name,
                trackIds = matched.map { it.id }.distinct(),
            )
            _uiState.update { state ->
                val existingIds = state.queue.mapTo(HashSet()) { it.id }
                val newCueSlices = matched.filter { it.id !in existingIds }
                val updatedQueue = if (newCueSlices.isEmpty()) state.queue else state.queue + newCueSlices
                val updatedPlaylists = listOf(newPl) + state.customPlaylists
                statsPersistScope.launch { playlistRepo.save(updatedPlaylists) }
                state.copy(
                    queue = updatedQueue,
                    homePlaylists = if (newCueSlices.isEmpty()) state.homePlaylists else SmartAudioEngine.generateHomePlaylists(updatedQueue),
                    customPlaylists = updatedPlaylists,
                    transientStatus = "Imported ${parsed.name} (${matched.size} tracks · ${parsed.format.extension.uppercase()})",
                )
            }
            if (parsed.format == PlaylistFormat.CUE) {
                persistCurrentQueueSnapshot()
            }
        }
    }

    fun exportPlaylistToUri(
        playlistName: String,
        tracks: List<LibraryTrack>,
        format: PlaylistFormat,
        targetUri: Uri,
    ) {
        viewModelScope.launch {
            val payload = PlaylistCodec.export(playlistName, tracks, format)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(targetUri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    true
                }.getOrDefault(false)
            }
            setTransientStatus(
                if (ok) "Exported $playlistName.${format.extension}" else "Playlist export failed"
            )
        }
    }

    // ---- Lyrics ----

    fun loadLrcFileForActiveTrack(lrcUri: Uri) {
        takePersistablePermission(lrcUri)
        val track = _uiState.value.activeTrack ?: return
        customLrcUris[track.id] = lrcUri
        viewModelScope.launch {
            settingsRepo.saveCustomLrcUri(track.id, lrcUri.toString())
        }
        resolveLyricsForTrack(track)
    }

    fun refreshLyricsForActiveTrack() {
        val track = _uiState.value.activeTrack ?: return
        resolveLyricsForTrack(
            track = track,
            forceOnlineOnly = true,
            promptOnFailure = true,
        )
    }

    fun searchLyricsWithMetadata(title: String, artist: String, album: String) {
        val track = _uiState.value.activeTrack ?: return
        val providers = _uiState.value.settings.lyricsProviders
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLyrics = true) }
            val resolved = LyricsResolver.searchOnlineWithMetadata(
                context = getApplication(),
                track = track,
                titleOverride = title,
                artistOverride = artist,
                albumOverride = album,
                providers = providers,
            )
            if (_uiState.value.activeTrack?.id == track.id) {
                _uiState.update { st ->
                    st.copy(
                        activeLyrics = resolved ?: st.activeLyrics,
                        isLoadingLyrics = false,
                        lyricsLookupFailedPromptToken = if (resolved == null) {
                            st.lyricsLookupFailedPromptToken + 1
                        } else {
                            st.lyricsLookupFailedPromptToken
                        },
                        transientStatus = if (resolved != null) {
                            "Lyrics loaded (${resolved.sourceLabel})"
                        } else {
                            "No verified lyrics match found"
                        },
                    )
                }
                if (resolved != null && _uiState.value.settings.autoRomanizeLyrics) {
                    LyricsRomanizer.romanizeLines(resolved.lines.map { it.text })
                }
            }
        }
    }

    private fun resolveLyricsForTrack(
        track: LibraryTrack,
        forceOnlineOnly: Boolean = false,
        promptOnFailure: Boolean = false,
    ) {
        lyricsJob?.cancel()
        val settings = _uiState.value.settings
        val overrideUri = customLrcUris[track.id]
            ?: settings.customLrcUris[track.id]?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val onlineEnabled = settings.onlineLyricsEnabled
        val providers = settings.lyricsProviders
        lyricsJob = viewModelScope.launch {
            _uiState.update { st ->
                st.copy(
                    isLoadingLyrics = true,
                    activeLyrics = if (forceOnlineOnly) st.activeLyrics else null,
                )
            }
            val resolved = LyricsResolver.resolveForTrack(
                context = getApplication(),
                track = track,
                lrcUriOverride = overrideUri,
                onlineEnabled = onlineEnabled,
                providers = providers,
                forceOnlineOnly = forceOnlineOnly,
            )
            if (_uiState.value.activeTrack?.id == track.id) {
                val activeResolved = resolved ?: stLyricsFallback(forceOnlineOnly)
                _uiState.update { st ->
                    val failedRefresh = promptOnFailure && resolved == null
                    st.copy(
                        activeLyrics = activeResolved,
                        isLoadingLyrics = false,
                        lyricsLookupFailedPromptToken = if (failedRefresh) {
                            st.lyricsLookupFailedPromptToken + 1
                        } else {
                            st.lyricsLookupFailedPromptToken
                        },
                        transientStatus = when {
                            forceOnlineOnly && resolved != null -> "Lyrics refreshed (${resolved.sourceLabel})"
                            failedRefresh -> "No verified lyrics found · Edit tags to retry"
                            else -> st.transientStatus
                        },
                    )
                }
                if (activeResolved != null && _uiState.value.settings.autoRomanizeLyrics) {
                    LyricsRomanizer.romanizeLines(activeResolved.lines.map { it.text })
                }
            }
        }
    }

    private fun stLyricsFallback(keepExisting: Boolean): TrackLyrics? =
        if (keepExisting) _uiState.value.activeLyrics else null

    fun startSmartDj(seedTracks: List<LibraryTrack>? = null, moodPivotDelta: Int = 0) {
        val state = _uiState.value
        val pool = (seedTracks ?: state.queue).ifEmpty { state.queue }
        if (pool.isEmpty()) return

        smartDjMoodPivot += moodPivotDelta
        val djSet = SmartAudioEngine.buildSmartDjSet(
            pool = pool,
            currentTrack = state.activeTrack,
            memory = smartMemory,
            moodPivot = smartDjMoodPivot,
        )
        val lead = djSet.queue.firstOrNull() ?: return
        val upcoming = djSet.queue.drop(1)

        _uiState.update {
            it.copy(
                playbackMode = PlaybackMode.SMART_DJ,
                smartDjActive = true,
                smartDjChapterTitle = djSet.chapterTitle,
                smartDjNote = djSet.curatorNote,
                smartDjUpcoming = upcoming,
                upNextQueue = upcoming,
                transientStatus = "Smart DJ · ${djSet.chapterTitle}",
            )
        }

        selectTrackAndPlay(lead)
        maybeSpeakDjTransition(djSet.spokenCue)
    }

    fun pivotSmartDj() {
        startSmartDj(seedTracks = _uiState.value.queue, moodPivotDelta = 1)
    }

    fun togglePlayPause(bypassMechanicalGate: Boolean = false) {
        if (dacItRx.get() != null) return controlDacIt(if (_uiState.value.isPlaying) CMD_PAUSE else CMD_PLAY)
        if (outgoing.get() != null) return toggleSenderPause()
        streamJob?.cancel()
        val state = _uiState.value
        val track = state.activeTrack
        if (track == null) {
            state.queue.firstOrNull()?.let {
                selectTrackAndPlay(it, bypassMechanicalGate = bypassMechanicalGate)
            }
            return
        }
        if (state.isPlaying) {
            cancelMechanicalGate()
            if (track.id.startsWith("peer:")) {
                pcmReceiverOutput.pause()
                val pausedState = PlaybackState.Paused(state.positionMs)
                corePlayer.updatePlaybackState(pausedState)
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        playbackState = pausedState,
                    )
                }
                discordClient.onPlaybackChanged(track, playing = false, posMs = state.positionMs, durMs = state.durationMs)
                syncMediaSession(force = true)
                return
            }
            flushListeningBuffer()
            localEngine.pause()
            smartDjVoice.stopSpeaking()
            localEngine.setDuckGain(1.0f)
            val pausedState = PlaybackState.Paused(state.positionMs)
            corePlayer.updatePlaybackState(pausedState)
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Paused(it.positionMs),
                )
            }
            discordClient.onPlaybackChanged(track, playing = false, posMs = state.positionMs, durMs = state.durationMs)
            syncMediaSession(force = true)
            persistPlaybackCheckpoint(force = true)
            return
        }

        if (state.isMechanicalGatePending && !bypassMechanicalGate) {
            cancelMechanicalGate()
            return
        }

        if (!bypassMechanicalGate && state.settings.playerUiStyle.isMechanicalGateStyle && !track.isReferenceTone) {
            val gateToken = nextMechanicalGateToken++
            _uiState.update {
                it.copy(
                    mechanicalGateToken = gateToken,
                    mechanicalGateKind = MechanicalGateKind.RESUME,
                    isMechanicalGatePending = true,
                )
            }
            if (!isPlayerScreenExpanded) {
                scheduleMiniplayerMechanicalGate(
                    token = gateToken,
                    style = state.settings.playerUiStyle,
                    animationsEnabled = state.settings.animationsEnabled,
                )
            }
            return
        }

        cancelMechanicalGate()
        if (track.id.startsWith("peer:")) {
            pcmReceiverOutput.resume()
            val resumedState = PlaybackState.Playing(state.positionMs, state.durationMs)
            corePlayer.updatePlaybackState(resumedState)
            _uiState.update {
                it.copy(
                    isPlaying = true,
                    playbackState = resumedState,
                )
            }
            discordClient.onPlaybackChanged(track, playing = true, posMs = state.positionMs, durMs = state.durationMs)
            syncMediaSession(force = true)
            return
        }

        if (state.playbackState is PlaybackState.Paused && !track.isReferenceTone && restoredCheckpointPendingStartMs == null) {
            localEngine.resume()
            val resumedState = PlaybackState.Playing(state.positionMs, state.durationMs)
            corePlayer.updatePlaybackState(resumedState)
            _uiState.update {
                it.copy(
                    isPlaying = true,
                    playbackState = PlaybackState.Playing(it.positionMs, it.durationMs),
                )
            }
            discordClient.onPlaybackChanged(track, playing = true, posMs = state.positionMs, durMs = state.durationMs)
            syncMediaSession(force = true)
        } else {
            selectTrackAndPlay(track, recordInHistory = false, bypassMechanicalGate = bypassMechanicalGate)
        }
    }

    fun skipNext(bypassMechanicalGate: Boolean = false) {
        if (dacItRx.get() != null) return controlDacIt(CMD_NEXT)
        val state = _uiState.value
        // Live skip learning: if skipped early in a non-reference track, penalize similar acoustic profiles
        val active = state.activeTrack
        if (active != null && state.durationMs > 25_000L && state.positionMs in 1_000L..18_000L) {
            smartMemory = smartMemory.recordEarlySkip(active, SmartAudioEngine.profileOf(active))
        }

        val upcoming = state.upNextQueue
        if (upcoming.isNotEmpty() && !state.smartDjActive) {
            val next = upcoming.first()
            val remaining = upcoming.drop(1)
            _uiState.update { it.copy(upNextQueue = remaining, smartDjUpcoming = remaining) }
            selectTrackAndPlay(next, bypassMechanicalGate = bypassMechanicalGate)
            return
        }

        if (state.queue.isEmpty() || (active?.videoId != null && !state.streaming.mixed)) return
        when (state.playbackMode) {
            PlaybackMode.SMART_DJ -> advanceSmartDj()
            PlaybackMode.SMART_SHUFFLE -> {
                val chosen = SmartAudioEngine.pickNextSmartShuffle(
                    queue = state.queue,
                    currentTrack = active,
                    memory = smartMemory,
                ) ?: return
                selectTrackAndPlay(chosen, bypassMechanicalGate = bypassMechanicalGate)
            }
            PlaybackMode.SHUFFLE -> {
                val chosen = SmartAudioEngine.pickNextSmartShuffle(
                    queue = state.queue,
                    currentTrack = active,
                    memory = smartMemory,
                    temperature = 0.65f,
                ) ?: return
                selectTrackAndPlay(chosen, bypassMechanicalGate = bypassMechanicalGate)
            }
            else -> {
                val currentIdx = state.queue.indexOfFirst { it.id == active?.id }
                val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % state.queue.size
                selectTrackAndPlay(state.queue[nextIdx], bypassMechanicalGate = bypassMechanicalGate)
            }
        }
    }

    private fun recordPlayHistoryTrack(track: LibraryTrack) {
        playHistory.removeAll { it.id == track.id }
        playHistory.add(track)
        while (playHistory.size > 50) {
            playHistory.removeAt(0)
        }
    }

    private fun maybeRememberCassetteSimulationPosition(
        track: LibraryTrack,
        positionMs: Long,
        durationMs: Long,
    ) {
        val settings = _uiState.value.settings
        if (settings.playerUiStyle != PlayerUiStyle.CASSETTE) return
        val cfg = settings.cassettePlayerConfig
        if (!cfg.simulationModeEnabled) return
        val safePos = positionMs.coerceIn(0L, durationMs.coerceAtLeast(positionMs))
        recordCassetteSimulationPosition(track.id, safePos)
    }

    fun recordCassetteSimulationPosition(trackId: String, positionMs: Long) {
        val maxEntries = _uiState.value.settings.cassettePlayerConfig.simulationHistoryLimit
        _uiState.update { st ->
            st.copy(
                cassetteSimulationPositionsMs = updateCassetteSimulationHistory(
                    existing = st.cassetteSimulationPositionsMs,
                    trackId = trackId,
                    positionMs = positionMs,
                    maxEntries = maxEntries,
                ),
            )
        }
    }

    fun clearCassetteSimulationPosition(trackId: String) {
        _uiState.update { st ->
            if (trackId !in st.cassetteSimulationPositionsMs) st
            else st.copy(cassetteSimulationPositionsMs = st.cassetteSimulationPositionsMs - trackId)
        }
    }

    fun skipPrevious(bypassMechanicalGate: Boolean = false) {
        if (dacItRx.get() != null) return controlDacIt(CMD_PREV)
        val state = _uiState.value
        if (state.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        if (state.activeTrack?.videoId != null && !state.streaming.mixed && playHistory.isEmpty()) return
        val target = resolvePreviousTrack(
            activeTrack = state.activeTrack,
            queue = state.queue,
            playbackMode = state.playbackMode,
            history = playHistory,
            memory = smartMemory,
        )
        if (target != null) {
            selectTrackAndPlay(target, recordInHistory = false, bypassMechanicalGate = bypassMechanicalGate)
        } else {
            seekTo(0L)
        }
    }

    internal companion object {
        internal fun resolvePreviousTrack(
            activeTrack: LibraryTrack?,
            queue: List<LibraryTrack>,
            playbackMode: PlaybackMode,
            history: MutableList<LibraryTrack>,
            memory: SmartSessionMemory = SmartSessionMemory(),
        ): LibraryTrack? {
            val activeId = activeTrack?.id
            while (history.isNotEmpty()) {
                val candidate = history.removeLastOrNull() ?: break
                if (candidate.id != activeId) {
                    return candidate
                }
            }
            if (queue.isEmpty()) return null
            val distinctOthers = queue.filter { it.id != activeId }
            if (distinctOthers.isEmpty()) return null
            return when (playbackMode) {
                PlaybackMode.SHUFFLE, PlaybackMode.SMART_SHUFFLE -> {
                    SmartAudioEngine.pickNextSmartShuffle(
                        queue = distinctOthers,
                        currentTrack = activeTrack,
                        memory = memory,
                        temperature = 0.65f,
                    ) ?: distinctOthers.last()
                }
                else -> {
                    val currentIdx = queue.indexOfFirst { it.id == activeId }
                    val prevIdx = if (currentIdx <= 0) queue.lastIndex else currentIdx - 1
                    val chosen = queue[prevIdx]
                    if (chosen.id == activeId) distinctOthers.last() else chosen
                }
            }
        }
    }

    fun shufflePlay() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val chosen = SmartAudioEngine.pickNextSmartShuffle(
            queue = state.queue,
            currentTrack = state.activeTrack,
            memory = smartMemory,
        ) ?: return
        _uiState.update {
            it.copy(
                playbackMode = PlaybackMode.SMART_SHUFFLE,
                smartDjActive = false,
                transientStatus = "Smart Shuffle · ${chosen.title}",
            )
        }
        selectTrackAndPlay(chosen)
    }

    fun setTransientStatus(message: String?) {
        _uiState.update { it.copy(transientStatus = message) }
    }

    fun clearTransientStatus() {
        _uiState.update { it.copy(transientStatus = null) }
    }

    fun dismissMiniplayer() {
        _uiState.update { it.copy(isMiniplayerVisible = false) }
    }

    fun showMiniplayer() {
        _uiState.update { it.copy(isMiniplayerVisible = true) }
    }

    fun seekTo(positionMs: Long) {
        if (dacItRx.get() != null) {
            val rx = dacItRx.get() ?: return
            if (rx.enhanced) {
                transmit(rx, absoluteSeek(positionMs))
                return
            }
            val delta = positionMs - _uiState.value.positionMs
            if (delta == 0L) return
            return controlDacIt(encodeSeekStepCmd(delta > 0, (kotlin.math.abs(delta) / 1000).coerceIn(1, 60).toInt()))
        }
        if (outgoing.get() != null) {
            _uiState.value.activeTrack?.let {
                val position = positionMs.coerceIn(0L, it.durationMs.coerceAtLeast(0L))
                if (outgoing.get()?.playerRoute == true) choose(it, false, false, remotePosition = position)
                else routeToDac(it, position)
            }
            return
        }
        flushListeningBuffer()
        val clamped = positionMs.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(1L))
        lastTrackedPosMs = clamped
        if (restoredCheckpointPendingStartMs != null) {
            restoredCheckpointPendingStartMs = clamped
        } else {
            localEngine.seekTo(clamped)
        }
        _uiState.update { it.copy(positionMs = clamped) }
        syncMediaSession(force = true)
        persistPlaybackCheckpoint(force = true)
    }

    fun stopAndReset() {
        stopDacIt()
        stopStreamSender()
        streamJob?.cancel()
        cancelMechanicalGate()
        resumeSource = null
        permissionGeneration++
        awaitingPermission = false
        pendingNative = null
        _uiState.update { it.copy(nativePrompt = false) }
        renegotiationJob?.cancel()
        if (corePlayer.currentPlaybackState() is PlaybackState.RenegotiatingHardware) {
            corePlayer.abortRenegotiation()
        } else {
            corePlayer.updatePlaybackState(PlaybackState.Stopped)
        }
        flushListeningBuffer()
        smartDjVoice.stopSpeaking()
        pcmReceiverOutput.stop()
        if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) {
            receiverServer.disconnectPeer("Stopped by user")
        }
        localEngine.setDuckGain(1.0f)
        songReader?.close()
        songReader = null
        localEngine.stop()
        _uiState.update {
            it.copy(
                isPlaying = false,
                positionMs = 0L,
                playbackState = PlaybackState.Stopped,
                transientStatus = "Stopped",
            )
        }
        discordClient.onPlaybackChanged(
            track = _uiState.value.activeTrack,
            playing = false,
            posMs = 0L,
            durMs = _uiState.value.durationMs,
        )
        PlaybackSessionBridge.stopService(getApplication())
    }

    fun restartTrack() {
        seekTo(0L)
        _uiState.update { it.copy(transientStatus = "Restarted") }
    }

    fun setVolume(volume01: Float) {
        val state = _uiState.value
        if (state.activeTrack?.codec?.isDsd() == true && state.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW &&
            (state.isPlaying || state.playbackState is PlaybackState.Paused)) {
            approvedDac = null
            stopAndReset()
            _uiState.update { it.copy(transientStatus = "Native DSD stopped. Use DAC volume.") }
        }
        val clamped = volume01.coerceIn(0f, 1f)
        localEngine.setVolume(clamped)
        _uiState.update { it.copy(volume = clamped) }
    }

    fun cyclePlaybackMode(direction: Int = 1) {
        val modes = PlaybackMode.entries
        val cur = _uiState.value.playbackMode.ordinal
        val next = modes[(cur + direction + modes.size) % modes.size]
        if (next == PlaybackMode.SMART_DJ) {
            startSmartDj()
        } else {
            smartDjVoice.stopSpeaking()
            localEngine.setDuckGain(1.0f)
            _uiState.update {
                it.copy(
                    playbackMode = next,
                    smartDjActive = false,
                    transientStatus = "Mode: ${next.label}",
                )
            }
        }
    }

    fun toggleLyrics() {
        _uiState.update {
            val next = !it.showLyrics
            it.copy(
                showLyrics = next,
                transientStatus = if (next) "Synced Lyrics" else "Artwork View",
            )
        }
    }

    fun setXmbDockIndex(index: Int) {
        _uiState.update { it.copy(xmbDockIndex = index) }
    }

    private fun advanceSmartDj() {
        val state = _uiState.value
        val remaining = state.smartDjUpcoming
        if (remaining.isNotEmpty()) {
            val nextTrack = remaining.first()
            val tail = remaining.drop(1)
            _uiState.update {
                it.copy(
                    smartDjUpcoming = tail,
                    upNextQueue = tail,
                    smartDjNote = "${state.smartDjChapterTitle ?: "Smart DJ"} · Playing ${nextTrack.title}",
                )
            }
            selectTrackAndPlay(nextTrack)
        } else {
            // Chapter finished -> spin up next curated Smart DJ chapter automatically!
            startSmartDj(seedTracks = state.queue, moodPivotDelta = 1)
        }
    }

    private fun maybeSpeakDjTransition(cue: String) {
        if (outgoing.get()?.playerRoute == true) return
        if (!_uiState.value.settings.smartDjVoice) return
        smartDjVoice.speakTransition(
            text = cue,
            onSpeechStart = { localEngine.setDuckGain(0.28f) },
            onSpeechDone = { localEngine.setDuckGain(1.0f) },
        )
    }

    private fun onTrackFinished() {
        flushListeningBuffer()
        val state = _uiState.value
        if (state.playbackMode == PlaybackMode.REPEAT_ONE) {
            state.activeTrack?.let { selectTrackAndPlay(it, recordInHistory = false) }
            return
        }
        if (!state.smartDjActive && state.upNextQueue.isNotEmpty()) {
            val next = state.upNextQueue.first()
            if (next.videoId != null) {
                corePlayer.updatePlaybackState(PlaybackState.Stopped)
                _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
                syncMediaSession(force = true)
            }
            val tail = state.upNextQueue.drop(1)
            _uiState.update { it.copy(upNextQueue = tail, smartDjUpcoming = tail) }
            selectTrackAndPlay(next)
            return
        }
        if (state.activeTrack?.videoId != null && (!state.streaming.mixed || state.queue.isEmpty())) {
            corePlayer.updatePlaybackState(PlaybackState.Stopped)
            _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
            syncMediaSession(force = true)
            return
        }
        when (state.playbackMode) {
            PlaybackMode.REPEAT_ONE -> state.activeTrack?.let { selectTrackAndPlay(it, recordInHistory = false) }
            PlaybackMode.SMART_DJ -> advanceSmartDj()
            PlaybackMode.SMART_SHUFFLE -> {
                if (state.queue.size > 1) {
                    val chosen = SmartAudioEngine.pickNextSmartShuffle(
                        queue = state.queue,
                        currentTrack = state.activeTrack,
                        memory = smartMemory,
                    )
                    if (chosen != null) selectTrackAndPlay(chosen)
                } else {
                    _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
                }
            }
            PlaybackMode.REPEAT_ALL, PlaybackMode.SHUFFLE -> {
                if (state.queue.size > 1) skipNext()
                else _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
            }
            PlaybackMode.SEQUENTIAL -> {
                val idx = state.queue.indexOfFirst { it.id == state.activeTrack?.id }
                if (idx in 0 until state.queue.lastIndex) {
                    selectTrackAndPlay(state.queue[idx + 1])
                } else {
                    _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
                }
            }
        }
    }

    // ---- Parametric EQ ----

    fun toggleEqEnabled(enabled: Boolean) {
        _uiState.update { st ->
            st.copy(
                eqEnabled = enabled,
                settings = if (enabled) st.settings.copy(graphicEqEnabled = false) else st.settings,
            )
        }
        if (enabled) {
            viewModelScope.launch { settingsRepo.setGraphicEqEnabled(false) }
        }
        syncDspChain()
        syncMediaSession(force = true)
    }

    fun selectEqPreset(preset: PeqPreset) {
        _uiState.update { it.copy(eqPreset = preset, eqError = null) }
        syncDspChain()
        syncMediaSession(force = true)
    }

    fun updatePreampDb(preampDb: Float) {
        val updated = _uiState.value.eqPreset.copy(preampDb = preampDb.coerceIn(-24f, 12f))
        applyEqEdit(updated)
    }

    fun applyRecommendedPreamp() {
        val st = _uiState.value
        val rate = st.activeTrack?.format?.sampleRate ?: 48_000
        val effective = DspChainComposer.composeEffectivePreset(
            peqEnabled = true,
            peqPreset = st.eqPreset.copy(preampDb = 0f),
            extras = st.dspExtras(),
        ) ?: st.eqPreset
        val rec = PeqEngine.recommendedPreampDb(effective, rate).coerceIn(-24f, 0f)
        updatePreampDb(rec)
    }

    fun updateBand(index: Int, band: PeqBand) {
        val bands = _uiState.value.eqPreset.bands.toMutableList()
        if (index !in bands.indices) return
        bands[index] = band
        applyEqEdit(_uiState.value.eqPreset.copy(bands = bands))
    }

    fun addBand() {
        val current = _uiState.value.eqPreset.bands
        if (current.size >= PeqEngine.MAX_BANDS) return
        val newBand = PeqBand(enabled = true, kind = FilterKind.PEAKING, freqHz = 1000f, gainDb = 0f, q = 1.41f)
        applyEqEdit(_uiState.value.eqPreset.copy(bands = current + newBand))
    }

    fun removeBand(index: Int) {
        val bands = _uiState.value.eqPreset.bands.toMutableList()
        if (bands.size <= 1 || index !in bands.indices) return
        bands.removeAt(index)
        applyEqEdit(_uiState.value.eqPreset.copy(bands = bands))
    }

    fun importPeqText(name: String, text: String): Boolean {
        return try {
            val parsed = PeqEngine.parseText(name.ifBlank { "Imported AutoEq" }, text)
            selectEqPreset(parsed)
            true
        } catch (e: Exception) {
            _uiState.update { it.copy(eqError = e.message ?: "Invalid AutoEq preset") }
            false
        }
    }

    fun exportCurrentPeqText(): String = PeqEngine.toText(_uiState.value.eqPreset)

    private fun applyEqEdit(updated: PeqPreset) {
        _uiState.update { it.copy(eqPreset = updated, eqError = null) }
        syncDspChain()
        syncMediaSession(force = false)
    }

    fun setGraphicEqEnabled(enabled: Boolean) {
        _uiState.update { st ->
            st.copy(
                eqEnabled = if (enabled) false else st.eqEnabled,
                settings = st.settings.copy(graphicEqEnabled = enabled),
            )
        }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setGraphicEqEnabled(enabled) }
    }

    fun updateGraphicEqBand(index: Int, gainDb: Float) {
        val current = _uiState.value.settings.graphicEqBandsDb.toMutableList()
        if (index !in current.indices) return
        current[index] = gainDb.coerceIn(-12.0f, 12.0f)
        _uiState.update { it.copy(settings = it.settings.copy(graphicEqBandsDb = current)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setGraphicEqBandsDb(current) }
    }

    fun applyGraphicEqPreset(gainsDb: List<Float>) {
        val fixed = DspToneAndGraphicState.sanitize(gainsDb)
        _uiState.update { it.copy(settings = it.settings.copy(graphicEqBandsDb = fixed)) }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setGraphicEqBandsDb(fixed) }
    }

    fun setToneEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(toneEnabled = enabled)) }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setToneEnabled(enabled) }
    }

    fun setBassDb(bassDb: Float) {
        val clamped = bassDb.coerceIn(-12f, 12f)
        _uiState.update { it.copy(settings = it.settings.copy(bassDb = clamped)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setBassDb(clamped) }
    }

    fun setTrebleDb(trebleDb: Float) {
        val clamped = trebleDb.coerceIn(-12f, 12f)
        _uiState.update { it.copy(settings = it.settings.copy(trebleDb = clamped)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setTrebleDb(clamped) }
    }

    fun setDitherMode(mode: DitherMode) {
        val currentShape = _uiState.value.settings.ditherSettings.shape
        val nextDitherSettings = DitherSettings.fromLegacyMode(mode, shape = currentShape)
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    ditherMode = mode,
                    ditherSettings = nextDitherSettings,
                ),
            )
        }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setDitherSettings(nextDitherSettings) }
    }

    fun setDitherSettings(dither: DitherSettings) {
        val legacyMode = dither.toLegacyMode()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    ditherSettings = dither,
                    ditherMode = legacyMode,
                ),
            )
        }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setDitherSettings(dither) }
    }

    fun setTuning432(tuning: Tuning432Settings) {
        _uiState.update { it.copy(settings = it.settings.copy(tuning432 = tuning)) }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setTuning432(tuning) }
    }

    fun setTubeAmp(tubeAmp: TubeAmpSettings) {
        val clamped = tubeAmp.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(tubeAmp = clamped)) }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setTubeAmp(clamped) }
    }

    fun setR2rDac(r2rDac: app.dazzit.player.core.dsp.R2rDacSettings) {
        val clamped = r2rDac.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(r2rDac = clamped)) }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setR2rDac(clamped) }
    }

    fun setXmbColorTheme(theme: app.dazzit.player.ui.theme.XmbColorTheme) {
        _uiState.update { it.copy(settings = it.settings.copy(xmbColorTheme = theme)) }
        viewModelScope.launch { settingsRepo.setXmbColorTheme(theme) }
    }

    fun setXmbGradientVariant(variant: app.dazzit.player.ui.theme.XmbGradientVariant) {
        _uiState.update { it.copy(settings = it.settings.copy(xmbGradientVariant = variant)) }
        viewModelScope.launch { settingsRepo.setXmbGradientVariant(variant) }
    }

    fun setAppUiShell(shell: app.dazzit.player.ui.components.AppUiShell) {
        _uiState.update { it.copy(settings = it.settings.copy(appUiShell = shell)) }
        viewModelScope.launch { settingsRepo.setAppUiShell(shell) }
    }

    fun setLibrarySortBy(sortBy: app.dazzit.player.data.LibrarySortBy) {
        _uiState.update { it.copy(settings = it.settings.copy(librarySortBy = sortBy)) }
        viewModelScope.launch { settingsRepo.setLibrarySortBy(sortBy) }
    }

    fun setCanvasOnNowPlayingPoster(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(canvasOnNowPlayingPoster = enabled)) }
        viewModelScope.launch { settingsRepo.setCanvasOnNowPlayingPoster(enabled) }
        if (enabled) resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
    }

    fun setCanvasOnHomeHero(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(canvasOnHomeHero = enabled)) }
        viewModelScope.launch { settingsRepo.setCanvasOnHomeHero(enabled) }
        if (enabled) resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
    }

    private fun applyWidditRoomSync(room: app.dazzit.player.integrations.widdit.WidditRoom) {
        val targetPos = app.dazzit.player.integrations.widdit.WidditProtocol.computeExpectedPositionMs(
            basePositionMs = room.positionMs,
            playbackEpochMs = room.playbackEpochMs,
            playing = room.playing,
            durationMs = room.trackDurationMs,
        )
        val cur = _uiState.value
        val trackChanged = room.trackId.isNotBlank() && cur.activeTrack?.id != room.trackId
        if (trackChanged) {
            val match = (cur.queue + cur.upNextQueue + cur.savedTracks).firstOrNull {
                it.id == room.trackId || (it.title.equals(room.trackTitle, ignoreCase = true) && it.artist.equals(room.trackArtist, ignoreCase = true))
            }
            if (match != null) {
                selectTrackAndPlay(match)
            }
        }
        if (app.dazzit.player.integrations.widdit.WidditProtocol.shouldResyncPosition(cur.positionMs, targetPos) && cur.activeTrack != null) {
            seekTo(targetPos)
        }
        if (room.playing != cur.isPlaying && cur.activeTrack != null) {
            togglePlayPause()
        }
    }

    private fun syncDspChain(settings: UserSettings = _uiState.value.settings) {
        val st = _uiState.value
        val rgMode = app.dazzit.player.core.dsp.ReplayGainMode.fromStoredName(settings.replayGainMode)
        val rgSettings = app.dazzit.player.core.dsp.ReplayGainSettings(
            mode = rgMode,
            preampDb = settings.replayGainPreampDb,
            fallbackGainDb = settings.replayGainFallbackDb,
            preventClipping = settings.replayGainPreventClipping,
        )
        val rgGainDb = app.dazzit.player.core.dsp.ReplayGainEngine.resolveGainDb(
            settings = rgSettings,
            trackGainDb = st.activeTrack?.replayGainTrackDb,
            trackPeak = st.activeTrack?.replayGainTrackPeak,
            albumGainDb = st.activeTrack?.replayGainAlbumDb,
            albumPeak = st.activeTrack?.replayGainAlbumPeak,
        )
        val extras = DspToneAndGraphicState(
            graphicEqEnabled = settings.graphicEqEnabled,
            graphicEqBandsDb = settings.graphicEqBandsDb,
            toneEnabled = settings.toneEnabled,
            bassDb = settings.bassDb,
            trebleDb = settings.trebleDb,
            ditherMode = settings.ditherMode,
            ditherSettings = settings.ditherSettings,
            tuning432 = settings.tuning432,
            tubeAmp = settings.tubeAmp,
            r2rDac = settings.r2rDac,
            replayGain = rgSettings,
        )
        val composed = DspChainComposer.composeEffectivePreset(
            peqEnabled = st.eqEnabled,
            peqPreset = st.eqPreset,
            extras = extras,
        )
        val nonEqDspActive = PcmDither.isAudiblyChanging(settings.ditherSettings) ||
            PcmDither.isAudiblyChanging(settings.ditherMode) ||
            settings.tuning432.enabled ||
            settings.tubeAmp.isAudiblyChanging() ||
            settings.r2rDac.isAudiblyChanging() ||
            rgSettings.isActive()
        corePlayer.setEq(composed)
        corePlayer.setDitherActive(nonEqDspActive)
        localEngine.setEqPreset(composed)
        localEngine.setDitherSettings(settings.ditherSettings)
        localEngine.setTuning432(settings.tuning432)
        localEngine.setTubeAmp(settings.tubeAmp)
        localEngine.setR2rDac(settings.r2rDac)
        localEngine.setReplayGain(enabled = rgSettings.isActive(), gainDb = rgGainDb)
        localEngine.setGaplessEnabled(settings.gaplessPlaybackEnabled)
        pcmReceiverOutput.updateSettings(
            tierABitPerfectEnabled = settings.tierABitPerfectEnabled,
            tierBUsbExclusiveEnabled = settings.tierBUsbExclusiveEnabled,
            usbTakeoverEnabled = st.usbTakeoverEnabled,
            eqPreset = composed,
            ditherMode = settings.ditherMode,
            ditherSettings = settings.ditherSettings,
            tuning432 = settings.tuning432,
            tubeAmp = settings.tubeAmp,
            r2rDac = settings.r2rDac,
        )
        _uiState.update { it.copy(outputStatus = corePlayer.currentStatus()) }
    }

    fun setAutoSwitchEqByDevice(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoSwitchEqByDevice(enabled) }
    }

    fun setTierABitPerfectEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setTierABitPerfectEnabled(enabled) }
    }

    fun setTierBUsbExclusiveEnabled(enabled: Boolean) {
        if (!enabled) {
            localEngine.releaseIdleUsb()
            approvedDac = null
            if (_uiState.value.activeTrack?.codec?.isDsd() == true) stopAndReset()
        }
        _uiState.update { it.copy(settings = it.settings.copy(tierBUsbExclusiveEnabled = enabled)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setTierBUsbExclusiveEnabled(enabled) }
    }

    fun setDsdOutputMode(mode: DsdOutputMode) {
        localEngine.releaseIdleUsb()
        approvedDac = null
        permissionGeneration++
        awaitingPermission = false
        pendingNative = null
        _uiState.update { it.copy(nativePrompt = false, settings = it.settings.copy(dsdOutputMode = mode)) }
        viewModelScope.launch { settingsRepo.setDsdOutputMode(mode) }
        val active = _uiState.value.activeTrack
        if (active?.codec?.isDsd() == true && _uiState.value.playbackState is PlaybackState.Paused) stopAndReset()
        if (active != null && active.codec.isDsd() && _uiState.value.isPlaying) {
            selectTrackAndPlay(active, recordInHistory = false)
        }
    }

    fun pinCurrentEqToActiveDevice() {
        val st = _uiState.value
        val deviceKey = st.activeOutputDeviceType.name
        val binding = DeviceEqBinding(
            presetName = st.eqPreset.name,
            apoText = PeqEngine.toText(st.eqPreset),
            enabled = st.eqEnabled,
        )
        viewModelScope.launch {
            settingsRepo.saveDeviceEqBinding(deviceKey, binding)
            _uiState.update {
                it.copy(transientStatus = "Pinned ${st.eqPreset.name} to ${st.activeOutputDeviceName}")
            }
        }
    }

    fun unpinEqForActiveDevice() {
        val st = _uiState.value
        val deviceKey = st.activeOutputDeviceType.name
        viewModelScope.launch {
            settingsRepo.removeDeviceEqBinding(deviceKey)
            _uiState.update {
                it.copy(transientStatus = "Cleared EQ pin for ${st.activeOutputDeviceName}")
            }
        }
    }

    private fun refreshActiveOutputDevice(autoApplyEq: Boolean) {
        val info = audioProbe.activeOutputDeviceInfo()
        val prevType = lastAppliedDeviceType
        lastAppliedDeviceType = info.deviceType
        val activeFmt = _uiState.value.activeTrack?.let { hardwareTargetFormatFor(it, _uiState.value.settings) }
        val freshFacts = audioProbe.observeActiveOutputFacts(activeFmt)
        if (_uiState.value.activeTrack != null) {
            corePlayer.reportOutputFacts(freshFacts)
        }
        _uiState.update { st ->
            st.copy(
                activeOutputDeviceType = info.deviceType,
                activeOutputDeviceName = info.displayName,
                outputFacts = if (st.activeTrack != null) freshFacts else st.outputFacts,
                outputStatus = if (st.activeTrack != null) corePlayer.currentStatus() else st.outputStatus,
            )
        }
        val settings = _uiState.value.settings
        if (autoApplyEq && settings.autoSwitchEqByDevice && prevType != info.deviceType) {
            applyDeviceEqBindingIfPresent(info.deviceType, settings)
        }
    }

    private fun applyDeviceEqBindingIfPresent(deviceType: OutputDeviceType, settings: UserSettings) {
        val binding = settings.deviceEqBindings[deviceType.name] ?: return
        val parsed = runCatching {
            PeqEngine.parseText(binding.presetName, binding.apoText)
        }.getOrNull() ?: return
        val nextSettings = if (binding.enabled) settings.copy(graphicEqEnabled = false) else settings
        if (binding.enabled) {
            viewModelScope.launch { settingsRepo.setGraphicEqEnabled(false) }
        }
        _uiState.update {
            it.copy(
                eqEnabled = binding.enabled,
                eqPreset = parsed,
                eqError = null,
                settings = nextSettings,
                transientStatus = "Auto-EQ · ${binding.presetName}",
            )
        }
        syncDspChain(settings = nextSettings)
        syncMediaSession(force = true)
    }

    private fun syncMediaSession(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastSessionSyncMs) < 900L) return
        lastSessionSyncMs = now
        val st = _uiState.value
        PlaybackSessionBridge.updateSnapshot(
            context = getApplication(),
            snapshot = MediaSessionSnapshot(
                track = st.activeTrack,
                route = when {
                    outgoing.get()?.let { it.playerRoute && !it.closed } == true -> "Sending"
                    dacItRx.get() != null -> "Receiving"
                    else -> null
                },
                isPlaying = st.isPlaying,
                buffering = st.playbackState is PlaybackState.Buffering,
                isPaused = st.playbackState is PlaybackState.Paused,
                positionMs = st.positionMs,
                durationMs = st.durationMs,
                outputStatus = st.outputStatus,
            ),
        )
    }

    // ---- Settings ----

    fun setLibraryTheme(theme: LibraryTheme) {
        viewModelScope.launch { settingsRepo.setLibraryTheme(theme) }
    }

    fun setDefaultLibraryStyle(style: DefaultLibraryStyle) {
        viewModelScope.launch { settingsRepo.setDefaultLibraryStyle(style) }
    }

    fun setSeekbarStyle(style: SeekbarStyle) {
        viewModelScope.launch { settingsRepo.setSeekbarStyle(style) }
    }

    fun setPlaySwipeUpAction(action: PlaySwipeAction) {
        viewModelScope.launch { settingsRepo.setPlaySwipeUpAction(action) }
    }

    fun setPlaySwipeDownAction(action: PlaySwipeAction) {
        viewModelScope.launch { settingsRepo.setPlaySwipeDownAction(action) }
    }

    fun setModeSwipeLeftAction(action: ModeSwipeAction) {
        viewModelScope.launch { settingsRepo.setModeSwipeLeftAction(action) }
    }

    fun setModeSwipeRightAction(action: ModeSwipeAction) {
        viewModelScope.launch { settingsRepo.setModeSwipeRightAction(action) }
    }

    fun setControlsFadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepo.setControlsFadeSeconds(seconds) }
    }

    fun setFadeSeekbar(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeSeekbar(enabled) }
    }

    fun setFadeBottomButtons(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeBottomButtons(enabled) }
    }

    fun setFadeTopButtons(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeTopButtons(enabled) }
    }

    fun setFadeActionDock(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeActionDock(enabled) }
    }

    fun setTextFadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepo.setTextFadeSeconds(seconds) }
    }

    fun setHudFadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepo.setHudFadeSeconds(seconds) }
    }

    fun setFadeGhostOpacity(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeGhostOpacity(enabled) }
    }

    fun setShowRemainingTime(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowRemainingTime(enabled) }
    }

    fun setShowArtworkWaveOverlay(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowArtworkWaveOverlay(enabled) }
    }

    fun setPlayerNavButtonTarget(target: PlayerNavButtonTarget) {
        viewModelScope.launch { settingsRepo.setPlayerNavButtonTarget(target) }
    }

    fun setStartupPageMode(mode: StartupPageMode) {
        _uiState.update { it.copy(settings = it.settings.copy(startupPageMode = mode)) }
        settingsRepo.recordStartupPageModeSync(mode)
        viewModelScope.launch { settingsRepo.setStartupPageMode(mode) }
    }

    fun recordActiveNavTab(tab: PrimaryNavTab) {
        val prevCurrent = currentActiveNavTab
        currentActiveNavTab = tab
        if (prevCurrent != null && prevCurrent != tab) {
            _uiState.update { st ->
                st.copy(
                    previousNavTab = prevCurrent,
                    settings = st.settings.copy(lastNavTab = tab.name),
                )
            }
            settingsRepo.recordLastNavTabSync(tab.name)
            viewModelScope.launch { settingsRepo.setLastNavTab(tab.name) }
        } else if (_uiState.value.settings.lastNavTab != tab.name) {
            _uiState.update { it.copy(settings = it.settings.copy(lastNavTab = tab.name)) }
            settingsRepo.recordLastNavTabSync(tab.name)
            viewModelScope.launch { settingsRepo.setLastNavTab(tab.name) }
        }
    }

    fun setLastSettingsCategory(category: SettingsCategory) {
        if (_uiState.value.settings.lastSettingsCategory != category) {
            _uiState.update { it.copy(settings = it.settings.copy(lastSettingsCategory = category)) }
            viewModelScope.launch { settingsRepo.setLastSettingsCategory(category) }
        }
    }

    fun setAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAnimationsEnabled(enabled) }
    }

    fun setAnimationSpeed(speed: Float) {
        viewModelScope.launch { settingsRepo.setAnimationSpeed(speed) }
    }

    fun setHideStatusBar(hidden: Boolean) {
        viewModelScope.launch { settingsRepo.setHideStatusBar(hidden) }
    }

    fun setBatteryBarIndicatorEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setBatteryBarIndicatorEnabled(enabled) }
    }

    fun setLocalRecentlyAddedLimit(limit: Int) {
        viewModelScope.launch { settingsRepo.setLocalRecentlyAddedLimit(limit) }
    }

    fun setStreamingRecentlyAddedLimit(limit: Int) {
        viewModelScope.launch { settingsRepo.setStreamingRecentlyAddedLimit(limit) }
    }

    fun setLibraryScrollMode(mode: LibraryScrollMode) {
        viewModelScope.launch { settingsRepo.setLibraryScrollMode(mode) }
    }

    fun setAutoPlayOnLibrarySelect(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoPlayOnLibrarySelect(enabled) }
    }

    fun setFirstTapInstaPlay(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFirstTapInstaPlay(enabled) }
    }

    fun setPlayerUiStyle(style: PlayerUiStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(playerUiStyle = style)) }
        viewModelScope.launch { settingsRepo.setPlayerUiStyle(style) }
    }

    fun setMiniplayerTransitionStyle(style: app.dazzit.player.data.MiniplayerTransitionStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(miniplayerTransitionStyle = style)) }
        viewModelScope.launch { settingsRepo.setMiniplayerTransitionStyle(style) }
    }

    fun setHomeFeedMode(mode: HomeFeedMode) {
        viewModelScope.launch { settingsRepo.setHomeFeedMode(mode) }
    }

    fun setPerformanceTelemetryEnabled(enabled: Boolean) {
        PerformanceTelemetry.setEnabled(enabled)
        viewModelScope.launch { settingsRepo.setPerformanceTelemetryEnabled(enabled) }
    }

    fun setRescanInterval(value: Int, unit: RescanIntervalUnit) {
        viewModelScope.launch { settingsRepo.setRescanInterval(value, unit) }
    }

    fun setSmartTransitions(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSmartTransitions(enabled) }
    }

    fun setSmartDjVoice(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSmartDjVoice(enabled) }
    }

    fun setMergeListeningStats(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setMergeListeningStats(enabled) }
        _uiState.update {
            it.copy(transientStatus = if (enabled) "Merged Recap On" else "Recap Cards Split")
        }
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch { settingsRepo.setDarkTheme(dark) }
    }

    fun setArcConfig(config: ArcLibraryConfig) {
        viewModelScope.launch { settingsRepo.setArcConfig(config) }
    }

    fun resetArcConfig() {
        viewModelScope.launch {
            settingsRepo.resetArcConfig()
            _uiState.update { it.copy(transientStatus = "Default settings reset") }
        }
    }

    fun setCardDeckConfig(config: CardDeckConfig) {
        viewModelScope.launch { settingsRepo.setCardDeckConfig(config) }
    }

    fun resetCardDeckConfig() {
        viewModelScope.launch {
            settingsRepo.resetCardDeckConfig()
            _uiState.update { it.copy(transientStatus = "Card Deck settings reset") }
        }
    }

    fun setClusterConfig(config: ClusterConfig) {
        viewModelScope.launch { settingsRepo.setClusterConfig(config) }
    }

    fun resetClusterConfig() {
        viewModelScope.launch {
            settingsRepo.resetClusterConfig()
            _uiState.update { it.copy(transientStatus = "Cluster settings reset") }
        }
    }

    fun setDoorFlipConfig(config: DoorFlipConfig) {
        viewModelScope.launch { settingsRepo.setDoorFlipConfig(config) }
    }

    fun resetDoorFlipConfig() {
        viewModelScope.launch {
            settingsRepo.resetDoorFlipConfig()
            _uiState.update { it.copy(transientStatus = "Door Flip settings reset") }
        }
    }

    fun setWall3DConfig(config: Wall3DConfig) {
        viewModelScope.launch { settingsRepo.setWall3DConfig(config) }
    }

    fun resetWall3DConfig() {
        viewModelScope.launch {
            settingsRepo.resetWall3DConfig()
            _uiState.update { it.copy(transientStatus = "3D Wall settings reset") }
        }
    }

    fun setCoverFlowConfig(config: CoverFlowConfig) {
        viewModelScope.launch { settingsRepo.setCoverFlowConfig(config) }
    }

    fun resetCoverFlowConfig() {
        viewModelScope.launch {
            settingsRepo.resetCoverFlowConfig()
            _uiState.update { it.copy(transientStatus = "Cover Flow settings reset") }
        }
    }

    fun setDefaultPlayerConfig(config: app.dazzit.player.data.DefaultPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(defaultPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setDefaultPlayerConfig(safe) }
    }

    fun resetDefaultPlayerConfig() {
        val defaults = app.dazzit.player.data.DefaultPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(defaultPlayerConfig = defaults),
                transientStatus = "Default Player settings reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetDefaultPlayerConfig() }
    }

    fun setCoverFlowPlayerConfig(config: app.dazzit.player.data.CoverFlowPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(coverFlowPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCoverFlowPlayerConfig(safe) }
    }

    fun resetCoverFlowPlayerConfig() {
        val defaults = app.dazzit.player.data.CoverFlowPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(coverFlowPlayerConfig = defaults),
                transientStatus = "Cover Flow Player settings reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetCoverFlowPlayerConfig() }
    }

    fun setCassettePlayerConfig(config: app.dazzit.player.data.CassettePlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(cassettePlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCassettePlayerConfig(safe) }
    }

    fun resetCassettePlayerConfig() {
        val defaults = app.dazzit.player.data.CassettePlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(cassettePlayerConfig = defaults),
                transientStatus = "Cassette settings reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetCassettePlayerConfig() }
    }

    fun setVinylPlayerConfig(config: app.dazzit.player.data.VinylPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(vinylPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setVinylPlayerConfig(safe) }
    }

    fun resetVinylPlayerConfig() {
        val defaults = app.dazzit.player.data.VinylPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(vinylPlayerConfig = defaults),
                transientStatus = "Vinyl settings reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetVinylPlayerConfig() }
    }

    fun setAppleMusicPlayerConfig(config: app.dazzit.player.data.AppleMusicPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(appleMusicPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setAppleMusicPlayerConfig(safe) }
    }

    fun resetAppleMusicPlayerConfig() {
        val defaults = app.dazzit.player.data.AppleMusicPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(appleMusicPlayerConfig = defaults),
                transientStatus = "Apple Music player reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetAppleMusicPlayerConfig() }
    }

    fun setPlayerElementColorStyle(style: app.dazzit.player.data.PlayerElementColorStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(playerElementColorStyle = style)) }
        viewModelScope.launch { settingsRepo.setPlayerElementColorStyle(style) }
    }

    fun setPlayerBackgroundStyle(style: app.dazzit.player.data.PlayerBackgroundStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(playerBackgroundStyle = style)) }
        viewModelScope.launch { settingsRepo.setPlayerBackgroundStyle(style) }
    }

    fun setMiniLyricsStyle(style: app.dazzit.player.data.MiniLyricsStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(miniLyricsStyle = style)) }
        viewModelScope.launch { settingsRepo.setMiniLyricsStyle(style) }
    }

    fun setSwapRomanizationAsMain(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(swapRomanizationAsMain = enabled)) }
        viewModelScope.launch { settingsRepo.setSwapRomanizationAsMain(enabled) }
    }

    fun setDisplayRefreshRateTarget(target: app.dazzit.player.data.DisplayRefreshRateTarget) {
        _uiState.update { it.copy(settings = it.settings.copy(displayRefreshRateTarget = target)) }
        viewModelScope.launch { settingsRepo.setDisplayRefreshRateTarget(target) }
    }

    fun setDetailSortOption(option: app.dazzit.player.data.DetailSortOption) {
        _uiState.update { it.copy(settings = it.settings.copy(detailSortOption = option)) }
        viewModelScope.launch { settingsRepo.setDetailSortOption(option) }
    }

    fun setLibrarySourceFilter(filter: app.dazzit.player.data.LibrarySourceFilter) {
        _uiState.update { it.copy(settings = it.settings.copy(librarySourceFilter = filter)) }
        viewModelScope.launch { settingsRepo.setLibrarySourceFilter(filter) }
    }

    /**
     * Copies a Photo Picker URI into app-internal filesDir/playlist_covers so custom covers
     * persist cleanly across reboots with zero broad storage permissions.
     */
    fun savePlaylistCoverOverride(playlistId: String, sourceUri: Uri) {
        if (playlistId.isBlank()) return
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val savedUri = runCatching {
                val dir = java.io.File(app.filesDir, "playlist_covers").apply { mkdirs() }
                val safeName = playlistId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
                val dest = java.io.File(dir, "${safeName}_${System.currentTimeMillis()}.jpg")
                app.contentResolver.openInputStream(sourceUri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Cannot read selected image")
                Uri.fromFile(dest).toString()
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (savedUri != null) {
                    _uiState.update { state ->
                        val next = state.settings.playlistCoverOverrides + (playlistId to savedUri)
                        state.copy(
                            settings = state.settings.copy(playlistCoverOverrides = next),
                            transientStatus = "Playlist cover updated",
                        )
                    }
                    settingsRepo.setPlaylistCoverOverride(playlistId, savedUri)
                } else {
                    setTransientStatus("Could not load selected cover image")
                }
            }
        }
    }

    fun clearPlaylistCoverOverride(playlistId: String) {
        if (playlistId.isBlank()) return
        _uiState.update { state ->
            val next = state.settings.playlistCoverOverrides - playlistId
            state.copy(
                settings = state.settings.copy(playlistCoverOverrides = next),
                transientStatus = "Playlist cover reset",
            )
        }
        viewModelScope.launch { settingsRepo.setPlaylistCoverOverride(playlistId, null) }
    }

    fun applyDeclarativeThemePack(pack: app.dazzit.player.data.DeclarativeThemePack) {
        val current = _uiState.value.settings
        val prevSnapshot = if (current.previousThemeSnapshotJson.isNullOrBlank()) {
            app.dazzit.player.data.DeclarativeThemePack.exportJson(
                app.dazzit.player.data.DeclarativeThemePack.fromCurrentSettings(
                    settings = current,
                    name = "Previous Setup",
                ),
            )
        } else {
            current.previousThemeSnapshotJson
        }
        val nextDark = pack.darkTheme
        val nextXmb = app.dazzit.player.ui.theme.XmbColorTheme.fromStoredName(pack.xmbColorTheme)
        val nextGrad = app.dazzit.player.ui.theme.XmbGradientVariant.fromStoredName(pack.xmbGradientVariant)
        val nextShell = app.dazzit.player.ui.components.AppUiShell.fromStoredName(pack.appUiShell)
        val nextLib = LibraryTheme.fromStoredName(pack.libraryTheme)
        val nextDefaultLib = DefaultLibraryStyle.fromStoredName(pack.defaultLibraryStyle)
        val nextPlayer = PlayerUiStyle.fromStoredName(pack.playerUiStyle)
        val nextElemStyle = app.dazzit.player.data.PlayerElementColorStyle.fromStoredName(pack.playerElementColorStyle)
        val nextBgStyle = app.dazzit.player.data.PlayerBackgroundStyle.fromStoredName(pack.playerBackgroundStyle)
        val nextSeek = SeekbarStyle.entries.firstOrNull { it.name == pack.seekbarStyle } ?: current.seekbarStyle
        val nextDock = app.dazzit.player.data.PlayerDockAction.normalizeDockIds(pack.playerDockActionIds)
        val nextVinylVar = app.dazzit.player.data.VinylDeckVariation.entries.firstOrNull { it.name == pack.vinylDeckVariation }
            ?: current.vinylPlayerConfig.deckVariation
        val nextCassLayout = app.dazzit.player.data.CassetteDeckLayout.entries.firstOrNull { it.name == pack.cassetteDeckLayout }
            ?: current.cassettePlayerConfig.deckLayout
        val nextLyricsWin = LyricsWindowStyle.fromStoredName(pack.lyricsWindowStyle)
        val nextMiniLyrics = app.dazzit.player.data.MiniLyricsStyle.fromStoredName(pack.miniLyricsStyle)
        val nextLyricsAnim = LyricsAnimationStyle.fromStoredName(pack.lyricsAnimationStyle)
        val nextFontScale = pack.lyricsFontScale.coerceIn(0.80f, 1.50f)
        val nextAnimSpeed = pack.animationSpeed.coerceIn(0.4f, 2.0f)

        val updatedSettings = current.copy(
            darkTheme = nextDark,
            xmbColorTheme = nextXmb,
            xmbGradientVariant = nextGrad,
            appUiShell = nextShell,
            libraryTheme = nextLib,
            defaultLibraryStyle = nextDefaultLib,
            playerUiStyle = nextPlayer,
            playerElementColorStyle = nextElemStyle,
            playerBackgroundStyle = nextBgStyle,
            seekbarStyle = nextSeek,
            playerDockActionIds = nextDock,
            vinylPlayerConfig = current.vinylPlayerConfig.copy(deckVariation = nextVinylVar),
            cassettePlayerConfig = current.cassettePlayerConfig.copy(deckLayout = nextCassLayout),
            lyricsWindowStyle = nextLyricsWin,
            miniLyricsStyle = nextMiniLyrics,
            lyricsAnimationStyle = nextLyricsAnim,
            lyricsFontScale = nextFontScale,
            animationSpeed = nextAnimSpeed,
            activeThemePackName = pack.name,
            previousThemeSnapshotJson = prevSnapshot,
        )
        _uiState.update {
            it.copy(
                settings = updatedSettings,
                transientStatus = "Applied theme pack: ${pack.name}",
            )
        }
        viewModelScope.launch {
            settingsRepo.setDarkTheme(nextDark)
            settingsRepo.setXmbColorTheme(nextXmb)
            settingsRepo.setXmbGradientVariant(nextGrad)
            settingsRepo.setAppUiShell(nextShell)
            settingsRepo.setLibraryTheme(nextLib)
            settingsRepo.setDefaultLibraryStyle(nextDefaultLib)
            settingsRepo.setPlayerUiStyle(nextPlayer)
            settingsRepo.setPlayerElementColorStyle(nextElemStyle)
            settingsRepo.setPlayerBackgroundStyle(nextBgStyle)
            settingsRepo.setSeekbarStyle(nextSeek)
            settingsRepo.setPlayerDockActionIds(nextDock)
            settingsRepo.setVinylPlayerConfig(updatedSettings.vinylPlayerConfig)
            settingsRepo.setCassettePlayerConfig(updatedSettings.cassettePlayerConfig)
            settingsRepo.setLyricsWindowStyle(nextLyricsWin)
            settingsRepo.setMiniLyricsStyle(nextMiniLyrics)
            settingsRepo.setLyricsAnimationStyle(nextLyricsAnim)
            settingsRepo.setLyricsFontScale(nextFontScale)
            settingsRepo.setAnimationSpeed(nextAnimSpeed)
            settingsRepo.setActiveThemePackMeta(pack.name, prevSnapshot)
        }
    }

    fun revertDeclarativeThemePack() {
        val snapJson = _uiState.value.settings.previousThemeSnapshotJson ?: return
        val restored = app.dazzit.player.data.DeclarativeThemePack.parseAndValidate(snapJson).getOrNull() ?: return
        applyDeclarativeThemePack(restored)
        _uiState.update {
            it.copy(
                settings = it.settings.copy(activeThemePackName = null, previousThemeSnapshotJson = null),
                transientStatus = "Reverted to previous theme",
            )
        }
        viewModelScope.launch { settingsRepo.setActiveThemePackMeta(null, null) }
    }

    fun setCdPlayerConfig(config: app.dazzit.player.data.CdPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(cdPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCdPlayerConfig(safe) }
    }

    fun resetCdPlayerConfig() {
        val defaults = app.dazzit.player.data.CdPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(cdPlayerConfig = defaults),
                transientStatus = "CD Player settings reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetCdPlayerConfig() }
    }

    fun setCdTrayPlayerConfig(config: app.dazzit.player.data.CdTrayPlayerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(cdTrayPlayerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setCdTrayPlayerConfig(safe) }
    }

    fun resetCdTrayPlayerConfig() {
        val defaults = app.dazzit.player.data.CdTrayPlayerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(cdTrayPlayerConfig = defaults),
                transientStatus = "CD Tray settings reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetCdTrayPlayerConfig() }
    }

    fun setDazuVisualizerConfig(config: app.dazzit.player.data.DazuVisualizerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(dazuVisualizerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setDazuVisualizerConfig(safe) }
    }

    fun resetDazuVisualizerConfig() {
        val defaults = app.dazzit.player.data.DazuVisualizerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(dazuVisualizerConfig = defaults),
                transientStatus = "dazu! visualizer reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetDazuVisualizerConfig() }
    }

    fun setDazhuVisualizerConfig(config: app.dazzit.player.data.DazhuVisualizerConfig) {
        val safe = config.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(dazhuVisualizerConfig = safe)) }
        viewModelScope.launch { settingsRepo.setDazhuVisualizerConfig(safe) }
    }

    fun resetDazhuVisualizerConfig() {
        val defaults = app.dazzit.player.data.DazhuVisualizerConfig()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(dazhuVisualizerConfig = defaults),
                transientStatus = "dazhu visualizer reset",
            )
        }
        viewModelScope.launch { settingsRepo.resetDazhuVisualizerConfig() }
    }

    fun setGaplessPlaybackEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                settings = it.settings.copy(gaplessPlaybackEnabled = enabled),
                transientStatus = if (enabled) "True gapless pre-buffering enabled" else "Gapless pre-buffering off",
            )
        }
        viewModelScope.launch { settingsRepo.setGaplessPlaybackEnabled(enabled) }
    }

    fun setReplayGainSettings(
        mode: String,
        preampDb: Float = _uiState.value.settings.replayGainPreampDb,
        fallbackDb: Float = _uiState.value.settings.replayGainFallbackDb,
        preventClipping: Boolean = _uiState.value.settings.replayGainPreventClipping,
    ) {
        val clampedPreamp = preampDb.coerceIn(-12f, 12f)
        val clampedFallback = fallbackDb.coerceIn(-12f, 12f)
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    replayGainMode = mode,
                    replayGainPreampDb = clampedPreamp,
                    replayGainFallbackDb = clampedFallback,
                    replayGainPreventClipping = preventClipping,
                ),
                transientStatus = if (mode == "OFF") "ReplayGain off (Bit-Perfect allowed)" else "ReplayGain $mode active",
            )
        }
        viewModelScope.launch {
            settingsRepo.setReplayGain(mode, clampedPreamp, clampedFallback, preventClipping)
        }
        syncReplayGainAndReevaluateFidelity()
    }

    fun setSpotifyUnofficialEnabled(enabled: Boolean) {
        if (!enabled) {
            spotifyCanvasJob?.cancel()
            spotify.onDisabled()
        }
        _uiState.update {
            it.copy(
                settings = it.settings.copy(spotifyUnofficialEnabled = enabled),
                spotifyPlaylists = if (enabled) it.spotifyPlaylists else emptyList(),
                activeSpotifyCanvasUrl = if (enabled) it.activeSpotifyCanvasUrl else null,
                transientStatus = if (enabled) {
                    "Spotify enabled (Unofficial, may break)"
                } else {
                    "Spotify disabled"
                },
            )
        }
        if (enabled) {
            spotify.hydrateIfEnabled()
            _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
        }
        viewModelScope.launch { settingsRepo.setSpotifyUnofficialEnabled(enabled) }
    }

    fun setWebModulesEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                settings = it.settings.copy(webModulesEnabled = enabled),
                transientStatus = if (enabled) "Sandboxed Web Modules enabled" else "Web Modules disabled",
            )
        }
        if (!enabled) _uiState.value.settings.addonSources.sources
            .filter { it.id.startsWith("catalog_") }.forEach { dropCatalog(it.id) }
        viewModelScope.launch { settingsRepo.setWebModulesEnabled(enabled) }
    }

    fun saveSubsonicServersJson(json: String) {
        _uiState.update { it.copy(settings = it.settings.copy(subsonicServersJson = json)) }
        viewModelScope.launch { settingsRepo.setSubsonicServersJson(json) }
    }

    fun saveNetworkSharesJson(json: String) {
        _uiState.update { it.copy(settings = it.settings.copy(networkSharesJson = json)) }
        viewModelScope.launch { settingsRepo.setNetworkSharesJson(json) }
    }

    fun playNetworkStreamTrack(track: LibraryTrack) {
        val current = _uiState.value.queue
        val updated = if (current.any { it.id == track.id }) current else (current + track)
        _uiState.update { it.copy(queue = updated, activeTrack = track) }
        selectTrackAndPlay(track)
    }

    private fun syncReplayGainAndReevaluateFidelity() {
        syncDspChain()
    }

    fun setAutoRomanizeLyrics(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(autoRomanizeLyrics = enabled)) }
        viewModelScope.launch { settingsRepo.setAutoRomanizeLyrics(enabled) }
    }

    fun playUiNavigationTick() {
        if (outgoing.get()?.playerRoute == true) return
        val s = _uiState.value.settings
        UiSoundEngine.playScrollTick(
            context = getApplication(),
            enabled = s.libraryUiSoundsEnabled,
            preset = s.uiSoundPreset,
            volume = s.uiSoundVolume,
            isMusicPlaying = _uiState.value.isPlaying,
            muteWhilePlaying = s.muteUiSoundsWhilePlaying,
            channel = s.libraryUiSoundChannel,
        )
    }

    fun playPlayerUiSfx(sfx: PlayerUiSfx) {
        if (outgoing.get()?.playerRoute == true) return
        val s = _uiState.value.settings
        UiSoundEngine.playPlayerSfx(
            context = getApplication(),
            sfx = sfx,
            enabled = UiSoundEngine.shouldPlayPlayerUiSfxForStyle(s, sfx),
            channel = s.playerUiSoundChannel,
            volume = s.uiSoundVolume,
        )
    }

    fun setUiSoundsEnabled(enabled: Boolean) {
        setLibraryUiSoundsEnabled(enabled)
    }

    fun setLibraryUiSoundsEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    uiSoundsEnabled = enabled,
                    libraryUiSoundsEnabled = enabled,
                ),
            )
        }
        viewModelScope.launch { settingsRepo.setLibraryUiSoundsEnabled(enabled) }
    }

    fun setLibraryUiSoundChannel(channel: UiSoundOutputChannel) {
        _uiState.update {
            it.copy(settings = it.settings.copy(libraryUiSoundChannel = channel))
        }
        viewModelScope.launch { settingsRepo.setLibraryUiSoundChannel(channel) }
        UiSoundEngine.previewPreset(
            context = getApplication(),
            preset = _uiState.value.settings.uiSoundPreset,
            volume = _uiState.value.settings.uiSoundVolume,
            channel = channel,
        )
    }

    fun setPlayerUiSoundsEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(settings = it.settings.copy(playerUiSoundsEnabled = enabled))
        }
        viewModelScope.launch { settingsRepo.setPlayerUiSoundsEnabled(enabled) }
        if (enabled) {
            UiSoundEngine.playPlayerSfx(
                context = getApplication(),
                sfx = PlayerUiSfx.UI_TICK,
                enabled = true,
                channel = _uiState.value.settings.playerUiSoundChannel,
                volume = _uiState.value.settings.uiSoundVolume,
            )
        }
    }

    fun setPlayerUiSoundChannel(channel: UiSoundOutputChannel) {
        _uiState.update {
            it.copy(settings = it.settings.copy(playerUiSoundChannel = channel))
        }
        viewModelScope.launch { settingsRepo.setPlayerUiSoundChannel(channel) }
        UiSoundEngine.playPlayerSfx(
            context = getApplication(),
            sfx = PlayerUiSfx.UI_TICK,
            enabled = _uiState.value.settings.playerUiSoundsEnabled,
            channel = channel,
            volume = _uiState.value.settings.uiSoundVolume,
        )
    }

    fun setUiSoundPreset(preset: UiSoundPreset) {
        viewModelScope.launch { settingsRepo.setUiSoundPreset(preset) }
        UiSoundEngine.previewPreset(
            context = getApplication(),
            preset = preset,
            volume = _uiState.value.settings.uiSoundVolume,
            channel = _uiState.value.settings.libraryUiSoundChannel,
        )
    }

    fun setUiSoundVolume(volume: Float) {
        viewModelScope.launch { settingsRepo.setUiSoundVolume(volume) }
    }

    fun setMuteUiSoundsWhilePlaying(muted: Boolean) {
        viewModelScope.launch { settingsRepo.setMuteUiSoundsWhilePlaying(muted) }
    }

    fun importCustomUiSound(uri: Uri) {
        takePersistablePermission(uri)
        viewModelScope.launch {
            val label = UiSoundEngine.importCustomSound(getApplication(), uri)
            if (label != null) {
                settingsRepo.setCustomUiSoundName(label)
                settingsRepo.setUiSoundPreset(UiSoundPreset.CUSTOM)
                settingsRepo.setLibraryUiSoundsEnabled(true)
                UiSoundEngine.previewPreset(
                    context = getApplication(),
                    preset = UiSoundPreset.CUSTOM,
                    volume = _uiState.value.settings.uiSoundVolume,
                    channel = _uiState.value.settings.libraryUiSoundChannel,
                )
                _uiState.update { it.copy(transientStatus = "Loaded: $label") }
            } else {
                _uiState.update { it.copy(transientStatus = "Could not load sound") }
            }
        }
    }

    fun setShowBottomLyricsCaption(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowBottomLyricsCaption(enabled) }
    }

    fun setLyricsCanvasBackdrop(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setLyricsCanvasBackdrop(enabled) }
    }

    fun setOnlineLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setOnlineLyricsEnabled(enabled)
            _uiState.value.activeTrack?.let { resolveLyricsForTrack(it) }
        }
    }

    fun setLyricsProviders(config: LyricsProvidersConfig) {
        val norm = config.normalized()
        _uiState.update { it.copy(settings = it.settings.copy(lyricsProviders = norm)) }
        viewModelScope.launch {
            settingsRepo.setLyricsProviders(norm)
        }
    }

    fun moveLyricProvider(id: String, delta: Int) {
        setLyricsProviders(_uiState.value.settings.lyricsProviders.moveProvider(id, delta))
    }

    fun toggleLyricProvider(id: String, enabled: Boolean) {
        setLyricsProviders(_uiState.value.settings.lyricsProviders.withProviderEnabled(id, enabled))
    }

    fun addCustomLyricProvider(name: String, rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) && !trimmed.startsWith("http://", ignoreCase = true)) {
            return false
        }
        val next = _uiState.value.settings.lyricsProviders.addCustomProvider(name, trimmed)
        setLyricsProviders(next)
        setTransientStatus("Added lyric provider")
        return true
    }

    fun removeCustomLyricProvider(id: String) {
        setLyricsProviders(_uiState.value.settings.lyricsProviders.removeCustomProvider(id))
    }

    fun setLyricsWindowStyle(style: LyricsWindowStyle) {
        _uiState.update { it.copy(settings = it.settings.copy(lyricsWindowStyle = style)) }
        viewModelScope.launch { settingsRepo.setLyricsWindowStyle(style) }
    }

    fun setLyricsBehavior(behavior: LyricsBehaviorConfig) {
        _uiState.update { it.copy(settings = it.settings.copy(lyricsBehavior = behavior)) }
        viewModelScope.launch { settingsRepo.setLyricsBehavior(behavior) }
    }

    fun setLyricsOffsetMs(offsetMs: Int) {
        val clamped = offsetMs.coerceIn(-5_000, 5_000)
        _uiState.update { it.copy(settings = it.settings.copy(lyricsOffsetMs = clamped)) }
        viewModelScope.launch { settingsRepo.setLyricsOffsetMs(clamped) }
    }

    fun setAddonSources(config: AddonSourcesConfig) {
        val norm = config.normalized()
        val previous = _uiState.value.settings.addonSources.sources
        _uiState.update { it.copy(settings = it.settings.copy(addonSources = norm)) }
        previous.filter { it.id.startsWith("catalog_") && !norm.isSourceEnabled(it.id) }
            .forEach { dropCatalog(it.id) }
        norm.sources.forEach { src -> moduleSecurityRepo.ensureModuleRegistered(src.id, src.url) }
        viewModelScope.launch { settingsRepo.setAddonSources(norm) }
    }

    fun moveAddonSource(id: String, delta: Int) {
        setAddonSources(_uiState.value.settings.addonSources.moveSource(id, delta))
    }

    fun toggleAddonSource(id: String, enabled: Boolean) {
        setAddonSources(_uiState.value.settings.addonSources.setSourceEnabled(id, enabled))
    }

    fun setAllowLocalHttpForModules(enabled: Boolean) {
        moduleSecurityRepo.allowLocalHttp = enabled
        _uiState.update { it.copy(settings = it.settings.copy(allowLocalHttpForModules = enabled)) }
        viewModelScope.launch { settingsRepo.setAllowLocalHttpForModules(enabled) }
    }

    fun addAddonSourceByUrl(rawUrl: String): AddonSourceEntry? {
        val allowLocal = _uiState.value.settings.allowLocalHttpForModules
        val entry = AddonSourceManager.parseAndDescribeAddonUrl(rawUrl, allowLocalHttp = allowLocal)
            ?: return null
        val next = _uiState.value.settings.addonSources.addOrUpdateSource(entry)
        setAddonSources(next)
        setTransientStatus("Added module: ${entry.name}")
        return entry
    }

    fun installWebModuleByUrl(
        rawUrl: String,
        permissionConfirmed: Boolean = false,
        onResult: (Result<AddonSourceEntry>) -> Unit = {},
    ) {
        if (!_uiState.value.settings.webModulesEnabled) {
            val err = IllegalStateException("Enable Web Modules in Settings before installing")
            setTransientStatus(err.message ?: "Web Modules are disabled")
            onResult(Result.failure(err))
            return
        }
        if (!permissionConfirmed) {
            val err = IllegalStateException("Explicit user permission is required before installing a Web Module")
            setTransientStatus(err.message ?: "Permission required")
            onResult(Result.failure(err))
            return
        }
        val allowLocal = _uiState.value.settings.allowLocalHttpForModules
        viewModelScope.launch {
            val res = AddonSourceManager.fetchAndInstallWebModule(
                rawUrl = rawUrl,
                securityRepository = moduleSecurityRepo,
                allowLocalHttp = allowLocal,
            )
            res.onSuccess { entry ->
                val next = _uiState.value.settings.addonSources.addOrUpdateSource(entry)
                setAddonSources(next)
                if (entry.id.startsWith("catalog_")) {
                    val message = runCatching { refreshCatalog(entry) }.getOrElse { it.message ?: "Catalog unavailable" }
                    setTransientStatus(message)
                } else setTransientStatus("Installed Web Module: ${entry.name}")
            }.onFailure { err ->
                setTransientStatus(err.message ?: "Module blocked or unreachable")
            }
            onResult(res)
        }
    }

    fun removeAddonSource(id: String) {
        setAddonSources(_uiState.value.settings.addonSources.removeSource(id))
        moduleSecurityRepo.removeModule(id)
    }

    fun probeAddonSource(entry: AddonSourceEntry, onResult: (String) -> Unit = {}) {
        if (!_uiState.value.settings.webModulesEnabled) {
            val msg = "Web Modules are disabled in Settings"
            onResult(msg)
            setTransientStatus(msg)
            return
        }
        viewModelScope.launch {
            val res = if (entry.id.startsWith("catalog_")) runCatching { refreshCatalog(entry) }
            else AddonSourceManager.probeAddonMetadata(
                entry = entry,
                securityRepository = moduleSecurityRepo,
            )
            val msg = res.fold(
                onSuccess = { "${entry.name}: $it" },
                onFailure = { "${entry.name}: ${it.message ?: "error"}" },
            )
            onResult(msg)
            setTransientStatus(msg)
        }
    }

    fun setModuleHostAllowed(moduleId: String, hostname: String, allowed: Boolean): Boolean {
        val updated = moduleSecurityRepo.setHostAllowed(moduleId, hostname, allowed)
        if (!updated) {
            setTransientStatus("Declared manifest hosts cannot be modified at runtime")
        }
        return updated
    }

    fun clearModuleAuditLog(moduleId: String) {
        moduleSecurityRepo.clearAuditLog(moduleId)
        setTransientStatus("Module network log cleared")
    }

    // ---- Scrobbling (Last.fm / Libre.fm / ListenBrainz) ----

    fun setScrobbleConfig(config: ScrobbleConfig) {
        val clamped = config.clamped()
        scrobbleManager.updateConfig(clamped)
        _uiState.update { it.copy(settings = it.settings.copy(scrobbleConfig = clamped)) }
        viewModelScope.launch { settingsRepo.setScrobbleConfig(clamped) }
    }

    fun connectAudioscrobbler(
        service: ScrobbleServiceType,
        username: String,
        password: String,
        apiKey: String,
        apiSecret: String,
        onResult: (Result<String>) -> Unit = {},
    ) {
        viewModelScope.launch {
            val res = scrobbleManager.connectAudioscrobblerWithCredentials(
                service = service,
                username = username,
                password = password,
                apiKey = apiKey,
                apiSecret = apiSecret,
            )
            res.onSuccess { user ->
                val cur = _uiState.value.settings.scrobbleConfig
                val next = when (service) {
                    ScrobbleServiceType.LAST_FM -> cur.copy(lastFmEnabled = true)
                    ScrobbleServiceType.LIBRE_FM -> cur.copy(libreFmEnabled = true)
                    ScrobbleServiceType.LISTENBRAINZ -> cur
                }
                setScrobbleConfig(next)
                setTransientStatus("Connected ${service.displayName} as $user")
            }.onFailure { err ->
                setTransientStatus(err.message ?: "${service.displayName} sign-in failed")
            }
            onResult(res)
        }
    }

    fun connectListenBrainz(token: String, onResult: (Result<String>) -> Unit = {}) {
        viewModelScope.launch {
            val res = scrobbleManager.connectListenBrainzToken(token)
            res.onSuccess { user ->
                setScrobbleConfig(_uiState.value.settings.scrobbleConfig.copy(listenBrainzEnabled = true))
                setTransientStatus("Connected ListenBrainz as $user")
            }.onFailure { err ->
                setTransientStatus(err.message ?: "ListenBrainz token validation failed")
            }
            onResult(res)
        }
    }

    fun disconnectScrobbleService(service: ScrobbleServiceType) {
        scrobbleManager.disconnectService(service)
        val cur = _uiState.value.settings.scrobbleConfig
        val next = when (service) {
            ScrobbleServiceType.LAST_FM -> cur.copy(lastFmEnabled = false)
            ScrobbleServiceType.LIBRE_FM -> cur.copy(libreFmEnabled = false)
            ScrobbleServiceType.LISTENBRAINZ -> cur.copy(listenBrainzEnabled = false)
        }
        setScrobbleConfig(next)
        setTransientStatus("Disconnected ${service.displayName}")
    }

    fun flushScrobbleQueue() {
        viewModelScope.launch {
            val flushed = scrobbleManager.flushOfflineQueue()
            setTransientStatus(
                if (flushed > 0) "Synced $flushed queued scrobble(s)"
                else "Scrobble queue checked (${_uiState.value.scrobbleStatus.queuedCount} pending)",
            )
        }
    }

    // ---- Discord Custom Rich Presence ----

    fun setDiscordPresenceConfig(config: DiscordPresenceConfig) {
        discordClient.updateConfig(config)
        _uiState.update { it.copy(settings = it.settings.copy(discordPresenceConfig = config)) }
        viewModelScope.launch { settingsRepo.setDiscordPresenceConfig(config) }
    }

    fun setDiscordGatewayToken(token: String) {
        discordClient.setToken(token)
        val current = _uiState.value.settings.discordPresenceConfig
        if (token.isNotBlank() && !current.enabled) {
            setDiscordPresenceConfig(current.copy(enabled = true))
        }
        setTransientStatus(if (token.isNotBlank()) "Discord Gateway token saved securely" else "Discord token cleared")
    }

    fun disconnectDiscord() {
        discordClient.clearToken()
        setDiscordPresenceConfig(_uiState.value.settings.discordPresenceConfig.copy(enabled = false))
        setTransientStatus("Discord Rich Presence disconnected")
    }

    fun setAppThemeStyle(style: AppThemeStyle) {
        viewModelScope.launch { settingsRepo.setAppThemeStyle(style) }
    }

    fun setLyricsAnimationStyle(style: LyricsAnimationStyle) {
        viewModelScope.launch { settingsRepo.setLyricsAnimationStyle(style) }
    }

    fun setLyricsFontScale(scale: Float) {
        viewModelScope.launch { settingsRepo.setLyricsFontScale(scale) }
    }

    fun setLyricsCenterAligned(centered: Boolean) {
        viewModelScope.launch { settingsRepo.setLyricsCenterAligned(centered) }
    }

    fun clearLyricsCache() {
        viewModelScope.launch(Dispatchers.IO) {
            LyricsResolver.clearOnlineCache(getApplication())
            _uiState.update { it.copy(transientStatus = "Lyrics cache cleared") }
        }
    }

    private fun flushListeningBuffer() {
        val track = bufferedTrack ?: return
        val delta = bufferedListenMs
        bufferedListenMs = 0L
        if (delta <= 0L || (track.videoId != null && !_uiState.value.settings.mergeListeningStats)) return
        val dateIso = LocalDate.now().toString()
        statsPersistScope.launch {
            statsRepo.recordListeningDuration(track, delta, dateIso)
        }
    }

    // ---- Hardware & USB DAC Probe ----

    fun pingCore() {
        appendProbeLog("${corePlayer.helloFromCore()}\nAuthority: ${corePlayer.fidelityAuthorityLabel()}")
        corePlayer.emitTestEvents()
    }

    fun cycleVerificationCheck(itemId: String) {
        val current = app.dazzit.player.data.CheckResult.fromStoredName(
            _uiState.value.settings.verificationChecklist[itemId]
        )
        val next = current.next()
        viewModelScope.launch {
            settingsRepo.setVerificationCheckResult(itemId, next)
        }
    }

    fun resetVerificationChecklist() {
        viewModelScope.launch {
            settingsRepo.resetVerificationChecklist()
            _uiState.update { it.copy(transientStatus = "Verification checklist reset") }
        }
    }

    fun buildVerificationReport(): String {
        val st = _uiState.value
        val rawDsdAlt = st.usbDacInfo?.let { app.dazzit.player.core.usb.UsbFormat.selectDsdAlt(it, 2) } != null
        val telemetry = app.dazzit.player.data.VerificationTelemetry(
            rustAuthorityActive = st.rustFidelityActive,
            rustHello = st.rustCoreHello,
            deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim(),
            androidSdk = android.os.Build.VERSION.SDK_INT,
            usbDacName = st.usbDacName,
            usbSupportedRatesHz = st.usbSupportedRatesHz,
            usbHasRawDsdAlt = rawDsdAlt,
            usbHasHardwareVolume = st.usbDacInfo?.hasHardwareVolume == true,
            opusReport = st.opusReport,
            oauthSignedIn = musicLogin.isSignedIn,
            oauthModeLabel = "InnerTube Cookie",
            savedSongCount = st.savedSongCount,
        )
        return app.dazzit.player.data.VerificationCatalog.formatMarkdownReport(
            storedResults = st.settings.verificationChecklist,
            telemetry = telemetry,
        )
    }

    fun scanOutputs() {
        appendProbeLog(audioProbe.scan())
    }

    fun tryBitPerfect(rate: Int?) {
        val result = audioProbe.tryBitPerfect(rate)
        appendProbeLog(result.report)
        val facts = result.facts ?: return
        val fmt = facts.actualFormat ?: AudioFormat(44_100, 16, 2)
        corePlayer.loadSource(TrackSource.LocalFile("probe.flac", LocalCodec.FLAC), fmt)
        corePlayer.reportOutputFacts(facts)
        _uiState.update {
            it.copy(
                outputFacts = facts,
                outputStatus = corePlayer.currentStatus(),
            )
        }
        appendProbeLog("Label now: ${corePlayer.currentStatus()}")
    }

    fun clearBitPerfect() {
        appendProbeLog(audioProbe.clear())
    }

    fun readUsbDescriptors(takeover: Boolean) {
        usbProbe.start(takeover = takeover)
    }

    fun playUsbTestTone(rate: Int, bits: Int, useFeedback: Boolean) {
        usbProbe.start(takeover = false, toneRate = rate, toneBits = bits, useFeedback = useFeedback)
    }

    fun setAllowDopFallback(enabled: Boolean) {
        _uiState.update { it.copy(allowDopFallback = enabled) }
    }

    fun setUsbTakeoverEnabled(enabled: Boolean) {
        _uiState.update { it.copy(usbTakeoverEnabled = enabled) }
    }

    fun readUsbHardwareVolume() {
        val takeover = _uiState.value.usbTakeoverEnabled
        usbProbe.readHardwareVolume(takeover = takeover) { snapshot, report ->
            mainHandler.post {
                appendProbeLog(report)
                if (snapshot != null) {
                    _uiState.update { st ->
                        st.copy(
                            usbDacInfo = snapshot.dacInfo,
                            usbDacName = snapshot.deviceName,
                            usbHardwareVolumeRange = snapshot.range ?: st.usbHardwareVolumeRange,
                            usbHardwareVolumeDb = snapshot.currentDb ?: st.usbHardwareVolumeDb,
                            usbHardwareMuted = snapshot.muted,
                        )
                    }
                }
            }
        }
    }

    fun setUsbHardwareVolumeDb(gainDb: Float) {
        val st = _uiState.value
        val range = st.usbHardwareVolumeRange
        _uiState.update { it.copy(usbHardwareVolumeDb = gainDb) }
        usbProbe.setHardwareVolumeDb(
            gainDb = gainDb,
            range = range,
            takeover = st.usbTakeoverEnabled,
        ) { appliedDb, report ->
            mainHandler.post {
                appendProbeLog(report)
                if (appliedDb != null) {
                    _uiState.update { cur -> cur.copy(usbHardwareVolumeDb = appliedDb) }
                }
            }
        }
    }

    fun setUsbHardwareMute(muted: Boolean) {
        val takeover = _uiState.value.usbTakeoverEnabled
        usbProbe.setHardwareMute(muted = muted, takeover = takeover) { appliedMuted, report ->
            mainHandler.post {
                appendProbeLog(report)
                if (appliedMuted != null) {
                    _uiState.update { cur -> cur.copy(usbHardwareMuted = appliedMuted) }
                }
            }
        }
    }

    private fun appendProbeLog(line: String) {
        _uiState.update { state ->
            val prefix = if (state.probeLog.isBlank()) "" else state.probeLog + "\n\n"
            state.copy(probeLog = prefix + line.trimEnd())
        }
    }

    fun setPreviewAppUpdateAvailable(available: Boolean) {
        _uiState.update {
            it.copy(
                appUpdate = AppUpdateState(
                    updateAvailable = available,
                    latestVersion = if (available) "Phase 8 Preview" else null,
                    downloadUrl = null,
                ),
                transientStatus = if (available) {
                    "App update pill preview active (backend in Phase 8)"
                } else {
                    "App update pill preview cleared"
                },
            )
        }
    }

    // ---- Online Metadata, Cover Art & Library Diagnostics Tools ----

    fun setOnlineMetadataAndArtEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setOnlineMetadataAndArtEnabled(enabled)
            if (enabled) {
                triggerAutoMetadataEnrichmentIfEnabled(_uiState.value.queue)
            }
        }
    }

    fun setLyricsSaveDestination(destination: LyricsSaveDestination) {
        viewModelScope.launch {
            settingsRepo.setLyricsSaveDestination(destination)
        }
    }

    private fun triggerAutoMetadataEnrichmentIfEnabled(tracks: List<LibraryTrack>) {
        if (!_uiState.value.settings.onlineMetadataAndArtEnabled) return
        val localTracks = tracks.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
        if (localTracks.isEmpty()) return

        autoEnrichJob?.cancel()
        autoEnrichJob = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val newConflicts = mutableListOf<MetadataCoverConflict>()
            var updatedAnyTrack = false

            for (track in localTracks.take(40)) {
                val uri = track.uri ?: continue
                val facts = MetadataAndArtResolver.inspectTrackFacts(ctx, track)
                val needsMeta = facts.existingTitleTag == null &&
                    MetadataAndArtResolver.isPlaceholderTitle(track.title, facts.fileName) ||
                    MetadataAndArtResolver.isPlaceholderArtist(track.artist) ||
                    MetadataAndArtResolver.isPlaceholderAlbum(track.album)
                val hasArt = facts.hasEmbeddedArtwork || facts.hasSiblingFolderArt || facts.hasOverrideArtwork ||
                    MetadataAndArtResolver.artworkAutoCacheFile(ctx, uri).let { it.exists() && it.length() > 0L }
                if (!needsMeta && hasArt) continue

                val candidate = MetadataAndArtResolver.findBestOnlineMatchForTrack(track, automatic = true) ?: continue
                val eval = MetadataAndArtResolver.evaluateDiff(track, facts, candidate)

                if (eval.fillCoverUrl != null) {
                    val bytes = MetadataAndArtResolver.downloadArtworkBytes(eval.fillCoverUrl)
                    if (bytes != null) {
                        MetadataAndArtResolver.writeArtworkAutoCache(ctx, uri, bytes)
                        ArtworkLoader.invalidateUri(ctx, uri)
                        EmbeddedArtCache.invalidateUri(uri)
                    }
                }
                if (eval.fillTitle != null || eval.fillArtist != null || eval.fillAlbum != null) {
                    val nextTitle = eval.fillTitle ?: track.title
                    val nextArtist = eval.fillArtist ?: track.artist
                    val nextAlbum = eval.fillAlbum ?: track.album
                    applyTrackMetadataInMemory(track.id, nextTitle, nextArtist, nextAlbum)
                    updatedAnyTrack = true
                }
                val conflict = eval.conflict
                if (conflict != null && conflict.signature !in dismissedDiagnosticsState.conflictSignatures) {
                    newConflicts.add(conflict)
                }
            }

            if (updatedAnyTrack) {
                persistCurrentQueueSnapshot()
            }
            if (newConflicts.isNotEmpty()) {
                _uiState.update { state ->
                    val merged = (state.metadataConflicts + newConflicts)
                        .distinctBy { it.trackId }
                        .filterNot { it.signature in dismissedDiagnosticsState.conflictSignatures }
                    state.copy(metadataConflicts = merged)
                }
            }
        }
    }

    fun scanMetadataConflicts() {
        conflictScanJob?.cancel()
        conflictScanJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isScanningConflicts = true) }
            val ctx = getApplication<Application>()
            val localTracks = _uiState.value.queue.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
            val found = mutableListOf<MetadataCoverConflict>()
            for (track in localTracks) {
                val uri = track.uri ?: continue
                val facts = MetadataAndArtResolver.inspectTrackFacts(ctx, track)
                val candidate = MetadataAndArtResolver.findBestOnlineMatchForTrack(track) ?: continue
                val eval = MetadataAndArtResolver.evaluateDiff(track, facts, candidate)
                if (eval.fillCoverUrl != null && _uiState.value.settings.onlineMetadataAndArtEnabled) {
                    val bytes = MetadataAndArtResolver.downloadArtworkBytes(eval.fillCoverUrl)
                    if (bytes != null) {
                        MetadataAndArtResolver.writeArtworkAutoCache(ctx, uri, bytes)
                        ArtworkLoader.invalidateUri(ctx, uri)
                        EmbeddedArtCache.invalidateUri(uri)
                    }
                }
                val conflict = eval.conflict
                if (conflict != null && conflict.signature !in dismissedDiagnosticsState.conflictSignatures) {
                    found.add(conflict)
                }
            }
            _uiState.update { state ->
                state.copy(
                    metadataConflicts = found.distinctBy { it.trackId },
                    isScanningConflicts = false,
                    transientStatus = if (found.isEmpty()) "No differing metadata or cover conflicts" else "${found.size} metadata conflict(s) found",
                )
            }
        }
    }

    fun approveMetadataConflict(trackId: String) {
        val conflict = _uiState.value.metadataConflicts.firstOrNull { it.trackId == trackId } ?: return
        val track = _uiState.value.queue.firstOrNull { it.id == trackId } ?: return
        val cand = conflict.onlineCandidate
        applyRepairMetadataAndCover(
            track = track,
            title = cand.title,
            artist = cand.artist,
            album = cand.album,
            newCoverBytes = null,
            newCoverUrl = cand.artworkUrl,
        )
    }

    fun rejectMetadataConflict(trackId: String) {
        val conflict = _uiState.value.metadataConflicts.firstOrNull { it.trackId == trackId } ?: return
        val updatedSigs = dismissedDiagnosticsState.conflictSignatures + conflict.signature
        dismissedDiagnosticsState = dismissedDiagnosticsState.copy(conflictSignatures = updatedSigs)
        viewModelScope.launch(Dispatchers.IO) {
            MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
        }
        _uiState.update { state ->
            state.copy(
                metadataConflicts = state.metadataConflicts.filterNot { it.trackId == trackId },
                transientStatus = "Rejected metadata replacement",
            )
        }
    }

    fun massApproveMetadataConflicts() {
        val list = _uiState.value.metadataConflicts.toList()
        if (list.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (conflict in list) {
                val track = _uiState.value.queue.firstOrNull { it.id == conflict.trackId } ?: continue
                val cand = conflict.onlineCandidate
                performRepairWrite(
                    track = track,
                    title = cand.title,
                    artist = cand.artist,
                    album = cand.album,
                    newCoverBytes = null,
                    newCoverUrl = cand.artworkUrl,
                )
            }
            _uiState.update {
                it.copy(
                    metadataConflicts = emptyList(),
                    transientStatus = "Corrected ${list.size} track(s)",
                )
            }
        }
    }

    fun massRejectMetadataConflicts() {
        val list = _uiState.value.metadataConflicts
        if (list.isEmpty()) return
        val updatedSigs = dismissedDiagnosticsState.conflictSignatures + list.map { it.signature }
        dismissedDiagnosticsState = dismissedDiagnosticsState.copy(conflictSignatures = updatedSigs)
        viewModelScope.launch(Dispatchers.IO) {
            MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
        }
        _uiState.update {
            it.copy(
                metadataConflicts = emptyList(),
                transientStatus = "Rejected ${list.size} conflict(s)",
            )
        }
    }

    fun scanPotentialDuplicates() {
        duplicateScanJob?.cancel()
        duplicateScanJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isScanningDuplicates = true) }
            val ctx = getApplication<Application>()
            val localTracks = _uiState.value.queue.filter { !it.isReferenceTone && it.videoId == null }
            val factsById = localTracks.associate { tr ->
                tr.id to MetadataAndArtResolver.inspectTrackFacts(ctx, tr)
            }
            val groups = MetadataAndArtResolver.detectPotentialDuplicates(
                tracks = localTracks,
                factsByTrackId = factsById,
                dismissedSignatures = dismissedDiagnosticsState.duplicateGroupSignatures,
            )
            _uiState.update {
                it.copy(
                    potentialDuplicates = groups,
                    isScanningDuplicates = false,
                    transientStatus = if (groups.isEmpty()) "No duplicates found" else "${groups.size} duplicate group(s) found",
                )
            }
        }
    }

    fun approveDuplicateGroup(groupId: String, keepTrackId: String) {
        val group = _uiState.value.potentialDuplicates.firstOrNull { it.groupId == groupId } ?: return
        val dropIds = group.entries.map { it.track.id }.filterNot { it == keepTrackId }.toSet()
        if (dropIds.isNotEmpty()) {
            _uiState.update { state ->
                val updatedQueue = state.queue.filterNot { it.id in dropIds }
                val updatedUpNext = state.upNextQueue.filterNot { it.id in dropIds }
                val updatedPlaylists = state.customPlaylists.map { pl ->
                    pl.copy(trackIds = pl.trackIds.filterNot { it in dropIds })
                }
                statsPersistScope.launch { playlistRepo.save(updatedPlaylists) }
                state.copy(
                    queue = updatedQueue,
                    homePlaylists = SmartAudioEngine.generateHomePlaylists(updatedQueue),
                    upNextQueue = updatedUpNext,
                    smartDjUpcoming = updatedUpNext,
                    customPlaylists = updatedPlaylists,
                    potentialDuplicates = state.potentialDuplicates.filterNot { it.groupId == groupId },
                    transientStatus = "Kept best copy · removed ${dropIds.size}",
                )
            }
            persistCurrentQueueSnapshot()
        }
    }

    fun rejectDuplicateGroup(groupId: String) {
        val group = _uiState.value.potentialDuplicates.firstOrNull { it.groupId == groupId } ?: return
        val updatedSigs = dismissedDiagnosticsState.duplicateGroupSignatures + group.signature
        dismissedDiagnosticsState = dismissedDiagnosticsState.copy(duplicateGroupSignatures = updatedSigs)
        viewModelScope.launch(Dispatchers.IO) {
            MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
        }
        _uiState.update { state ->
            state.copy(
                potentialDuplicates = state.potentialDuplicates.filterNot { it.groupId == groupId },
                transientStatus = "Marked as not duplicate",
            )
        }
    }

    fun massCleanPotentialDuplicates() {
        val groups = _uiState.value.potentialDuplicates.toList()
        if (groups.isEmpty()) return
        val dropIds = groups.flatMap { grp ->
            grp.entries.map { it.track.id }.filterNot { it == grp.recommendedKeepTrackId }
        }.toSet()
        _uiState.update { state ->
            val updatedQueue = state.queue.filterNot { it.id in dropIds }
            val updatedUpNext = state.upNextQueue.filterNot { it.id in dropIds }
            val updatedPlaylists = state.customPlaylists.map { pl ->
                pl.copy(trackIds = pl.trackIds.filterNot { it in dropIds })
            }
            statsPersistScope.launch { playlistRepo.save(updatedPlaylists) }
            state.copy(
                queue = updatedQueue,
                homePlaylists = SmartAudioEngine.generateHomePlaylists(updatedQueue),
                upNextQueue = updatedUpNext,
                smartDjUpcoming = updatedUpNext,
                customPlaylists = updatedPlaylists,
                potentialDuplicates = emptyList(),
                transientStatus = "Cleaned ${dropIds.size} duplicate track(s)",
            )
        }
        persistCurrentQueueSnapshot()
    }

    fun massRejectPotentialDuplicates() {
        val groups = _uiState.value.potentialDuplicates
        if (groups.isEmpty()) return
        val updatedSigs = dismissedDiagnosticsState.duplicateGroupSignatures + groups.map { it.signature }
        dismissedDiagnosticsState = dismissedDiagnosticsState.copy(duplicateGroupSignatures = updatedSigs)
        viewModelScope.launch(Dispatchers.IO) {
            MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
        }
        _uiState.update {
            it.copy(
                potentialDuplicates = emptyList(),
                transientStatus = "Rejected ${groups.size} duplicate group(s)",
            )
        }
    }

    fun searchOnlineMetadataForRepair(title: String, artist: String, album: String) {
        repairSearchJob?.cancel()
        repairSearchJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isSearchingRepairMetadata = true) }
            val results = MetadataAndArtResolver.searchOnlineMetadata(
                title = title,
                artist = artist,
                album = album,
                limit = 10,
            )
            _uiState.update {
                it.copy(
                    repairSearchResults = results,
                    isSearchingRepairMetadata = false,
                )
            }
        }
    }

    fun clearRepairSearchResults() {
        repairSearchJob?.cancel()
        _uiState.update { it.copy(repairSearchResults = emptyList(), isSearchingRepairMetadata = false) }
    }

    fun applyRepairMetadataAndCover(
        track: LibraryTrack,
        title: String,
        artist: String,
        album: String,
        newCoverBytes: ByteArray?,
        newCoverUrl: String?,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val resultMsg = performRepairWrite(
                track = track,
                title = title,
                artist = artist,
                album = album,
                newCoverBytes = newCoverBytes,
                newCoverUrl = newCoverUrl,
            )
            _uiState.update { state ->
                state.copy(
                    metadataConflicts = state.metadataConflicts.filterNot { it.trackId == track.id },
                    transientStatus = resultMsg,
                )
            }
        }
    }

    private suspend fun performRepairWrite(
        track: LibraryTrack,
        title: String,
        artist: String,
        album: String,
        newCoverBytes: ByteArray?,
        newCoverUrl: String?,
    ): String {
        val ctx = getApplication<Application>()
        val cleanTitle = title.trim().ifBlank { track.title }
        val cleanArtist = artist.trim().ifBlank { track.artist }
        val cleanAlbum = album.trim().ifBlank { track.album }
        val resolvedCoverBytes = newCoverBytes ?: newCoverUrl?.let { MetadataAndArtResolver.downloadArtworkBytes(it) }

        val uri = track.uri
        if (uri != null) {
            if (resolvedCoverBytes != null && resolvedCoverBytes.isNotEmpty()) {
                MetadataAndArtResolver.writeArtworkOverride(ctx, uri, resolvedCoverBytes)
            }
            AudioTagWriter.writeEmbeddedAttributes(
                context = ctx,
                audioUri = uri,
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                coverBytes = resolvedCoverBytes,
            )
            ArtworkLoader.invalidateUri(ctx, uri)
            EmbeddedArtCache.invalidateUri(uri)
        }
        applyTrackMetadataInMemory(track.id, cleanTitle, cleanArtist, cleanAlbum)
        persistCurrentQueueSnapshot()
        return "Saved $cleanTitle"
    }

    private fun applyTrackMetadataInMemory(
        trackId: String,
        title: String,
        artist: String,
        album: String,
    ) {
        _uiState.update { state ->
            fun updateItem(t: LibraryTrack): LibraryTrack =
                if (t.id == trackId) t.copy(title = title, artist = artist, album = album) else t

            val updatedQueue = state.queue.map(::updateItem)
            val updatedActive = state.activeTrack?.let(::updateItem)
            val updatedUpNext = state.upNextQueue.map(::updateItem)
            state.copy(
                queue = updatedQueue,
                activeTrack = updatedActive,
                upNextQueue = updatedUpNext,
                smartDjUpcoming = updatedUpNext,
                homePlaylists = SmartAudioEngine.generateHomePlaylists(updatedQueue),
            )
        }
    }

    fun startBatchEnrichMatchedSongs(
        includeLyrics: Boolean,
        includeCover: Boolean,
        includeMetadata: Boolean,
        skipExisting: Boolean,
    ) {
        batchEnrichJob?.cancel()
        val localTracks = _uiState.value.queue.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
        if (localTracks.isEmpty()) return

        batchEnrichJob = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val saveDest = _uiState.value.settings.lyricsSaveDestination
            var processed = 0
            var lyricsWritten = 0
            var coverWritten = 0
            var metadataWritten = 0
            var conflictsFound = 0
            val discoveredConflicts = mutableListOf<MetadataCoverConflict>()

            _uiState.update {
                it.copy(
                    batchEnrichProgress = BatchEnrichProgress(
                        isRunning = true,
                        processed = 0,
                        total = localTracks.size,
                    )
                )
            }

            for (track in localTracks) {
                val uri = track.uri ?: continue
                var targetTitle: String? = null
                var targetArtist: String? = null
                var targetAlbum: String? = null
                var targetCoverBytes: ByteArray? = null
                var targetLyricsText: String? = null

                if (includeMetadata || includeCover) {
                    val cand = MetadataAndArtResolver.findBestOnlineMatchForTrack(track)
                    if (cand != null) {
                        if (skipExisting) {
                            val facts = MetadataAndArtResolver.inspectTrackFacts(ctx, track)
                            val eval = MetadataAndArtResolver.evaluateDiff(track, facts, cand)
                            if (includeMetadata) {
                                targetTitle = eval.fillTitle
                                targetArtist = eval.fillArtist
                                targetAlbum = eval.fillAlbum
                            }
                            if (includeCover && eval.fillCoverUrl != null) {
                                targetCoverBytes = MetadataAndArtResolver.downloadArtworkBytes(eval.fillCoverUrl)
                            }
                            val conflict = eval.conflict
                            if (conflict != null && conflict.signature !in dismissedDiagnosticsState.conflictSignatures) {
                                discoveredConflicts.add(conflict)
                                conflictsFound++
                            }
                        } else {
                            if (includeMetadata) {
                                targetTitle = cand.title
                                targetArtist = cand.artist
                                targetAlbum = cand.album
                            }
                            if (includeCover && !cand.artworkUrl.isNullOrBlank()) {
                                targetCoverBytes = MetadataAndArtResolver.downloadArtworkBytes(cand.artworkUrl)
                            }
                        }
                    }
                }

                if (includeLyrics) {
                    val overrideUri = customLrcUris[track.id]
                        ?: _uiState.value.settings.customLrcUris[track.id]?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    val payload = LyricsResolver.resolveRawAndParsedForTrack(
                        context = ctx,
                        track = track,
                        lrcUriOverride = overrideUri,
                        onlineEnabled = true,
                        providers = _uiState.value.settings.lyricsProviders,
                    )
                    if (payload != null && payload.rawText.isNotBlank()) {
                        if (saveDest == LyricsSaveDestination.SEPARATE_LRC) {
                            val lrcRes = AudioTagWriter.writeLrcSidecar(ctx, uri, payload.rawText)
                            if (lrcRes.succeeded) {
                                lyricsWritten++
                                lrcRes.writtenSidecarUri?.let { sidecarUriStr ->
                                    runCatching { Uri.parse(sidecarUriStr) }.getOrNull()?.let { parsed ->
                                        customLrcUris[track.id] = parsed
                                    }
                                    settingsRepo.saveCustomLrcUri(track.id, sidecarUriStr)
                                }
                            }
                        } else {
                            targetLyricsText = payload.rawText
                        }
                    }
                }

                if (targetCoverBytes != null) {
                    MetadataAndArtResolver.writeArtworkOverride(ctx, uri, targetCoverBytes)
                    ArtworkLoader.invalidateUri(ctx, uri)
                    EmbeddedArtCache.invalidateUri(uri)
                    coverWritten++
                }

                if (targetTitle != null || targetArtist != null || targetAlbum != null ||
                    targetCoverBytes != null || targetLyricsText != null
                ) {
                    val res = AudioTagWriter.writeEmbeddedAttributes(
                        context = ctx,
                        audioUri = uri,
                        title = targetTitle,
                        artist = targetArtist,
                        album = targetAlbum,
                        coverBytes = targetCoverBytes,
                        lyricsText = targetLyricsText,
                    )
                    if (targetLyricsText != null && res.succeeded) {
                        lyricsWritten++
                    }
                    if (targetTitle != null || targetArtist != null || targetAlbum != null) {
                        applyTrackMetadataInMemory(
                            trackId = track.id,
                            title = targetTitle ?: track.title,
                            artist = targetArtist ?: track.artist,
                            album = targetAlbum ?: track.album,
                        )
                        metadataWritten++
                    }
                }

                processed++
                _uiState.update { st ->
                    st.copy(
                        batchEnrichProgress = BatchEnrichProgress(
                            isRunning = true,
                            processed = processed,
                            total = localTracks.size,
                            lyricsWritten = lyricsWritten,
                            coverWritten = coverWritten,
                            metadataWritten = metadataWritten,
                            conflictsFound = conflictsFound,
                        )
                    )
                }
            }

            if (metadataWritten > 0) {
                persistCurrentQueueSnapshot()
            }
            val doneSummary = "Done · $lyricsWritten lyrics · $coverWritten covers · $metadataWritten tags" +
                if (conflictsFound > 0) " · $conflictsFound flagged" else ""
            _uiState.update { st ->
                val mergedConflicts = if (discoveredConflicts.isNotEmpty()) {
                    (st.metadataConflicts + discoveredConflicts)
                        .distinctBy { it.trackId }
                        .filterNot { it.signature in dismissedDiagnosticsState.conflictSignatures }
                } else {
                    st.metadataConflicts
                }
                st.copy(
                    metadataConflicts = mergedConflicts,
                    batchEnrichProgress = BatchEnrichProgress(
                        isRunning = false,
                        processed = processed,
                        total = localTracks.size,
                        lyricsWritten = lyricsWritten,
                        coverWritten = coverWritten,
                        metadataWritten = metadataWritten,
                        conflictsFound = conflictsFound,
                        summaryMessage = doneSummary,
                    ),
                    transientStatus = doneSummary,
                )
            }
        }
    }

    fun cancelBatchEnrich() {
        batchEnrichJob?.cancel()
        _uiState.update { st ->
            val cur = st.batchEnrichProgress
            st.copy(
                batchEnrichProgress = cur?.copy(
                    isRunning = false,
                    summaryMessage = "Cancelled at ${cur.processed}/${cur.total}",
                ),
            )
        }
    }

    // Player-owned local file only. No system capture or change to the local output route.

    fun stopStreamSender() {
        val session = outgoing.getAndSet(null) ?: return
        streamJob?.cancel()
        dacItTx = null
        session.close()
        _uiState.update { it.copy(sendingTrack = null, offlineRoom = null, guestControl = false, muteHost = false, dacItSending = false, wireFormat = null, dacItRtt = null, senderPaused = false, senderIdle = false,
            senderHasNext = false, isPlaying = false, playbackState = PlaybackState.Stopped) }
        PlaybackSessionBridge.stopService(getApplication())
    }

    private fun routeToDac(track: LibraryTrack, position: Long = 0L, reader: ReadAhead? = null): Boolean {
        val session = outgoing.get() ?: return false
        if (session.closed || !session.persistent || (if (session.playerRoute) track.uri == null else !DacSession.supports(track))) {
            reader?.close()
            setTransientStatus(if (session.closed) "Disconnect the offline DAC first"
                else "Disconnect to play this source locally")
            return true
        }
        session.select(track, position, reader)
        recordPlayHistoryTrack(track)
        showOutgoing(track, position, true)
        return true
    }

    private fun showOutgoing(track: LibraryTrack, position: Long, persistent: Boolean) {
        _uiState.update { it.copy(
            activeTrack = track, durationMs = track.durationMs, positionMs = position,
            sendingTrack = track.title, senderPaused = false, senderIdle = false,
            senderHasNext = persistent, isPlaying = true, isMiniplayerVisible = true,
            playbackState = PlaybackState.Playing(position, track.durationMs),
            outputStatus = OutputStatus.IDLE, outputFacts = null,
        ) }
        syncMediaSession(force = true)
    }

    fun toggleSenderPause() {
        val session = outgoing.get() ?: return
        if (session.closed) return
        if (session.idle) {
            val track = session.selection?.track ?: _uiState.value.activeTrack ?: _uiState.value.queue.firstOrNull()
            if (track != null && !track.id.startsWith("peer:")) {
                val resume = if (session.selection == null) _uiState.value.positionMs else 0L
                choose(track, false, false, remotePosition = resume)
            }
            return
        }
        val paused = !session.sender.paused
        session.sender.paused = paused
        _uiState.update { it.copy(senderPaused = paused, isPlaying = !paused,
            playbackState = if (paused) PlaybackState.Paused(it.positionMs)
                else PlaybackState.Playing(it.positionMs, it.durationMs)) }
        syncMediaSession(force = true)
    }

    fun skipSenderTrack() = skipNext()

    fun sendLocalTrack(track: LibraryTrack, pairingUri: String, queue: Boolean): Boolean {
        val endpoint = runCatching { Bpa1Protocol.parsePairingUri(pairingUri.trim()) }.getOrNull() ?: return false
        return sendFiles(track, queue) { sender, item ->
            sender.sendLan(endpoint, requireNotNull(item).start, item.packet)
        }
    }

    fun sendDacIt(track: LibraryTrack?, options: DacItOptions): Boolean =
        sendFiles(track, options.queue, persistent = options.network || options.session, playerRoute = options.session || options.pc) { sender, item ->
            _uiState.update { if (outgoing.get()?.sender === sender) it.copy(dacItSending = true, offlineRoom = options.room, muteHost = options.muteHost, guestControl = options.guestControl) else it }
            val tx = DacItSender(sender, { code ->
                mainHandler.post {
                    if (outgoing.get()?.sender === sender && !sender.cancelled) {
                        when (code) {
                            CMD_PLAY, CMD_RESUME_STREAM -> if (sender.paused || outgoing.get()?.idle == true) toggleSenderPause()
                            CMD_PAUSE, CMD_PAUSE_STREAM -> if (!sender.paused && outgoing.get()?.idle != true) toggleSenderPause()
                            CMD_NEXT -> if (options.network || options.session) skipNext()
                            CMD_PREV -> if (options.network || options.session) skipPrevious()
                            CMD_SHUTDOWN -> stopStreamSender()
                            else -> if (options.network || options.session) {
                                val step = when (code) {
                                    CMD_SEEK_FWD -> true to 5
                                    CMD_SEEK_BACK -> false to 5
                                    else -> decodeSeekStepCmd(code)
                                }
                                step?.let { (forward, seconds) ->
                                    seekTo(_uiState.value.positionMs + seconds * (if (forward) 1000L else -1000L))
                                }
                            }
                        }
                    }
                }
            }, { rtt ->
                _uiState.update { if (outgoing.get()?.sender === sender) it.copy(dacItRtt = rtt) else it }
            }, { position ->
                mainHandler.post {
                    if (outgoing.get()?.sender === sender && options.session && !sender.cancelled) seekTo(position)
                }
            }, {
                mainHandler.post {
                    if (outgoing.get()?.sender === sender && outgoing.get()?.selection == null) {
                        _uiState.update { it.copy(sendingTrack = "Connected") }
                        syncMediaSession(force = true)
                    }
                }
            })
            tx.context = getApplication<Application>()
            tx.options = options
            if (options.room != null) {
                tx.allowCommands = { _uiState.value.guestControl }
                tx.monitor = OfflineMonitor(PcmReceiverOutput(getApplication(), audioManager, audioProbe, usbProbe))
                    .also { it.mute(options.muteHost) }
            }
            tx.formatLabel = { label -> _uiState.update { if (outgoing.get()?.sender === sender) it.copy(wireFormat = label) else it } }
            if (options.session && outgoing.get()?.sender === sender) dacItTx = tx
            DacItPlatform.send(getApplication<Application>(), options, sender, tx, item)
        }

    fun receiveDacIt(options: DacItOptions): Boolean {
        if (dacItRx.get() != null || outgoing.get() != null || _uiState.value.receiverSnapshot.listening) return false
        stopAndReset()
        lateinit var rx: DacItReceiver
        rx = DacItReceiver(receiverListener, { label ->
            _uiState.update { if (dacItRx.get() === rx) it.copy(dacItStatus = label) else it }
        }, { meta ->
            _uiState.update { state ->
                val track = state.activeTrack
                if (dacItRx.get() !== rx || track == null || !track.id.startsWith("peer:")) state
                else state.copy(activeTrack = track.copy(title = meta.title, artist = meta.artist,
                    album = meta.album, durationMs = meta.durationMs.coerceAtLeast(0L)),
                    durationMs = meta.durationMs.coerceAtLeast(0L))
            }
        })
        rx.context = getApplication<Application>()
        rx.options = options
        rx.volume = { code -> if (dacItRx.get() === rx) receiverVolume(code) }
        rx.exclusive = options.exclusive && options.link in listOf(DacLink.TCP, DacLink.USB)
        dacItRx.set(rx)
        _uiState.update { it.copy(offlineRoom = options.room, dacItStatus = "Listening · ${options.link}") }
        syncMediaSession(force = true)
        viewModelScope.launch(Dispatchers.IO) {
            val error = runCatching { DacItPlatform.receive(getApplication<Application>(), options, rx) }.exceptionOrNull()
            mainHandler.post {
                if (dacItRx.get() === rx) {
                    stopDacIt()
                    error?.let { setTransientStatus(it.message ?: "DACIt disconnected") }
                }
            }
        }
        return true
    }

    private fun stopDacIt() {
        val rx = dacItRx.getAndSet(null) ?: return
        rx.close()
        pcmReceiverOutput.resetVolume()
        if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) receiverListener.onStop()
        _uiState.update { it.copy(offlineRoom = null, dacItStatus = null) }
        syncMediaSession(force = true)
    }

    private fun receiverVolume(code: Int) {
        val value = pcmReceiverOutput.stepVolume(code == CMD_VOL_UP)
        mainHandler.post {
            setTransientStatus(if (value == null) "Use DAC volume on direct output" else "Receiver volume $value%")
        }
    }

    fun setOfflineControls(muted: Boolean, allow: Boolean) {
        val tx = dacItTx ?: return
        val monitor = tx.monitor ?: return
        monitor.mute(muted)
        _uiState.update { if (dacItTx === tx) it.copy(muteHost = muted, guestControl = allow) else it }
    }

    fun controlDacIt(code: Int) {
        if (code == CMD_VOL_UP || code == CMD_VOL_DOWN) {
            val tx = dacItTx
            if (tx != null) viewModelScope.launch(remoteWriter) { tx.adjustVolume(code) }
            else if (dacItRx.get() != null) receiverVolume(code)
            return
        }
        if (_uiState.value.dacItSending) {
            when (code) {
                0 -> stopStreamSender()
                CMD_PREV -> skipPrevious()
                CMD_NEXT -> skipNext()
                CMD_PLAY, CMD_PAUSE -> toggleSenderPause()
                CMD_SEEK_BACK -> seekTo(_uiState.value.positionMs - 5000)
                CMD_SEEK_FWD -> seekTo(_uiState.value.positionMs + 5000)
            }
            return
        }
        val rx = dacItRx.get() ?: return
        if (code == 0) return stopDacIt()
        transmit(rx, byteArrayOf(code.toByte()))
    }

    private val remoteWriter = Dispatchers.IO.limitedParallelism(1)
    private fun transmit(rx: DacItReceiver, bytes: ByteArray) {
        viewModelScope.launch(remoteWriter) {
            if (!rx.send(bytes) && dacItRx.get() === rx) {
                mainHandler.post { if (dacItRx.get() === rx) setTransientStatus("No command connection") }
            }
        }
    }

    fun sendLocalTrackUsb(track: LibraryTrack, device: android.hardware.usb.UsbDevice, token: String, queue: Boolean): Boolean =
        sendFiles(track, queue) { sender, item ->
            val manager = requireNotNull(getApplication<Application>().getSystemService(UsbManager::class.java))
            Bpa1UsbHost.send(sender, manager, device, token, requireNotNull(item).start, item.packet)
        }

    private fun sendFiles(
        track: LibraryTrack?,
        includeQueue: Boolean,
        persistent: Boolean = true,
        playerRoute: Boolean = false,
        transfer: (Bpa1Sender, Bpa1Sender.Item?) -> Long,
    ): Boolean {
        val state = _uiState.value
        if (dacItRx.get() != null || state.receiverSnapshot.listening || outgoing.get() != null) return false
        if (!playerRoute && (track == null || !DacSession.supports(track))) return false
        val position = if (persistent && (state.isPlaying || state.playbackState is PlaybackState.Paused))
            state.positionMs.coerceAtLeast(0L) else 0L
        stopAndReset()
        val session = DacSession(persistent, includeQueue, playerRoute)
        outgoing.set(session)
        if (playerRoute) {
            _uiState.update { it.copy(sendingTrack = "Connecting…", senderIdle = true, dacItSending = true,
                senderHasNext = true, positionMs = position, outputStatus = OutputStatus.IDLE, outputFacts = null) }
            syncMediaSession(force = true)
            if (state.isPlaying && track != null && !track.id.startsWith("peer:")) {
                choose(track, false, false, remotePosition = position)
            }
        } else {
            session.select(requireNotNull(track), position)
            showOutgoing(track, position, persistent)
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                session.run(getApplication<Application>().contentResolver,
                    engine = { LocalAudioEngine(getApplication<Application>(), audioManager) },
                    onProgress = { request, ms ->
                        _uiState.update { cur ->
                            if (outgoing.get() !== session || session.selection !== request || !cur.isPlaying) cur
                            else cur.copy(positionMs = ms, playbackState = PlaybackState.Playing(ms, cur.durationMs))
                        }
                    },
                    onFinished = { request ->
                        mainHandler.post {
                            if (outgoing.get() === session && session.selection === request && !session.closed) {
                                _uiState.update { it.copy(isPlaying = false, senderIdle = true,
                                    senderPaused = false, positionMs = it.durationMs, playbackState = PlaybackState.Stopped) }
                                if (session.autoAdvance) onTrackFinished()
                                if (session.idle && session.playerRoute) {
                                    _uiState.update { it.copy(sendingTrack = "Connected") }
                                    syncMediaSession(force = true)
                                } else if (session.idle) PlaybackSessionBridge.stopService(getApplication())
                            }
                        }
                    },
                    transfer = transfer,
                )
                mainHandler.post { if (outgoing.get() === session) stopStreamSender() }
            } catch (e: Exception) {
                session.close()
                mainHandler.post {
                    if (outgoing.get() === session) {
                        // Stay silent until an explicit disconnect, including after link loss.
                        _uiState.update { it.copy(sendingTrack = "Disconnected", senderIdle = true,
                            isPlaying = false, playbackState = PlaybackState.Stopped,
                            transientStatus = e.message ?: "Transfer failed") }
                        PlaybackSessionBridge.stopService(getApplication())
                    }
                }
            }
        }
        return true
    }

    // ---- P5 BPA1 Streaming Receiver ----

    fun startStreamReceiver(controlPort: Int = 0, audioPort: Int = 0): Boolean {
        if (dacItRx.get() != null || outgoing.get() != null) return false
        val ok = receiverServer.start(controlPort, audioPort)
        if (ok) {
            val snap = receiverServer.snapshot.value
            _uiState.update {
                it.copy(
                    receiverSnapshot = snap,
                    transientStatus = "Receiver listening on :${snap.controlPort}",
                )
            }
        }
        return ok
    }

    fun stopStreamReceiver() {
        if (dacItRx.get() != null) return
        pcmReceiverOutput.stop()
        receiverServer.stop()
        if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) {
            corePlayer.clearSource()
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Stopped,
                    outputStatus = corePlayer.currentStatus(),
                )
            }
        }
        _uiState.update {
            it.copy(
                receiverSnapshot = receiverServer.snapshot.value,
                transientStatus = "Stream receiver stopped",
            )
        }
    }

    fun rotateStreamPairingToken() {
        val token = receiverServer.rotatePairingToken()
        _uiState.update {
            it.copy(
                receiverSnapshot = receiverServer.snapshot.value,
                transientStatus = "New pairing token: $token",
            )
        }
    }

    fun disconnectStreamPeer() {
        pcmReceiverOutput.stop()
        receiverServer.disconnectPeer("Disconnected by receiver")
        _uiState.update { it.copy(receiverSnapshot = receiverServer.snapshot.value) }
    }

    fun refreshStreamNetworkAndUsb() {
        val snap = receiverServer.refreshNetworkAndAccessories()
        _uiState.update { it.copy(receiverSnapshot = snap) }
    }

    fun attachUsbAccessoryForStream() {
        if (dacItRx.get() != null || outgoing.get() != null) return
        val accessory = receiverServer.refreshAttachedUsbAccessory()
        if (accessory == null) {
            _uiState.update { it.copy(transientStatus = "No USB AOA accessory attached") }
            return
        }
        val app = getApplication<Application>()
        val manager = app.getSystemService(UsbManager::class.java)
        if (manager == null) {
            _uiState.update { it.copy(transientStatus = "USB service unavailable") }
            return
        }
        if (manager.hasPermission(accessory)) {
            val ok = receiverServer.attachUsbAccessoryIfPermitted()
            _uiState.update {
                it.copy(
                    receiverSnapshot = receiverServer.snapshot.value,
                    transientStatus = if (ok) "USB AOA receiver attached" else "Could not open USB AOA",
                )
            }
        } else {
            val pi = PendingIntent.getBroadcast(
                app,
                401,
                Intent("app.dazzit.player.USB_AOA_PERMISSION").setPackage(app.packageName),
                PendingIntent.FLAG_MUTABLE,
            )
            runCatching { manager.requestPermission(accessory, pi) }
            _uiState.update { it.copy(transientStatus = "Approve USB Accessory prompt, then tap Attach again") }
        }
    }

    // ---- Spotify Integration (sp_dc + client-token, Pathfinder GraphQL, canvaz-cache) ----

    private fun resolveSpotifyCanvasForTrack(
        track: LibraryTrack?,
        explicitSpotifyTrackId: String? = null,
    ) {
        spotifyCanvasJob?.cancel()
        val settings = _uiState.value.settings
        if (!settings.spotifyUnofficialEnabled) {
            if (_uiState.value.activeSpotifyCanvasUrl != null) {
                _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
            }
            return
        }
        val anyCanvasEnabled = settings.spotifyCanvasEnabled ||
            settings.canvasOnNowPlayingPoster ||
            settings.canvasOnHomeHero
        if (track == null || track.isReferenceTone || !spotify.isSignedIn || !anyCanvasEnabled) {
            if (_uiState.value.activeSpotifyCanvasUrl != null) {
                _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
            }
            return
        }
        val derivedSpotifyId = explicitSpotifyTrackId
            ?: track.id.takeIf { it.startsWith("spotify:") }?.removePrefix("spotify:")
        if (derivedSpotifyId == null && !settings.spotifyCanvasMatchAllTracks) {
            if (_uiState.value.activeSpotifyCanvasUrl != null) {
                _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
            }
            return
        }
        _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        val trackIdSnapshot = track.id
        spotifyCanvasJob = viewModelScope.launch {
            val url = spotify.resolveCanvasUrlForTrack(
                title = track.title,
                artist = track.artist,
                spotifyTrackId = derivedSpotifyId,
            )
            if (_uiState.value.activeTrack?.id == trackIdSnapshot) {
                _uiState.update { it.copy(activeSpotifyCanvasUrl = url) }
            }
        }
    }

    fun completeSpotifySignIn(
        rawCookieOrSpDc: String,
        accessToken: String? = null,
        clientId: String? = null,
        expiresAtMs: Long = 0L,
    ): Boolean {
        if (!_uiState.value.settings.spotifyUnofficialEnabled) {
            setTransientStatus("Enable Spotify (Unofficial, may break) in Settings first")
            return false
        }
        val ok = spotify.completeCookieSignIn(
            rawCookieOrSpDc = rawCookieOrSpDc,
            capturedAccessToken = accessToken,
            capturedClientId = clientId,
            capturedExpiresAtMs = expiresAtMs,
        )
        if (ok) {
            setTransientStatus("Spotify connected · syncing playlists…")
            syncSpotifyAccount(silent = false)
            resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
        }
        return ok
    }

    fun syncSpotifyAccount(silent: Boolean = false) {
        if (!_uiState.value.settings.spotifyUnofficialEnabled) {
            if (!silent) setTransientStatus("Spotify integration is off")
            return
        }
        if (!spotify.isSignedIn) {
            if (!silent) setTransientStatus("Connect Spotify first")
            return
        }
        spotify.syncAccountAndPlaylists { synced ->
            mergeImportedPlaylistsIntoLocal(
                imported = synced.map { pl ->
                    Triple(
                        "spotify_${pl.id}",
                        pl.name,
                        pl.tracks.map { it.toLibraryTrack() },
                    )
                },
            )
            val trackCount = synced.sumOf { it.tracks.size }
            val summary = "Imported ${synced.size} Spotify playlist(s) ($trackCount tracks)"
            _uiState.update {
                it.copy(
                    spotifyPlaylists = synced,
                    lastSpotifySyncSummary = summary,
                )
            }
            if (!silent) {
                setTransientStatus(summary)
            }
            if (_uiState.value.activeSpotifyCanvasUrl == null) {
                resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
            }
            if (_uiState.value.settings.spotifyAutoSyncPlaylists) {
                exportPlaylistsToSpotify(silent = true)
            }
        }
    }

    fun signOutSpotify() {
        spotifyCanvasJob?.cancel()
        spotify.signOut(clearWebViewCookies = true)
        _uiState.update {
            it.copy(
                spotifyPlaylists = emptyList(),
                activeSpotifyCanvasUrl = null,
                transientStatus = "Spotify disconnected",
            )
        }
    }

    fun clearSpotifyCanvasCache() {
        spotify.clearCanvasCache()
        _uiState.update {
            it.copy(
                activeSpotifyCanvasUrl = null,
                transientStatus = "Spotify Canvas cache cleared",
            )
        }
    }

    fun setSpotifyCanvasEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(spotifyCanvasEnabled = enabled)) }
        viewModelScope.launch { settingsRepo.setSpotifyCanvasEnabled(enabled) }
        if (enabled) {
            resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
        } else {
            spotifyCanvasJob?.cancel()
            _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        }
    }

    fun setSpotifyCanvasMatchAllTracks(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(spotifyCanvasMatchAllTracks = enabled)) }
        viewModelScope.launch { settingsRepo.setSpotifyCanvasMatchAllTracks(enabled) }
        resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
    }

    fun setSpotifyCanvasOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.10f, 0.90f)
        _uiState.update { it.copy(settings = it.settings.copy(spotifyCanvasOpacity = clamped)) }
        viewModelScope.launch { settingsRepo.setSpotifyCanvasOpacity(clamped) }
    }

    fun setSpotifyAutoSyncPlaylists(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(spotifyAutoSyncPlaylists = enabled)) }
        viewModelScope.launch { settingsRepo.setSpotifyAutoSyncPlaylists(enabled) }
    }

    // ---- Persistent Playback Checkpoint, Dock Customization, Share, Radio & Sleep Timer ----

    fun persistPlaybackCheckpoint(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && (now - lastCheckpointPersistMs) < 4_500L) return
        val st = _uiState.value
        val track = st.activeTrack ?: return
        if (track.isReferenceTone || track.id.startsWith("peer:")) return
        lastCheckpointPersistMs = now
        val safePos = st.positionMs.coerceIn(0L, st.durationMs.coerceAtLeast(st.positionMs))
        val checkpoint = app.dazzit.player.data.PersistedPlaybackCheckpoint(
            id = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            codecName = track.codec.name,
            sampleRate = track.format.sampleRate,
            bitDepth = track.format.bitDepth,
            channels = track.format.channels,
            durationMs = st.durationMs.coerceAtLeast(track.durationMs),
            bitrateKbps = track.bitrateKbps,
            uriString = track.uri?.toString(),
            videoId = track.videoId,
            coverUrl = track.coverUrl,
            albumArtist = track.albumArtist,
            positionMs = safePos,
            savedAtMs = System.currentTimeMillis(),
        )
        settingsRepo.savePlaybackCheckpointSync(checkpoint)
    }

    private fun restoreLastPlaybackCheckpointIfNeeded() {
        if (_uiState.value.activeTrack != null) return
        val saved = settingsRepo.readPlaybackCheckpointSync() ?: return
        val codec = runCatching { LocalCodec.valueOf(saved.codecName) }.getOrDefault(LocalCodec.FLAC)
        val uri = saved.uriString?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (uri == null && saved.videoId.isNullOrBlank()) return
        val restoredTrack = LibraryTrack(
            id = saved.id,
            title = saved.title,
            artist = saved.artist,
            album = saved.album,
            codec = codec,
            format = AudioFormat(
                sampleRate = saved.sampleRate.coerceAtLeast(8000),
                bitDepth = saved.bitDepth.coerceAtLeast(1),
                channels = saved.channels.coerceIn(1, 8),
            ),
            durationMs = saved.durationMs.coerceAtLeast(0L),
            bitrateKbps = saved.bitrateKbps,
            uri = uri,
            videoId = saved.videoId,
            coverUrl = upgradeYouTubeArtworkUrl(saved.coverUrl),
            albumArtist = saved.albumArtist,
        )
        val restoredPos = saved.positionMs.coerceIn(0L, restoredTrack.durationMs.coerceAtLeast(saved.positionMs))
        restoredCheckpointPendingStartMs = restoredPos
        lastTrackedTrackId = restoredTrack.id
        lastTrackedPosMs = restoredPos
        val pausedState = PlaybackState.Paused(restoredPos)
        corePlayer.updatePlaybackState(pausedState)
        _uiState.update { st ->
            if (st.activeTrack != null) st
            else st.copy(
                activeTrack = restoredTrack,
                positionMs = restoredPos,
                durationMs = restoredTrack.durationMs,
                isPlaying = false,
                playbackState = pausedState,
                isMiniplayerVisible = true,
            )
        }
        resolveLyricsForTrack(restoredTrack)
    }

    private fun prefetchUpcomingStreamTrack() {
        val st = _uiState.value
        val nextVideoId = st.upNextQueue.firstOrNull { !it.videoId.isNullOrBlank() }?.videoId
            ?: st.savedTracks.firstOrNull { it.id != st.activeTrack?.id && !it.videoId.isNullOrBlank() }?.videoId
            ?: return
        val opts = st.streaming
        val session = musicLogin.session
        viewModelScope.launch(Dispatchers.IO) {
            songs.prefetchStream(nextVideoId, opts, session)
        }
    }

    fun setPlayerDockActionIds(ids: List<String>) {
        val normalized = app.dazzit.player.data.PlayerDockAction.normalizeDockIds(ids)
        _uiState.update { st ->
            st.copy(
                settings = st.settings.copy(playerDockActionIds = normalized),
                xmbDockIndex = st.xmbDockIndex.coerceIn(0, (normalized.size - 1).coerceAtLeast(0)),
            )
        }
        viewModelScope.launch { settingsRepo.setPlayerDockActionIds(normalized) }
    }

    fun setQueueAutoContinueEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(queueAutoContinueEnabled = enabled)) }
        viewModelScope.launch { settingsRepo.setQueueAutoContinueEnabled(enabled) }
    }

    fun addRecentSearch(query: String) {
        val cleaned = query.trim()
        if (cleaned.isBlank()) return
        val next = (listOf(cleaned) + _uiState.value.settings.recentSearches.filterNot { it.equals(cleaned, ignoreCase = true) }).take(12)
        _uiState.update { it.copy(settings = it.settings.copy(recentSearches = next)) }
        viewModelScope.launch { settingsRepo.setRecentSearches(next) }
    }

    fun clearRecentSearches() {
        _uiState.update { it.copy(settings = it.settings.copy(recentSearches = emptyList())) }
        viewModelScope.launch { settingsRepo.setRecentSearches(emptyList()) }
    }

    fun shareTrack(track: LibraryTrack?) {
        if (track == null) return
        val url = buildYouTubeMusicShareUrl(track)
        val shareText = "${track.title} — ${track.artist}\n$url"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${track.title} — ${track.artist}")
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        val chooser = Intent.createChooser(sendIntent, "Share via YouTube Music").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            getApplication<Application>().startActivity(chooser)
        }.onFailure {
            setTransientStatus("Share unavailable")
        }
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes == null || minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingMinutes = null, transientStatus = "Sleep timer off") }
            return
        }
        _uiState.update { it.copy(sleepTimerRemainingMinutes = minutes, transientStatus = "Sleep timer · ${minutes}m") }
        sleepTimerJob = viewModelScope.launch {
            var remaining = minutes
            while (remaining > 0) {
                delay(60_000L)
                remaining--
                _uiState.update { it.copy(sleepTimerRemainingMinutes = remaining.takeIf { r -> r > 0 }) }
            }
            if (_uiState.value.isPlaying) {
                togglePlayPause(bypassMechanicalGate = true)
            }
            _uiState.update { it.copy(sleepTimerRemainingMinutes = null, transientStatus = "Sleep timer paused playback") }
        }
    }

    fun startTrackRadio(seedTrack: LibraryTrack, adventurousness: Float = 0.5f) {
        val st = _uiState.value
        val localPool = (st.queue + st.savedTracks + st.youtubeLikedTracks).distinctBy { it.id }
        val sameArtist = localPool.filter { it.id != seedTrack.id && it.artist.equals(seedTrack.artist, ignoreCase = true) }
        val otherTracks = localPool.filter { it.id != seedTrack.id && !it.artist.equals(seedTrack.artist, ignoreCase = true) }
            .shuffled()
        val familiarCount = ((1f - adventurousness.coerceIn(0f, 1f)) * 8f).toInt().coerceIn(1, 8)
        val initialQueue = (sameArtist.take(familiarCount) + otherTracks.take(12 - familiarCount)).distinctBy { it.id }
        _uiState.update { cur ->
            cur.copy(
                upNextQueue = initialQueue,
                smartDjUpcoming = initialQueue,
                transientStatus = "Radio · ${seedTrack.title}",
            )
        }
        selectTrackAndPlay(seedTrack)
        // Also fetch online YouTube Music discovery tracks to blend into the radio queue!
        viewModelScope.launch(Dispatchers.IO) {
            val online = runCatching {
                catalogue("${seedTrack.artist} ${seedTrack.title} mix", musicLogin.session)
            }.getOrDefault(emptyList())
                .filter { it.id != seedTrack.id }
                .take(10)
            if (online.isNotEmpty()) {
                _uiState.update { cur ->
                    val merged = (cur.upNextQueue + online).distinctBy { it.videoId ?: it.id }.take(24)
                    cur.copy(upNextQueue = merged, smartDjUpcoming = merged)
                }
            }
        }
    }

    fun startArtistRadio(artistName: String, adventurousness: Float = 0.5f) {
        val clean = artistName.trim()
        if (clean.isBlank()) return
        val st = _uiState.value
        val localPool = (st.queue + st.savedTracks + st.youtubeLikedTracks).distinctBy { it.id }
        val artistTracks = localPool.filter { it.artist.contains(clean, ignoreCase = true) }
        val seed = artistTracks.firstOrNull()
        if (seed != null) {
            startTrackRadio(seed, adventurousness)
        } else {
            _uiState.update { it.copy(transientStatus = "Starting $clean Radio…") }
            viewModelScope.launch(Dispatchers.IO) {
                val online = runCatching { catalogue(clean, musicLogin.session) }.getOrDefault(emptyList())
                val first = online.firstOrNull()
                if (first != null) {
                    withContext(Dispatchers.Main) {
                        _uiState.update { cur ->
                            cur.copy(upNextQueue = online.drop(1).take(16), smartDjUpcoming = online.drop(1).take(16))
                        }
                        selectTrackAndPlay(first)
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        setTransientStatus("No tracks found for $clean")
                    }
                }
            }
        }
    }

    // ---- Persistent Explore Search Session ----

    fun adoptExploreInitialQuery(initialQuery: String) {
        val queryToFetch = exploreSearchController.adoptInitialQuery(initialQuery)
        if (queryToFetch != null) {
            runExploreRemoteSearch(queryToFetch)
        }
    }

    fun updateExploreDraft(draft: String) {
        exploreSearchController.updateDraft(draft)
    }

    fun submitExploreQuery(raw: String, forceRefresh: Boolean = false) {
        val clean = raw.trim()
        if (clean.isNotBlank()) {
            addRecentSearch(clean)
        }
        val queryToFetch = exploreSearchController.submitQuery(clean, forceRefresh = forceRefresh)
        if (queryToFetch != null) {
            runExploreRemoteSearch(queryToFetch)
        }
    }

    fun updateExploreScroll(index: Int, offset: Int) {
        exploreSearchController.updateScrollPosition(index, offset)
    }

    fun clearExploreSearch() {
        exploreSearchJob?.cancel()
        exploreSearchController.clearSearch()
    }

    private fun runExploreRemoteSearch(query: String) {
        exploreSearchJob?.cancel()
        exploreSearchJob = viewModelScope.launch(Dispatchers.IO) {
            val fetched = runCatching { catalogue(query, musicLogin.session) }.getOrNull()
            if (fetched != null) {
                exploreSearchController.recordRemoteResults(query, fetched)
            } else {
                exploreSearchController.markSearchFailed(query)
            }
        }
    }

    // ---- Optional Audio Codec Badge & Storage/Download Preferences ----

    fun setShowAudioCodecBadge(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(showAudioCodecBadge = enabled)) }
        viewModelScope.launch { settingsRepo.setShowAudioCodecBadge(enabled) }
    }

    fun setStorageVisibilityMode(mode: app.dazzit.player.data.StorageVisibilityMode) {
        _uiState.update { it.copy(settings = it.settings.copy(storageVisibilityMode = mode)) }
        viewModelScope.launch {
            settingsRepo.setStorageVisibilityMode(mode)
            refreshStorageSummary()
        }
    }

    fun setCustomDownloadFolderUri(uri: Uri?) {
        if (uri != null) takePersistablePermission(uri)
        val raw = uri?.toString()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    customDownloadFolderUri = raw,
                    storageVisibilityMode = if (raw != null) {
                        app.dazzit.player.data.StorageVisibilityMode.PUBLIC_STORAGE
                    } else {
                        it.settings.storageVisibilityMode
                    },
                ),
            )
        }
        viewModelScope.launch {
            settingsRepo.setCustomDownloadFolderUri(raw)
            if (raw != null) {
                settingsRepo.setStorageVisibilityMode(app.dazzit.player.data.StorageVisibilityMode.PUBLIC_STORAGE)
            }
            refreshStorageSummary()
        }
    }

    fun setCustomCacheFolderUri(uri: Uri?) {
        if (uri != null) takePersistablePermission(uri)
        val raw = uri?.toString()
        _uiState.update { it.copy(settings = it.settings.copy(customCacheFolderUri = raw)) }
        viewModelScope.launch {
            settingsRepo.setCustomCacheFolderUri(raw)
            refreshStorageSummary()
        }
    }

    fun setDownloadIncludeArt(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(downloadIncludeArt = enabled)) }
        viewModelScope.launch { settingsRepo.setDownloadIncludeArt(enabled) }
    }

    fun setDownloadIncludeMetadata(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(downloadIncludeMetadata = enabled)) }
        viewModelScope.launch { settingsRepo.setDownloadIncludeMetadata(enabled) }
    }

    fun setDownloadIncludeLyrics(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(downloadIncludeLyrics = enabled)) }
        viewModelScope.launch { settingsRepo.setDownloadIncludeLyrics(enabled) }
    }

    fun refreshStorageSummary() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val summary = runCatching {
                StreamDownloadManager.inspectStorageLocations(
                    context = app,
                    settings = _uiState.value.settings,
                )
            }.getOrNull() ?: return@launch
            _uiState.update { it.copy(storageSummary = summary) }
        }
    }

    fun clearStreamCacheStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { StreamDownloadManager.clearCachedSongs(songs) }
            refreshSavedSongCount()
            refreshStorageSummary()
            withContext(Dispatchers.Main) {
                setTransientStatus("Cleared cached streams")
            }
        }
    }

    fun downloadStreamTrack(track: LibraryTrack) {
        batchDownloadTracks(listOf(track))
    }

    fun batchDownloadTracks(tracks: List<LibraryTrack>) {
        val targets = tracks.filter { !it.isReferenceTone }.distinctBy { it.videoId ?: it.id }
        if (targets.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            var okCount = 0
            var lastMessage = ""
            targets.forEachIndexed { idx, track ->
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            activeDownloadLabel = if (targets.size == 1) {
                                "Downloading ${track.title}…"
                            } else {
                                "Downloading ${idx + 1}/${targets.size} · ${track.title}"
                            },
                            transientStatus = if (idx == 0) "Downloading ${track.title} (Max Quality)…" else it.transientStatus,
                        )
                    }
                }
                val result = StreamDownloadManager.downloadTrack(
                    context = app,
                    track = track,
                    settings = _uiState.value.settings,
                    streamSettings = songs.settings,
                    innerTubeSession = musicLogin.session,
                    securityRepository = moduleSecurityRepo,
                )
                lastMessage = result.message
                if (result.succeeded && result.savedTrack != null) {
                    okCount++
                    val saved = result.savedTrack
                    _uiState.update { state ->
                        val updatedQueue = (listOf(saved) + state.queue).distinctBy { it.id }
                        val updatedSaved = (listOf(saved) + state.savedTracks).distinctBy { it.videoId ?: it.id }
                        state.copy(
                            queue = updatedQueue,
                            savedTracks = updatedSaved,
                            savedSongCount = updatedSaved.size,
                        )
                    }
                }
            }
            refreshStorageSummary()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        activeDownloadLabel = null,
                        transientStatus = if (targets.size == 1) {
                            lastMessage
                        } else {
                            "Downloaded $okCount/${targets.size} track(s) in max quality"
                        },
                    )
                }
            }
        }
    }

    // ---- Batch Selection Actions ----

    fun batchAddTracksToPlaylist(playlistId: String, tracks: List<LibraryTrack>) {
        if (tracks.isEmpty()) return
        _uiState.update { state ->
            val mergedQueue = (state.queue + tracks).distinctBy { it.id }
            val updated = state.customPlaylists.map { pl ->
                if (pl.id != playlistId) {
                    pl
                } else {
                    val mergedIds = (pl.trackIds + tracks.map { it.id }).distinct()
                    pl.copy(trackIds = mergedIds)
                }
            }
            statsPersistScope.launch { playlistRepo.save(updated) }
            val plName = updated.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
            state.copy(
                queue = mergedQueue,
                customPlaylists = updated,
                transientStatus = "Added ${tracks.size} track(s) to $plName",
            )
        }
    }

    fun batchSaveTracksToLibrary(tracks: List<LibraryTrack>) {
        val valid = tracks.filter { !it.isReferenceTone }
        if (valid.isEmpty()) return
        _uiState.update { state ->
            val mergedSaved = (valid + state.savedTracks).distinctBy { it.videoId ?: it.id }
            val mergedQueue = (state.queue + valid).distinctBy { it.id }
            state.copy(
                queue = mergedQueue,
                savedTracks = mergedSaved,
                savedSongCount = mergedSaved.size,
                transientStatus = "Saved ${valid.size} track(s) to Library",
            )
        }
    }

    fun batchLikeTracks(tracks: List<LibraryTrack>) {
        val valid = tracks.filter { !it.isReferenceTone }
        if (valid.isEmpty()) return
        val ids = valid.map { it.id }
        _uiState.update { state ->
            val mergedLikes = state.settings.likedTrackIds + ids
            val mergedQueue = (state.queue + valid).distinctBy { it.id }
            state.copy(
                queue = mergedQueue,
                settings = state.settings.copy(likedTrackIds = mergedLikes),
                transientStatus = "Liked ${valid.size} track(s)",
            )
        }
        viewModelScope.launch {
            runCatching { settingsRepo.addLikedTracks(ids) }
        }
    }

    // ---- Two-Way YouTube Music & Spotify Playlist Sync & Auto-Sync ----

    fun setYoutubeMusicAutoSyncPlaylists(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(youtubeMusicAutoSyncPlaylists = enabled)) }
        viewModelScope.launch { settingsRepo.setYoutubeMusicAutoSyncPlaylists(enabled) }
        if (enabled && musicLogin.isSignedIn) {
            syncYoutubeMusicPlaylists(silent = true)
        }
    }

    fun syncYoutubeMusicPlaylists(silent: Boolean = false) {
        val session = musicLogin.session
        if (session == null || !session.hasValidAuth) {
            if (!silent) setTransientStatus("Sign into YouTube Music first")
            return
        }
        if (_uiState.value.isSyncingYoutubePlaylists) return
        _uiState.update { it.copy(isSyncingYoutubePlaylists = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val imported = app.dazzit.player.stream.YoutubeMusicPlaylistSync.importPlaylists(session)
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(youtubeMusicPlaylists = imported) }
                }
                mergeImportedPlaylistsIntoLocal(
                    imported = imported.map { pl -> Triple("ytm_${pl.id}", pl.name, pl.tracks) },
                )
                val importedTracks = imported.sumOf { it.tracks.size }
                val exportReport = if (_uiState.value.settings.youtubeMusicAutoSyncPlaylists) {
                    val stateSnap = _uiState.value
                    val lookup = buildAllTracksLookup(stateSnap)
                    app.dazzit.player.stream.YoutubeMusicPlaylistSync.exportPlaylists(
                        session = session,
                        playlists = stateSnap.customPlaylists,
                        trackLookup = lookup,
                    )
                } else {
                    null
                }
                buildString {
                    append("Imported ${imported.size} YTM playlist(s) ($importedTracks tracks)")
                    if (exportReport != null && exportReport.exportedTracks > 0) {
                        append(" · Exported ${exportReport.exportedTracks}")
                    }
                }
            }
            withContext(Dispatchers.Main) {
                result.onSuccess { summary ->
                    _uiState.update {
                        it.copy(
                            isSyncingYoutubePlaylists = false,
                            lastYoutubeSyncSummary = summary,
                            transientStatus = if (!silent) summary else it.transientStatus,
                        )
                    }
                }.onFailure { err ->
                    val msg = "YouTube Music sync failed: ${err.message?.take(80) ?: "error"}"
                    _uiState.update {
                        it.copy(
                            isSyncingYoutubePlaylists = false,
                            lastYoutubeSyncSummary = msg,
                            transientStatus = if (!silent) msg else it.transientStatus,
                        )
                    }
                }
            }
        }
    }

    fun exportPlaylistsToYoutubeMusic(silent: Boolean = false) {
        val session = musicLogin.session
        if (session == null || !session.hasValidAuth) {
            if (!silent) setTransientStatus("Sign into YouTube Music first")
            return
        }
        if (_uiState.value.isSyncingYoutubePlaylists) return
        _uiState.update { it.copy(isSyncingYoutubePlaylists = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val stateSnap = _uiState.value
            val lookup = buildAllTracksLookup(stateSnap)
            val result = runCatching {
                app.dazzit.player.stream.YoutubeMusicPlaylistSync.exportPlaylists(
                    session = session,
                    playlists = stateSnap.customPlaylists,
                    trackLookup = lookup,
                )
            }
            withContext(Dispatchers.Main) {
                result.onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            isSyncingYoutubePlaylists = false,
                            lastYoutubeSyncSummary = report.summary,
                            transientStatus = if (!silent) report.summary else it.transientStatus,
                        )
                    }
                }.onFailure { err ->
                    val msg = "YouTube Music export failed: ${err.message?.take(80) ?: "error"}"
                    _uiState.update {
                        it.copy(
                            isSyncingYoutubePlaylists = false,
                            lastYoutubeSyncSummary = msg,
                            transientStatus = if (!silent) msg else it.transientStatus,
                        )
                    }
                }
            }
        }
    }

    fun exportPlaylistsToSpotify(silent: Boolean = false) {
        if (!_uiState.value.settings.spotifyUnofficialEnabled) {
            if (!silent) setTransientStatus("Spotify integration is off")
            return
        }
        if (!spotify.isSignedIn) {
            if (!silent) setTransientStatus("Connect Spotify first")
            return
        }
        val stateSnap = _uiState.value
        val lookup = buildAllTracksLookup(stateSnap)
        spotify.exportLocalPlaylists(
            playlistsToExport = stateSnap.customPlaylists,
            trackLookup = lookup,
        ) { report ->
            _uiState.update {
                it.copy(
                    lastSpotifySyncSummary = report.summary,
                    transientStatus = if (!silent) report.summary else it.transientStatus,
                )
            }
        }
    }

    private fun buildAllTracksLookup(state: DazzitUiState): Map<String, LibraryTrack> {
        val map = LinkedHashMap<String, LibraryTrack>()
        (state.queue + state.savedTracks + state.youtubeLikedTracks + state.spotifyPlaylists.flatMap { pl -> pl.tracks.map { it.toLibraryTrack() } })
            .forEach { t -> map.putIfAbsent(t.id, t) }
        return map
    }

    private fun mergeImportedPlaylistsIntoLocal(
        imported: List<Triple<String, String, List<LibraryTrack>>>,
    ) {
        if (imported.isEmpty()) return
        _uiState.update { state ->
            val importedTracks = imported.flatMap { it.third }
            val mergedQueue = (state.queue + importedTracks).distinctBy { it.id }
            val existingByName = state.customPlaylists.associateBy {
                app.dazzit.player.stream.YoutubeMusicPlaylistSync.normalizePlaylistKey(it.name)
            }.toMutableMap()
            val updatedList = state.customPlaylists.toMutableList()
            for ((stableId, name, tracks) in imported) {
                if (name.isBlank() || tracks.isEmpty()) continue
                val key = app.dazzit.player.stream.YoutubeMusicPlaylistSync.normalizePlaylistKey(name)
                val incomingIds = tracks.map { it.id }
                val existing = existingByName[key]
                if (existing != null) {
                    val idx = updatedList.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) {
                        val mergedIds = (existing.trackIds + incomingIds).distinct()
                        val updatedPl = existing.copy(trackIds = mergedIds)
                        updatedList[idx] = updatedPl
                        existingByName[key] = updatedPl
                    }
                } else {
                    val created = CustomPlaylist(
                        id = stableId,
                        name = name,
                        trackIds = incomingIds.distinct(),
                    )
                    updatedList += created
                    existingByName[key] = created
                }
            }
            statsPersistScope.launch { playlistRepo.save(updatedList) }
            state.copy(
                queue = mergedQueue,
                customPlaylists = updatedList,
            )
        }
    }
}

fun buildYouTubeMusicShareUrl(track: LibraryTrack): String {
    val videoId = track.videoId?.trim()
    if (!videoId.isNullOrBlank() && videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) {
        return "https://music.youtube.com/watch?v=$videoId"
    }
    val query = listOf(track.title, track.artist)
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
        .joinToString(" ")
    val encoded = java.net.URLEncoder.encode(query.ifBlank { track.title }, Charsets.UTF_8.name())
    return "https://music.youtube.com/search?q=$encoded"
}

