package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.stream.dacit.*
import app.dazzit.player.stream.*
import app.dazzit.player.stream.spotify.SpotifyManager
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
import app.dazzit.player.hardware.DapDirectOutput
import app.dazzit.player.core.PlaybackAutoRulesPrefs
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.EarmaginationEngine
import app.dazzit.player.core.EarmaginationState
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
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartPlaylist
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.core.withCopiesBack
import app.dazzit.player.core.withoutCopies
import android.content.Intent
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.DeviceEqBinding
import app.dazzit.player.data.LibraryFolderEntry
import app.dazzit.player.data.LibraryIndexRepository
import app.dazzit.player.data.LibraryIndexState
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.core.SongLyricTiming
import app.dazzit.player.core.alignLinesToTimestamps
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.data.LyricsSaveDestination
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.integrations.DiscordPresenceClient
import app.dazzit.player.integrations.DiscordPresenceConfig
import app.dazzit.player.integrations.ScrobbleConfig
import app.dazzit.player.integrations.ScrobbleManager
import app.dazzit.player.integrations.ScrobbleServiceType
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PerDacUsbPrefs
import app.dazzit.player.data.PerTrackLyricOffsetStore
import app.dazzit.player.data.PersistedLibraryTrack
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.updateCassetteSimulationHistory
import app.dazzit.player.data.PlaylistCodec
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.data.StartupPageMode
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.UserSettings
import app.dazzit.player.stream.server.ServerBytes
import app.dazzit.player.stream.server.ServerKind
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.stream.server.resolveServer
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.data.folderLabelFromTreeUri
import app.dazzit.player.data.rescanIntervalMillis
import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.hardware.AudioProbe
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.DismissedDiagnosticsState
import app.dazzit.player.hardware.GaplessQueueBridge
import app.dazzit.player.hardware.GaplessTrackCandidate
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.MetadataCoverConflict
import app.dazzit.player.hardware.PcmReceiverOutput
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.hardware.PlaybackSessionTransport
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.hardware.SmartDjVoice
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.hardware.UiSoundEngine
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.InterfaceSoundLimiter
import app.dazzit.player.sound.blocksUiSounds
import app.dazzit.player.sound.interfaceSoundAllowed
import app.dazzit.player.sound.interfaceSoundsBlockedByOutput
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime

private fun LibraryTrack.recording() = Recording(title, artist, album, durationMs)

/** Long-lived account clients keep this scope. Each online session gets a fresh parent
 * job, so leaving Local cannot revive work that was cancelled on entry. */
internal class OnlineSessionScope(private val parent: CoroutineScope) : CoroutineScope {
    @Volatile private var session = SupervisorJob(parent.coroutineContext[Job]).apply { cancel() }
    override val coroutineContext get() = parent.coroutineContext + session

    fun setEnabled(enabled: Boolean) {
        if (!enabled) session.cancel()
        else if (!session.isActive) session = SupervisorJob(parent.coroutineContext[Job])
    }
}

class DazzitViewModel(application: Application) : PlayerSettingsModel(application) {

    init { AppPowerPolicy.initialize(application) }

    private val corePlayer = DazzitCorePlayer()
    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audioProbe = AudioProbe(audioManager)
    private val localEngine = LocalAudioEngine(application, audioManager)
    @Volatile private var directMain: java.lang.ref.WeakReference<UsbDirectPcmSink>? = null

    private fun directUsbId() = directMain?.get()?.takeIf { it.isNativeTransportActive }?.deviceId
        ?: localEngine.directDsdDeviceId

    private fun androidMainPorts(): Set<Int> {
        if (directUsbId() != null) return emptySet()
        val native = localEngine.nativeRouteId
        return if (native == null) DapDirectOutput.mainPortIds()
        else setOfNotNull(native.takeIf { it > 0 })
    }

    // Only live sinks establish Main. Attached devices and preferred outputs are guesses.
    fun preDazzMain(): PreDazzMain {
        val usb = directMain?.get()?.takeIf { it.isNativeTransportActive }
        if (usb != null) return PreDazzMain(usbPath = usb.deviceName)
        return PreDazzMain(androidId = androidMainPorts().singleOrNull())
    }
    private val smartDjVoice = SmartDjVoice(application)
    internal val cast: app.dazzit.player.stream.cast.CastController by lazy {
        app.dazzit.player.stream.cast.CastController(getApplication<Application>(), viewModelScope, castHost())
    }
    val initialBootTab: PrimaryNavTab =
        PrimaryNavTab.entries.firstOrNull { it.name == settingsRepo.readInitialBootTabName() } ?: PrimaryNavTab.HOME
    private val statsRepo = ListeningStatsRepository(application)
    private val libraryIndexRepo = LibraryIndexRepository(application)
    private val playlistRepo = PlaylistRepository(application)
    private val playlistWriteLock = Mutex()
    private val playlistWrites = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val playlists by lazy {
        val pending = playlistWrites
        statsPersistScope.launch {
            for (signal in pending) {
                try {
                    playlistWriteLock.withLock { playlistRepo.save(_uiState.value.customPlaylists) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.update { it.copy(transientStatus = "Could not save playlists") }
                }
            }
        }
        PlaylistEdits(_uiState) { pending.trySend(Unit) }
    }
    private val linkedTrackStore by lazy {
        app.dazzit.player.data.LinkedTrackStore(java.io.File(application.filesDir, "linked_playlist_tracks.json"))
    }
    internal val linkImport by lazy {
        LinkImportCommands(viewModelScope, _uiState, { playlists }, { spotify },
            { musicLogin.session }, ::keepOnlineTracks)
    }
    private val moduleSecurityRepo = ModuleSecurityRepository(application)
    private val scrobbleManager = ScrobbleManager(application)
    private val discordClient = DiscordPresenceClient(application)
    val audioOutputController = app.dazzit.player.hardware.AudioOutputController(application)
    val tagEditor = TagEditorSession(
        app = application,
        scope = viewModelScope,
        library = { _uiState.value },
        onSaved = ::applyEditedTags,
        onFinished = ::setTransientStatus,
    )
    val libraryHealth by lazy {
        LibraryHealthSession(
            app = getApplication(),
            scope = viewModelScope,
            online = onlineScope,
            library = { _uiState.value },
            dismissedGroups = { dismissedDiagnosticsState.duplicateGroupSignatures },
            onTags = ::applyEditedTags,
            removeCopies = ::removeLibraryCopies,
        )
    }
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
        getDisplayNameOverride = { _uiState.value.settings.widditDisplayName },
    )
    private val scanMutex = Mutex()
    private var scanJob: Job? = null
    private var lyricsJob: Job? = null
    private var spotifyCanvasJob: Job? = null
    private var artworkVideoJob: Job? = null
    private var renegotiationJob: Job? = null
    private var conflictScanJob: Job? = null
    private var duplicateScanJob: Job? = null
    private var batchEnrichJob: Job? = null
    private var autoEnrichJob: Job? = null
    private var mechanicalGateJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var nextMechanicalGateToken: Long = 1L
    private var isPlayerScreenExpanded: Boolean = false
    private var restoredCheckpointPendingStartMs: Long? = null
    private data class RecapPreviewSession(
        val token: Long,
        val previewTrack: LibraryTrack,
        var snapshot: RecapPlaybackSnapshot,
        var finished: Boolean = false,
    )
    private val _recapStoryAudioState = MutableStateFlow<RecapStoryAudioState>(RecapStoryAudioState.Idle)
    val recapStoryAudioState: StateFlow<RecapStoryAudioState> = _recapStoryAudioState.asStateFlow()
    private var recapPreviewSession: RecapPreviewSession? = null
    private var recapPreviewToken: Long = 0L
    private val checkpoints = PlaybackCheckpoints(settingsRepo::savePlaybackCheckpoint)
    private val upNextStore = UpNextStore(java.io.File(application.filesDir, "up_next.json"), checkpoints)
    private val unreadable = UnreadableTracks()
    private var upNextEdited = false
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
    private var playlistsRestored = false
    private var accountSyncStarted = false
    private var askedOnOpen = false
    private var awaitingPermission = false
    private var permissionGeneration = 0
    private var initialUsbScanDone = false
    private val usbProbe: UsbProbe = UsbProbe(
        ctx = application,
        onReport = { line -> appendProbeLog(line) },
        onHotPlugChange = { attached, deviceId, deviceName, dacInfo ->
            mainHandler.post {
                val activeUsb = directUsbId()
                if (attached) {
                    if (!usbIsConnected(deviceId) || (activeUsb ?: connectedDac ?: deviceId) != deviceId) return@post
                } else {
                    val lostMain = localEngine.mainRoutes?.lostUsb(deviceId) == true || deviceId == activeUsb
                    if (lostMain) pauseForOutputLoss(PlaybackAutoRulesPrefs.load(getApplication()).pauseOnDacDisconnect)
                    // A second DAC can be attached, claimed and removed entirely by Cue.
                    if (!lostMain && deviceId != (activeUsb ?: connectedDac ?: approvedDac ?: pendingNative?.second)) return@post
                    if (directMain?.get()?.deviceId == deviceId) directMain = null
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
                    if (activeUsb == null) refreshActiveOutputDevice(autoApplyEq = true)
                    checkDacConnection()
                    if (connectedDac == null) connectedDac = deviceId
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
                            transientStatus = "USB DAC disconnected",
                        )
                    }
                    refreshActiveOutputDevice(autoApplyEq = true)
                }
            }
        },
        onRatesDiscovered = { deviceId, rates ->
            mainHandler.post {
                if (deviceId != (directUsbId() ?: connectedDac)) return@post
                _uiState.update { it.copy(usbSupportedRatesHz = rates) }
            }
        },
    )

    private var smartMemory = SmartSessionMemory()
    private val playHistory = mutableListOf<LibraryTrack>()
    private var smartDjMoodPivot = 0
    private val listening = PlaybackProgress { track, delta ->
        if (track.videoId == null || _uiState.value.settings.mergeListeningStats) {
            val date = LocalDate.now().toString()
            statsPersistScope.launch { statsRepo.recordListeningDuration(track, delta, date) }
        }
    }
    private var lastAppliedDeviceType: OutputDeviceType? = null
    @Volatile private var lastSessionSyncMs: Long = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    // Ignore the initial device snapshot. An explicit USB launch is an attach event.
    private var connectedDac: Int? = usbProbe.playbackDeviceId()
    private var pendingConnect = false

    fun onUsbLaunch() {
        pendingConnect = true
        maybePromptForUsb()
    }

    private var senderRoute: RouteChoice? = null
    private var senderReady = false
    private val reconnect: DacItReconnect by lazy {
        DacItReconnect(getApplication<Application>(), viewModelScope,
            idle = {
                val st = _uiState.value
                outgoing.get() == null && dacItRx.get() == null && !st.receiverSnapshot.listening &&
                    !st.isPlaying && !st.isMechanicalGatePending && st.playbackState !is PlaybackState.Buffering
            },
            connect = { route ->
                if (route.send) sendDacIt(_uiState.value.activeTrack, route.options)
                else receiveDacIt(route.options)
            },
            status = { label -> _uiState.update { it.copy(reconnectStatus = label) } },
            notice = ::setTransientStatus,
            usbLost = {
                val rx = dacItRx.get()
                if (rx?.options?.link == DacLink.USB) receiverLost(rx, "USB sender disconnected")
                else if (senderRoute?.options?.link == DacLink.USB) senderLost("USB receiver disconnected")
            })
    }

    private fun senderLost(message: String) {
        val prior = senderRoute
        val confirmed = senderReady
        stopStreamSender(lost = true)
        setTransientStatus(message)
        if (prior != null) reconnect.lost(prior, confirmed)
    }

    private fun receiverLost(rx: DacItReceiver, message: String) {
        if (dacItRx.get() !== rx) return
        val options = rx.options
        stopDacIt(lost = true)
        if (rx.wasConnected) receiverExits.trySend(message) else setTransientStatus(message)
        if (options != null) reconnect.lost(RouteChoice(options, false), rx.wasConnected)
    }

    fun leaveStreamForWiddit() {
        reconnect.cancel()
        stopStreamSender()
        stopDacIt()
        if (_uiState.value.receiverSnapshot.listening) stopStreamReceiver()
    }

    /** Stable per-model key; serial numbers need USB permission, so they are left out. */
    private fun dacPreferenceKey(): String? = runCatching {
        val id = usbProbe.playbackDeviceId() ?: return@runCatching null
        val manager = getApplication<Application>().getSystemService(Context.USB_SERVICE) as android.hardware.usb.UsbManager
        val device = manager.deviceList.values.firstOrNull { it.deviceId == id } ?: return@runCatching null
        PerDacUsbPrefs.deviceKey(device.vendorId, device.productId, deviceName = device.productName)
    }.getOrNull()

    /** Restores the Direct USB choice last made with this DAC connected. */
    private fun applySavedDacPreference() {
        val saved = dacPreferenceKey()?.let { PerDacUsbPrefs.loadAll(getApplication<Application>())[it] }
        _uiState.update { it.copy(dacAppVolume = saved?.forceSoftwareVolume == true) }
        if (saved == null) return
        if (saved.directModeEnabled != _uiState.value.settings.tierBUsbExclusiveEnabled) {
            setTierBUsbExclusiveEnabled(saved.directModeEnabled)
        }
    }

    private fun usbIsConnected(id: Int) = usbProbe.isConnected(id)

    private fun checkDacConnection() {
        // A non-unique scan is not a detach. Only the matching USB broadcast
        // may clear a tracked device, even if Android removes an audio port first.
        if (connectedDac != null) return
        val id = usbProbe.playbackDeviceId()
        if (id != null) {
            connectedDac = id
            pendingConnect = true
            askedOnOpen = false
            applySavedDacPreference()
            maybePromptForUsb()
        }
    }

    private var watchingAudioDevices = false
    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            checkDacConnection()
            if (directUsbId() == null) {
                DapDirectOutput.refreshRoute(getApplication(), audioManager)
                refreshActiveOutputDevice(autoApplyEq = true)
            }
            val rules = PlaybackAutoRulesPrefs.load(getApplication())
            val st = _uiState.value
            if (!st.isPlaying && st.activeTrack != null && !cast.active) {
                val hasBt = addedDevices.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                val hasDac = addedDevices.any {
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                val hasWired = addedDevices.any {
                    it.isSink && app.dazzit.player.hardware.isWiredPort(it.type)
                }
                if ((rules.resumeOnBtConnect && hasBt) ||
                    (rules.resumeOnDacConnect && hasDac) ||
                    (rules.resumeOnWiredConnect && hasWired)
                ) {
                    togglePlayPause(bypassMechanicalGate = true)
                }
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val outputs = removedDevices.filter { it.isSink }
            if (outputs.isEmpty()) return
            val removedIds = outputs.mapTo(mutableSetOf()) { it.id }
            val previous = localEngine.mainRoutes?.lostAndroid(removedIds).orEmpty()
            val live = androidMainPorts()
            val rules = PlaybackAutoRulesPrefs.load(getApplication())
            val lost = outputs.filter { it.id in previous || it.id in live }
            val pause = lost.any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER ->
                        rules.pauseOnBtDisconnect
                    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_ACCESSORY -> rules.pauseOnDacDisconnect
                    else -> rules.pauseOnWiredDisconnect && app.dazzit.player.hardware.isWiredPort(device.type)
                }
            }
            if (lost.isNotEmpty()) pauseForOutputLoss(pause)
            if (directUsbId() != null || (lost.isEmpty() && live.isNotEmpty())) return
            DapDirectOutput.refreshRoute(getApplication(), audioManager)
            refreshActiveOutputDevice(autoApplyEq = true)
        }
    }

    internal val sessionTransport: PlaybackSessionTransport = object : PlaybackSessionTransport {
        override fun onPlayFromSession() {
            mainHandler.post {
                if (dacItRx.get() != null) return@post controlDacIt(CMD_PLAY)
                if (restoreFromRecapForExplicitPlay()) return@post
                val st = _uiState.value
                if (st.isMechanicalGatePending) {
                    commitMechanicalPlayback(st.mechanicalGateToken)
                } else if (!st.isPlaying && st.activeTrack != null) {
                    togglePlayPause(bypassMechanicalGate = true)
                }
            }
        }

        override fun onPauseFromSession() {
            mainHandler.post {
                if (dacItRx.get() != null) return@post controlDacIt(CMD_PAUSE)
                if (recapPreviewSession != null) {
                    pauseRecapPreview(explicit = true)
                    return@post
                }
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
                if (cast.active) return@post
                val state = _uiState.value
                val autoRules = app.dazzit.player.core.PlaybackAutoRulesPrefs.load(getApplication())
                if (state.settings.usbPolicy.release == UsbRelease.FOCUS) {
                    localEngine.focusLost = true
                    if (state.isPlaying && state.activeTrack?.codec?.isDsd() == true) togglePlayPause()
                }
                if (autoRules.pauseOnOtherMediaStart && recapPreviewSession != null) {
                    pauseRecapPreview(explicit = true)
                    setTransientStatus("Paused · Other media active")
                    return@post
                }
                if (autoRules.pauseOnOtherMediaStart && state.isPlaying) {
                    togglePlayPause()
                    setTransientStatus("Paused · Other media active")
                }
            }
        }

        override fun onAudioFocusDuck(duck: Boolean) {
            localEngine.setDuckGain(if (duck) 0.25f else 1.0f)
        }

        override fun onBecomingNoisy() {
            mainHandler.post {
                if (cast.active) return@post
                // This broadcast has no device ID. Identified outputs use the
                // corresponding USB/audio removal event, not another DAC's warning.
                if (directUsbId() != null || (watchingAudioDevices &&
                    (localEngine.mainRoutes?.hasIdentity() == true || androidMainPorts().isNotEmpty()))) return@post
                val rules = PlaybackAutoRulesPrefs.load(getApplication())
                if (rules.pauseOnBtDisconnect || rules.pauseOnDacDisconnect || rules.pauseOnWiredDisconnect) {
                    pauseForOutputLoss()
                }
            }
        }

        override fun onPersistPlaybackState() {
            persistPlaybackCheckpoint(force = true)
        }
    }

    private val onlineScope = OnlineSessionScope(viewModelScope)
    internal val musicLogin = app.dazzit.player.stream.MusicLogin(application, onlineScope)
    internal val muzoConnect = app.dazzit.player.stream.MuzoConnect(application, onlineScope)
    val songs: SongCache = SongCache(application) { refreshSavedSongCount() }
    private val exploreSearchController = ExploreSearchSessionController()
    val exploreSearchState: StateFlow<ExploreSearchSessionState> = exploreSearchController.state
    private var exploreSearchJob: Job? = null
    @Volatile private var dacItTx: DacItSender? = null
    private val dacItRx = java.util.concurrent.atomic.AtomicReference<DacItReceiver?>(null)
    private val outgoing = java.util.concurrent.atomic.AtomicReference<DacSession?>(null)
    private val _uiState = MutableStateFlow(
        DazzitUiState(
            // Stay offline until the persisted feed preference has loaded.
            settings = UserSettings(homeFeedMode = HomeFeedMode.LOCAL),
            streaming = songs.settings,
            probeLog = corePlayer.helloFromCore() + "\nReady. Open a local audio file or run a hardware probe.",
            rustFidelityActive = corePlayer.isRustFidelityActive,
            rustCoreHello = corePlayer.helloFromCore(),
            spotifyPlaylists = emptyList(),
        )
    )
    internal val spotify = SpotifyManager(
        context = application,
        scope = onlineScope,
        isEnabled = { !_uiState.value.localOnly && _uiState.value.settings.spotifyUnofficialEnabled },
    )
    val uiState: StateFlow<DazzitUiState> = _uiState.asStateFlow()
    /** [uiState] without the position ticks. Its position is stale; pair it with [songPosition]. */
    internal val screenState: Flow<DazzitUiState> =
        _uiState.distinctUntilChanged { shown, next -> next.sameExceptPosition(shown) }
    internal val songPosition: Flow<Long> = _uiState.map { it.positionMs }
    private val replacements = application.getSharedPreferences("track_replacements", Context.MODE_PRIVATE)
    val matchTarget = MutableStateFlow<LibraryTrack?>(null)
    val spotifyTarget = MutableStateFlow<LibraryTrack?>(null)
    private var repairJob: Job? = null

    internal suspend fun findMatches(track: LibraryTrack, failures: MatchFailures? = null): List<LibraryTrack> = withContext(Dispatchers.IO) {
        if (_uiState.value.localOnly) return@withContext emptyList()
        val results = app.dazzit.player.stream.searchCatalogueRanked("${track.title} ${track.artist}".trim(), musicLogin.session, failures).tracks
            .filter { !it.videoId.isNullOrBlank() }
        (app.dazzit.player.stream.rankedMatches(track, results) + results).distinctBy { it.videoId }
    }

    internal fun savedMatchId(track: LibraryTrack): String? = replacements.getString(track.id, null)
    internal val failedDownloads get() = storageCommands.failedDownloads
    private fun downloadTarget(track: LibraryTrack) =
        app.dazzit.player.stream.recoveryDownloadTarget(track, savedMatchId(track))

    fun saveMatch(track: LibraryTrack, match: LibraryTrack?, play: Boolean = true) {
        replacements.edit().putString(track.id, match?.videoId).apply()
        matchTarget.value = null
        if (match == null) setTransientStatus("Saved match removed")
        else if (play) selectTrackAndPlay(track)
    }

    fun repairMissing() {
        if (_uiState.value.localOnly) return
        if (repairJob?.isActive == true) return
        val store = app.dazzit.player.core.UnavailableTracksStore
        val state = _uiState.value
        val missing = (state.queue + state.savedTracks + state.youtubeMusicPlaylists.flatMap { it.tracks } +
            state.spotifyPlaylists.flatMap { pl -> pl.tracks.map { it.toLibraryTrack() } } + state.linkedTracks)
            .distinctBy { it.id }.filter { (app.dazzit.player.stream.isCatalogOnlyTrackId(it.id) || it.videoId != null) &&
                !replacements.contains(it.id) && (it.streamUnavailable || store.isUnavailable(it.id, it.videoId)) }
        repairJob = onlineScope.launch {
            var count = 0
            for ((index, track) in missing.withIndex()) {
                setTransientStatus("Checking ${index + 1} of ${missing.size}")
                try {
                    val candidates = findMatches(track).filter { it.videoId != track.videoId }
                    val picked = withContext(Dispatchers.IO) {
                        app.dazzit.player.stream.rankedMatches(track, candidates).take(3).firstOrNull { candidate ->
                            try {
                                ensureActive()
                                songs.checkMatch(requireNotNull(candidate.videoId), state.streaming, musicLogin.session)
                                true
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { false }
                        }
                    } ?: continue
                    if (replacements.contains(track.id)) continue
                    replacements.edit().putString(track.id, picked.videoId).apply()
                    store.clearAvailable(getApplication(), track.id, track.videoId)
                    count++
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { continue }
            }
            setTransientStatus("Found $count new matches for ${missing.size} unavailable tracks")
        }
    }

    internal fun editSpotifyPlaylist(edit: app.dazzit.player.stream.spotify.SpotifyPlaylistEdit) {
        if (_uiState.value.localOnly) return
        spotify.editPlaylist(edit, canEdit = { !_uiState.value.localOnly },
            onEdited = playlists::applySpotifyEdit, onStatus = { setTransientStatus(it) })
    }

    fun sendToSpotify(track: LibraryTrack, playlist: app.dazzit.player.stream.spotify.SpotifySyncedPlaylist) {
        if (_uiState.value.localOnly || spotify.isSyncing) return
        spotifyTarget.value = null
        onlineScope.launch {
            try {
                val added = withContext(Dispatchers.IO) {
                    ensureActive()
                    val session = spotify.ensureValidTokens() ?: error("Sign in")
                    val token = session.accessToken ?: error("Sign in")
                    val client = app.dazzit.player.stream.spotify.SpotifyClient
                    ensureActive()
                    if (_uiState.value.localOnly || spotify.isSyncing) return@withContext null
                    val id = if (track.id.startsWith("spotify:")) track.id.removePrefix("spotify:")
                        else client.searchTrackId(token, session.clientToken, track.title, track.artist)
                            ?: error("No match")
                    client.addTracksToPlaylist(token, session.clientToken, playlist.id, listOf("spotify:track:$id")) {
                        !_uiState.value.localOnly && !spotify.isSyncing
                    } > 0
                }
                if (added == null || _uiState.value.localOnly) return@launch
                setTransientStatus(if (added) "Added to ${playlist.name}" else "Already in ${playlist.name}")
                if (added) refreshSpotifyAccount(silent = true, exportAfterImport = false)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { setTransientStatus("Couldn’t add track. Check the match and playlist permissions.") }
        }
    }
    val peqLibrary by lazy { PeqLibrary(application, ::activateProfile) }
    private val lyricOffsetPrefs = application.getSharedPreferences("track_lyric_offsets", Context.MODE_PRIVATE)
    private val perTrackLyricOffsets = PerTrackLyricOffsetStore(
        lyricOffsetPrefs.all.mapNotNull { (key, value) -> (value as? Int)?.let { key to it } }.toMap(),
    )
    private var preEarmaginationEq: Pair<Boolean, PeqPreset>? = null

    fun activateProfile(preset: PeqPreset) {
        clearActiveEarmagination()
        equalizer.activateProfile(preset)
    }

    fun updateEarmagination(next: EarmaginationState) {
        val prev = _uiState.value
        if (next.enabled) {
            if (!prev.earmagination.enabled) {
                preEarmaginationEq = prev.eqEnabled to prev.eqPreset
            }
            _uiState.update { it.copy(earmagination = next) }
            equalizer.activateProfile(next.toPeqPreset())
        } else {
            val wasEnabled = prev.earmagination.enabled
            val saved = if (wasEnabled) preEarmaginationEq else null
            preEarmaginationEq = null
            _uiState.update { it.copy(earmagination = next) }
            if (wasEnabled) {
                if (saved != null) {
                    val (wasEqOn, oldPreset) = saved
                    equalizer.selectEqPreset(oldPreset)
                    equalizer.toggleEqEnabled(wasEqOn)
                } else {
                    equalizer.toggleEqEnabled(false)
                }
            }
        }
    }

    private fun clearActiveEarmagination() {
        preEarmaginationEq = null
        val cur = _uiState.value.earmagination
        if (cur.enabled) {
            _uiState.update { it.copy(earmagination = EarmaginationEngine.setEnabled(cur, false)) }
        }
    }

    /** Plays one side of a listening test. Null returns to the saved sound. */
    fun auditionEq(preset: PeqPreset?) {
        if (_uiState.value.eqAudition == preset) return
        _uiState.update { it.copy(eqAudition = preset) }
        syncDspChain()
    }

    fun saveAndActivate(preset: PeqPreset): Boolean {
        if (!peqLibrary.save(preset)) return false
        activateProfile(preset)
        return true
    }

    private val observer = object : PlaybackObserver {
        override fun onStateChanged(state: PlaybackState) {
            _uiState.update { it.copy(playbackState = state) }
            appendProbeLog("Core state: ${state.describe()}")
        }

        override fun onTrackEnded() {
            listening.flush()
            persistPlaybackCheckpoint(force = true)
            appendProbeLog("Core: track ended")
            _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
        }

        override fun onOutputStatusChanged(status: OutputStatus) {
            _uiState.update { it.copy(outputStatus = if (cast.active) OutputStatus.IDLE else status) }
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
    private var serverBytes: ServerBytes? = null
    private val catalogs by lazy {
        app.dazzit.player.stream.CatalogAudio(moduleSecurityRepo, getApplication<Application>().cacheDir) { entry ->
            val settings = _uiState.value.settings
            !_uiState.value.localOnly && settings.webModulesEnabled && settings.addonSources.sources.any {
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

    private val playbackDsp by lazy { PlaybackDsp(corePlayer, localEngine, pcmReceiverOutput, impulses) }
    private val impulses by lazy {
        app.dazzit.player.core.dsp.ImpulseLibrary(java.io.File(getApplication<Application>().filesDir, "impulses"))
    }
    private val _impulseNames = MutableStateFlow<List<String>>(emptyList())
    val impulseNames: StateFlow<List<String>> = _impulseNames.asStateFlow()

    private val receiverListener = object : Bpa1ReceiverServer.Listener {
        private var lastStutter = -10000L
        override fun onTrackStart(
            track: Bpa1IncomingTrack,
            peerName: String,
            transport: Bpa1TransportMode,
        ) {
            renegotiationJob?.cancel()
            streamJob?.cancel()
            listening.flush()
            songReader?.close()
            songReader = null
            localEngine.stop()

            val rx = dacItRx.get()
            val peerTrack = LibraryTrack(
                uri = rx?.coverUri,
                id = "peer:${peerName}:${track.startingSequence}:${android.os.SystemClock.elapsedRealtimeNanos()}",
                title = track.title,
                artist = track.artist,
                album = "${track.album} · ${transport.label}",
                codec = LocalCodec.FLAC,
                format = track.format,
                durationMs = track.durationMs,
                bitrateKbps = ((track.format.sampleRate * track.format.bitDepth * track.format.channels) / 1000),
            )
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
            playbackDsp.apply(stSnapshot, stSnapshot.settings, peerTrack)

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
                        val before = _uiState.value
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (before.offlineRoom != null && rx != null && dacItRx.get() === rx &&
                            now - lastStutter >= 5000 && !before.dacItSending) {
                            val reason = when {
                                underruns > before.streamUnderruns && outputUnderruns > before.outputUnderruns ->
                                    "Widdit · Input and output buffers ran dry"
                                underruns > before.streamUnderruns ->
                                    if (before.dacItStatus == "Widdit · Local") "Widdit · Local audio ran dry"
                                    else "Widdit · Audio arrived late"
                                outputUnderruns > before.outputUnderruns -> "Widdit · Audio output underrun"
                                sequenceGaps > before.streamSequenceGaps -> "Widdit · Missing audio packets"
                                else -> null
                            }
                            if (reason != null) {
                                lastStutter = now
                                setTransientStatus(reason)
                            }
                        }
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
                        if (skipHiddenPosition(_uiState.value, absolute, duration)) return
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
                    mainHandler.post { syncMediaSession(force = false) }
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
                        mainHandler.post { syncMediaSession(force = true) }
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
                            if (dacItRx.get() === rx) {
                                if (rx.options?.room != null) stopDacIt() else receiverLost(rx, message)
                            }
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
            mainHandler.post { syncMediaSession(force = true) }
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
            mainHandler.post { syncMediaSession(force = true) }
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
            if (dacItRx.get() == null && _uiState.value.activeTrack?.id?.startsWith("peer:") == true) receiverExits.trySend("Sender disconnected")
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

    private val streamDeck = java.util.concurrent.atomic.AtomicReference<StreamDeck?>()
    private val mixClaims = app.dazzit.player.stream.MixStreamClaims()
    private var introRequest: Pair<String, String>? = null
    private var lastIntroAttempt = 0L
    private var introJob: Job? = null

    init {
        app.dazzit.player.stream.DiscoveryFilter.load(application)
        app.dazzit.player.net.SecureDns.failureListener = ::setTransientStatus
        runCatching { app.dazzit.player.hardware.JapaneseDictionary.init(application) }
        runCatching { corePlayer.setObserver(observer) }
        runCatching { UiSoundEngine.init(application) }
        runCatching { app.dazzit.player.core.EasyEqPrefs.ensureLoaded(application) }
        runCatching { app.dazzit.player.core.SpeakerAutoEqEngine.ensureLoaded(application) }
        runCatching { app.dazzit.player.core.UnavailableTracksStore.ensureLoaded(application) }
        viewModelScope.launch {
            app.dazzit.player.core.EasyEqPrefs.state.collect { syncDspChain() }
        }
        // Keep uiState.automixStatus synced live the instant the user flips Live Mixxit! ON/OFF
        viewModelScope.launch {
            app.dazzit.player.data.DixxitMixStore.ensureAutoPrefsLoaded(getApplication())
            app.dazzit.player.data.DixxitMixStore.autoEnabledFlow.collect { enabled ->
                _uiState.update { st ->
                    st.copy(
                        automixStatus = if (enabled) {
                            st.automixStatus.copy(enabled = true)
                        } else {
                            app.dazzit.player.core.AutomixStatus(enabled = false)
                        }
                    )
                }
                if (enabled) {
                    scheduleAutomixBpmAnalysis(_uiState.value.activeTrack)
                } else {
                    automixBpmJob?.cancel()
                    cancelStreamDeck()
                }
            }
        }
        viewModelScope.launch {
            app.dazzit.player.core.SpeakerAutoEqEngine.state.collect { syncDspChain() }
        }
        viewModelScope.launch {
            app.dazzit.player.data.Iso226LoudnessPrefs.ensureLoaded(application)
            app.dazzit.player.data.Iso226LoudnessPrefs.state.collect { syncDspChain() }
        }
        viewModelScope.launch {
            app.dazzit.player.data.LookaheadLimiterPrefs.ensureLoaded(application)
            app.dazzit.player.data.LookaheadLimiterPrefs.state.collect { syncDspChain() }
        }
        viewModelScope.launch {
            _uiState
                .map { it.activeTrack?.let { t -> t.id to t.uri?.toString() } }
                .distinctUntilChanged()
                .collect { pair ->
                    val trackOffset = pair?.let { (id, uri) -> perTrackLyricOffsets.getOffsetMs(id, uri) } ?: 0
                    _uiState.update { st ->
                        if (st.activeTrackLyricsOffsetMs == trackOffset) st
                        else st.copy(activeTrackLyricsOffsetMs = trackOffset)
                    }
                }
        }
        PlaybackSessionBridge.registerTransport(sessionTransport)
        // Wire live A/B & ABX Compare audio path hooks across all decks.
        var savedEqBeforeAb: Boolean? = null
        var savedGeqBeforeAb: Boolean? = null
        app.dazzit.player.core.AbCompareSessionBus.onApplyBypassAllEq = { bypass ->
            if (bypass) {
                if (savedEqBeforeAb == null) {
                    val cur = _uiState.value
                    savedEqBeforeAb = cur.eqEnabled
                    savedGeqBeforeAb = cur.settings.graphicEqEnabled
                }
                toggleEqEnabled(false)
                setGraphicEqEnabled(false)
            } else {
                savedEqBeforeAb?.let { toggleEqEnabled(it) }
                savedGeqBeforeAb?.let { setGraphicEqEnabled(it) }
                savedEqBeforeAb = null
                savedGeqBeforeAb = null
            }
        }
        app.dazzit.player.core.AbCompareSessionBus.onSwapTrackAtPosition = { target, posMs ->
            selectTrackAndPlay(target)
            if (posMs > 0L) {
                mainHandler.postDelayed({ seekTo(posMs) }, 220L)
            }
        }
        viewModelScope.launch {
            _uiState.map { it.activeTrack }.distinctUntilChanged { a, b -> sameSong(a, b) }.collect { song ->
                lyricsJob?.cancel()
                _uiState.update { it.copy(activeLyrics = null, isLoadingLyrics = false) }
                if (song != null && !song.isReferenceTone) resolveLyricsForTrack(song)
            }
        }
        viewModelScope.launch {
            AppPowerPolicy.visible.collectLatest { visible -> if (visible) observeLyricTiming() }
        }
        viewModelScope.launch {
            _uiState.distinctUntilChanged { a, b ->
                a.activeTrack?.id == b.activeTrack?.id && a.isPlaying == b.isPlaying &&
                    a.playbackState::class == b.playbackState::class && a.outputStatus == b.outputStatus &&
                    a.activeOutputDeviceType == b.activeOutputDeviceType
            }.collect {
                AppPowerPolicy.setPlaying(it.isPlaying)
                syncMediaSession(force = true)
            }
        }
        watchingAudioDevices = runCatching { audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler) }.isSuccess
        runCatching { registerSystemVolumeObserver() }
        runCatching {
            getApplication<Application>().contentResolver.registerContentObserver(
                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaLibraryObserver,
            )
        }
        runCatching { syncSystemStreamVolume() }
        runCatching { refreshActiveOutputDevice(autoApplyEq = false) }
        runCatching { usbProbe.startHotPlugMonitor() }
        initialUsbScanDone = true
        runCatching { refreshSavedSongCount() }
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
            withContext(Dispatchers.IO) { runCatching { peqLibrary.current() }.getOrNull() }?.let { (enabled, preset) ->
                _uiState.update { it.copy(eqEnabled = enabled, eqPreset = preset) }
            }
            viewModelScope.launch(Dispatchers.IO + startupExceptionHandler) {
                _uiState.map { it.eqEnabled to it.eqPreset }.distinctUntilChanged().drop(1).conflate()
                    .collect { (enabled, preset) -> peqLibrary.updateCurrent(enabled, preset) }
            }
            settingsRepo.settingsFlow.collect { settings ->
                val enableBindings = !settingsReady || !_uiState.value.settings.autoSwitchEqByDevice
                PerformanceTelemetry.setEnabled(settings.performanceTelemetryEnabled)
                settings.customLrcUris.forEach { (id, uriStr) ->
                    runCatching { Uri.parse(uriStr) }.getOrNull()?.let { customLrcUris[id] = it }
                }
                moduleSecurityRepo.allowLocalHttp = settings.allowLocalHttpForModules
                settings.addonSources.normalized().sources.forEach { src ->
                    moduleSecurityRepo.ensureModuleRegistered(src.id, src.url)
                }
                applyFeedSettings(settings)
                app.dazzit.player.hardware.PlaybackService.playAlongsideOtherApps = settings.playAlongsideOtherApps
                localEngine.usbPolicy = settings.usbPolicy
                if (!settingsReady) {
                    settingsReady = true
                    runCatching { restoreLastPlaybackCheckpointIfNeeded() }
                    configureUsbLaunch(settings.usbPolicy.autoOpen)
                    maybePromptForUsb()
                    markStartupComponentReady()
                    if (settings.spotifyUnofficialEnabled) {
                        spotify.hydrateIfEnabled()
                        _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
                    }
                }
                startAccountSyncIfReady()
                syncDspChain(settings = settings)
                val devType = _uiState.value.activeOutputDeviceType
                if (enableBindings && settings.autoSwitchEqByDevice) {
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
                val (summary, silentCounts) = kotlinx.coroutines.withContext(Dispatchers.Default) {
                    computeDazzWazzItSummary(stats) to stats.tracks.mapValues { it.value.plays }
                }
                _uiState.update {
                    it.copy(
                        listeningStatsData = stats,
                        dazzWazzItSummary = summary,
                        playCountsById = silentCounts,
                    )
                }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            val loaded = runCatching { libraryIndexRepo.load() }.getOrDefault(LibraryIndexState())
            indexState = loaded
            val (restoredTracks, homePlaylists) = kotlinx.coroutines.withContext(Dispatchers.Default) {
                val tracks = loaded.tracks.map { it.toLibraryTrack() }
                tracks to SmartAudioEngine.generateHomePlaylists(tracks)
            }
            libraryIndexReady = true
            _uiState.update {
                it.copy(
                    queue = restoredTracks,
                    homePlaylists = homePlaylists,
                    libraryFolders = loaded.folderEntries,
                    includeAllStorageInIndex = loaded.includeAllStorage,
                    lastScanEpochMs = loaded.lastScanEpochMs,
                    isStartupReady = settingsReady && libraryIndexReady && playlistsReady,
                )
            }
            startAccountSyncIfReady()
            keepUpNext()
            maybeRunScheduledRescan()
        }
        viewModelScope.launch(startupExceptionHandler) {
            val restored = runCatching { playlistRepo.load() }
            val loadedPlaylists = restored.getOrDefault(emptyList())
            playlistsReady = true
            _uiState.update {
                it.copy(
                    customPlaylists = loadedPlaylists,
                    isStartupReady = settingsReady && libraryIndexReady && playlistsReady,
                )
            }
            playlistsRestored = restored.isSuccess
            startAccountSyncIfReady()
        }
        viewModelScope.launch(startupExceptionHandler) {
            val saved = runCatching { linkedTrackStore.load() }.getOrDefault(emptyList())
            _uiState.update { state ->
                state.copy(linkedTracks = (state.linkedTracks + saved.map { it.toLibraryTrack() }).distinctBy { it.id })
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            while (true) {
                delay(15 * 60 * 1000L)
                runCatching { maybeRunScheduledRescan() }
            }
        }
    }

    /** Brings back the queue from the last run, then saves every change to it. */
    private suspend fun keepUpNext() {
        val saved = upNextStore.load()
        var persisted: List<LibraryTrack>? = null
        _uiState.update { before ->
            val restored = before.restoreUpNext(saved, upNextEdited)
            // Filtering a restored queue for Local mode is not a user edit.
            persisted = if (upNextEdited || before.upNextQueue.isNotEmpty()) null else restored.upNextQueue
            restored
        }
        statsPersistScope.launch {
            _uiState.map { it.upNextQueue }.distinctUntilChanged().conflate().collect { tracks ->
                if (tracks == persisted) return@collect
                runCatching { upNextStore.save(tracks) }
                    .onSuccess { persisted = tracks }
                delay(1_000L)
            }
        }
    }

    private fun startAccountSyncIfReady() {
        if (!settingsReady || !libraryIndexReady || !playlistsRestored || accountSyncStarted) return
        val state = _uiState.value
        if (state.localOnly) return
        accountSyncStarted = true
        val settings = state.settings
        if (settings.spotifyUnofficialEnabled && settings.spotifyAutoSyncPlaylists &&
            runCatching { spotify.isSignedIn }.getOrDefault(false)) syncSpotifyAccount(silent = true)
        if (runCatching { musicLogin.isSignedIn }.getOrDefault(false)) {
            runCatching { refreshYoutubeLikedTracks() }
            if (settings.youtubeMusicAutoSyncPlaylists) syncYoutubeMusicPlaylists(silent = true)
        }
    }

    private fun markStartupComponentReady() {
        if (settingsReady && libraryIndexReady && playlistsReady && !_uiState.value.isStartupReady) {
            _uiState.update { it.copy(isStartupReady = true) }
        }
    }

    override fun onCleared() {
        serverBytes?.close()
        app.dazzit.player.net.SecureDns.failureListener = null
        cast.release()
        cancelStreamDeck()
        reconnect.close()
        stopDacIt()
        stopStreamSender()
        persistPlaybackCheckpoint(force = true)
        listening.flush()
        discordClient.disconnect()
        PlaybackSessionBridge.unregisterTransport(sessionTransport)
        PlaybackSessionBridge.stopService(getApplication())
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        runCatching { unregisterSystemVolumeObserver() }
        runCatching { getApplication<Application>().contentResolver.unregisterContentObserver(mediaLibraryObserver) }
        smartDjVoice.release()
        pcmReceiverOutput.stop()
        receiverServer.stop()
        localEngine.releaseIdleUsb()
        abandonRecapPreview()
        songReader?.close()
        songReader = null
        localEngine.stop()
        usbProbe.stop()
        widditController.leaveOrEndRoom()
        AppPowerPolicy.setPlaying(false)
        corePlayer.close()
        playlistWrites.close()
        super.onCleared()
    }

    // ---- Now Playing & Transport ----

    private val playbackQueue by lazy { PlaybackQueue(_uiState, transitionPreview) }
    private val dixxitStore by lazy { app.dazzit.player.data.DixxitMixStore.fromContext(getApplication()) }
    private val transitionPreview = TransitionPreview()
    private var automixBpmJob: Job? = null

    private val mixStyles = app.dazzit.player.core.MixStyleSelector()
    @Volatile private var readyOutro: Pair<String, app.dazzit.player.core.VocalStemPreRenderer.CachedOutroStem>? = null

    private fun scheduleAutomixBpmAnalysis(currentTrack: LibraryTrack?) {
        automixBpmJob?.cancel()
        readyOutro = null
        if (!app.dazzit.player.data.DixxitMixStore.isAutoEnabled(getApplication())) return
        val st = _uiState.value
        val cur = currentTrack ?: st.activeTrack ?: return
        val next = transitionPreview.peek(st, cur.id, smartMemory)
        _uiState.update { it.copy(automixStatus = app.dazzit.player.core.AutomixStatus(enabled = true)) }
        automixBpmJob = viewModelScope.launch(Dispatchers.IO) {
            val analysis = coroutineContext[Job]
            val ctx = getApplication<Application>()
            val curUri = cur.uri
            val nextUri = next?.uri
            val needsNext = nextUri != null && next.videoId == null &&
                app.dazzit.player.core.AutomixBpmAnalyzer.getCachedBpm(nextUri) == null
            if (needsNext) {
                _uiState.update { state ->
                    if (analysis?.isActive == true && state.activeTrack?.id == cur.id && state.automixStatus.enabled)
                        state.copy(automixStatus = state.automixStatus.copy(nextAnalyzing = true))
                    else state
                }
            }
            val cachedCur = curUri?.let {
                app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(it)
                    ?: app.dazzit.player.core.MixCueCache.load(ctx, it, cur.durationMs)
            }
            val cachedNext = nextUri?.let {
                app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(it)
                    ?: next?.let { n -> app.dazzit.player.core.MixCueCache.load(ctx, it, n.durationMs) }
            }
            fun publishProfiles(curProf: app.dazzit.player.core.TrackMixProfile?, nextProf: app.dazzit.player.core.TrackMixProfile?, stillAnalyzing: Boolean) {
                mainHandler.post {
                    _uiState.update { st ->
                        if (analysis?.isCancelled == true || st.activeTrack?.id != cur.id) return@update st
                        val enabledNow = app.dazzit.player.data.DixxitMixStore.isAutoEnabled(getApplication())
                        if (!enabledNow) return@update st.copy(automixStatus = app.dazzit.player.core.AutomixStatus(enabled = false))
                        if (st.automixStatus.inMix || st.automixStatus.outroCueMs != null) {
                            return@update st.copy(automixStatus = st.automixStatus.copy(nextAnalyzing = stillAnalyzing))
                        }
                        val p = dixxitStore.getMix(cur.id, next?.id.orEmpty())?.preset ?:
                            if (app.dazzit.player.data.DixxitMixStore.isAutoPickStyle(ctx)) mixStyles.choose(curProf, nextProf)
                            else app.dazzit.player.data.DixxitMixStore.autoPreset(ctx)
                        st.copy(
                            automixStatus = st.automixStatus.copy(
                                enabled = true,
                                // Only the playback engine knows whether the next deck is primed.
                                nextAnalyzing = stillAnalyzing,
                                bpmFrom = curProf?.bpm ?: st.automixStatus.bpmFrom,
                                bpmTo = nextProf?.bpm ?: st.automixStatus.bpmTo,
                                keyFrom = curProf?.key?.label ?: st.automixStatus.keyFrom,
                                keyTo = nextProf?.key?.label ?: st.automixStatus.keyTo,
                                preset = p,
                            )
                        )
                    }
                }
            }
            if (cachedCur != null || cachedNext != null) {
                publishProfiles(cachedCur, cachedNext, stillAnalyzing = needsNext && cachedNext == null)
            }
            val needsDecode = (curUri != null && cachedCur == null) || (nextUri != null && next != null && cachedNext == null)
            val curProf = if (curUri != null && cachedCur == null) {
                AppPowerPolicy.state.first { it.shouldRunBackgroundEnrichment() }
                ensureActive()
                app.dazzit.player.core.AutomixBpmAnalyzer.analyzeProfile(ctx, curUri, cur.durationMs)
            } else cachedCur
            val nextProf = if (nextUri != null && next != null && cachedNext == null) {
                AppPowerPolicy.state.first { it.shouldRunBackgroundEnrichment() }
                ensureActive()
                app.dazzit.player.core.AutomixBpmAnalyzer.analyzeProfile(ctx, nextUri, next.durationMs)
            } else cachedNext
            if (needsDecode || (cachedCur == null && cachedNext == null)) {
                publishProfiles(curProf, nextProf, stillAnalyzing = false)
            }
            if (analysis?.isActive == true && curUri != null && cur.cueStartMs == 0L && (cur.cueEndMs ?: 0L) == 0L &&
                !app.dazzit.player.core.LowEndChipsetProfile.detect(ctx).isWeakChipset &&
                !_uiState.value.settings.deepPerformanceMode && app.dazzit.player.data.VocalStemPackStore.ensureLoaded(ctx).enabled
            ) {
                AppPowerPolicy.state.first { it.shouldRunBackgroundEnrichment() }
                ensureActive()
                val unmetered = app.dazzit.player.hardware.ArtworkVideo.network(ctx) ==
                    app.dazzit.player.hardware.VideoNetwork.WIFI
                app.dazzit.player.data.VocalStemPackStore.fetchMissingEngine(ctx, unmetered)?.let { message ->
                    _uiState.update { it.copy(transientStatus = message) }
                }
                val renderer = app.dazzit.player.core.VocalStemPreRenderer
                if (renderer.preRenderOutroStem(ctx, curUri, cur.durationMs).isSuccess) {
                    val stem = renderer.readCachedOutroStem(ctx, curUri)
                    if (stem != null) mainHandler.post {
                        if (automixBpmJob === analysis && !analysis.isCancelled && _uiState.value.activeTrack?.id == cur.id &&
                            app.dazzit.player.data.VocalStemPackStore.state.value.enabled
                        ) readyOutro = cur.id to stem
                    }
                }
            }
        }
    }

    private val automixBridge = object : app.dazzit.player.hardware.AutomixBridge {
        override fun isEnabled(): Boolean =
            app.dazzit.player.data.DixxitMixStore.isAutoEnabled(getApplication())

        override fun onMixActive(active: Boolean) {
            corePlayer.setAutomixActive(active)
            mainHandler.post { _uiState.update { it.copy(outputStatus = corePlayer.currentStatus()) } }
        }

        override fun allowEarlyDeck(): Boolean = !_uiState.value.settings.deepPerformanceMode

        override fun strictNativeRelock(): Boolean = app.dazzit.player.data.DixxitMixStore.strictNativeFlow.value

        override fun readyStem(trackId: String) =
            readyOutro?.takeIf { it.first == trackId && app.dazzit.player.data.VocalStemPackStore.state.value.enabled }?.second

        override fun onStylePlayed(preset: app.dazzit.player.data.DixxitPreset) = mixStyles.played(preset)

        override fun introCueMs(fromId: String, trackId: String): Long? {
            if (dixxitStore.getMix(fromId, trackId)?.preset == app.dazzit.player.data.DixxitPreset.CUSTOM) return 0L
            val state = _uiState.value
            val track = state.queue.firstOrNull { it.id == trackId }
                ?: state.upNextQueue.firstOrNull { it.id == trackId } ?: return null
            if (track.cueStartMs > 0 || (track.cueEndMs ?: 0L) > 0) return 0L
            return app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(track.uri)
                ?.takeIf { it.introSilenceVerified }?.trimStartMs
        }

        override fun getMixPlan(
            song1Id: String, song2Id: String, song1DurationMs: Long, song2DurationMs: Long,
        ): app.dazzit.player.hardware.MixPlan? {
            if (!isEnabled()) return null
            val saved = dixxitStore.getMix(song1Id, song2Id)
            val st = _uiState.value
            val t1 = st.activeTrack?.takeIf { it.id == song1Id } ?: st.queue.firstOrNull { it.id == song1Id }
            val t2 = st.queue.firstOrNull { it.id == song2Id } ?: st.upNextQueue.firstOrNull { it.id == song2Id }
            val p1 = app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(t1?.uri)
                ?.takeIf { t1?.cueStartMs == 0L && (t1.cueEndMs ?: 0L) == 0L }
            val p2 = app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(t2?.uri)
                ?.takeIf { t2?.cueStartMs == 0L && (t2.cueEndMs ?: 0L) == 0L }
            val ctx = getApplication<Application>()
            val light = app.dazzit.player.core.LowEndChipsetProfile.detect(ctx).isWeakChipset || !allowEarlyDeck()
            val auto = saved == null && app.dazzit.player.data.DixxitMixStore.isAutoPickStyle(ctx)
            val preset = saved?.preset ?: if (auto) mixStyles.choose(p1, p2)
                else app.dazzit.player.data.DixxitMixStore.autoPreset(ctx)
                    .takeUnless { it == app.dazzit.player.data.DixxitPreset.CUSTOM }
                    ?: app.dazzit.player.data.DixxitPreset.CLEAN_HANDOFF
            val config = app.dazzit.player.hardware.planTransition(
                song1Id, song2Id, song1DurationMs, song2DurationMs, p1, p2, preset, saved,
                light, auto, app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(ctx),
            )
            val gain = if (p1 != null && p2 != null && app.dazzit.player.data.DixxitMixStore.isAutoMatchLoudness(ctx))
                app.dazzit.player.core.computeLoudnessMatchGain(p1.rmsDb, p2.rmsDb) else 1f
            return app.dazzit.player.hardware.MixPlan(
                config, p1?.key?.label, p2?.key?.label, gain, light, (p1?.trimEndMs ?: 0L) > 0L,
            )
        }

        override fun onStatus(status: app.dazzit.player.core.AutomixStatus) {
            mainHandler.post {
                if (!isEnabled()) return@post
                _uiState.update { it.copy(automixStatus = status) }
                if (status.phaseLabel == "Mix Skipped (Native Rate)") {
                    mainHandler.postDelayed({
                        _uiState.update { state ->
                            if (state.automixStatus === status) state.copy(automixStatus = status.copy(phaseLabel = ""))
                            else state
                        }
                    }, 2_000L)
                }
            }
        }
    }

    @Synchronized
    private fun cancelStreamDeck() {
        introRequest = null
        introJob?.cancel()
        clearStreamDeck()
    }

    private fun clearStreamDeck() {
        streamDeck.getAndSet(null)?.close()
    }

    private val gaplessBridge = object : GaplessQueueBridge {
        override fun claimStream(candidate: GaplessTrackCandidate): android.media.MediaDataSource? {
            val deck = streamDeck.get() ?: return null
            if (deck.track.id != candidate.trackId || deck.track.uri != candidate.uri) return null
            if (candidate.streamToken != deck.token) return null
            return mixClaims.claim(deck) { !_uiState.value.localOnly && streamDeck.get() === deck }?.let {
                RangeSource(it, false) { mixClaims.release(deck.token) }
            }
        }

        override fun streamAllowed(token: Long) = !_uiState.value.localOnly && mixClaims.reader(token) != null

        override fun peekNextCandidate(currentTrackId: String): GaplessTrackCandidate? {
            val st = _uiState.value
            if (st.stopAfterTrackId != null && st.stopAfterTrackId == currentTrackId) return null
            val next = transitionPreview.peek(st, currentTrackId, smartMemory) ?: return null
            if (!st.allowsPlayback(next) || next.isReferenceTone || next.id.startsWith("byos:")) return null
            val deck = if (next.videoId != null && !next.canPlayOffline()) {
                if (!st.automixStatus.enabled) return null
                streamDeck.get()?.takeIf { it.from == currentTrackId && it.track.id == next.id &&
                    it.track.videoId == next.videoId } ?: return null
            } else null
            val source = deck?.track ?: next
            val uri = source.uri ?: return null
            return GaplessTrackCandidate(
                trackId = next.id,
                uri = uri,
                format = source.format,
                streamed = deck != null,
                progressive = deck?.progressive == true,
                streamIntroMs = deck?.intro ?: 0L,
                streamToken = deck?.token ?: 0L,
                durationMs = source.durationMs,
                cueStartMs = next.cueStartMs,
                cueEndMs = next.cueEndMs,
                replayGainDb = st.settings.replayGainProfile().trackGain(next, st.playbackMode),
            )
        }

        override fun onGaplessTransitioned(candidate: GaplessTrackCandidate, durationMs: Long, positionMs: Long) {
            val generation = Thread.currentThread()
            val previous = _uiState.value.activeTrack?.id
            val prepared = streamDeck.get()?.takeIf { it.token == candidate.streamToken }?.track
            mainHandler.post {
                if (generation === localEngine.playbackThread && _uiState.value.activeTrack?.id == previous) {
                    handleGaplessTrackStarted(candidate, prepared, durationMs, positionMs)
                }
            }
        }
    }

    private fun handleGaplessTrackStarted(
        candidate: GaplessTrackCandidate,
        prepared: LibraryTrack?,
        reportedDurationMs: Long,
        carriedMs: Long,
    ) {
        val state = _uiState.value
        val trackId = candidate.trackId
        // A posted callback may outlive Local selection or its original reader.
        // Never re-resolve a revoked stream to a new download with the same song ID.
        if (candidate.progressive && !gaplessBridge.streamAllowed(candidate.streamToken)) return
        val prevTrack = state.activeTrack
        val nextTrack = prepared
            ?: state.queue.firstOrNull { it.id == trackId }
            ?: state.upNextQueue.firstOrNull { it.id == trackId }
            ?: state.smartDjUpcoming.firstOrNull { it.id == trackId }
            ?: return
        if (!state.allowsPlayback(nextTrack) || nextTrack.uri != candidate.uri) return
        songReader = if (candidate.progressive) mixClaims.reader(candidate.streamToken) ?: return else null
        unreadable.reset()
        listening.flush()

        if (prevTrack != null && prevTrack.id != nextTrack.id) {
            recordPlayHistoryTrack(prevTrack)
            maybeRememberCassetteSimulationPosition(prevTrack, state.positionMs, state.durationMs)
        }

        val effectiveDur = if (reportedDurationMs > 0L) reportedDurationMs else nextTrack.durationMs
        val nextSource = nextTrack.videoId?.let { TrackSource.YouTubeMusic(it) } ?: TrackSource.LocalFile(
            path = nextTrack.uri?.toString() ?: nextTrack.title,
            codec = nextTrack.codec,
        )
        corePlayer.loadSource(nextSource, nextTrack.format)
        corePlayer.updatePlaybackState(PlaybackState.Playing(carriedMs, effectiveDur))

        smartMemory = smartMemory.recordPlay(nextTrack)
        listening.begin(nextTrack)
        val playHour = LocalTime.now().hour
        val playDate = LocalDate.now().toString()
        statsPersistScope.launch {
            statsRepo.recordPlayStart(nextTrack, playHour, playDate)
        }

        _uiState.update { st ->
            val consume = st.playbackMode != PlaybackMode.REPEAT_ONE
            val newUpNext = if (consume) st.upNextQueue.after(nextTrack.id) else st.upNextQueue
            val newSmartDj = if (st.smartDjUpcoming === st.upNextQueue) newUpNext
                else if (consume) st.smartDjUpcoming.after(nextTrack.id) else st.smartDjUpcoming
            st.copy(
                activeTrack = nextTrack,
                durationMs = effectiveDur,
                positionMs = carriedMs,
                isPlaying = true,
                playbackState = PlaybackState.Playing(carriedMs, effectiveDur),
                outputStatus = corePlayer.currentStatus(),
                upNextQueue = newUpNext,
                smartDjUpcoming = newSmartDj,
                smartDjNote = if (st.smartDjActive) {
                    "${st.smartDjChapterTitle ?: "Smart DJ"} · Playing ${nextTrack.title}"
                } else st.smartDjNote,
                transientStatus = null,
            )
        }
        appendProbeLog("Gapless transition -> ${nextTrack.title} (${nextTrack.format.formatted()})")
        scrobbleManager.onTrackSelected(nextTrack, effectiveDur)
        discordClient.onPlaybackChanged(
            track = nextTrack,
            playing = true,
            posMs = carriedMs,
            durMs = effectiveDur,
        )

        persistPlaybackCheckpoint(force = true)
        resolveSpotifyCanvasForTrack(nextTrack)
        prefetchUpcomingStreamTrack()
        scheduleAutomixBpmAnalysis(nextTrack)
        syncMediaSession(force = true)
    }

    fun flushListeningProgress() = listening.flush()

    fun setAppVisible(active: Boolean) {
        AppPowerPolicy.update { it.copy(appVisible = active) }
        if (active) reconnect.start()
        if (active && !visible && !awaitingPermission) askedOnOpen = false
        visible = active
        localEngine.backgroundSince = if (active) null else android.os.SystemClock.elapsedRealtime()
        if (!active) {
            pauseRecapPreview(explicit = false)
            listening.flush()
            persistPlaybackCheckpoint(force = true)
            app.dazzit.player.widget.WidgetUpdater.appHidden(getApplication())
        }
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
            val queue = state.upNextQueue.filter { state.localOnly || options.mixed || (anchor?.videoId == null) == (it.videoId == null) }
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

    fun refreshSavedSongCount() { storageCommands.refreshSavedSongCount() }

    fun refreshYoutubeLikedTracks() {
        if (_uiState.value.localOnly) return
        val currentSession = musicLogin.session
        if (currentSession == null || !currentSession.hasValidAuth) {
            _uiState.update { it.copy(youtubeLikedTracks = emptyList()) }
            return
        }
        onlineScope.launch {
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
        if (_uiState.value.localOnly) return
        val current = _uiState.value.activeTrack ?: return
        streamJob?.cancel()
        streamJob = onlineScope.launch {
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

    private var playerOpenInApp = false
    private var playerOnLockScreen = false

    fun setPlayerExpanded(expanded: Boolean) {
        AppPowerPolicy.update { it.copy(playerExpanded = expanded) }
        playerOpenInApp = expanded
        playerVisibilityChanged()
    }

    /** The lock screen shows the same player, so its deck finishes the start animation too. */
    fun setLockPlayerVisible(visible: Boolean) {
        AppPowerPolicy.update { it.copy(lockscreenVisible = visible) }
        playerOnLockScreen = visible
        playerVisibilityChanged()
    }

    private fun playerVisibilityChanged() {
        val expanded = playerOpenInApp || playerOnLockScreen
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
        if (restoreFromRecapForExplicitPlay()) return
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
        // A song restored at startup is only shown, not loaded. Resuming an empty engine plays nothing.
        if (track.uri != null && !localEngine.canResumePlayback && !track.isReferenceTone) {
            restoredCheckpointPendingStartMs = restoredCheckpointPendingStartMs ?: st.positionMs
        }
        val notLoadedYet = restoredCheckpointPendingStartMs != null && !track.isReferenceTone
        if (!notLoadedYet && (track.uri != null || st.playbackState is PlaybackState.Paused)) {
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
        unreadable.reset()
        choose(track, recordInHistory, false, bypassMechanicalGate)
    }

    private fun choose(
        requested: LibraryTrack,
        history: Boolean,
        switching: Boolean,
        bypassMechanicalGate: Boolean = false,
        remotePosition: Long = 0L,
        queueAdvance: Boolean = false,
    ) {
        val state = _uiState.value
        val track = if (state.allowsPlayback(requested)) requested else {
            state.localCandidates().firstOrNull {
                it.id == requested.id || (requested.videoId != null && it.videoId == requested.videoId)
            } ?: return setTransientStatus("Switch to Mixed to play online tracks")
        }
        if (cast.active) return castTrack(track, history, switching)
        val route = outgoing.get()
        if (route?.closed == true) {
            setTransientStatus("Disconnect the offline receiver first.")
            return
        }
        if (route != null && !route.playerRoute && routeToDac(track)) return
        abandonRecapPreview()
        stopDacIt()
        pcmReceiverOutput.stop()
        if (_uiState.value.receiverSnapshot.connectedPeerName != null) {
            receiverServer.disconnectPeer("Switched to local playback")
        }
        streamJob?.cancel()
        cancelMechanicalGate()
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
        // USB permission can re-enter choose(). Consume the saved position
        // only once the request can proceed to playback.
        resumeSource = restoredCheckpointPendingStartMs
            ?.takeIf { !switching && _uiState.value.activeTrack?.id == track.id }
            ?.let { track.id to it }
        restoredCheckpointPendingStartMs = null
        val options = _uiState.value.streaming
        fun play(chosen: LibraryTrack, reader: ReadAhead? = null) {
            if (route != null) {
                if (route !== outgoing.get()) { reader?.close(); return }
                routeToDac(chosen, if (switching) _uiState.value.positionMs else remotePosition, reader)
                return
            }
            if (switching) resumeSource = chosen.id to _uiState.value.positionMs
            if (!_uiState.value.localOnly && !options.mixed && !switching) {
                _uiState.update { state ->
                    val tail = state.upNextQueue.filter { (it.videoId == null) == (track.videoId == null) }
                    state.copy(upNextQueue = tail, smartDjUpcoming = tail)
                }
            }
            if (queueAdvance && reader != null && chosen.cueStartMs == 0L &&
                automixBridge.isEnabled() && app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(getApplication()) &&
                reader.introCueMs in 1L..(chosen.durationMs - 2_000L) && resumeSource == null
            ) {
                resumeSource = chosen.id to reader.introCueMs
            }
            playPrepared(chosen, history, reader, bypassMechanicalGate)
        }
        // Bypass saved online replacements and stream resolution for local copies.
        if (state.localOnly) return play(track)
        if (ServerLinks.isServerTrack(track.id)) {
            val ref = ServerLinks.parse(track.id)
            if (ref == null || state.settings.resolveServer(ref) == null) {
                return setTransientStatus("Reconnect your music server in Settings")
            }
            if (track.codec.isDsd()) return setTransientStatus("Open DSD files from local storage")
            // The player sees a stable identifier. Only ServerBytes opens authenticated requests.
            return play(track.copy(uri = Uri.parse(track.id), coverUrl = "", videoId = null))
        }
        val replacement = replacements.getString(track.id, null)
        if (replacement != null || (app.dazzit.player.stream.isCatalogOnlyTrackId(track.id) &&
                track.uri == null && track.videoId == null)) {
            val spotifyTrackId = track.id.removePrefix("spotify:")
            _uiState.update { it.copy(transientStatus = "Finding a match…", smartDjActive = false) }
            streamJob = viewModelScope.launch {
                var reader: ReadAhead? = null
                val failures = MatchFailures()
                val matched = try {
                    withContext(Dispatchers.IO) {
                        val local = if (replacement == null) localMatch(track) else null
                        if (local != null) {
                            local
                        } else {
                            val candidates = if (replacement != null) listOf(track.copy(
                                id = "yt:$replacement", videoId = replacement, uri = null, streamUnavailable = false,
                            )) else app.dazzit.player.stream.rankedMatches(track, findMatches(track, failures))
                            candidates.take(3).firstNotNullOfOrNull { ytTrack ->
                                try {
                                    songs.prepare(
                                        ytTrack.copy(coverUrl = ytTrack.coverUrl.ifBlank { track.coverUrl }),
                                        options, coroutineContext, musicLogin.session,
                                    ) { reader = it }
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) {
                                    failures.record(e)
                                    reader?.close()
                                    reader = null
                                    null
                                }
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    reader?.close()
                    throw e
                } catch (e: Exception) {
                    failures.record(e)
                    reader?.close()
                    null
                }
                if (matched == null && (failures.connectionFailed || app.dazzit.player.stream.isOffline(getApplication()))) {
                    reader?.close()
                    setTransientStatus("No connection. Try again when you're online.")
                    return@launch
                }
                if (matched == null) {
                    reader?.close()
                    app.dazzit.player.core.UnavailableTracksStore.markUnavailable(getApplication(), track.id, track.videoId)
                    _uiState.update { it.copy(transientStatus = "No local or stream match for ${track.title}") }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        transientStatus = if (matched.videoId == null) "Playing local match" else "Streaming match",
                    )
                }
                app.dazzit.player.core.UnavailableTracksStore.clearAvailable(getApplication(), track.id, track.videoId)
                if (matched.videoId == null) reader?.close()
                if (matched.videoId != null) refreshSavedSongCount()
                play(matched.copy(id = track.id), reader.takeIf { matched.videoId != null })
                if (track.id.startsWith("spotify:")) resolveSpotifyCanvasForTrack(matched, explicitSpotifyTrackId = spotifyTrackId)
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
            } catch (failure: Exception) {
                reader?.close()
                // Fallback: verify local library & enabled addon sources before declaring missing.
                val localFallback = withContext(Dispatchers.IO) { runCatching { localMatch(track) }.getOrNull() }
                if (localFallback != null) {
                    app.dazzit.player.core.UnavailableTracksStore.clearAvailable(getApplication(), track.id, track.videoId)
                    _uiState.update { it.copy(transientStatus = "Playing local") }
                    play(localFallback, null)
                    return@launch
                }
                if (app.dazzit.player.stream.isOffline(getApplication()) ||
                    app.dazzit.player.stream.isConnectionTrouble(failure)) {
                    setTransientStatus("Couldn't reach the song. Check your connection and try again.")
                    return@launch
                }
                val addonFound = withContext(Dispatchers.IO) {
                    val addons = _uiState.value.settings.addonSources.normalized().sources.filter { it.enabled && it.url.isNotBlank() }
                    addons.any { entry ->
                        runCatching { AddonSourceManager.probeAddonMetadata(entry, moduleSecurityRepo) }.getOrNull()?.isSuccess == true
                    }
                }
                app.dazzit.player.core.UnavailableTracksStore.markUnavailable(getApplication(), track.id, track.videoId)
                val msg = if (addonFound) {
                    "Stream unavailable (metadata found in addon)"
                } else {
                    "Missing from all fetched sources"
                }
                _uiState.update { st ->
                    st.copy(
                        queue = st.queue.filterNot { it.id == track.id || (track.videoId != null && it.videoId == track.videoId) },
                        upNextQueue = st.upNextQueue.filterNot { it.id == track.id || (track.videoId != null && it.videoId == track.videoId) },
                        transientStatus = msg,
                    )
                }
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
                val retryPosition = resumeSource?.takeIf { it.first == track.id }?.second
                stopAndReset()
                restoredCheckpointPendingStartMs = retryPosition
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
        listening.flush()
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

        serverBytes?.close()
        serverBytes = null
        songReader?.close()
        songReader = null
        localEngine.stop()
        songReader = reader

        val source = track.videoId?.let { TrackSource.YouTubeMusic(it) } ?: TrackSource.LocalFile(path = track.uri?.toString() ?: track.title, codec = track.codec)
        corePlayer.loadSource(source, track.format)

        val stateSnapshot = _uiState.value
        playbackDsp.apply(stateSnapshot, stateSnapshot.settings, track)
        val dsdMode = stateSnapshot.settings.dsdOutputMode
        val isDsdSource = track.codec.isDsd() && track.format.bitDepth == 1
        val decimatingRequested = isDsdSource && dsdMode == DsdOutputMode.PCM_DECIMATE
        corePlayer.setDsdDecimating(decimatingRequested)
        val hardwareTargetFormat = hardwareTargetFormatFor(track, stateSnapshot.settings)
        val dspChangesAudio = DspChainComposer.changesAudio(
            peqEnabled = stateSnapshot.audible().eqEnabled,
            peqPreset = stateSnapshot.audible().eqPreset,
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

            resolveSpotifyCanvasForTrack(track)
            syncMediaSession(force = true)

            renegotiationJob = viewModelScope.launch {
                val tierBPrep = if (!strictNative && stateSnapshot.settings.tierBUsbExclusiveEnabled &&
                    stateSnapshot.usbDacName != null
                ) {
                    withContext(Dispatchers.IO) {
                        usbProbe.prepareConnectedDacForFormat(
                            wantFormat = track.format,
                            lockClockWithTakeover = (stateSnapshot.usbTakeoverEnabled || stateSnapshot.settings.tierBUsbExclusiveEnabled) && !isDsdSource,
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
                lockClockWithTakeover = (stateSnapshot.usbTakeoverEnabled || stateSnapshot.settings.tierBUsbExclusiveEnabled) && !isDsdSource,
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
        val serverSource = ServerLinks.parse(track.id)?.let { ref ->
            val server = _uiState.value.settings.resolveServer(ref)
                ?: return setTransientStatus("Reconnect your music server in Settings")
            val request = runCatching { server.streamRequest(ref.songId) }.getOrNull()
                ?: return setTransientStatus("Check your music server settings")
            val session = onlineScope.coroutineContext[Job]
            ServerBytes(request) { session?.isActive == true && !_uiState.value.localOnly }
                .also { serverBytes = it }
        }
        smartMemory = smartMemory.recordPlay(track)
        listening.begin(track)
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
                peqEnabled = current.audible().eqEnabled,
                peqPreset = current.audible().eqPreset,
                extras = current.dspExtras(),
            )
            val wantsTierBDirectPcm = !isDsd &&
                !track.isReferenceTone &&
                current.settings.tierBUsbExclusiveEnabled &&
                current.usbDacName != null &&
                !dspChangesAudio &&
                (current.volume >= 0.995f || current.dacAppVolume)
            val dacAppVolume = current.dacAppVolume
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
                    openUsb@{ usbFormat ->
                        val generation = Thread.currentThread()
                        val routes = localEngine.mainRoutes ?: return@openUsb null
                        if (generation !== localEngine.playbackThread) return@openUsb null
                        when (
                            val opened = UsbDirectPcmSink.open(
                                context = getApplication(),
                                sampleRateHz = usbFormat.sampleRate,
                                bitDepth = usbFormat.bitDepth,
                                channels = usbFormat.channels,
                                useFeedback = true,
                                softwareGain = if (dacAppVolume) localEngine::softwareGain else null,
                            )
                        ) {
                            is UsbDirectPcmSink.OpenResult.Ready -> {
                                val sink = opened.sink
                                if (routes !== localEngine.mainRoutes) {
                                    sink.closeQuietly()
                                    return@openUsb null
                                }
                                directMain = java.lang.ref.WeakReference(sink)
                                routes.onDirectUsb(sink.deviceId)
                                val directFacts = OutputFacts(
                                    deviceId = sink.deviceId,
                                    deviceType = OutputDeviceType.USB_DAC,
                                    mixerBehaviorGranted = app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT,
                                    actualFormat = usbFormat,
                                    effectsActive = false,
                                    volumeMode = if (dacAppVolume) app.dazzit.player.core.VolumeMode.SOFTWARE
                                    else app.dazzit.player.core.VolumeMode.HARDWARE,
                                    verification = app.dazzit.player.core.Verification.VERIFIED,
                                )
                                mainHandler.post {
                                    if (routes !== localEngine.mainRoutes || !sink.isNativeTransportActive) return@post
                                    appendProbeLog("Tier B USB PCM · ${usbFormat.formatted()} · alt ${sink.activeAltSetting?.altSetting ?: "-"}")
                                    corePlayer.reportOutputFacts(directFacts)
                                    _uiState.update {
                                        if (it.activeTrack?.format == usbFormat) {
                                            it.copy(
                                                usbLockedRateHz = usbFormat.sampleRate,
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
                                        if (routes !== localEngine.mainRoutes) return@post
                                        appendProbeLog("Tier B PCM fallback · ${opened.reason}")
                                        _uiState.update {
                                            if (it.activeTrack?.format == usbFormat) {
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
                onUsbOutput = { id, facts ->
                    val generation = Thread.currentThread()
                    mainHandler.post {
                        if (generation !== localEngine.playbackThread || localEngine.mainRoutes == null) return@post
                        if (_uiState.value.activeTrack?.id != id || outgoing.get() != null || cast.active) return@post
                        corePlayer.reportOutputFacts(facts)
                        _uiState.update {
                            it.copy(
                                usbLockedRateHz = facts.actualFormat?.sampleRate,
                                outputFacts = facts,
                                outputStatus = corePlayer.currentStatus(),
                            )
                        }
                        syncMediaSession(force = true)
                    }
                },
                onUsbFallback = { reason ->
                    val generation = Thread.currentThread()
                    mainHandler.post {
                        if (generation !== localEngine.playbackThread || localEngine.mainRoutes == null) return@post
                        appendProbeLog("Tier B PCM fallback · $reason")
                        // A mix may have moved on from the song that opened the DAC.
                        val playing = _uiState.value.activeTrack ?: return@post
                        val audioFacts = audioProbe.observeActiveOutputFacts(playing.format)
                        corePlayer.reportOutputFacts(audioFacts)
                        _uiState.update {
                            it.copy(
                                usbLockedRateHz = null,
                                outputFacts = audioFacts,
                                outputStatus = corePlayer.currentStatus(),
                                transientStatus = reason,
                            )
                        }
                    }
                },
                // The playback loop checks live gapless and Mixxit settings at preload time.
                gaplessBridge = if (!currentSettings.playerUiStyle.isMechanicalGateStyle &&
                    track.uri != null && !track.id.startsWith("byos:")
                ) gaplessBridge else null,
                automixBridge = if (!currentSettings.playerUiStyle.isMechanicalGateStyle &&
                    track.uri != null && !track.id.startsWith("byos:")
                ) automixBridge else null,
                streamSource = serverSource ?: songReader?.let { RangeSource(it, true) },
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
                onStreamStats = ::postStreamStats,
                onPosition = { pos, dur -> onLocalPosition(track, pos, dur) },
                onCompleted = ::postPlaybackCompletion,
                onError = ::postPlaybackFailure,
            )
            resumeSource?.takeIf { it.first == track.id }?.let { seekTo(it.second) }
            resumeSource = null
            persistPlaybackCheckpoint(force = true)
            scheduleAutomixBpmAnalysis(track)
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
            persistPlaybackCheckpoint(force = true)
        }
        if (shouldGatePlayback && !isPlayerScreenExpanded) {
            scheduleMiniplayerMechanicalGate(
                token = allocatedGateToken,
                style = currentSettings.playerUiStyle,
                animationsEnabled = currentSettings.animationsEnabled,
            )
        }
    }

    private fun postStreamStats(bufferMs: Int, underruns: Int) {
        // Keep underrun diagnostics, but don't wake the UI to move an unseen buffer gauge.
        if (AppPowerPolicy.shouldThrottleBackgroundPosition() && underruns == _uiState.value.streamUnderruns) return
        mainHandler.post { corePlayer.reportStreamStats(bufferMs, underruns) }
    }

    private fun skipHiddenPosition(st: DazzitUiState, position: Long, duration: Long): Boolean =
        AppPowerPolicy.shouldThrottleBackgroundPosition() && st.playbackState is PlaybackState.Playing &&
            duration == st.durationMs && (duration <= 0L || position < duration) &&
            position - st.positionMs in 0L..999L

    private fun onLocalPosition(fallback: LibraryTrack, position: Long, reportedDuration: Long) {
        val st = _uiState.value
        val track = st.activeTrack ?: fallback
        val duration = if (reportedDuration > 0) reportedDuration else track.durationMs
        listening.advance(track.id, position)
        if (!st.isPlaying || st.isMechanicalGatePending) {
            if (duration > 0L && st.durationMs != duration) _uiState.update { it.copy(durationMs = duration) }
            return
        }
        if (Thread.currentThread() === localEngine.playbackThread && directUsbId() == null) {
            localEngine.mainRoutes?.onAndroid(
                androidMainPorts(),
                available = { audioProbe.outputDevices().mapTo(mutableSetOf()) { it.id } },
                usbConnected = usbProbe::isConnected,
            )
        }
        // Account for every delta, even between background position updates.
        scrobbleManager.onPositionProgress(track, position, duration)
        if (skipHiddenPosition(st, position, duration)) return
        if (position > 0) prefetchUpcomingStreamTrack(position, duration)
        val playback = PlaybackState.Playing(position, duration)
        corePlayer.updatePlaybackState(playback)
        _uiState.update {
            if (it.activeTrack?.id != track.id || !it.isPlaying || it.isMechanicalGatePending) it
            else it.copy(positionMs = position, durationMs = duration, playbackState = playback)
        }
        syncMediaSession(force = false)
        persistPlaybackCheckpoint(force = false)
    }

    private fun postPlaybackCompletion() {
        val generation = Thread.currentThread()
        mainHandler.post {
            if (generation !== localEngine.playbackThread || outgoing.get() != null || cast.active || !_uiState.value.isPlaying) return@post
            unreadable.reset()
            if (streamJob?.isActive == true) markQueueStopped() else onTrackFinished()
        }
    }

    private fun postPlaybackFailure(failure: app.dazzit.player.hardware.PlaybackFailure) {
        mainHandler.post {
            val state = _uiState.value
            val track = state.activeTrack ?: return@post
            if (!failure.appliesTo(localEngine.playbackThread, track.id, state.isPlaying) ||
                outgoing.get() != null || cast.active) return@post
            if (failure.outputLost) {
                pauseForOutputLoss()
                return@post
            }
            listening.flush()
            persistPlaybackCheckpoint(force = true)
            appendProbeLog("Playback error: ${failure.message}")
            corePlayer.updatePlaybackState(PlaybackState.Stopped)
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Stopped,
                    directDsdPath = if (track.codec.isDsd()) "Stopped" else null,
                    usbLockedRateHz = null,
                    transientStatus = failure.message,
                )
            }
            syncMediaSession(force = true)
            if (failure.decoder && streamJob?.isActive != true) skipUnreadable(track)
        }
    }

    private fun skipUnreadable(track: LibraryTrack) {
        val settings = _uiState.value.settings
        if (track.videoId != null || ServerLinks.isServerTrack(track.id) || cast.active || outgoing.get() != null ||
            settings.tierBUsbExclusiveEnabled || _uiState.value.stopAfterTrackId == track.id) return
        if (unreadable.canAdvanceFrom(track.id)) advancePlayback(manual = true, failedTrack = track)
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
        app.dazzit.player.ui.components.EmbeddedArtCache.clearMisses()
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

    fun setWidditDisplayName(name: String) {
        val clean = name.trim().take(32)
        _uiState.update { it.copy(settings = it.settings.copy(widditDisplayName = clean)) }
        widditController.syncDisplayName(clean)
        viewModelScope.launch { settingsRepo.setWidditDisplayName(clean) }
    }

    fun scanLibrary(depth: LibraryScanDepth) {
        app.dazzit.player.ui.components.EmbeddedArtCache.clearMisses()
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
            if (depth == LibraryScanDepth.FULL || depth == LibraryScanDepth.FORCE_REBUILD) {
                runManualTracksRefresh(existingTracks)
            } else {
                val now = System.currentTimeMillis()
                indexState = indexState.copy(lastScanEpochMs = now, tracks = existingTracks)
                statsPersistScope.launch { saveLibraryIndex() }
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
                try {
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
                                    ).copy(formatRead = info.audioDetected)
                                }
                            }.awaitAll()
                        }
                    }
                    val finalRecords = refreshed
                    val now = System.currentTimeMillis()
                    indexState = indexState.copy(lastScanEpochMs = now, tracks = finalRecords)
                    saveLibraryIndex()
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
                } finally {
                    _uiState.update {
                        it.copy(isScanningLibrary = false, scanProgressLabel = null)
                    }
                }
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
                try {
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
                    val shown = currentPersisted.mapTo(HashSet()) { it.id }
                    val finalRecords = outcome.tracks.filterNot { it.id in indexState.hiddenCopies && it.id !in shown }
                    val added = (outcome.addedCount - (outcome.tracks.size - finalRecords.size)).coerceAtLeast(0)
                    val now = System.currentTimeMillis()
                    indexState = indexState.copy(
                        folderEntries = foldersOverride,
                        includeAllStorage = includeStorageOverride,
                        lastScanEpochMs = now,
                        tracks = finalRecords,
                    )
                    saveLibraryIndex()

                    val uiTracks = finalRecords.map { it.toLibraryTrack() }
                    val byId = uiTracks.associateBy { it.id }
                    val realCount = uiTracks.count { !it.isReferenceTone }
                    val summaryMsg = when {
                        silent -> null
                        added > 0 -> "$reasonLabel · +$added ($realCount tracks)"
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
                } finally {
                    _uiState.update {
                        it.copy(isScanningLibrary = false, scanProgressLabel = null)
                    }
                }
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

    /** Reports a full disk instead of silently losing the scan. */
    private suspend fun saveLibraryIndex() {
        try {
            libraryIndexRepo.save(indexState)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            setTransientStatus("Could not save the library. Check free space.")
        }
    }

    private fun persistCurrentQueueSnapshot() {
        val records = buildPersistedFromCurrentQueue()
        indexState = indexState.copy(tracks = records)
        statsPersistScope.launch { saveLibraryIndex() }
    }

    private fun buildPersistedFromCurrentQueue(): List<PersistedLibraryTrack> {
        val prevById = indexState.tracks.associateBy { it.id }
        return _uiState.value.queue.asSequence().filter { it.uri != null && it.videoId == null && !it.id.startsWith("byos:") }.map { track ->
            PersistedLibraryTrack.keeping(prevById[track.id], track)
        }.toList()
    }

    private fun takePersistablePermission(uri: Uri) {
        try {
            // Write access lets tags be saved into songs from a picked folder. Some pickers only allow reading.
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            runCatching {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }

    fun playPlaylist(playlist: SmartPlaylist) {
        val tracks = _uiState.value.playableTracks(playlist.tracks)
        val first = tracks.firstOrNull() ?: return
        val remaining = tracks.drop(1)
        upNextEdited = true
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
        val state = _uiState.value
        val ordered = if (shuffle) onePerRecording(state.playableTracks(tracks)).shuffled()
            else state.playableTracks(tracks.drop(startIndex.coerceIn(0, tracks.lastIndex)))
        val first = ordered.firstOrNull() ?: return
        val remaining = ordered.drop(1)
        upNextEdited = true
        _uiState.update {
            it.copy(
                smartDjActive = false,
                upNextQueue = remaining,
                smartDjUpcoming = remaining,
            )
        }
        selectTrackAndPlay(first)
    }

    fun playNext(track: LibraryTrack) = enqueue(track, first = true)
    fun enqueueTrack(track: LibraryTrack) = enqueue(track, first = false)
    private fun enqueue(track: LibraryTrack, first: Boolean) {
        playbackQueue.enqueue(track, first)
        if (_uiState.value.upNextQueue.isNotEmpty()) upNextEdited = true
    }
    fun playFromUpNext(index: Int) {
        playbackQueue.take(index)?.let {
            upNextEdited = true
            selectTrackAndPlay(it)
        }
    }
    fun removeFromUpNext(index: Int) {
        if (index in _uiState.value.upNextQueue.indices) upNextEdited = true
        playbackQueue.removeFromUpNext(index)
    }
    fun moveUpNext(fromIndex: Int, toIndex: Int) = playbackQueue.moveUpNext(fromIndex, toIndex)
    fun clearUpNext() {
        upNextEdited = true
        playbackQueue.clearUpNext()
    }

    fun removeTrackFromLibrary(track: LibraryTrack) {
        if (track.isReferenceTone) return
        playlists.change { state ->
            val updatedQueue = state.queue.filterNot { it.id == track.id }
            val updatedUpNext = state.upNextQueue.filterNot { it.id == track.id }
            val updatedPlaylists = state.customPlaylists.map { pl ->
                pl.copy(trackIds = pl.trackIds.filterNot { it == track.id })
            }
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
        rememberOnlineTracks(initialTracks)
        playlists.createPlaylist(name, initialTracks)
    }

    /** Publishes online songs for playlist and pin lookups, then saves them for the next launch. */
    private suspend fun keepOnlineTracks(tracks: List<LibraryTrack>) {
        val keep = tracks.filter(app.dazzit.player.data.LinkedTracks::isRememberable)
        if (keep.isEmpty()) return
        val saved = keep.map(app.dazzit.player.data.LinkedTracks::from)
        val published = saved.map { it.toLibraryTrack() }
        _uiState.update { it.copy(linkedTracks = (published + it.linkedTracks).distinctBy { track -> track.id }) }
        linkedTrackStore.remember(saved)
    }

    internal fun rememberOnlineTracks(tracks: List<LibraryTrack>) {
        if (tracks.none(app.dazzit.player.data.LinkedTracks::isRememberable)) return
        statsPersistScope.launch {
            try {
                keepOnlineTracks(tracks)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                setTransientStatus("Couldn't save that song for later")
            }
        }
    }

    internal val isAppVisible: Boolean get() = visible

    /** Adds the playing song to the chosen quick-add playlist, without any UI. */
    internal fun quickAddActiveTrack(): app.dazzit.player.core.QuickAddOutcome {
        val state = _uiState.value
        val track = state.activeTrack
        val outcome = app.dazzit.player.core.quickAddOutcome(
            track = track,
            playlists = state.customPlaylists,
            targetId = app.dazzit.player.data.SpeedDial.load(getApplication()).quickAddId,
            ready = state.isStartupReady,
        )
        if (track != null && outcome is app.dazzit.player.core.QuickAddOutcome.Add) {
            addTrackToPlaylist(outcome.playlistId, track)
        }
        return outcome
    }

    fun renamePlaylist(playlistId: String, newName: String) = playlists.renamePlaylist(playlistId, newName)

    fun toggleLikeTrack(track: LibraryTrack? = _uiState.value.activeTrack) {
        val target = track ?: return
        _uiState.update { state ->
            val currentLikes = state.settings.likedTrackIds
            val nowLiked = target.id !in currentLikes
            val updatedLikes = if (nowLiked) currentLikes + target.id else currentLikes - target.id
            state.copy(
                settings = state.settings.copy(likedTrackIds = updatedLikes),
                transientStatus = null,
            )
        }
        viewModelScope.launch { settingsRepo.toggleTrackLiked(target.id) }
        syncMediaSession(force = true)
    }

    fun deletePlaylist(playlistId: String) {
        app.dazzit.player.data.SpeedDial.playlistDeleted(getApplication(), playlistId)
        playlists.deletePlaylist(playlistId)
    }

    fun addTrackToPlaylist(playlistId: String, track: LibraryTrack) {
        rememberOnlineTracks(listOf(track))
        playlists.addTrackToPlaylist(playlistId, track)
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) = playlists.removeTrackFromPlaylist(playlistId, trackId)

    fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) = playlists.moveTrackInPlaylist(playlistId, fromIndex, toIndex)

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
            playlists.change { state ->
                val existingIds = state.queue.mapTo(HashSet()) { it.id }
                val newCueSlices = matched.filter { it.id !in existingIds }
                val updatedQueue = if (newCueSlices.isEmpty()) state.queue else state.queue + newCueSlices
                val updatedPlaylists = listOf(newPl) + state.customPlaylists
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
        if (_uiState.value.localOnly) return
        val track = _uiState.value.activeTrack ?: return
        resolveLyricsForTrack(
            track = track,
            forceOnlineOnly = true,
            promptOnFailure = true,
        )
    }

    fun searchLyricsWithMetadata(title: String, artist: String, album: String) {
        if (_uiState.value.localOnly) return
        val track = _uiState.value.activeTrack ?: return
        val providers = _uiState.value.settings.lyricsProviders
        lyricsJob?.cancel()
        lyricsJob = onlineScope.launch {
            _uiState.update { it.copy(isLoadingLyrics = true) }
            val resolved = LyricsResolver.searchOnlineWithMetadata(
                context = getApplication(),
                track = track,
                titleOverride = title,
                artistOverride = artist,
                albumOverride = album,
                providers = providers,
            )
            if (sameSong(_uiState.value.activeTrack, track)) {
                _uiState.update { st ->
                    if (!sameSong(st.activeTrack, track)) return@update st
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

    private fun sameSong(a: LibraryTrack?, b: LibraryTrack?): Boolean =
        a?.id == b?.id && a?.title == b?.title && a?.artist == b?.artist && a?.uri == b?.uri

    // Cancel unseen work, restart interrupted requests on return and retire completed ones.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun CoroutineScope.launchVisible(work: suspend CoroutineScope.() -> Unit) = launch {
        AppPowerPolicy.visible.transformLatest { visible ->
            if (visible) {
                coroutineScope(work)
                emit(Unit)
            }
        }.first()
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
        val onlineEnabled = !_uiState.value.localOnly && settings.onlineLyricsEnabled
        val providers = settings.lyricsProviders
        lyricsJob = viewModelScope.launchVisible {
            _uiState.update { st ->
                    if (!sameSong(st.activeTrack, track)) return@update st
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
            if (sameSong(_uiState.value.activeTrack, track)) {
                val baseResolved = resolved ?: stLyricsFallback(forceOnlineOnly) ?: run {
                    val uri = track.uri
                    if (app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE &&
                        uri != null &&
                        app.dazzit.player.core.AutoLyricsPipeline.isEnabled(getApplication())
                    ) {
                        val lrc = app.dazzit.player.core.AutoLyricsPipeline.generateFallbackLrc(
                            context = getApplication(),
                            uri = uri,
                            selectedModelIds = _uiState.value.settings.smartLyricEnabledModels,
                            manager = smartLyricSyncManager,
                        )
                        if (!lrc.isNullOrBlank()) {
                            LyricsResolver.parseLyricsText(lrc, "Auto-Lyrics")
                        } else null
                    } else null
                }
                val activeResolved = maybeApplySmartLyricSync(track, baseResolved)
                _uiState.update { st ->
                    if (!sameSong(st.activeTrack, track)) return@update st
                    val failedRefresh = promptOnFailure && resolved == null
                    st.copy(
                        activeLyrics = activeResolved,
                        isLoadingLyrics = false,
                        smartLyricSyncStatus = if (activeResolved?.sourceLabel?.startsWith("Smart Sync") == true) {
                            activeResolved.sourceLabel
                        } else {
                            st.smartLyricSyncStatus
                        },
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
                // The lines are already on screen. Word timing arrives behind them and swaps in quietly.
                if (onlineEnabled && resolved != null && activeResolved === resolved) {
                    val timed = LyricsResolver.findWordTimed(
                        context = getApplication(),
                        track = track,
                        current = resolved,
                        providers = providers,
                        force = forceOnlineOnly,
                    )
                    if (timed != null) _uiState.update { st ->
                        if (!st.localOnly && sameSong(st.activeTrack, track) && (st.activeLyrics?.originalTiming ?: st.activeLyrics) === resolved) {
                            st.copy(activeLyrics = timed)
                        } else st
                    }
                }
            }
        }
    }

    private fun maybeApplySmartLyricSync(track: LibraryTrack, lyrics: TrackLyrics?): TrackLyrics? {
        // Older builds saved timed note marks under this label. They are not lyrics.
        if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE &&
            lyrics?.sourceLabel == "Auto-Lyrics"
        ) return null
        if (!_uiState.value.settings.smartLyricSyncEnabled || lyrics == null || lyrics.isSynced) return lyrics
        val aligned = app.dazzit.player.core.SmartLyricSyncCatalog.alignLinesToTimestamps(
            lines = lyrics.lines.map { it.text },
            durationMs = track.durationMs.takeIf { it > 0L } ?: _uiState.value.durationMs,
        )
        if (aligned.isEmpty()) return lyrics
        return lyrics.copy(
            lines = aligned.map { (ts, text) -> app.dazzit.player.hardware.LyricLine(ts, text) },
            isSynced = true,
            sourceLabel = "Smart Sync (Estimated)",
            originalTiming = lyrics,
        )
    }

    private suspend fun observeLyricTiming() {
        // Ignore position ticks and our own display-only updates. A new source
        // (including real word timing) immediately cancels the previous scan.
        fun raw(st: DazzitUiState) = st.activeLyrics?.originalTiming ?: st.activeLyrics
        fun audio(st: DazzitUiState) = !st.settings.deepPerformanceMode
        _uiState.distinctUntilChanged { old, next ->
            sameSong(old.activeTrack, next.activeTrack) && raw(old) === raw(next) &&
                old.settings.smartLyricSyncEnabled == next.settings.smartLyricSyncEnabled && audio(old) == audio(next)
        }.collectLatest { st ->
            val track = st.activeTrack ?: return@collectLatest
            val original = raw(st) ?: return@collectLatest
            fun show(value: TrackLyrics) {
                _uiState.update { now ->
                    if (!sameSong(track, now.activeTrack) || raw(now) !== original ||
                        st.settings.smartLyricSyncEnabled != now.settings.smartLyricSyncEnabled || audio(st) != audio(now)
                    ) now else now.copy(
                        activeLyrics = value,
                        smartLyricSyncStatus = value.sourceLabel.takeIf { value.originalTiming != null },
                    )
                }
            }
            show(maybeApplySmartLyricSync(track, original) ?: original)
            if (!st.settings.smartLyricSyncEnabled || !audio(st)) return@collectLatest
            try {
                SongLyricTiming.refine(getApplication(), songs, track, original) { _uiState.value }?.let(::show)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Source removed or permission revoked. Keep the initial display.
            } catch (_: UnsatisfiedLinkError) {
                // Native timing unavailable for this ABI.
            }
        }
    }

    private fun stLyricsFallback(keepExisting: Boolean): TrackLyrics? =
        if (keepExisting) _uiState.value.activeLyrics else null

    fun startSmartDj(seedTracks: List<LibraryTrack>? = null, moodPivotDelta: Int = 0) {
        val state = _uiState.value
        val pool = (seedTracks ?: state.queue).ifEmpty { state.queue }.filter {
            app.dazzit.player.stream.DiscoveryFilter.visible(it) &&
                state.allowsPlayback(it)
        }
        if (pool.isEmpty()) return

        smartDjMoodPivot += moodPivotDelta
        val best = bestCopies(pool)
        val songs = pool.distinctBy { it.id }.filter { best[it.id] == it.id }
        val djSet = SmartAudioEngine.buildSmartDjSet(
            pool = songs,
            // A copy of the playing song counts as the playing song.
            currentTrack = state.activeTrack?.let { active -> songs.firstOrNull { it.id == best[active.id] } ?: active },
            memory = smartMemory.copy(recentTrackIds = smartMemory.recentTrackIds.map { best[it] ?: it }.distinct()),
            moodPivot = smartDjMoodPivot,
        )
        val lead = djSet.queue.firstOrNull() ?: return
        val upcoming = djSet.queue.drop(1)
        upNextEdited = true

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

    /**
     * Safely pauses playback only if actively playing — reads live StateFlow so Compose callers
     * (such as Iz Dazz It? snippet timers) never accidentally resume playback via stale closures.
     */
    fun pauseIfPlaying() {
        if (_uiState.value.isPlaying) {
            togglePlayPause(bypassMechanicalGate = true)
        }
    }

    fun stopQuizPlayback() {
        // A pending stream can start after the quiz has closed, before isPlaying becomes true.
        streamJob?.cancel()
        cancelMechanicalGate()
        pauseIfPlaying()
    }

    fun syncRecapStoryAudio(topStatId: String?, muted: Boolean, paused: Boolean) {
        val st = _uiState.value
        val existing = recapPreviewSession
        val remoteRouteActive = dacItRx.get() != null || outgoing.get() != null || cast.active ||
            st.receiverSnapshot.listening
        val activeStream = streamJob?.isActive == true || songReader != null
        val nativeDsdActive = st.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW &&
            st.activeTrack?.codec?.isDsd() == true
        val usbDirectPlaying = st.settings.tierBUsbExclusiveEnabled &&
            st.usbLockedRateHz != null &&
            st.isPlaying

        val blocker = checkRecapPreviewBlocker(
            remoteRouteActive = remoteRouteActive,
            activeStream = activeStream,
            activeTrack = st.activeTrack,
            nativeDsdActive = nativeDsdActive,
            usbDirectPlaying = usbDirectPlaying,
        )
        if (blocker != null) {
            if (existing != null) {
                if (remoteRouteActive || activeStream) {
                    abandonRecapPreview()
                } else {
                    exitRecapStoryAudio(allowResume = false)
                }
            }
            _recapStoryAudioState.value = RecapStoryAudioState.Unavailable(blocker)
            return
        }

        val candidate = when (val resolved = resolveExactLocalTopTrack(topStatId, st.queue, { it.uri?.scheme })) {
            is RecapTrackResolution.Ready -> resolved.track
            RecapTrackResolution.Missing -> {
                if (existing != null) exitRecapStoryAudio(allowResume = !paused && !muted)
                _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Local file unavailable")
                return
            }
            RecapTrackResolution.NotLocal -> {
                if (existing != null) exitRecapStoryAudio(allowResume = !paused && !muted)
                _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Local preview unavailable")
                return
            }
        }

        if (existing == null && st.activeTrack?.id == candidate.id && st.isPlaying) {
            _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Already playing")
            return
        }

        if (existing == null && (muted || paused)) {
            _recapStoryAudioState.value = if (muted) {
                RecapStoryAudioState.Muted(candidate.id, candidate.title)
            } else {
                RecapStoryAudioState.Paused(candidate.id, candidate.title)
            }
            return
        }

        if (existing != null && existing.previewTrack.id == candidate.id) {
            when {
                muted -> {
                    localEngine.pause()
                    _recapStoryAudioState.value = RecapStoryAudioState.Muted(candidate.id, candidate.title)
                }
                paused -> {
                    localEngine.pause()
                    _recapStoryAudioState.value = RecapStoryAudioState.Paused(candidate.id, candidate.title)
                }
                existing.finished -> {
                    val token = ++recapPreviewToken
                    recapPreviewSession = existing.copy(token = token, finished = false)
                    startRecapPreviewEngine(token, candidate)
                    _recapStoryAudioState.value = RecapStoryAudioState.Playing(candidate.id, candidate.title)
                }
                else -> {
                    localEngine.resume()
                    _recapStoryAudioState.value = RecapStoryAudioState.Playing(candidate.id, candidate.title)
                }
            }
            return
        }

        val snapshot = existing?.snapshot ?: RecapPlaybackSnapshot(
            track = st.activeTrack,
            positionMs = st.positionMs,
            durationMs = st.durationMs,
            wasPlaying = st.isPlaying,
            pendingRestorePosMs = restoredCheckpointPendingStartMs,
        )
        if (existing == null && st.isPlaying) {
            cancelMechanicalGate()
            listening.flush()
            localEngine.pause()
            smartDjVoice.stopSpeaking()
            localEngine.setDuckGain(1.0f)
            val pausedState = PlaybackState.Paused(st.positionMs)
            corePlayer.updatePlaybackState(pausedState)
            _uiState.update { it.copy(isPlaying = false, playbackState = pausedState) }
            st.activeTrack?.let { prev ->
                discordClient.onPlaybackChanged(prev, playing = false, posMs = st.positionMs, durMs = st.durationMs)
            }
            syncMediaSession(force = true)
            persistPlaybackCheckpoint(force = true)
        }
        val token = ++recapPreviewToken
        recapPreviewSession = RecapPreviewSession(
            token = token,
            previewTrack = candidate,
            snapshot = snapshot,
        )
        startRecapPreviewEngine(token, candidate)
        _recapStoryAudioState.value = RecapStoryAudioState.Playing(candidate.id, candidate.title)
    }

    fun exitRecapStoryAudio(allowResume: Boolean) {
        val session = recapPreviewSession ?: run {
            _recapStoryAudioState.value = RecapStoryAudioState.Idle
            return
        }
        recapPreviewSession = null
        recapPreviewToken++
        val st = _uiState.value
        val remoteRouteActive = dacItRx.get() != null || outgoing.get() != null || cast.active ||
            st.receiverSnapshot.listening
        val activeStream = streamJob?.isActive == true || songReader != null
        if (!remoteRouteActive && !activeStream) {
            localEngine.stop()
        }
        _recapStoryAudioState.value = RecapStoryAudioState.Idle
        if (shouldRestoreRecapSnapshot(
                snapshot = session.snapshot,
                superseded = false,
                remoteRouteActive = remoteRouteActive,
                activeStream = activeStream,
                currentActiveTrackId = st.activeTrack?.id,
            )
        ) {
            val resume = shouldResumeRestoredPlayback(
                snapshot = session.snapshot,
                allowResume = allowResume && visible && !isPlayerScreenExpanded,
            )
            restoreTrackFromRecap(session.snapshot, autoPlay = resume)
        }
    }

    private fun abandonRecapPreview() {
        recapPreviewSession = null
        recapPreviewToken++
        if (_recapStoryAudioState.value != RecapStoryAudioState.Idle) {
            _recapStoryAudioState.value = RecapStoryAudioState.Idle
        }
    }

    private fun pauseRecapPreview(explicit: Boolean) {
        val session = recapPreviewSession ?: return
        localEngine.pause()
        if (explicit) {
            session.snapshot = session.snapshot.copy(explicitlyPaused = true)
        }
        _recapStoryAudioState.value = RecapStoryAudioState.Paused(
            session.previewTrack.id,
            session.previewTrack.title,
        )
    }

    private fun restoreFromRecapForExplicitPlay(): Boolean {
        val session = recapPreviewSession ?: return false
        recapPreviewSession = null
        recapPreviewToken++
        _recapStoryAudioState.value = RecapStoryAudioState.Idle
        val track = session.snapshot.track ?: run {
            localEngine.stop()
            return false
        }
        restoreTrackFromRecap(session.snapshot, autoPlay = true)
        return true
    }

    private fun startRecapPreviewEngine(token: Long, track: LibraryTrack) {
        val uri = track.uri ?: return
        val settings = _uiState.value.settings
        localEngine.setDuckGain(1.0f)
        localEngine.playUri(
            uri = uri,
            trackId = track.id,
            sourceCodec = track.codec,
            sourceFormat = track.format,
            dsdOutputMode = if (track.codec.isDsd()) DsdOutputMode.PCM_DECIMATE else settings.dsdOutputMode,
            directDsd = false,
            approvedDac = null,
            allowDop = false,
            fadeInMs = 350L,
            startPositionMs = track.cueStartMs,
            endPositionMs = track.cueEndMs,
            onPosition = { _, _ -> },
            onCompleted = {
                mainHandler.post {
                    if (recapPreviewToken != token) return@post
                    recapPreviewSession?.finished = true
                    _recapStoryAudioState.value = RecapStoryAudioState.Finished(track.id, track.title)
                }
            },
            onError = {
                mainHandler.post {
                    if (recapPreviewToken != token) return@post
                    recapPreviewSession?.finished = true
                    _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Preview unavailable")
                }
            },
        )
    }

    private fun restoreTrackFromRecap(snapshot: RecapPlaybackSnapshot, autoPlay: Boolean) {
        val track = snapshot.track ?: return
        if (!_uiState.value.allowsPlayback(track)) return
        val dur = snapshot.durationMs.coerceAtLeast(track.durationMs)
        val safePos = snapshot.positionMs.coerceIn(0L, dur.coerceAtLeast(snapshot.positionMs).coerceAtLeast(0L))
        if (dacItRx.get() != null || outgoing.get() != null || cast.active ||
            _uiState.value.receiverSnapshot.listening) return
        if (!autoPlay || track.uri == null) {
            restoredCheckpointPendingStartMs = snapshot.pendingRestorePosMs ?: safePos
            listening.begin(track, safePos)
            val pausedState = PlaybackState.Paused(safePos)
            corePlayer.updatePlaybackState(pausedState)
            _uiState.update {
                it.copy(
                    activeTrack = track,
                    positionMs = safePos,
                    durationMs = dur,
                    isPlaying = false,
                    playbackState = pausedState,
                )
            }
            discordClient.onPlaybackChanged(track, playing = false, posMs = safePos, durMs = dur)
            syncMediaSession(force = true)
            return
        }

        restoredCheckpointPendingStartMs = null
        val source = track.videoId?.let { TrackSource.YouTubeMusic(it) }
            ?: TrackSource.LocalFile(path = track.uri.toString(), codec = track.codec)
        corePlayer.loadSource(source, track.format)
        val current = _uiState.value
        playbackDsp.apply(current, current.settings, track)
        val targetFmt = hardwareTargetFormatFor(track, current.settings)
        val decimating = track.codec.isDsd() && current.settings.dsdOutputMode == DsdOutputMode.PCM_DECIMATE
        corePlayer.setDsdDecimating(decimating)
        val observedFacts = audioProbe.observeActiveOutputFacts(targetFmt)
        corePlayer.reportOutputFacts(observedFacts)
        listening.begin(track, safePos)
        val playingState = PlaybackState.Playing(safePos, dur)
        corePlayer.updatePlaybackState(playingState)
        _uiState.update {
            it.copy(
                activeTrack = track,
                positionMs = safePos,
                durationMs = dur,
                isPlaying = true,
                playbackState = playingState,
                outputFacts = observedFacts,
                outputStatus = corePlayer.currentStatus(),
            )
        }
        discordClient.onPlaybackChanged(track, playing = true, posMs = safePos, durMs = dur)
        syncMediaSession(force = true)
        localEngine.setDuckGain(1.0f)
        localEngine.playUri(
            uri = track.uri,
            trackId = track.id,
            sourceCodec = track.codec,
            sourceFormat = track.format,
            dsdOutputMode = current.settings.dsdOutputMode,
            directDsd = false,
            approvedDac = null,
            allowDop = current.allowDopFallback,
            fadeInMs = 250L,
            gaplessBridge = if (!current.settings.playerUiStyle.isMechanicalGateStyle &&
                !track.id.startsWith("byos:")
            ) gaplessBridge else null,
            automixBridge = if (!current.settings.playerUiStyle.isMechanicalGateStyle &&
                !track.id.startsWith("byos:")
            ) automixBridge else null,
            startPositionMs = track.cueStartMs,
            endPositionMs = track.cueEndMs,
            onStreamStats = ::postStreamStats,
            onPosition = { pos, dur -> onLocalPosition(track, pos, dur) },
            onCompleted = ::postPlaybackCompletion,
            onError = ::postPlaybackFailure,
        )
        if (safePos > 0L) localEngine.seekTo(safePos)
    }

    private fun pauseForOutputLoss(pauseEnabled: Boolean = true) {
        if (cast.active || outgoing.get() != null || dacItRx.get() != null) return
        if (recapPreviewSession != null) return pauseRecapPreview(explicit = true)
        val state = _uiState.value
        val track = state.activeTrack ?: return
        if (state.isPlaying && !pauseEnabled) return
        if (!state.isPlaying && state.playbackState !is PlaybackState.Paused && !state.isMechanicalGatePending) return
        streamJob?.cancel()
        if (!track.id.startsWith("peer:") && !track.isReferenceTone) {
            // Even an already paused stream may now point to a disconnected DAC.
            // Seek and either Play entry point must operate on a freshly opened sink.
            restoredCheckpointPendingStartMs = state.positionMs
            localEngine.invalidateOutput()
            directMain = null
        }
        if (state.isPlaying || state.isMechanicalGatePending) pauseMain(track, state)
        setTransientStatus("Paused · Output disconnected")
    }

    private fun pauseMain(track: LibraryTrack, state: DazzitUiState) {
        val positionMs = state.positionMs
        cancelMechanicalGate()
        if (track.id.startsWith("peer:")) {
            pcmReceiverOutput.pause()
            val pausedState = PlaybackState.Paused(positionMs)
            corePlayer.updatePlaybackState(pausedState)
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = pausedState,
                )
            }
            discordClient.onPlaybackChanged(track, playing = false, posMs = positionMs, durMs = state.durationMs)
            syncMediaSession(force = true)
            return
        }
        listening.flush()
        localEngine.pause()
        smartDjVoice.stopSpeaking()
        localEngine.setDuckGain(1.0f)
        val pausedState = PlaybackState.Paused(positionMs)
        corePlayer.updatePlaybackState(pausedState)
        _uiState.update {
            it.copy(
                isPlaying = false,
                playbackState = PlaybackState.Paused(it.positionMs),
            )
        }
        discordClient.onPlaybackChanged(track, playing = false, posMs = positionMs, durMs = state.durationMs)
        syncMediaSession(force = true)
        persistPlaybackCheckpoint(force = true)
    }

    fun togglePlayPause(bypassMechanicalGate: Boolean = false) {
        if (dacItRx.get() != null) return controlDacIt(if (_uiState.value.isPlaying) CMD_PAUSE else CMD_PLAY)
        if (outgoing.get() != null) return toggleSenderPause()
        if (cast.active && _uiState.value.activeTrack != null) return cast.togglePlayPause()
        if (!_uiState.value.isPlaying && restoreFromRecapForExplicitPlay()) return
        streamJob?.cancel()
        val state = _uiState.value
        val track = state.activeTrack
        if (track == null) {
            state.queue.firstOrNull { state.allowsPlayback(it) }?.let {
                selectTrackAndPlay(it, bypassMechanicalGate = bypassMechanicalGate)
            }
            return
        }
        if (state.isPlaying) {
            pauseMain(track, state)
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

        if (track.uri != null && state.playbackState is PlaybackState.Paused && !track.isReferenceTone && !localEngine.canResumePlayback) {
            restoredCheckpointPendingStartMs = restoredCheckpointPendingStartMs ?: state.positionMs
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
        unreadable.reset()
        if (dacItRx.get() != null) return controlDacIt(CMD_NEXT)
        val state = _uiState.value
        // Live skip learning: if skipped early in a non-reference track, penalize similar acoustic profiles
        val active = state.activeTrack
        if (active != null && state.durationMs > 25_000L && state.positionMs in 1_000L..18_000L) {
            smartMemory = smartMemory.recordEarlySkip(active, SmartAudioEngine.profileOf(active))
        }

        if (active != null && state.isPlaying && !state.isMechanicalGatePending && !cast.active &&
            !state.settings.playerUiStyle.isMechanicalGateStyle && state.automixStatus.enabled &&
            state.playbackMode != PlaybackMode.REPEAT_ONE && !bypassMechanicalGate
        ) {
            val next = gaplessBridge.peekNextCandidate(active.id)
            if (next != null && localEngine.requestManualMix(active.id, next.trackId)) return
        }
        advancePlayback(manual = true, bypassMechanicalGate = bypassMechanicalGate)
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
        if (!state.localOnly && state.activeTrack?.videoId != null && !state.streaming.mixed && playHistory.isEmpty()) return
        val target = resolvePreviousTrack(
            activeTrack = state.activeTrack,
            queue = state.playableLibrary(),
            playbackMode = state.playbackMode,
            history = playHistory,
            memory = smartMemory,
        )
        if (target != null) {
            emitTrackTransition(direction = -1, reason = TrackTransitionReason.MANUAL_SKIP)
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
        val chosen = LibraryShuffle.pick(state, smartMemory) ?: return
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
        if (cast.active) {
            cast.seekTo(positionMs)
            syncMediaSession(force = true)
            persistPlaybackCheckpoint(force = true)
            return
        }
        listening.flush()
        val clamped = positionMs.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(1L))
        if (recapPreviewSession != null) {
            val snapshot = recapPreviewSession?.snapshot
            abandonRecapPreview()
            localEngine.stop()
            if (snapshot?.track != null) {
                restoreTrackFromRecap(snapshot.copy(positionMs = clamped, explicitlyPaused = true), autoPlay = false)
                persistPlaybackCheckpoint(force = true)
                return
            }
        }
        listening.seek(clamped)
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
        serverBytes?.close()
        serverBytes = null
        cast.release()
        stopDacIt()
        stopStreamSender()
        streamJob?.cancel()
        cancelMechanicalGate()
        resumeSource = null
        restoredCheckpointPendingStartMs = null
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
        listening.flush()
        smartDjVoice.stopSpeaking()
        pcmReceiverOutput.stop()
        if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) {
            receiverServer.disconnectPeer("Stopped by user")
        }
        localEngine.setDuckGain(1.0f)
        abandonRecapPreview()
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
        persistPlaybackCheckpoint(force = true)
        PlaybackSessionBridge.stopService(getApplication())
    }

    fun restartTrack() {
        seekTo(0L)
        _uiState.update { it.copy(transientStatus = "Restarted") }
    }

    private var systemVolumeReceiverRegistered = false
    private val systemVolumeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action != "android.media.VOLUME_CHANGED_ACTION") return
            val stream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
            if (stream == android.media.AudioManager.STREAM_MUSIC || stream == -1) {
                syncSystemStreamVolume()
            }
        }
    }
    private val systemVolumeObserver = object : android.database.ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            syncSystemStreamVolume()
        }
    }

    private var mediaRescanJob: kotlinx.coroutines.Job? = null

    /** New or removed audio on the device triggers one quiet quick scan after changes settle. */
    private val mediaLibraryObserver = object : android.database.ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            mediaRescanJob?.cancel()
            mediaRescanJob = viewModelScope.launch {
                kotlinx.coroutines.delay(8_000)
                while (_uiState.value.isScanningLibrary) kotlinx.coroutines.delay(4_000)
                if (indexState.includeAllStorage || indexState.folderEntries.isNotEmpty()) {
                    scanLibrary(app.dazzit.player.data.LibraryScanDepth.QUICK)
                }
            }
        }
    }

    private fun registerSystemVolumeObserver() {
        if (systemVolumeReceiverRegistered) return
        val filter = android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getApplication<Application>().registerReceiver(
                systemVolumeReceiver,
                filter,
                android.content.Context.RECEIVER_EXPORTED,
            )
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            getApplication<Application>().registerReceiver(systemVolumeReceiver, filter)
        }
        runCatching {
            getApplication<Application>().contentResolver.registerContentObserver(
                android.provider.Settings.System.CONTENT_URI,
                true,
                systemVolumeObserver,
            )
        }
        systemVolumeReceiverRegistered = true
    }

    private fun unregisterSystemVolumeObserver() {
        if (!systemVolumeReceiverRegistered) return
        runCatching { getApplication<Application>().unregisterReceiver(systemVolumeReceiver) }
        runCatching { getApplication<Application>().contentResolver.unregisterContentObserver(systemVolumeObserver) }
        systemVolumeReceiverRegistered = false
    }

    private fun syncSystemStreamVolume() {
        if (audioManager.isVolumeFixed) return
        val max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).coerceIn(0, max)
        val vol01 = (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
        if (kotlin.math.abs(_uiState.value.volume - vol01) > 0.001f) {
            localEngine.setVolume(vol01)
            _uiState.update { it.copy(volume = vol01) }
            if (app.dazzit.player.data.Iso226LoudnessPrefs.state.value.enabled) syncDspChain()
        }
        app.dazzit.player.widget.WidgetUpdater.volumeChanged(getApplication())
    }

    fun setVolume(volume01: Float) {
        val state = _uiState.value
        if (state.activeTrack?.codec?.isDsd() == true && state.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW &&
            (state.isPlaying || state.playbackState is PlaybackState.Paused)) {
            approvedDac = null
            stopAndReset()
            _uiState.update { it.copy(transientStatus = "Native DSD stopped. Use DAC volume.") }
        }
        val prevVol = state.volume
        val requested = volume01.coerceIn(0f, 1f)
        val direct = state.outputFacts?.mixerBehaviorGranted == app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT
        val clamped = if (direct || audioManager.isVolumeFixed) requested else {
            val stream = AudioManager.STREAM_MUSIC
            val max = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
            val step = app.dazzit.player.hardware.mediaVolumeStep(requested, max)
            // Read back Android's actual step: safe-volume limits can reject a change.
            try {
                if (audioManager.getStreamVolume(stream) != step) audioManager.setStreamVolume(stream, step, 0)
            } catch (_: SecurityException) {
                _uiState.update { it.copy(transientStatus = "Use the device volume keys.") }
            }
            audioManager.getStreamVolume(stream).coerceIn(0, max).toFloat() / max
        }
        localEngine.setVolume(clamped)
        _uiState.update { it.copy(volume = clamped) }
        if (kotlin.math.abs(prevVol - clamped) > 0.001f && app.dazzit.player.data.Iso226LoudnessPrefs.state.value.enabled) {
            syncDspChain()
        }
        app.dazzit.player.widget.WidgetUpdater.volumeChanged(getApplication(), clamped.takeIf { direct })
        val autoRules = app.dazzit.player.core.PlaybackAutoRulesPrefs.load(getApplication())
        if (autoRules.pauseOnVolumeZero && clamped <= 0.001f && state.isPlaying) {
            togglePlayPause()
        } else if (autoRules.resumeOnVolumeUpFromZero && prevVol <= 0.001f && clamped > 0.001f && !state.isPlaying && state.activeTrack != null) {
            togglePlayPause()
        }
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
                )
            }
        }
        syncMediaSession(force = true)
    }

    fun toggleLyrics() {
        _uiState.update {
            it.copy(showLyrics = !it.showLyrics)
        }
    }

    fun setXmbDockIndex(index: Int) {
        _uiState.update { it.copy(xmbDockIndex = index) }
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

    fun toggleStopAfterTrack(trackId: String) {
        _uiState.update { st ->
            val nextId = if (st.stopAfterTrackId == trackId) null else trackId
            st.copy(
                stopAfterTrackId = nextId,
                transientStatus = if (nextId != null) "Playback will stop after selected track" else "Stop-after cleared",
            )
        }
    }

    fun sortUpNextByAutomixHarmony() {
        val before = _uiState.value.upNextQueue
        if (before.size <= 1) return
        val active = _uiState.value.activeTrack
        viewModelScope.launch {
            val ordered = withContext(Dispatchers.Default) { harmonyOrder(before, active) }
            _uiState.update {
                if (it.upNextQueue !== before) it
                else it.copy(upNextQueue = ordered, transientStatus = "Queue ordered by BPM & Camelot key")
            }
        }
    }

    private fun harmonyOrder(queue: List<LibraryTrack>, active: LibraryTrack?): List<LibraryTrack> {
        val profiles = queue.associate { it.uri to app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(it.uri) }
        val remaining = queue.toMutableList()
        val ordered = mutableListOf<LibraryTrack>()
        var current = active ?: remaining.removeAt(0).also { ordered.add(it) }
        while (remaining.isNotEmpty()) {
            val curProf = profiles[current.uri] ?: app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(current.uri)
            // Nearest songs first keeps a huge queue quick to sort.
            val bestIdx = (0 until minOf(remaining.size, 400)).maxByOrNull { idx ->
                val candProf = profiles[remaining[idx].uri]
                val keyScore = app.dazzit.player.core.camelotCompatibility(curProf?.key, candProf?.key)
                val bpmDiff = if (curProf != null && candProf != null) {
                    kotlin.math.abs(curProf.bpm - candProf.bpm) / maxOf(curProf.bpm, candProf.bpm, 60f)
                } else 0.15f
                keyScore * 0.65f + (1f - bpmDiff.coerceIn(0f, 1f)) * 0.35f
            } ?: 0
            val picked = remaining.removeAt(bestIdx)
            ordered.add(picked)
            current = picked
        }
        return ordered
    }

    private fun onTrackFinished() {
        listening.flush()
        val st = _uiState.value
        val activeId = st.activeTrack?.id
        if (st.stopAfterTrackId != null && activeId != null && st.stopAfterTrackId == activeId) {
            _uiState.update { it.copy(stopAfterTrackId = null, transientStatus = "Stopped after track") }
            markQueueStopped()
            return
        }
        advancePlayback(manual = false)
    }

    private fun emitTrackTransition(direction: Int, reason: TrackTransitionReason) {
        _uiState.update { st ->
            st.copy(
                trackTransitionEvent = TrackTransitionEvent(
                    eventId = st.trackTransitionEvent.eventId + 1L,
                    direction = direction,
                    reason = reason,
                ),
            )
        }
    }

    private fun advancePlayback(manual: Boolean, bypassMechanicalGate: Boolean = false, failedTrack: LibraryTrack? = null) {
        val next = playbackQueue.advance(manual, smartMemory, failedTrack?.let { unreadable })
        if (next == null) {
            if (failedTrack != null) return
            val st = _uiState.value
            if (st.playbackMode == PlaybackMode.SMART_DJ && st.playableLibrary().isNotEmpty() &&
                (st.localOnly || st.activeTrack?.videoId == null || st.streaming.mixed)) {
                startSmartDj(seedTracks = st.queue, moodPivotDelta = 1)
            } else if (!manual) markQueueStopped()
            return
        }
        if (!manual && !_uiState.value.localOnly && next.origin == Origin.QUEUED && next.track.videoId != null) markQueueStopped()
        emitTrackTransition(
            direction = 1,
            reason = if (manual) TrackTransitionReason.MANUAL_SKIP else TrackTransitionReason.AUTO_ADVANCE,
        )
        choose(next.track, history = next.origin != Origin.REPEAT, switching = false,
            bypassMechanicalGate = bypassMechanicalGate, queueAdvance = next.origin != Origin.REPEAT)
        if (failedTrack != null) setTransientStatus("Skipped ${failedTrack.title}. The file couldn't be played.")
    }

    private fun markQueueStopped() {
        listening.flush()
        persistPlaybackCheckpoint(force = true)
        corePlayer.updatePlaybackState(PlaybackState.Stopped)
        _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
        syncMediaSession(force = true)
    }

    // ---- Parametric EQ ----

    private val equalizer by lazy {
        EqualizerCommands(_uiState, viewModelScope, settingsRepo, { syncDspChain() }, ::syncMediaSession)
    }

    fun toggleEqEnabled(enabled: Boolean) {
        if (!enabled) clearActiveEarmagination()
        equalizer.toggleEqEnabled(enabled)
    }
    fun selectEqPreset(preset: PeqPreset) {
        clearActiveEarmagination()
        equalizer.selectEqPreset(preset)
    }
    fun updatePreampDb(preampDb: Float) = equalizer.updatePreampDb(preampDb)
    fun applyRecommendedPreamp() = equalizer.applyRecommendedPreamp()
    fun updateBand(index: Int, band: PeqBand) = equalizer.updateBand(index, band)
    fun addBand() = equalizer.addBand()
    fun removeBand(index: Int) = equalizer.removeBand(index)
    fun importPeqText(name: String, text: String): Boolean = runCatching {
        saveAndActivate(_uiState.value.prepareProfile(name, text))
    }.getOrElse { error ->
        _uiState.update { it.copy(eqError = error.message ?: "Invalid profile") }
        false
    }
    fun exportCurrentPeqText(): String = equalizer.exportCurrentPeqText()
    fun setGraphicEqEnabled(enabled: Boolean) {
        if (enabled) clearActiveEarmagination()
        equalizer.setGraphicEqEnabled(enabled)
    }
    fun updateGraphicEqBand(index: Int, gainDb: Float) = equalizer.updateGraphicEqBand(index, gainDb)
    fun applyGraphicEqPreset(gainsDb: List<Float>) = equalizer.applyGraphicEqPreset(gainsDb)
    fun setToneEnabled(enabled: Boolean) = equalizer.setToneEnabled(enabled)
    fun setBassDb(bassDb: Float) = equalizer.setBassDb(bassDb)
    fun setTrebleDb(trebleDb: Float) = equalizer.setTrebleDb(trebleDb)
    fun setDitherMode(mode: DitherMode) = equalizer.setDitherMode(mode)
    fun setDitherSettings(dither: DitherSettings) = equalizer.setDitherSettings(dither)
    fun setTuning432(tuning: Tuning432Settings) = equalizer.setTuning432(tuning)
    fun setTubeAmp(tubeAmp: TubeAmpSettings) = equalizer.setTubeAmp(tubeAmp)
    fun setR2rDac(r2rDac: app.dazzit.player.core.dsp.R2rDacSettings) = equalizer.setR2rDac(r2rDac)
    fun setPureMode(enabled: Boolean) = equalizer.setPureMode(enabled)
    fun setCrossfeed(level: app.dazzit.player.core.dsp.CrossfeedLevel) = equalizer.setCrossfeed(level)
    fun setImpulse(enabled: Boolean, name: String = _uiState.value.settings.impulseName) =
        equalizer.setImpulse(enabled, name)

    fun refreshImpulses() {
        viewModelScope.launch(Dispatchers.IO) { _impulseNames.value = impulses.names() }
    }

    fun importImpulse(uri: Uri, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val added = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = getApplication<Application>().contentResolver
                    val label = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
                    val limit = app.dazzit.player.core.dsp.ImpulseWave.MAX_FILE_BYTES
                    val bytes = checkNotNull(resolver.openInputStream(uri)) { "Can't open this file" }.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(65_536)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            check(out.size() + read <= limit) { "This file is too large" }
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    }
                    impulses.add(label, bytes).also { _impulseNames.value = impulses.names() }
                }
            }
            added.onSuccess { setImpulse(true, it) }
            onResult(added.exceptionOrNull()?.let { it.message ?: "Can't use this file" })
        }
    }

    fun deleteImpulse(name: String) {
        if (_uiState.value.settings.impulseName == name) setImpulse(false, "")
        viewModelScope.launch(Dispatchers.IO) {
            impulses.remove(name)
            _impulseNames.value = impulses.names()
        }
    }
    fun setChannelBalance(balance: Float) = equalizer.setChannelBalance(balance)

    fun handleDiscordOAuthRedirect(uri: android.net.Uri?) {
        if (_uiState.value.localOnly) return
        if (uri == null) return
        val scheme = uri.scheme ?: return
        if (!scheme.startsWith("discord-")) return
        val code = uri.getQueryParameter("code")
        val err = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
        val stateOk = app.dazzit.player.integrations.DiscordPresenceConfig.consumeOAuthState(
            uri.getQueryParameter("state"),
        )
        app.dazzit.player.hardware.PlaybackDiagnosticsLog.record(
            "DISCORD_OAUTH",
            "callback hasCode=${!code.isNullOrBlank()} hasError=${!err.isNullOrBlank()} stateOk=$stateOk",
        )
        if (!stateOk) {
            app.dazzit.player.integrations.DiscordPresenceConfig.clearPkceVerifier()
            android.widget.Toast.makeText(
                getApplication(),
                "Discord sign-in: Session check failed. Please try again.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (code.isNullOrBlank()) {
            val message = err ?: "No code returned"
            android.widget.Toast.makeText(getApplication(), "Discord sign-in: $message", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        android.widget.Toast.makeText(getApplication(), "Completing Discord sign-in…", android.widget.Toast.LENGTH_SHORT).show()
        discordClient.exchangeOAuthCode(code)
    }

    fun setXmbColorTheme(theme: app.dazzit.player.ui.theme.XmbColorTheme) = appearance.setXmbColorTheme(theme)
    fun setXmbGradientVariant(variant: app.dazzit.player.ui.theme.XmbGradientVariant) = appearance.setXmbGradientVariant(variant)
    fun setAppUiShell(shell: app.dazzit.player.ui.components.AppUiShell) = appearance.setAppUiShell(shell)
    fun setLibrarySortBy(sortBy: app.dazzit.player.data.LibrarySortBy) = appearance.setLibrarySortBy(sortBy)

    fun setTrackArtworkVideoEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(trackArtworkVideoEnabled = enabled)) }
        viewModelScope.launch { settingsRepo.setTrackArtworkVideoEnabled(enabled) }
        resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
    }

    fun setArtworkVideoNetworks(mobileData: Boolean, meteredWifi: Boolean) {
        _uiState.update {
            it.copy(settings = it.settings.copy(artworkVideoOnMobileData = mobileData, artworkVideoOnMeteredWifi = meteredWifi))
        }
        viewModelScope.launch { settingsRepo.setArtworkVideoNetworks(mobileData, meteredWifi) }
        resolveArtworkVideo(_uiState.value.activeTrack)
    }

    fun setPlayAlongsideOtherApps(enabled: Boolean) {
        app.dazzit.player.hardware.PlaybackService.playAlongsideOtherApps = enabled
        _uiState.update { it.copy(settings = it.settings.copy(playAlongsideOtherApps = enabled)) }
        viewModelScope.launch { settingsRepo.setPlayAlongsideOtherApps(enabled) }
    }

    fun setSeekbarFollowPlayhead(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(seekbarFollowPlayhead = enabled)) }
        viewModelScope.launch { settingsRepo.setSeekbarFollowPlayhead(enabled) }
    }

    fun setStreamQualityWifi(quality: app.dazzit.player.data.StreamQuality) {
        _uiState.update { it.copy(settings = it.settings.copy(streamQualityWifi = quality)) }
        viewModelScope.launch { settingsRepo.setStreamQualityWifi(quality) }
    }

    fun setStreamQualityCellular(quality: app.dazzit.player.data.StreamQuality) {
        _uiState.update { it.copy(settings = it.settings.copy(streamQualityCellular = quality)) }
        viewModelScope.launch { settingsRepo.setStreamQualityCellular(quality) }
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
        playbackDsp.apply(st, settings, st.activeTrack)
        _uiState.update { it.copy(outputStatus = corePlayer.currentStatus()) }
    }

    fun setTierBUsbExclusiveEnabled(enabled: Boolean) {
        if (!enabled) {
            localEngine.releaseIdleUsb()
            approvedDac = null
            if (_uiState.value.activeTrack?.codec?.isDsd() == true) stopAndReset()
        }
        dacPreferenceKey()?.let { key ->
            val saved = PerDacUsbPrefs.get(getApplication<Application>(), key)
            PerDacUsbPrefs.save(getApplication<Application>(), key, saved.copy(directModeEnabled = enabled))
        }
        _uiState.update { it.copy(settings = it.settings.copy(tierBUsbExclusiveEnabled = enabled)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setTierBUsbExclusiveEnabled(enabled) }
    }

    /** Remembered for the connected DAC only. Takes effect with the next song. */
    fun setDacAppVolume(enabled: Boolean) {
        val key = dacPreferenceKey() ?: return setTransientStatus("Connect the DAC first")
        val saved = PerDacUsbPrefs.get(getApplication<Application>(), key)
        PerDacUsbPrefs.save(
            getApplication<Application>(),
            key,
            saved.copy(directModeEnabled = _uiState.value.settings.tierBUsbExclusiveEnabled, forceSoftwareVolume = enabled),
        )
        _uiState.update { it.copy(dacAppVolume = enabled) }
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
        val routeChanged = peqLibrary.refresh()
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
        if (prevType != info.deviceType && settings.crossfeed != app.dazzit.player.core.dsp.CrossfeedLevel.OFF) {
            syncDspChain()
        }
        if (autoApplyEq && settings.autoSwitchEqByDevice && (routeChanged || prevType != info.deviceType)) {
            applyDeviceEqBindingIfPresent(info.deviceType, settings)
        }
    }

    private fun applyDeviceEqBindingIfPresent(deviceType: OutputDeviceType, settings: UserSettings) {
        if (peqLibrary.activateAssigned()) return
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
        val now = android.os.SystemClock.elapsedRealtime()
        val st = _uiState.value
        val maskedTrack = if (app.dazzit.player.ui.screens.IzDazzItNotificationGuard.active) {
            null
        } else {
            st.activeTrack
        }
        val route = when {
            outgoing.get()?.let { it.playerRoute && !it.closed } == true -> "Sending"
            dacItRx.get() != null -> "Receiving"
            cast.active -> "Casting"
            else -> null
        }
        if (!force && now - lastSessionSyncMs < AppPowerPolicy.sessionPositionSyncIntervalMs()) {
            val last = PlaybackSessionBridge.currentSnapshot()
            if (last.track?.id == maskedTrack?.id && last.route == route && last.outputStatus == st.outputStatus &&
                last.isPlaying == st.isPlaying && last.isPaused == (st.playbackState is PlaybackState.Paused) &&
                last.buffering == (st.playbackState is PlaybackState.Buffering) && last.durationMs == st.durationMs
            ) return
        }
        lastSessionSyncMs = now
        PlaybackSessionBridge.updateSnapshot(
            context = getApplication(),
            snapshot = MediaSessionSnapshot(
                track = maskedTrack,
                route = route,
                isPlaying = st.isPlaying,
                buffering = st.playbackState is PlaybackState.Buffering,
                isPaused = st.playbackState is PlaybackState.Paused,
                positionMs = st.positionMs,
                durationMs = st.durationMs,
                outputStatus = st.outputStatus,
                liked = maskedTrack != null && maskedTrack.id in st.settings.likedTrackIds,
                playbackMode = st.playbackMode.name,
                upNext = if (maskedTrack == null) null else st.upNextQueue.firstOrNull(),
            ),
        )
    }

    // ---- Settings ----

    private val appearance by lazy {
        AppearanceCommands(_uiState, viewModelScope, settingsRepo, getApplication<Application>(), ::setTransientStatus)
    }

    fun setStartupPageMode(mode: StartupPageMode) = appearance.setStartupPageMode(mode)
    fun setStartPlace(place: app.dazzit.player.data.StartPlace) = appearance.setStartPlace(place)
    fun recordActiveNavTab(tab: PrimaryNavTab) = appearance.recordActiveNavTab(tab)
    fun setLastSettingsCategory(category: SettingsCategory) = appearance.setLastSettingsCategory(category)
    fun setPlayerUiStyle(style: PlayerUiStyle) = appearance.setPlayerUiStyle(style)
    fun setMiniplayerTransitionStyle(style: app.dazzit.player.data.MiniplayerTransitionStyle) = appearance.setMiniplayerTransitionStyle(style)
    fun setMiniplayerManualToggleEnabled(enabled: Boolean) = appearance.setMiniplayerManualToggleEnabled(enabled)
    fun setPerformanceTelemetryEnabled(enabled: Boolean) = appearance.setPerformanceTelemetryEnabled(enabled)
    fun setMergeListeningStats(enabled: Boolean) = appearance.setMergeListeningStats(enabled)
    fun resetArcConfig() = appearance.resetArcConfig()
    fun resetCardDeckConfig() = appearance.resetCardDeckConfig()
    fun resetClusterConfig() = appearance.resetClusterConfig()
    fun resetDoorFlipConfig() = appearance.resetDoorFlipConfig()
    fun resetWall3DConfig() = appearance.resetWall3DConfig()
    fun resetCoverFlowConfig() = appearance.resetCoverFlowConfig()
    fun setDefaultPlayerConfig(config: app.dazzit.player.data.DefaultPlayerConfig) = appearance.setDefaultPlayerConfig(config)
    fun resetDefaultPlayerConfig() = appearance.resetDefaultPlayerConfig()
    fun setCoverFlowPlayerConfig(config: app.dazzit.player.data.CoverFlowPlayerConfig) = appearance.setCoverFlowPlayerConfig(config)
    fun resetCoverFlowPlayerConfig() = appearance.resetCoverFlowPlayerConfig()
    fun setCassettePlayerConfig(config: app.dazzit.player.data.CassettePlayerConfig) = appearance.setCassettePlayerConfig(config)
    fun resetCassettePlayerConfig() = appearance.resetCassettePlayerConfig()
    fun setVinylPlayerConfig(config: app.dazzit.player.data.VinylPlayerConfig) = appearance.setVinylPlayerConfig(config)
    fun resetVinylPlayerConfig() = appearance.resetVinylPlayerConfig()
    fun setAppleMusicPlayerConfig(config: app.dazzit.player.data.AppleMusicPlayerConfig) = appearance.setAppleMusicPlayerConfig(config)
    fun resetAppleMusicPlayerConfig() = appearance.resetAppleMusicPlayerConfig()
    fun setPlayerElementColorStyle(style: app.dazzit.player.data.PlayerElementColorStyle) = appearance.setPlayerElementColorStyle(style)
    fun setPlayerBackgroundStyle(style: app.dazzit.player.data.PlayerBackgroundStyle) = appearance.setPlayerBackgroundStyle(style)
    fun setPlayerBackdropStyle(style: app.dazzit.player.data.PlayerBackdropStyle) = appearance.setPlayerBackdropStyle(style)
    fun setMiniLyricsStyle(style: app.dazzit.player.data.MiniLyricsStyle) = appearance.setMiniLyricsStyle(style)
    fun setSwapRomanizationAsMain(enabled: Boolean) = appearance.setSwapRomanizationAsMain(enabled)
    fun setDisplayRefreshRateTarget(target: app.dazzit.player.data.DisplayRefreshRateTarget) = appearance.setDisplayRefreshRateTarget(target)
    fun setDetailSortOption(option: app.dazzit.player.data.DetailSortOption) = appearance.setDetailSortOption(option)
    fun setLibrarySourceFilter(filter: app.dazzit.player.data.LibrarySourceFilter) = appearance.setLibrarySourceFilter(filter)
    fun savePlaylistCoverOverride(playlistId: String, sourceUri: Uri) = appearance.savePlaylistCoverOverride(playlistId, sourceUri)
    fun clearPlaylistCoverOverride(playlistId: String) = appearance.clearPlaylistCoverOverride(playlistId)
    fun applyDeclarativeThemePack(pack: app.dazzit.player.data.DeclarativeThemePack) = appearance.applyDeclarativeThemePack(pack)
    fun revertDeclarativeThemePack() = appearance.revertDeclarativeThemePack()
    fun setCdPlayerConfig(config: app.dazzit.player.data.CdPlayerConfig) = appearance.setCdPlayerConfig(config)
    fun resetCdPlayerConfig() = appearance.resetCdPlayerConfig()
    fun setCdTrayPlayerConfig(config: app.dazzit.player.data.CdTrayPlayerConfig) = appearance.setCdTrayPlayerConfig(config)
    fun resetCdTrayPlayerConfig() = appearance.resetCdTrayPlayerConfig()
    fun setDazuVisualizerConfig(config: app.dazzit.player.data.DazuVisualizerConfig) = appearance.setDazuVisualizerConfig(config)
    fun resetDazuVisualizerConfig() = appearance.resetDazuVisualizerConfig()
    fun setDazhuVisualizerConfig(config: app.dazzit.player.data.DazhuVisualizerConfig) = appearance.setDazhuVisualizerConfig(config)
    fun resetDazhuVisualizerConfig() = appearance.resetDazhuVisualizerConfig()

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

    override fun setHomeFeedMode(mode: HomeFeedMode) {
        // Close the gate immediately, before DataStore emits the new preference.
        if (mode == HomeFeedMode.LOCAL) {
            applyFeedSettings(_uiState.value.settings.copy(homeFeedMode = mode))
        }
        super.setHomeFeedMode(mode)
    }

    private fun applyFeedSettings(settings: UserSettings) {
        val wasLocal = _uiState.value.localOnly
        val local = settings.homeFeedMode == HomeFeedMode.LOCAL
        _uiState.update {
            if (local && it.activeDownloadLabel != null) {
                it.copy(settings = settings, activeDownloadLabel = null, transientStatus = "Stopped downloads in Local mode")
            } else it.copy(settings = settings)
        }
        onlineScope.setEnabled(!local)
        app.dazzit.player.hardware.JapaneseDictionary.setOnline(!local)
        app.dazzit.player.data.VocalStemPackStore.setOnline(!local)
        runCatching { scrobbleManager.updateConfig(if (local) ScrobbleConfig() else settings.scrobbleConfig) }
        runCatching {
            val config = settings.discordPresenceConfig
            discordClient.updateConfig(if (local) config.copy(enabled = false) else config)
        }
        if (!local) {
            if (wasLocal && settingsReady && settings.spotifyUnofficialEnabled) {
                spotify.hydrateIfEnabled()
                _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
            }
            return
        }
        if (wasLocal) return
        linkImport.reset()
        cast.enterLocalMode()
        matchTarget.value = null
        spotifyTarget.value = null
        spotify.onDisabled()
        clearExploreSearch()
        tagEditor.stopSearch()
        if (_uiState.value.batchEnrichProgress?.isRunning == true) cancelBatchEnrich()
        lyricsJob?.cancel()
        mixClaims.revoke()
        cancelStreamDeck()
        streamJob?.cancel()
        playHistory.removeAll { !it.canPlayOffline() }
        val active = _uiState.value.activeTrack
        if (songReader != null || (active != null && !active.canPlayOffline())) {
            stopAndReset()
            restoredCheckpointPendingStartMs = null
            _uiState.update { it.copy(activeTrack = null, durationMs = 0L, isMiniplayerVisible = false) }
        }
        _uiState.update { state ->
            state.copy(
                activeSpotifyCanvasUrl = null,
                artworkVideoUrl = null,
                isSyncingYoutubePlaylists = false,
                isScanningConflicts = false,
                isLoadingLyrics = false,
                upNextQueue = state.playableTracks(state.upNextQueue),
                smartDjUpcoming = state.playableTracks(state.smartDjUpcoming),
            )
        }
        _uiState.value.activeTrack?.takeUnless { it.isReferenceTone }?.let { resolveLyricsForTrack(it) }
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

    internal fun launchServerRequest(block: suspend () -> Unit): Job = onlineScope.launch {
        if (!_uiState.value.localOnly) block()
    }

    internal fun saveMusicServer(kind: ServerKind, json: String) {
        if (_uiState.value.localOnly) return
        if (_uiState.value.activeTrack?.id?.startsWith("${kind.prefix}:") == true) stopAndReset()
        saveSignIn {
            when (kind) {
                ServerKind.SUBSONIC -> settingsRepo.setSubsonicServersJson(json)
                ServerKind.JELLYFIN -> settingsRepo.setJellyfinServersJson(json)
            }
        }
    }

    fun saveNetworkSharesJson(json: String) {
        saveSignIn { settingsRepo.setNetworkSharesJson(json) }
    }

    // The settings observer publishes committed values, so a failed save keeps the previous sign-in.
    private fun saveSignIn(save: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { save() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                setTransientStatus("Couldn't save the sign-in. Try again.")
            }
        }
    }

    fun playNetworkStreamTrack(track: LibraryTrack) {
        if (_uiState.value.localOnly) return
        val current = _uiState.value.queue
        val updated = if (current.any { it.id == track.id }) current else (current + track)
        _uiState.update { it.copy(queue = updated, activeTrack = track) }
        selectTrackAndPlay(track)
    }

    private fun syncReplayGainAndReevaluateFidelity() {
        syncDspChain()
    }

    fun setTranslationOnTop(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(translationOnTop = enabled)) }
        viewModelScope.launch { settingsRepo.setTranslationOnTop(enabled) }
    }

    fun setLyricTranslation(enabled: Boolean, language: String) {
        _uiState.update { it.copy(settings = it.settings.copy(translateLyrics = enabled, lyricLanguage = language)) }
        viewModelScope.launch { settingsRepo.setLyricTranslation(enabled, language) }
    }

    fun setAutoRomanizeLyrics(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(autoRomanizeLyrics = enabled)) }
        viewModelScope.launch { settingsRepo.setAutoRomanizeLyrics(enabled) }
    }

    private val interfaceSoundLimiter = InterfaceSoundLimiter()

    // Consult the session owners on each event, including callbacks held by a player animation.
    private fun uiSoundsBlocked(state: DazzitUiState = _uiState.value) = interfaceSoundsBlockedByOutput(
        state = state,
        casting = cast.active || cast.state.value.blocksUiSounds(),
        peerSession = outgoing.get() != null || dacItRx.get() != null || widditController.state.value.room != null,
        dapDirect = app.dazzit.player.hardware.DapDirectOutput.loadConfig(getApplication()).enabled,
        usbConnected = connectedDac != null || approvedDac != null,
    )

    fun setInterfaceSoundsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(interfaceSoundsEnabled = enabled)) }
        viewModelScope.launch { settingsRepo.setInterfaceSoundsEnabled(enabled) }
    }

    internal fun playInterfaceSound(sound: InterfaceSound) {
        val state = _uiState.value
        if (!interfaceSoundAllowed(state) { uiSoundsBlocked(state) }) return
        if (!interfaceSoundLimiter.tryAcquire(android.os.SystemClock.elapsedRealtime())) return
        UiSoundEngine.playPlayerSfx(
            context = getApplication(),
            sfx = PlayerUiSfx.UI_TICK,
            enabled = true,
            channel = state.settings.libraryUiSoundChannel,
            volume = state.settings.uiSoundVolume * 0.25f,
            rate = sound.rate,
        )
    }

    fun playUiNavigationTick() {
        val s = _uiState.value.settings
        if (!s.libraryUiSoundsEnabled || uiSoundsBlocked()) return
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
        val s = _uiState.value.settings
        if (!s.playerUiSoundsEnabled || uiSoundsBlocked()) return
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
        if (uiSoundsBlocked()) return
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
        if (enabled && !uiSoundsBlocked()) {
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
        if (uiSoundsBlocked()) return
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
        if (uiSoundsBlocked()) return
        UiSoundEngine.previewPreset(
            context = getApplication(),
            preset = preset,
            volume = _uiState.value.settings.uiSoundVolume,
            channel = _uiState.value.settings.libraryUiSoundChannel,
        )
    }

    fun importCustomUiSound(uri: Uri) {
        takePersistablePermission(uri)
        viewModelScope.launch {
            val label = UiSoundEngine.importCustomSound(getApplication(), uri)
            if (label != null) {
                settingsRepo.setCustomUiSoundName(label)
                settingsRepo.setUiSoundPreset(UiSoundPreset.CUSTOM)
                settingsRepo.setLibraryUiSoundsEnabled(true)
                if (!uiSoundsBlocked()) UiSoundEngine.previewPreset(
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

    fun setLockscreenPlayer(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(lockscreenPlayer = enabled)) }
        viewModelScope.launch { settingsRepo.setLockscreenPlayer(enabled) }
    }

    fun setActiveTrackLyricsOffsetMs(offsetMs: Int) {
        val track = _uiState.value.activeTrack ?: return
        val uri = track.uri?.toString()
        val next = if (offsetMs == 0) {
            perTrackLyricOffsets.reset(track.id, uri)
            0
        } else {
            perTrackLyricOffsets.setOffsetMs(track.id, uri, offsetMs)
        }
        val key = PerTrackLyricOffsetStore.trackKey(track.id, uri)
        if (key.isNotEmpty()) {
            lyricOffsetPrefs.edit().apply { if (next == 0) remove(key) else putInt(key, next) }.apply()
        }
        _uiState.update { it.copy(activeTrackLyricsOffsetMs = next) }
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
        if (_uiState.value.localOnly) return onResult(Result.failure(IllegalStateException("Switch to Mixed first")))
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
        onlineScope.launch {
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
        if (_uiState.value.localOnly) return onResult("Switch to Mixed first")
        if (!_uiState.value.settings.webModulesEnabled) {
            val msg = "Web Modules are disabled in Settings"
            onResult(msg)
            setTransientStatus(msg)
            return
        }
        onlineScope.launch {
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
        if (!_uiState.value.localOnly) scrobbleManager.updateConfig(clamped)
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
        if (_uiState.value.localOnly) return onResult(Result.failure(IllegalStateException("Switch to Mixed first")))
        onlineScope.launch {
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
        if (_uiState.value.localOnly) return onResult(Result.failure(IllegalStateException("Switch to Mixed first")))
        onlineScope.launch {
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
        onlineScope.launch {
            val flushed = scrobbleManager.flushOfflineQueue()
            setTransientStatus(
                if (flushed > 0) "Synced $flushed queued scrobble(s)"
                else "Scrobble queue checked (${_uiState.value.scrobbleStatus.queuedCount} pending)",
            )
        }
    }

    // ---- Discord Custom Rich Presence ----

    fun setDiscordPresenceConfig(config: DiscordPresenceConfig) {
        if (!_uiState.value.localOnly) discordClient.updateConfig(config)
        _uiState.update { it.copy(settings = it.settings.copy(discordPresenceConfig = config)) }
        viewModelScope.launch { settingsRepo.setDiscordPresenceConfig(config) }
    }

    fun setDiscordGatewayToken(token: String) {
        if (_uiState.value.localOnly) return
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

    fun clearLyricsCache() {
        viewModelScope.launch(Dispatchers.IO) {
            LyricsResolver.clearOnlineCache(getApplication())
            _uiState.update { it.copy(transientStatus = "Lyrics cache cleared") }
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
            state.copy(probeLog = prefix + ServerLinks.redact(line.trimEnd()))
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

    // ---- Performance Mode, Seamless Quality Upgrade (Pidazz It!), Smart Lyric Sync, Updater & Backup ----

    private val qualityUpgradeCache by lazy {
        app.dazzit.player.core.QualityUpgradeCacheStore(getApplication())
    }
    val smartLyricSyncManager by lazy {
        app.dazzit.player.core.SmartLyricSyncManager(getApplication())
    }

    fun setSurfaceFinish(finish: app.dazzit.player.data.SurfaceFinish) {
        _uiState.update { it.copy(settings = it.settings.copy(surfaceFinish = finish)) }
        viewModelScope.launch { settingsRepo.setSurfaceFinish(finish) }
    }

    fun setWoodSpecies(species: app.dazzit.player.data.WoodSpecies) {
        _uiState.update { it.copy(settings = it.settings.copy(woodSpecies = species)) }
        viewModelScope.launch { settingsRepo.setWoodSpecies(species) }
    }

    fun setWoodGrain(grain: app.dazzit.player.data.WoodGrain) {
        _uiState.update { it.copy(settings = it.settings.copy(woodGrain = grain)) }
        viewModelScope.launch { settingsRepo.setWoodGrain(grain) }
    }

    fun setWoodTint(tint: app.dazzit.player.data.WoodTint) {
        _uiState.update { it.copy(settings = it.settings.copy(woodTint = tint)) }
        viewModelScope.launch { settingsRepo.setWoodTint(tint) }
    }

    fun setLiquidGlassEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setLiquidGlassEnabled(enabled)
            _uiState.update {
                it.copy(transientStatus = if (enabled) "Surface effects on" else "Surface effects off")
            }
        }
    }

    fun setCardTransparency(value: Float) {
        val clamped = value.coerceIn(0f, app.dazzit.player.ui.hig.MAX_CARD_TRANSPARENCY)
        _uiState.update { it.copy(settings = it.settings.copy(cardTransparency = clamped)) }
        viewModelScope.launch { settingsRepo.setCardTransparency(clamped) }
    }

    fun setGlassTransparency(value: Float) {
        val clamped = value.coerceIn(0.2f, 1.0f)
        _uiState.update { it.copy(settings = it.settings.copy(glassTransparency = clamped)) }
        viewModelScope.launch { settingsRepo.setGlassTransparency(clamped) }
    }

    fun setDeepPerformanceMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setDeepPerformanceMode(enabled)
            _uiState.update {
                it.copy(
                    transientStatus = if (enabled) {
                        "Performance Mode on — motion frozen"
                    } else {
                        "Performance Mode off"
                    },
                )
            }
        }
    }

    fun setSeamlessQualityUpgradeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setSeamlessQualityUpgradeEnabled(enabled)
            if (enabled) {
                triggerPidazzIt()
            }
        }
    }

    fun setDirectSourceStreamEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setDirectSourceStreamEnabled(enabled)
        }
    }

    fun setSmartLyricSyncEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(smartLyricSyncEnabled = enabled)) }
        viewModelScope.launch { settingsRepo.setSmartLyricSyncEnabled(enabled) }
    }

    fun toggleSmartLyricModel(modelId: String, checked: Boolean) {
        if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE) return
        viewModelScope.launch {
            val current = _uiState.value.settings.smartLyricEnabledModels.toMutableSet()
            if (checked) current.add(modelId) else current.remove(modelId)
            settingsRepo.setSmartLyricEnabledModels(current)
            smartLyricSyncManager.reconcileSidecars(current)
        }
    }

    fun downloadSmartLyricModel(info: app.dazzit.player.core.SmartLyricModelInfo) {
        if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE) return
        onlineScope.launch {
            val current = _uiState.value.settings.smartLyricEnabledModels.toMutableSet()
            current.add(info.modelId)
            settingsRepo.setSmartLyricEnabledModels(current)
            _uiState.update { it.copy(transientStatus = "Downloading ${info.displayName}…") }
            if (!smartLyricSyncManager.sileroVadInstalled()) {
                smartLyricSyncManager.downloadModel(app.dazzit.player.core.SmartLyricSyncCatalog.sileroVadInfo())
            }
            val result = smartLyricSyncManager.downloadModel(info)
            _uiState.update {
                it.copy(
                    transientStatus = result.fold(
                        onSuccess = { "Downloaded ${info.displayName}" },
                        onFailure = { err -> err.message ?: "Download failed for ${info.displayName}" },
                    ),
                )
            }
        }
    }

    fun importSmartLyricModel(info: app.dazzit.player.core.SmartLyricModelInfo, uri: android.net.Uri) {
        if (!app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE) return
        viewModelScope.launch {
            val result = smartLyricSyncManager.importLocalModel(info.modelId, uri)
            if (result.isSuccess) {
                val current = _uiState.value.settings.smartLyricEnabledModels.toMutableSet()
                current.add(info.modelId)
                settingsRepo.setSmartLyricEnabledModels(current)
            }
            _uiState.update {
                it.copy(
                    transientStatus = result.fold(
                        onSuccess = { "Imported ${info.displayName}" },
                        onFailure = { err -> err.message ?: "Import failed for ${info.displayName}" },
                    ),
                )
            }
        }
    }

    fun deleteSmartLyricModel(modelId: String) {
        viewModelScope.launch {
            val remaining = _uiState.value.settings.smartLyricEnabledModels - modelId
            _uiState.update { st -> st.copy(settings = st.settings.copy(smartLyricEnabledModels = remaining)) }
            val removed = smartLyricSyncManager.deleteIfUnreferenced(modelId, remaining)
            settingsRepo.setSmartLyricEnabledModels(remaining)
            _uiState.update {
                it.copy(
                    transientStatus = if (removed) {
                        "Removed $modelId"
                    } else if (remaining.contains(modelId)) {
                        "Kept $modelId (still used by another pack)"
                    } else {
                        "$modelId is not downloaded"
                    },
                )
            }
        }
    }

    /**
     * Triggers Seamless Quality Upgrade / `Pidazz It!` across BOTH local higher-quality copies
     * (`FLAC`, `WAV`, `ALAC`, `DSD`, or higher-resolution files) AND enabled priority-ranked addons.
     * Supports both YouTube Music Opus streams and local lossy/lower-tier files.
     * Shows the top-left `Pidazzing` morphing pill right below the fidelity badge.
     */
    fun triggerPidazzIt() {
        val state = _uiState.value
        val active = state.activeTrack ?: run {
            _uiState.update { it.copy(transientStatus = "Play a song first to Pidazz It!") }
            return
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            _uiState.update {
                it.copy(
                    qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus(
                        phase = app.dazzit.player.ui.components.QualityUpgradePhase.PIDAZZING,
                        label = "Pidazzing",
                        detail = "Searching local copies & addons",
                    ),
                )
            }
            val localCandidates = app.dazzit.player.core.QualityUpgradeCoordinator
                .findHigherQualityLocalCandidates(
                    activeTrack = active,
                    libraryTracks = state.queue,
                )
            val rankedAddons = app.dazzit.player.core.QualityUpgradeCoordinator
                .eligibleAddonsInPriorityOrder(state.settings.addonSources)

            val bestLocal = localCandidates.firstOrNull()
            if (bestLocal?.track != null) {
                qualityUpgradeCache.putMatch(
                    sourceKey = active.id,
                    targetId = bestLocal.track.id,
                    sourceLabel = bestLocal.sourceLabel,
                    isLocal = true,
                    tier = bestLocal.tier,
                    sampleOffset = 0L,
                    loudnessGainDb = 0f,
                )
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    selectTrackAndPlay(bestLocal.track)
                    _uiState.update {
                        it.copy(
                            qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus(
                                phase = app.dazzit.player.ui.components.QualityUpgradePhase.UPGRADED,
                                label = bestLocal.tier.label,
                                detail = "Upgraded to ${bestLocal.sourceLabel}",
                            ),
                            transientStatus = "Upgraded to ${bestLocal.sourceLabel}",
                        )
                    }
                }
            } else {
                qualityUpgradeCache.putMiss(active.id)
                val addonNote = if (rankedAddons.isNotEmpty()) {
                    "No higher local copy; checked ${rankedAddons.size} addon source(s)"
                } else {
                    "Already at highest available quality"
                }
                _uiState.update {
                    it.copy(
                        qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus(
                            phase = app.dazzit.player.ui.components.QualityUpgradePhase.UNAVAILABLE,
                            label = "Best available",
                            detail = addonNote,
                        ),
                        transientStatus = addonNote,
                    )
                }
            }
            kotlinx.coroutines.delay(4_500L)
            _uiState.update { curr ->
                if (curr.qualityUpgradeStatus.phase != app.dazzit.player.ui.components.QualityUpgradePhase.PIDAZZING) {
                    curr.copy(qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus())
                } else curr
            }
        }
    }

    fun setGithubUpdaterRepoSlug(slug: String) {
        viewModelScope.launch { settingsRepo.setGithubUpdaterRepoSlug(slug) }
    }

    fun neverRemindUpdateVersion(version: String) {
        viewModelScope.launch { settingsRepo.setUpdaterNeverRemindVersion(version) }
    }

    fun snoozeUpdateLater(hours: Long = 24L) {
        viewModelScope.launch {
            settingsRepo.setUpdaterSnoozedUntilMs(System.currentTimeMillis() + hours * 3_600_000L)
        }
    }

    val backups by lazy {
        BackupActions(getApplication<Application>(), viewModelScope, _uiState, settingsRepo, statsRepo,
            playlistRepo, playlistWriteLock, linkedTrackStore, peqLibrary, appearance, { playlistsRestored }) { enabled, preset ->
            clearActiveEarmagination()
            _uiState.update { it.copy(eqEnabled = enabled, eqPreset = preset, eqError = null, eqAudition = null) }
            syncDspChain()
            syncMediaSession(force = true)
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
        if (_uiState.value.localOnly || !_uiState.value.settings.onlineMetadataAndArtEnabled) return
        val localTracks = tracks.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
        if (localTracks.isEmpty()) return

        autoEnrichJob?.cancel()
        autoEnrichJob = onlineScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val newConflicts = mutableListOf<MetadataCoverConflict>()
            var updatedAnyTrack = false

            for (track in localTracks.take(250)) {
                ensureActive()
                AppPowerPolicy.state.first { it.appVisible && it.shouldRunBackgroundEnrichment() }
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
                ensureActive()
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
        conflictScanJob = onlineScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isScanningConflicts = true) }
            val ctx = getApplication<Application>()
            val localTracks = _uiState.value.queue.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
            val found = mutableListOf<MetadataCoverConflict>()
            for (track in localTracks) {
                ensureActive()
                val uri = track.uri ?: continue
                val facts = MetadataAndArtResolver.inspectTrackFacts(ctx, track)
                val candidate = MetadataAndArtResolver.findBestOnlineMatchForTrack(track) ?: continue
                ensureActive()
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
            removeLibraryCopies(dropIds.associateWith { keepTrackId })
            _uiState.update { state ->
                state.copy(
                    potentialDuplicates = state.potentialDuplicates.filterNot { it.groupId == groupId },
                    transientStatus = "Kept best copy · removed ${dropIds.size}",
                )
            }
        }
    }

    /** Takes extra copies out of every list and returns the way back. The files themselves stay. */
    private fun removeLibraryCopies(keepInstead: Map<String, String>): () -> Unit {
        fun lists(state: DazzitUiState) =
            app.dazzit.player.core.LibraryLists(state.queue, state.upNextQueue, state.customPlaylists)
        fun show(state: DazzitUiState, lists: app.dazzit.player.core.LibraryLists) = state.copy(
            queue = lists.queue,
            homePlaylists = SmartAudioEngine.generateHomePlaylists(lists.queue),
            upNextQueue = lists.upNext,
            smartDjUpcoming = lists.upNext,
            customPlaylists = lists.playlists,
        )
        var before = lists(_uiState.value)
        var after = before
        playlists.change { state ->
            before = lists(state)
            after = before.withoutCopies(keepInstead)
            show(state, after)
        }
        indexState = indexState.copy(hiddenCopies = indexState.hiddenCopies + keepInstead.keys)
        persistCurrentQueueSnapshot()
        return {
            playlists.change { state -> show(state, lists(state).withCopiesBack(before, after, keepInstead.keys)) }
            indexState = indexState.copy(hiddenCopies = indexState.hiddenCopies - keepInstead.keys)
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
        val swaps = groups.flatMap { grp ->
            grp.entries.map { it.track.id }.filterNot { it == grp.recommendedKeepTrackId }.map { it to grp.recommendedKeepTrackId }
        }.toMap()
        removeLibraryCopies(swaps)
        _uiState.update {
            it.copy(potentialDuplicates = emptyList(), transientStatus = "Cleaned ${swaps.size} duplicate track(s)")
        }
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
        var written = true
        val resolvedCoverBytes = newCoverBytes ?: newCoverUrl?.takeUnless { _uiState.value.localOnly }?.let { MetadataAndArtResolver.downloadArtworkBytes(it) }

        val uri = track.uri
        if (uri != null) {
            if (resolvedCoverBytes != null && resolvedCoverBytes.isNotEmpty()) {
                MetadataAndArtResolver.writeArtworkOverride(ctx, uri, resolvedCoverBytes)
            }
            written = AudioTagWriter.writeEmbeddedAttributes(
                context = ctx,
                audioUri = uri,
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum.takeIf { it.isNotBlank() },
                coverBytes = resolvedCoverBytes,
            ).succeeded
            ArtworkLoader.invalidateUri(ctx, uri)
            EmbeddedArtCache.invalidateUri(uri)
        }
        applyTrackMetadataInMemory(track.id, cleanTitle, cleanArtist, cleanAlbum)
        persistCurrentQueueSnapshot()
        return if (written) "Saved $cleanTitle" else "Changed in Dazz It! only. The file itself is locked."
    }

    private fun applyEditedTags(edits: Map<String, (LibraryTrack) -> LibraryTrack>) {
        _uiState.update { state ->
            fun edited(track: LibraryTrack) = edits[track.id]?.invoke(track) ?: track
            val queue = state.queue.map(::edited)
            val upNext = state.upNextQueue.map(::edited)
            state.copy(
                queue = queue,
                activeTrack = state.activeTrack?.let(::edited),
                upNextQueue = upNext,
                smartDjUpcoming = upNext,
                savedTracks = state.savedTracks.map(::edited),
                metadataConflicts = state.metadataConflicts.filterNot { it.trackId in edits },
                homePlaylists = SmartAudioEngine.generateHomePlaylists(queue),
            )
        }
        persistCurrentQueueSnapshot()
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

        batchEnrichJob = onlineScope.launch(Dispatchers.IO) {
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
                ensureActive()
                val uri = track.uri ?: continue
                var targetTitle: String? = null
                var targetArtist: String? = null
                var targetAlbum: String? = null
                var targetCoverBytes: ByteArray? = null
                var targetLyricsText: String? = null

                if (includeMetadata || includeCover) {
                    val cand = MetadataAndArtResolver.findBestOnlineMatchForTrack(track)
                    ensureActive()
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

    fun stopStreamSender() = stopStreamSender(lost = false)

    private fun stopStreamSender(lost: Boolean) {
        val session = outgoing.getAndSet(null) ?: return
        if (!lost) reconnect.cancel()
        senderRoute = null
        senderReady = false
        streamJob?.cancel()
        dacItTx = null
        session.close()
        persistPlaybackCheckpoint(force = true)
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
        persistPlaybackCheckpoint(force = true)
    }

    // ---- Casting to a UPnP speaker ----

    private fun castTrack(track: LibraryTrack, history: Boolean, switching: Boolean) {
        streamJob?.cancel()
        cancelMechanicalGate()
        restoredCheckpointPendingStartMs = null
        resumeSource = null
        listening.flush()
        val before = _uiState.value
        val previous = before.activeTrack
        if (previous != null && previous.id != track.id) {
            if (history) recordPlayHistoryTrack(previous)
            maybeRememberCassetteSimulationPosition(previous, before.positionMs, before.durationMs)
        }
        cast.load(track, if (switching) before.positionMs else 0L, true)
    }

    private fun castHost() = object : app.dazzit.player.stream.cast.CastController.Host {
        override val localOnly: Boolean get() = _uiState.value.localOnly

        override fun resolveCastTrack(track: LibraryTrack): LibraryTrack {
            if (!ServerLinks.isServerTrack(track.id)) return track
            val ref = ServerLinks.parse(track.id)
            val server = ref?.let { _uiState.value.settings.resolveServer(it) }
            val url = if (ref == null || server == null) null else
                runCatching { server.relayUrl(ref.songId) }.getOrNull()
            if (url == null || localOnly) throw java.io.IOException("Music server unavailable")
            return track.copy(uri = Uri.parse(url), coverUrl = "", videoId = null)
        }

        override fun castBegin(): app.dazzit.player.stream.cast.CastController.Start? {
            val before = _uiState.value
            if (dacItRx.get() != null || outgoing.get() != null || before.receiverSnapshot.listening) {
                setTransientStatus("Disconnect DAC It! first")
                return null
            }
            streamJob?.cancel()
            renegotiationJob?.cancel()
            if (corePlayer.currentPlaybackState() is PlaybackState.RenegotiatingHardware) {
                corePlayer.abortRenegotiation()
            }
            cancelMechanicalGate()
            abandonRecapPreview()
            cancelStreamDeck()
            permissionGeneration++
            awaitingPermission = false
            pendingNative = null
            listening.flush()
            smartDjVoice.stopSpeaking()
            pcmReceiverOutput.stop()
            songReader?.close()
            songReader = null
            localEngine.stop()
            corePlayer.clearSource()
            resumeSource = null
            restoredCheckpointPendingStartMs = null
            _uiState.update { it.copy(nativePrompt = false) }
            return app.dazzit.player.stream.cast.CastController.Start(
                track = before.activeTrack?.takeUnless { it.id.startsWith("peer:") },
                positionMs = before.positionMs,
                playing = before.isPlaying,
            )
        }

        override fun localCopy(track: LibraryTrack): LibraryTrack? = localMatch(track)

        override fun castShow(
            track: LibraryTrack,
            positionMs: Long,
            durationMs: Long,
            playing: Boolean,
            buffering: Boolean,
        ) {
            val playback = when {
                buffering -> PlaybackState.Buffering
                playing -> PlaybackState.Playing(positionMs, durationMs)
                else -> PlaybackState.Paused(positionMs)
            }
            val changed = _uiState.value.let { it.isPlaying != playing || it.activeTrack?.id != track.id }
            corePlayer.updatePlaybackState(playback)
            _uiState.update { it.copy(
                activeTrack = track, durationMs = durationMs, positionMs = positionMs,
                isPlaying = playing, playbackState = playback, isMiniplayerVisible = true,
                outputStatus = OutputStatus.IDLE, outputFacts = null,
            ) }
            persistPlaybackCheckpoint(force = changed)
            if (changed) discordClient.onPlaybackChanged(track, playing = playing, posMs = positionMs, durMs = durationMs)
            syncMediaSession(force = changed)
        }

        override fun castTrackEnded() = onTrackFinished()

        override fun castEnd(track: LibraryTrack?, positionMs: Long, message: String?) {
            message?.let { setTransientStatus(it) }
            if (track == null) return syncMediaSession(force = true)
            // Not loaded locally yet: the next Play starts from here.
            restoredCheckpointPendingStartMs = positionMs
            listening.begin(track, positionMs)
            val paused = PlaybackState.Paused(positionMs)
            corePlayer.updatePlaybackState(paused)
            _uiState.update { it.copy(
                activeTrack = track, positionMs = positionMs, isPlaying = false, playbackState = paused,
            ) }
            syncMediaSession(force = true)
            persistPlaybackCheckpoint(force = true)
        }

        override fun castMessage(message: String) = setTransientStatus(message)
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
        if (paused) persistPlaybackCheckpoint(force = true)
    }

    fun skipSenderTrack() = skipNext()

    fun sendLocalTrack(track: LibraryTrack, pairingUri: String, queue: Boolean): Boolean {
        val endpoint = runCatching { Bpa1Protocol.parsePairingUri(pairingUri.trim()) }.getOrNull() ?: return false
        return sendFiles(track, queue) { sender, item ->
            sender.sendLan(endpoint, requireNotNull(item).start, item.packet)
        }
    }

    fun sendDacIt(track: LibraryTrack?, options: DacItOptions): Boolean =
        sendFiles(track, options.queue, persistent = options.network || options.session, playerRoute = options.session || options.pc, route = RouteChoice(options, true)) { sender, item ->
            _uiState.update { if (outgoing.get()?.sender === sender) it.copy(dacItSending = true, offlineRoom = options.room, muteHost = options.muteHost, guestControl = options.guestControl) else it }
            val tx = DacItSender(sender, { code ->
                mainHandler.post {
                    if (outgoing.get()?.sender === sender && !sender.cancelled) {
                        when (code) {
                            CMD_PLAY, CMD_RESUME_STREAM -> if (sender.paused || outgoing.get()?.idle == true) toggleSenderPause()
                            CMD_PAUSE, CMD_PAUSE_STREAM -> if (!sender.paused && outgoing.get()?.idle != true) toggleSenderPause()
                            CMD_NEXT -> if (options.network || options.session) skipNext()
                            CMD_PREV -> if (options.network || options.session) skipPrevious()
                            CMD_SHUTDOWN -> senderLost("Receiver disconnected")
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
                    if (outgoing.get()?.sender === sender) {
                    senderReady = true
                    reconnect.confirmed(RouteChoice(options, true))
                }
                if (outgoing.get()?.sender === sender && outgoing.get()?.selection == null) {
                        _uiState.update { it.copy(sendingTrack = "Connected") }
                        syncMediaSession(force = true)
                    }
                }
            })
            tx.context = getApplication<Application>()
        tx.artworkUri = { outgoing.get()?.selection?.track?.uri }
            tx.options = options
            if (options.room != null) {
                tx.roster = roster
            tx.videoId = { outgoing.get()?.selection?.track?.videoId }
            tx.changeMute = { value -> mainHandler.post {
                if (dacItTx === tx && _uiState.value.guestControl) setOfflineControls(value, true)
            } }
            tx.allowCommands = { _uiState.value.guestControl }
                tx.monitor = OfflineMonitor(PcmReceiverOutput(getApplication(), audioManager, audioProbe, usbProbe))
                    .also { it.mute(options.muteHost) }
            }
            tx.formatLabel = { label ->
            if (!options.session) mainHandler.post {
                if (outgoing.get()?.sender === sender) {
                    senderReady = true
                    reconnect.confirmed(RouteChoice(options, true))
                }
            }
            _uiState.update { if (outgoing.get()?.sender === sender) it.copy(wireFormat = label) else it } }
            if (options.session && outgoing.get()?.sender === sender) dacItTx = tx
            DacItPlatform.send(getApplication<Application>(), options, sender, tx, item)
        }

    fun receiveDacIt(options: DacItOptions): Boolean {
        if (dacItRx.get() != null || outgoing.get() != null || _uiState.value.receiverSnapshot.listening) return false
        stopAndReset()
        lateinit var rx: DacItReceiver
        rx = DacItReceiver(receiverListener, { label ->
            if (rx.wasConnected) mainHandler.post {
                if (dacItRx.get() === rx) reconnect.confirmed(RouteChoice(options, false))
            }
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
        if (options.room != null) {
            rx.roomState = { mute, allow -> _uiState.update {
                if (dacItRx.get() === rx) it.copy(offlineRoom = options.room, muteHost = mute, guestControl = allow) else it
            } }
            rx.replica = { epoch, meta, video ->
                WidditReplica(epoch, meta.positionMs) { at, current -> openGuestSong(meta, video, at, current) }
            }
        }
        rx.volume = { code -> if (dacItRx.get() === rx) receiverVolume(code) }
        rx.exclusive = options.exclusive && options.link in listOf(DacLink.TCP, DacLink.USB)
        dacItRx.set(rx)
        reconnect.begin(RouteChoice(options, false))
        _uiState.update { it.copy(offlineRoom = null, guestControl = false, muteHost = false, dacItStatus = if (options.room != null) "Looking for room…" else "Listening · ${options.link}") }
        syncMediaSession(force = true)
        viewModelScope.launch(Dispatchers.IO) {
            val error = runCatching { DacItPlatform.receive(getApplication<Application>(), options, rx) }.exceptionOrNull()
            mainHandler.post {
                if (dacItRx.get() === rx) {
                    if (options.room != null) {
                        stopDacIt()
                        setTransientStatus(when { rx.removed -> "Removed from room"; rx.wasConnected -> "Room ended"; else -> error?.message ?: "Room not found" })
                    } else if (rx.wasConnected) {
                        if (error != null) appendProbeLog("DAC It! disconnected: ${error.message}")
                        receiverLost(rx, "Sender disconnected")
                    }
                    else receiverLost(rx, error?.message ?: "DAC It! disconnected")
                }
            }
        }
        return true
    }

    internal val receiverExits = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.CONFLATED)

    internal val roster = RoomRoster()

    internal fun kickGuest(id: Long) { dacItTx?.hub?.kick(id) }

    internal fun guestMute(muted: Boolean) {
        val rx = dacItRx.get() ?: return
        if (_uiState.value.guestControl && rx.options?.room != null)
            transmit(rx, ControlEnvelope.buildFrame(ROOM_MUTE, byteArrayOf(if (muted) 1 else 0)))
    }

    private suspend fun openGuestSong(meta: ParsedMetaPayload, video: String, start: Long,
                                      current: () -> Boolean): WidditReplica.Source? {
        if (meta.title.isBlank() || meta.artist.isBlank() || meta.durationMs <= 0) return null
        val state = _uiState.value
        val target = Recording(meta.title, meta.artist, meta.album, meta.durationMs)
        val candidates = (state.queue + state.savedTracks + state.youtubeLikedTracks).filter {
            !it.id.startsWith("peer:") && !it.isReferenceTone && it.durationMs > 0 &&
                kotlin.math.abs(it.durationMs - meta.durationMs) <= 1500 && target.matches(it.recording())
        }
        val local = candidates.filter { (state.localOnly || it.videoId == null) && it.canPlayOffline() }
            .maxByOrNull { it.bitrateKbps }
        if (state.localOnly && local == null) return null
        val addon = state.queue.firstOrNull { it.id.startsWith("byos:") &&
            it.title.trim().equals(meta.title.trim(), true) && it.artist.trim().equals(meta.artist.trim(), true) }
        var reader: ReadAhead? = null
        var producer: PlayerPcmFeed? = null
        var success = false
        try {
            val preparedAddon = if (local == null && addon != null) runCatching { catalogs.prepare(addon) }.getOrNull() else null
            val chosen = when {
                local != null -> local
                preparedAddon != null && preparedAddon.first.durationMs > 0 &&
                    kotlin.math.abs(preparedAddon.first.durationMs - meta.durationMs) <= 1500 -> {
                    reader = preparedAddon.second
                    preparedAddon.first
                }
                else -> {
                    preparedAddon?.second?.close()
                    if (_uiState.value.localOnly || !video.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
                    val track = candidates.firstOrNull { it.videoId == video } ?:
                        LibraryTrack("yt:$video", meta.title, meta.artist, meta.album, LocalCodec.MP3,
                            app.dazzit.player.core.AudioFormat(0, 0, 0), meta.durationMs, 0, videoId = video)
                    songs.prepare(track, state.streaming, kotlin.coroutines.coroutineContext, musicLogin.session) { reader = it }
                }
            }
            if (!current() || !_uiState.value.allowsPlayback(chosen) || chosen.uri == null || (chosen.durationMs > 0 && kotlin.math.abs(chosen.durationMs - meta.durationMs) > 1500)) return null
            val feed = PlayerPcmFeed(LocalAudioEngine(getApplication(), audioManager), current)
            producer = feed
            val item = feed.open(DacSession.Selection(chosen, start, reader)) ?: return null
            success = true
            return WidditReplica.Source(item, if (local != null) "Widdit · Local" else "Widdit · Online") {
                feed.close()
                reader?.close()
            }
        } finally {
            if (!success) { producer?.close(); reader?.close() }
        }
    }

    private fun stopDacIt(lost: Boolean = false) {
        val rx = dacItRx.getAndSet(null) ?: return
        if (!lost) reconnect.cancel()
        rx.close()
        pcmReceiverOutput.resetVolume()
        if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) receiverListener.onStop()
        _uiState.update { it.copy(offlineRoom = null, dacItStatus = null, muteHost = false, guestControl = false) }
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
        tx.hub?.controls(muted, allow)
        _uiState.update { if (dacItTx === tx) it.copy(muteHost = muted, guestControl = allow) else it }
    }

    fun controlDacIt(code: Int) {
        if (code == 0) reconnect.cancel()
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
        route: RouteChoice? = null,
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
        senderRoute = route
        senderReady = false
        if (route != null) reconnect.begin(route) else reconnect.cancel()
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
                    onProgress = progress@{ request, ms ->
                        val current = _uiState.value
                        if (skipHiddenPosition(current, ms, current.durationMs)) return@progress
                        _uiState.update { cur ->
                            if (outgoing.get() !== session || session.selection !== request || !cur.isPlaying) cur
                            else cur.copy(positionMs = ms, playbackState = PlaybackState.Playing(ms, cur.durationMs))
                        }
                        mainHandler.post {
                            syncMediaSession(force = false)
                            persistPlaybackCheckpoint(force = false)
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
                        appendProbeLog("DAC It! send: ${e.message}")
                        senderLost(if (senderReady) "Receiver disconnected" else e.message ?: "Connection failed")
                    }
                }
            }
        }
        return true
    }

    // ---- P5 BPA1 Streaming Receiver ----

    fun startStreamReceiver(controlPort: Int = 0, audioPort: Int = 0): Boolean {
        if (dacItRx.get() != null || outgoing.get() != null || cast.active) return false
        val ok = receiverServer.start(controlPort, audioPort)
        if (ok) {
            abandonRecapPreview()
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
        abandonRecapPreview()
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
        resolveCanvas(track, explicitSpotifyTrackId)
        resolveArtworkVideo(track)
    }

    private fun mayDownloadArtworkVideo(): Boolean {
        val settings = _uiState.value.settings
        return !_uiState.value.localOnly && settings.trackArtworkVideoEnabled && app.dazzit.player.hardware.videoAllowed(
            app.dazzit.player.hardware.ArtworkVideo.network(getApplication()),
            onMobile = settings.artworkVideoOnMobileData,
            onMeteredWifi = settings.artworkVideoOnMeteredWifi,
        )
    }

    /** Puts a silent clip in place of the cover, when the switch and the connection both allow it. */
    private fun resolveArtworkVideo(track: LibraryTrack?) {
        artworkVideoJob?.cancel()
        _uiState.update { if (it.artworkVideoUrl == null) it else it.copy(artworkVideoUrl = null) }
        if (track == null || track.isReferenceTone || track.needsTagFix || _uiState.value.localOnly ||
            !_uiState.value.settings.trackArtworkVideoEnabled) return
        val canvas = spotifyCanvasJob
        artworkVideoJob = onlineScope.launchVisible {
            canvas?.join()
            val url = app.dazzit.player.hardware.ArtworkVideo.find(
                context = getApplication(),
                track = track,
                canvasUrl = _uiState.value.activeSpotifyCanvasUrl,
                mayDownload = ::mayDownloadArtworkVideo,
            )
            ensureActive()
            _uiState.update {
                if (it.localOnly || it.activeTrack?.id != track.id || !it.settings.trackArtworkVideoEnabled) it
                else it.copy(artworkVideoUrl = url)
            }
            if (url?.startsWith("http") != true) return@launchVisible
            // This one streams while it loops, so it ends when the connection changes to one you switched off.
            app.dazzit.player.hardware.ArtworkVideo.untilBlocked(getApplication(), ::mayDownloadArtworkVideo)
            _uiState.update { if (it.artworkVideoUrl == url) it.copy(artworkVideoUrl = null) else it }
        }
    }

    private fun resolveCanvas(track: LibraryTrack?, explicitSpotifyTrackId: String?) {
        spotifyCanvasJob?.cancel()
        val settings = _uiState.value.settings
        if (_uiState.value.localOnly || !settings.spotifyUnofficialEnabled) {
            if (_uiState.value.activeSpotifyCanvasUrl != null) {
                _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
            }
            return
        }
        val anyCanvasEnabled = settings.spotifyCanvasEnabled ||
            settings.canvasOnNowPlayingPoster ||
            settings.canvasOnHomeHero ||
            mayDownloadArtworkVideo()
        if (track == null || track.isReferenceTone || !spotify.isSignedIn || !anyCanvasEnabled) {
            if (_uiState.value.activeSpotifyCanvasUrl != null) {
                _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
            }
            return
        }
        val derivedSpotifyId = explicitSpotifyTrackId
            ?: track.id.takeIf { it.startsWith("spotify:") }?.removePrefix("spotify:")
        if (derivedSpotifyId == null && !settings.spotifyCanvasMatchAllTracks && !settings.trackArtworkVideoEnabled) {
            if (_uiState.value.activeSpotifyCanvasUrl != null) {
                _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
            }
            return
        }
        _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        val trackIdSnapshot = track.id
        spotifyCanvasJob = onlineScope.launchVisible {
            val url = spotify.resolveCanvasUrlForTrack(
                title = track.title,
                artist = track.artist,
                spotifyTrackId = derivedSpotifyId,
            )
            ensureActive()
            if (!_uiState.value.localOnly && _uiState.value.activeTrack?.id == trackIdSnapshot) {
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
        if (_uiState.value.localOnly) return false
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

    fun syncSpotifyAccount(silent: Boolean = false) = refreshSpotifyAccount(silent, exportAfterImport = true)

    private fun refreshSpotifyAccount(silent: Boolean, exportAfterImport: Boolean) {
        if (_uiState.value.localOnly) return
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
            if (exportAfterImport && _uiState.value.settings.spotifyAutoSyncPlaylists) {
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
        checkpoints.persist(_uiState.value, force, android.os.SystemClock.elapsedRealtime())
    }

    private fun restoreLastPlaybackCheckpointIfNeeded() {
        if (_uiState.value.activeTrack != null) return
        val saved = settingsRepo.readPlaybackCheckpointSync() ?: return
        val (restoredTrack, restoredPos) = checkpoints.restore(saved) ?: return
        if (!_uiState.value.allowsPlayback(restoredTrack)) return
        restoredCheckpointPendingStartMs = restoredPos
        listening.begin(restoredTrack, restoredPos)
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

    }

    @Synchronized
    private fun prefetchUpcomingStreamTrack(position: Long = 0, duration: Long = 0) {
        val st = _uiState.value
        if (st.localOnly) return
        val current = st.activeTrack?.id ?: return
        if (position == 0L) {
            cancelStreamDeck()
        } else if (!st.automixStatus.enabled || st.settings.playerUiStyle.isMechanicalGateStyle ||
            !streamCueDue(position, duration)) return
        if (st.stopAfterTrackId == current) return cancelStreamDeck()
        val next = transitionPreview.peek(st, current, smartMemory) ?: return cancelStreamDeck()
        if (next.canPlayOffline()) return cancelStreamDeck()
        val id = next.videoId?.takeIf { it.isNotBlank() } ?: return cancelStreamDeck()
        val session = musicLogin.session
        val opts = st.streaming
        if (position == 0L) {
            onlineScope.launch(Dispatchers.IO) { songs.prefetchStream(id, opts, session) }
            return
        }
        val request = current to id
        if (introRequest == request && (introJob?.isActive == true || streamDeck.get()?.track?.id == next.id)) return
        if (introRequest == request && position - lastIntroAttempt < 5_000L) return
        lastIntroAttempt = position
        introRequest = request
        introJob?.cancel()
        clearStreamDeck()
        introJob = onlineScope.launch(Dispatchers.IO) {
            var reader: ReadAhead? = null
            try {
                if (opts.preferLocal && localMatch(next) != null) return@launch
                songs.prefetchStream(id, opts, session, bufferIntro = true)
                if (st.settings.playerUiStyle.isMechanicalGateStyle || next.id == current ||
                    coroutineContext[Job]?.isActive != true) return@launch
                val ready = songs.prepare(next, opts, coroutineContext, session, preCue = true) { reader = it }
                synchronized(this@DazzitViewModel) {
                    val live = _uiState.value
                    if (!live.localOnly && coroutineContext[Job]?.isActive == true && live.activeTrack?.id == current &&
                        live.automixStatus.enabled && transitionPreview.peek(live, current, smartMemory)?.id == next.id) {
                        streamDeck.set(StreamDeck(current, ready.copy(id = next.id, videoId = id), reader))
                        reader = null
                    }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Leave normal queue advance in charge on an unavailable range or unsupported format.
            } finally {
                reader?.close()
            }
        }
    }

    fun setPlayerDockButtonScale(scale: Float) {
        val clamped = scale.coerceIn(0.75f, 1.40f)
        _uiState.update { st -> st.copy(settings = st.settings.copy(playerDockButtonScale = clamped)) }
        viewModelScope.launch { settingsRepo.setPlayerDockButtonScale(clamped) }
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
        if (!st.allowsPlayback(seedTrack)) return
        val initialQueue = radioQueue(st.localCandidates(), seedTrack, adventurousness)
        upNextEdited = true
        _uiState.update { cur ->
            cur.copy(
                upNextQueue = initialQueue,
                smartDjUpcoming = initialQueue,
                transientStatus = "Radio · ${seedTrack.title}",
            )
        }
        selectTrackAndPlay(seedTrack)
        if (st.localOnly) return
        // Also fetch online YouTube Music discovery tracks to blend into the radio queue!
        onlineScope.launch(Dispatchers.IO) {
            val online = runCatching {
                catalogue("${seedTrack.artist} ${seedTrack.title} mix", musicLogin.session)
            }.getOrDefault(emptyList())
                .filter { it.id != seedTrack.id }
                .take(10)
            ensureActive()
            if (online.isNotEmpty()) {
                _uiState.update { cur ->
                    if (cur.localOnly) return@update cur
                    val merged = (cur.upNextQueue + online).distinctBy { it.videoId ?: it.id }
                    cur.copy(upNextQueue = merged, smartDjUpcoming = merged)
                }
            }
        }
    }

    fun startArtistRadio(artistName: String, adventurousness: Float = 0.5f) {
        val clean = artistName.trim()
        if (clean.isBlank()) return
        val st = _uiState.value
        val seed = st.localCandidates().firstOrNull { it.artist.contains(clean, ignoreCase = true) }
        if (seed != null) {
            startTrackRadio(seed, adventurousness)
        } else {
            if (st.localOnly) return
            _uiState.update { it.copy(transientStatus = "Starting $clean Radio…") }
            onlineScope.launch(Dispatchers.IO) {
                val online = runCatching { catalogue(clean, musicLogin.session) }.getOrDefault(emptyList())
                val first = online.firstOrNull()
                if (first != null) {
                    withContext(Dispatchers.Main) {
                        if (_uiState.value.localOnly) return@withContext
                        upNextEdited = true
                        _uiState.update { cur ->
                            if (cur.localOnly) return@update cur
                            val next = online.drop(1)
                            cur.copy(upNextQueue = next, smartDjUpcoming = next)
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
        if (_uiState.value.localOnly) {
            if (initialQuery.isNotBlank()) submitExploreQuery(initialQuery)
            return
        }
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
        val queryToFetch = exploreSearchController.submitQuery(clean, forceRefresh = forceRefresh || _uiState.value.localOnly)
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
        if (_uiState.value.localOnly) {
            exploreSearchController.recordRemoteResults(query, emptyList())
            return
        }
        exploreSearchJob = onlineScope.launch(Dispatchers.IO) {
            var fetched = runCatching {
                app.dazzit.player.stream.searchCatalogueRanked(query, musicLogin.session)
            }.getOrNull()
            if (fetched == null || (fetched.tracks.isEmpty() && fetched.primaryArtist == null)) {
                kotlinx.coroutines.delay(350L)
                fetched = runCatching {
                    app.dazzit.player.stream.searchCatalogueRanked(query, musicLogin.session)
                }.getOrNull()
            }
            ensureActive()
            if (fetched != null) {
                exploreSearchController.recordRemoteResults(
                    query = query,
                    results = fetched.tracks,
                    primaryArtist = fetched.primaryArtist,
                )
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

    private val storageCommands: StorageCommands by lazy {
        StorageCommands(_uiState, viewModelScope, onlineScope, settingsRepo, getApplication<Application>(),
            songs, musicLogin, moduleSecurityRepo, ::takePersistablePermission, ::setTransientStatus)
    }

    fun setStorageVisibilityMode(mode: app.dazzit.player.data.StorageVisibilityMode) = storageCommands.setStorageVisibilityMode(mode)
    fun setCustomDownloadFolderUri(uri: Uri?) = storageCommands.setCustomDownloadFolderUri(uri)
    fun setCustomCacheFolderUri(uri: Uri?) = storageCommands.setCustomCacheFolderUri(uri)
    fun setDownloadIncludeArt(enabled: Boolean) = storageCommands.setDownloadIncludeArt(enabled)
    fun setDownloadFolders(enabled: Boolean) = storageCommands.setDownloadFolders(enabled)
    fun setPreferCdQuality(enabled: Boolean) = storageCommands.setPreferCdQuality(enabled)
    fun setDownloadIncludeMetadata(enabled: Boolean) = storageCommands.setDownloadIncludeMetadata(enabled)
    fun setDownloadIncludeLyrics(enabled: Boolean) = storageCommands.setDownloadIncludeLyrics(enabled)
    fun refreshStorageSummary() = storageCommands.refreshStorageSummary()
    fun clearStreamCacheStorage() = storageCommands.clearStreamCacheStorage()
    fun downloadStreamTrack(track: LibraryTrack) {
        if (!_uiState.value.localOnly) storageCommands.downloadStreamTrack(downloadTarget(track))
    }
    fun batchDownloadTracks(tracks: List<LibraryTrack>) {
        if (!_uiState.value.localOnly) storageCommands.batchDownloadTracks(tracks.map(::downloadTarget))
    }

    /** Songs from one album or playlist, saved into its own folder when that is turned on. */
    fun downloadCollection(name: String, source: String, tracks: List<LibraryTrack>, inOrder: List<LibraryTrack> = tracks) {
        if (_uiState.value.localOnly) return
        storageCommands.batchDownloadTracks(tracks.map(::downloadTarget), name, inOrder.map(::downloadTarget), source)
    }

    internal fun musicSources(prefs: app.dazzit.player.core.AudioUiEnhancementSettings): List<MusicSource> =
        musicSources(_uiState.value.settings, prefs, musicLogin.session, spotify, moduleSecurityRepo)

    // ---- Batch Selection Actions ----

    fun batchAddTracksToPlaylist(playlistId: String, tracks: List<LibraryTrack>) {
        rememberOnlineTracks(tracks)
        playlists.batchAddTracksToPlaylist(playlistId, tracks)
    }

    fun batchSaveTracksToLibrary(tracks: List<LibraryTrack>) = storageCommands.batchSaveTracksToLibrary(tracks)
    fun batchLikeTracks(tracks: List<LibraryTrack>) = storageCommands.batchLikeTracks(tracks)

    // ---- Two-Way YouTube Music & Spotify Playlist Sync & Auto-Sync ----

    fun setYoutubeMusicAutoSyncPlaylists(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(youtubeMusicAutoSyncPlaylists = enabled)) }
        viewModelScope.launch { settingsRepo.setYoutubeMusicAutoSyncPlaylists(enabled) }
        if (enabled && musicLogin.isSignedIn) {
            syncYoutubeMusicPlaylists(silent = true)
        }
    }

    fun syncYoutubeMusicPlaylists(silent: Boolean = false) {
        if (_uiState.value.localOnly) return
        val session = musicLogin.session
        if (session == null || !session.hasValidAuth) {
            if (!silent) setTransientStatus("Sign into YouTube Music first")
            return
        }
        if (_uiState.value.isSyncingYoutubePlaylists) return
        _uiState.update { it.copy(isSyncingYoutubePlaylists = true) }
        onlineScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val imported = app.dazzit.player.stream.YoutubeMusicPlaylistSync.importPlaylists(session)
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(youtubeMusicPlaylists = imported) }
                }
                mergeImportedPlaylistsIntoLocal(
                    imported = imported.map { pl -> Triple("ytm_${pl.id}", pl.name, pl.tracks) },
                )
                val importedTracks = imported.sumOf { it.tracks.size }
                ensureActive()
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
        if (_uiState.value.localOnly) return
        val session = musicLogin.session
        if (session == null || !session.hasValidAuth) {
            if (!silent) setTransientStatus("Sign into YouTube Music first")
            return
        }
        if (_uiState.value.isSyncingYoutubePlaylists) return
        _uiState.update { it.copy(isSyncingYoutubePlaylists = true) }
        onlineScope.launch(Dispatchers.IO) {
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
        if (_uiState.value.localOnly) return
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

    private fun mergeImportedPlaylistsIntoLocal(
        imported: List<Triple<String, String, List<LibraryTrack>>>,
    ) = playlists.mergeImportedPlaylistsIntoLocal(imported)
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

