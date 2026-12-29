package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.stream.dacit.*
import app.dazzit.player.stream.*
import app.dazzit.player.stream.spotify.SpotifyManager
import android.app.Application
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
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.EarmaginationEngine
import app.dazzit.player.core.EarmaginationState
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackObserver
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartPlaylist
import app.dazzit.player.core.smart.SmartSessionMemory
import android.content.Intent
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.data.DeviceEqBinding
import app.dazzit.player.data.LibraryIndexRepository
import app.dazzit.player.data.LibraryIndexState
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.ListeningStatsRepository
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
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.updateCassetteSimulationHistory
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
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.hardware.AudioProbe
import app.dazzit.player.hardware.DismissedDiagnosticsState
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.PcmReceiverOutput
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.hardware.PlaybackSessionTransport
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.hardware.SmartDjVoice
import app.dazzit.player.hardware.UiSoundEngine
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.InterfaceSoundLimiter
import app.dazzit.player.sound.blocksUiSounds
import app.dazzit.player.sound.interfaceSoundAllowed
import app.dazzit.player.sound.interfaceSoundsBlockedByOutput
import app.dazzit.player.hardware.UsbDirectPcmSink
import app.dazzit.player.hardware.UsbProbe
import app.dazzit.player.ui.components.PrimaryNavTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

internal fun LibraryTrack.recording() = Recording(title, artist, album, durationMs)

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

    internal val settingsStore get() = settingsRepo
    internal val corePlayer = DazzitCorePlayer()
    internal val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    internal val audioProbe = AudioProbe(audioManager)
    internal val localEngine = LocalAudioEngine(application, audioManager)
    @Volatile internal var directMain: java.lang.ref.WeakReference<UsbDirectPcmSink>? = null

    internal fun directUsbId() = directMain?.get()?.takeIf { it.isNativeTransportActive }?.deviceId
        ?: localEngine.directDsdDeviceId

    internal fun androidMainPorts(): Set<Int> {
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
    internal val smartDjVoice = SmartDjVoice(application)
    private val castDelegate = lazy {
        app.dazzit.player.stream.cast.CastController(getApplication<Application>(), viewModelScope, castHost())
    }
    internal val cast: app.dazzit.player.stream.cast.CastController by castDelegate
    internal val castActive get() = castDelegate.isInitialized() && cast.active

    val initialBootTab: PrimaryNavTab = settingsRepo.readInitialBootTabName().let { saved ->
        PrimaryNavTab.entries.firstOrNull { it.name == saved } ?: PrimaryNavTab.HOME
    }
    internal val statsRepo = ListeningStatsRepository(application)
    internal val libraryIndexRepo = LibraryIndexRepository(application)
    private val playlistRepo = PlaylistRepository(application)
    private val playlistWriteLock = Mutex()
    private val playlistWrites = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    internal val playlists by lazy {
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
    internal val linkedTrackStore by lazy {
        app.dazzit.player.data.LinkedTrackStore(java.io.File(application.filesDir, "linked_playlist_tracks.json"))
    }
    internal val linkImport by lazy {
        LinkImportCommands(viewModelScope, _uiState, { playlists }, { spotify },
            { musicLogin.session }, ::keepOnlineTracks)
    }
    internal val moduleSecurityRepo by lazy { ModuleSecurityRepository(application) }
    private val scrobbleDelegate = lazy { ScrobbleManager(application) }
    internal val scrobbleManager by scrobbleDelegate
    private val discordDelegate = lazy { DiscordPresenceClient(application) }
    internal val discordClient by discordDelegate
    internal var appliedDiscordConfig: DiscordPresenceConfig? = null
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
    private val widditDelegate = lazy {
        app.dazzit.player.integrations.widdit.WidditSessionController(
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
    }
    val widditController by widditDelegate

    internal val scanMutex = Mutex()
    internal var scanJob: Job? = null
    internal var lyricsJob: Job? = null
    internal var spotifyCanvasJob: Job? = null
    internal var artworkVideoJob: Job? = null
    internal var renegotiationJob: Job? = null
    internal var conflictScanJob: Job? = null
    internal var duplicateScanJob: Job? = null
    internal var batchEnrichJob: Job? = null
    internal var autoEnrichJob: Job? = null
    private var mechanicalGateJob: Job? = null
    private var sleepTimerJob: Job? = null
    internal var nextMechanicalGateToken: Long = 1L
    internal var isPlayerScreenExpanded: Boolean = false
    internal var restoredCheckpointPendingStartMs: Long? = null
    internal data class RecapPreviewSession(
        val token: Long,
        val previewTrack: LibraryTrack,
        var snapshot: RecapPlaybackSnapshot,
        var finished: Boolean = false,
    )
    internal val _recapStoryAudioState = MutableStateFlow<RecapStoryAudioState>(RecapStoryAudioState.Idle)
    val recapStoryAudioState: StateFlow<RecapStoryAudioState> = _recapStoryAudioState.asStateFlow()
    internal var recapPreviewSession: RecapPreviewSession? = null
    internal var recapPreviewToken: Long = 0L
    private val checkpoints = PlaybackCheckpoints(settingsRepo::savePlaybackCheckpoint)
    private val upNextStore = UpNextStore(java.io.File(application.filesDir, "up_next.json"), checkpoints)
    internal val unreadable = UnreadableTracks()
    internal var upNextEdited = false
    private val dismissedDiagnostics by lazy {
        java.util.concurrent.atomic.AtomicReference(MetadataAndArtResolver.loadDismissedState(application))
    }
    internal var dismissedDiagnosticsState: DismissedDiagnosticsState
        get() = dismissedDiagnostics.get()
        set(value) = dismissedDiagnostics.set(value)
    internal val customLrcUris = mutableMapOf<String, Uri>()
    internal var indexState = LibraryIndexState()
    internal val statsPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal var approvedDac: Int? = null
    internal var pendingNative: Pair<LibraryTrack?, Int>? = null
    internal var visible = false
    private var settingsReady = false
    private var libraryIndexReady = false
    private var playlistsReady = false
    private var playlistsRestored = false
    private var spotifyHydrationReady = false
    private var accountSyncStarted = false
    internal var askedOnOpen = false
    internal var awaitingPermission = false
    internal var permissionGeneration = 0
    private var initialUsbScanDone = false
    internal val usbProbe: UsbProbe = UsbProbe(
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

    internal var smartMemory = SmartSessionMemory()
    private val playHistory = mutableListOf<LibraryTrack>()
    internal var smartDjMoodPivot = 0
    internal val listening = PlaybackProgress { track, delta ->
        if (track.videoId == null || _uiState.value.settings.mergeListeningStats) {
            val date = LocalDate.now().toString()
            statsPersistScope.launch { statsRepo.recordListeningDuration(track, delta, date) }
        }
    }
    private var lastAppliedDeviceType: OutputDeviceType? = null
    @Volatile private var lastSessionSyncMs: Long = 0L

    internal val mainHandler = Handler(Looper.getMainLooper())
    // Ignore the initial device snapshot. An explicit USB launch is an attach event.
    private var connectedDac: Int? = usbProbe.playbackDeviceId()
    private var pendingConnect = false

    fun onUsbLaunch() {
        pendingConnect = true
        maybePromptForUsb()
    }

    internal var senderRoute: RouteChoice? = null
    internal var senderReady = false
    internal val reconnect: DacItReconnect by lazy {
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

    internal fun senderLost(message: String) {
        val prior = senderRoute
        val confirmed = senderReady
        stopStreamSender(lost = true)
        setTransientStatus(message)
        if (prior != null) reconnect.lost(prior, confirmed)
    }

    internal fun receiverLost(rx: DacItReceiver, message: String) {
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
            if (!st.isPlaying && st.activeTrack != null && !castActive) {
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
                if (castActive) return@post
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
                if (castActive) return@post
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

    internal val onlineScope = OnlineSessionScope(viewModelScope)
    internal val musicLogin = app.dazzit.player.stream.MusicLogin(application, onlineScope)
    internal val muzoConnect = app.dazzit.player.stream.MuzoConnect(application, onlineScope)
    val songs: SongCache = SongCache(application) { refreshSavedSongCount() }
    internal val exploreSearchController = ExploreSearchSessionController()
    val exploreSearchState: StateFlow<ExploreSearchSessionState> = exploreSearchController.state
    internal var exploreSearchJob: Job? = null
    @Volatile internal var dacItTx: DacItSender? = null
    internal val dacItRx = java.util.concurrent.atomic.AtomicReference<DacItReceiver?>(null)
    internal val outgoing = java.util.concurrent.atomic.AtomicReference<DacSession?>(null)
    internal val _uiState = MutableStateFlow(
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
    internal val replacements = application.getSharedPreferences("track_replacements", Context.MODE_PRIVATE)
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
            _uiState.update { it.copy(outputStatus = if (castActive) OutputStatus.IDLE else status) }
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

    internal var songReader: ReadAhead? = null
    internal var serverBytes: ServerBytes? = null
    internal val catalogs by lazy {
        app.dazzit.player.stream.CatalogAudio(moduleSecurityRepo, getApplication<Application>().cacheDir) { entry ->
            val settings = _uiState.value.settings
            !_uiState.value.localOnly && settings.webModulesEnabled && settings.addonSources.sources.any {
                it.enabled && it.id == entry.id && it.url == entry.url
            }
        }
    }

    internal suspend fun refreshCatalog(entry: AddonSourceEntry): String {
        val tracks = withContext(Dispatchers.IO) { catalogs.load(entry) }
        val prefix = "byos:${entry.id}:"
        _uiState.update { state ->
            state.copy(queue = state.queue.filterNot { it.id.startsWith(prefix) } + tracks)
        }
        return "${tracks.size} tracks available in Library"
    }

    internal fun dropCatalog(id: String) {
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

    internal var streamJob: Job? = null
    internal var resumeSource: Pair<String, Long>? = null

    internal val pcmReceiverOutput by lazy {
        PcmReceiverOutput(getApplication(), audioManager, audioProbe, usbProbe)
    }

    internal val playbackDsp by lazy { PlaybackDsp(corePlayer, localEngine, pcmReceiverOutput, impulses) }
    private val impulses by lazy {
        app.dazzit.player.core.dsp.ImpulseLibrary(java.io.File(getApplication<Application>().filesDir, "impulses"))
    }
    private val _impulseNames = MutableStateFlow<List<String>>(emptyList())
    val impulseNames: StateFlow<List<String>> = _impulseNames.asStateFlow()

    internal val receiverListener = createReceiverListener()

    internal val receiverServer: Bpa1ReceiverServer by lazy {
        Bpa1ReceiverServer(context = getApplication(), listener = receiverListener)
    }

    private val startupExceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, _ ->
        // Never allow a non-fatal startup background failure to crash the app or trap the splash screen.
        _uiState.update { if (it.isStartupReady) it else it.copy(isStartupReady = true) }
    }

    internal val streamDeck = java.util.concurrent.atomic.AtomicReference<StreamDeck?>()
    internal val mixClaims = app.dazzit.player.stream.MixStreamClaims()
    private var introRequest: Pair<String, String>? = null
    private var lastIntroAttempt = 0L
    private var introJob: Job? = null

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
                kotlinx.coroutines.flow.combine(AppPowerPolicy.visible, _uiState) { visible, state ->
                    visible && state.isStartupReady && !state.isScanningLibrary
                }.first { it }
                if (indexState.includeAllStorage || indexState.folderEntries.isNotEmpty()) {
                    scanLibrary(app.dazzit.player.data.LibraryScanDepth.QUICK)
                }
            }
        }
    }

    init {
        app.dazzit.player.stream.DiscoveryFilter.load(application)
        app.dazzit.player.net.SecureDns.failureListener = ::setTransientStatus
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { app.dazzit.player.hardware.JapaneseDictionary.init(application) }
        }
        runCatching { corePlayer.setObserver(observer) }
        runCatching { UiSoundEngine.init(application) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { app.dazzit.player.core.UnavailableTracksStore.ensureLoaded(application) }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { app.dazzit.player.core.EasyEqPrefs.ensureLoaded(application) }
            }
            app.dazzit.player.core.EasyEqPrefs.state.collect { syncDspChain() }
        }
        // Keep uiState.automixStatus synced live the instant the user flips Live Mixxit! ON/OFF
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { app.dazzit.player.data.DixxitMixStore.ensureAutoPrefsLoaded(getApplication()) }
            }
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
            withContext(Dispatchers.IO) {
                runCatching { app.dazzit.player.core.SpeakerAutoEqEngine.ensureLoaded(application) }
            }
            app.dazzit.player.core.SpeakerAutoEqEngine.state.collect { syncDspChain() }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { app.dazzit.player.data.Iso226LoudnessPrefs.ensureLoaded(application) }
            }
            app.dazzit.player.data.Iso226LoudnessPrefs.state.collect { syncDspChain() }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { app.dazzit.player.data.LookaheadLimiterPrefs.ensureLoaded(application) }
            }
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
            val modules = withContext(Dispatchers.IO) { moduleSecurityRepo }
            var previousSettings: UserSettings? = null
            settingsRepo.settingsFlow.collect { settings ->
                val enableBindings = !settingsReady || !_uiState.value.settings.autoSwitchEqByDevice
                PerformanceTelemetry.setEnabled(settings.performanceTelemetryEnabled)
                if (previousSettings?.customLrcUris != settings.customLrcUris) {
                    settings.customLrcUris.forEach { (id, uriStr) ->
                        runCatching { Uri.parse(uriStr) }.getOrNull()?.let { customLrcUris[id] = it }
                    }
                }
                modules.allowLocalHttp = settings.allowLocalHttpForModules
                if (previousSettings?.addonSources != settings.addonSources) {
                    settings.addonSources.normalized().sources.forEach { src ->
                        modules.ensureModuleRegistered(src.id, src.url)
                    }
                }
                previousSettings = settings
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
                        try {
                            spotify.hydrateIfEnabledAsync()
                            _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                        }
                    }
                    spotifyHydrationReady = true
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
            val modules = withContext(Dispatchers.IO) { moduleSecurityRepo }
            modules.snapshot.collect { snap ->
                _uiState.update { it.copy(moduleSecurity = snap) }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            // Client constructors open encrypted stores. Keep them off the splash path.
            val manager = withContext(Dispatchers.IO) { scrobbleManager }
            val st = _uiState.value
            manager.updateConfig(if (st.localOnly) ScrobbleConfig() else st.settings.scrobbleConfig)
            manager.status.collect { scrobbleSnap ->
                _uiState.update { it.copy(scrobbleStatus = scrobbleSnap) }
            }
        }
        viewModelScope.launch(startupExceptionHandler) {
            val client = withContext(Dispatchers.IO) { discordClient }
            updateDiscordConfig(_uiState.value.settings)
            client.status.collect { discordSnap ->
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
            observeScheduledRescans()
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
        if (!settingsReady || !libraryIndexReady || !playlistsRestored || !spotifyHydrationReady || accountSyncStarted) return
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
        app.dazzit.player.core.AbCompareSessionBus.onApplyBypassAllEq = null
        app.dazzit.player.core.AbCompareSessionBus.onSwapTrackAtPosition = null
        if (castDelegate.isInitialized()) cast.release()
        cancelStreamDeck()
        reconnect.close()
        stopDacIt()
        stopStreamSender()
        persistPlaybackCheckpoint(force = true)
        listening.flush()
        if (discordDelegate.isInitialized()) discordClient.disconnect()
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
        if (widditDelegate.isInitialized()) widditController.leaveOrEndRoom()
        AppPowerPolicy.setPlaying(false)
        corePlayer.close()
        playlistWrites.close()
        super.onCleared()
    }

    // ---- Now Playing & Transport ----

    internal val playbackQueue by lazy { PlaybackQueue(_uiState, transitionPreview) }
    internal val dixxitStore by lazy { app.dazzit.player.data.DixxitMixStore.fromContext(getApplication()) }
    internal val transitionPreview = TransitionPreview()
    internal var automixBpmJob: Job? = null

    internal val mixStyles = app.dazzit.player.core.MixStyleSelector()
    @Volatile internal var readyOutro: Pair<String, app.dazzit.player.core.VocalStemPreRenderer.CachedOutroStem>? = null

    internal val automixBridge = createAutomixBridge()

    @Synchronized
    internal fun cancelStreamDeck() {
        introRequest = null
        introJob?.cancel()
        clearStreamDeck()
    }

    private fun clearStreamDeck() {
        streamDeck.getAndSet(null)?.close()
    }

    internal val gaplessBridge = createGaplessBridge()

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

    internal fun localMatch(track: LibraryTrack): LibraryTrack? {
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

    internal fun scheduleMiniplayerMechanicalGate(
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

    fun addAndPlayUri(uri: Uri) = addAndPlayUriImpl(uri)

    fun addUrisToLibrary(uris: List<Uri>) = addUrisToLibraryImpl(uris)

    fun addFolderToLibrary(treeUri: Uri, depth: LibraryScanDepth) = addFolderToLibraryImpl(treeUri, depth)

    fun removeFolderFromLibrary(uriString: String) = removeFolderFromLibraryImpl(uriString)

    fun setWidditDisplayName(name: String) {
        val clean = name.trim().take(32)
        _uiState.update { it.copy(settings = it.settings.copy(widditDisplayName = clean)) }
        widditController.syncDisplayName(clean)
        viewModelScope.launch { settingsRepo.setWidditDisplayName(clean) }
    }

    fun scanLibrary(depth: LibraryScanDepth) = scanLibraryImpl(depth)

    fun scanAllStorage(depth: LibraryScanDepth) = scanAllStorageImpl(depth)

    fun playPlaylist(playlist: SmartPlaylist) = playPlaylistImpl(playlist)

    fun playTrackList(tracks: List<LibraryTrack>, startIndex: Int = 0, shuffle: Boolean = false) = playTrackListImpl(tracks, startIndex, shuffle)

    fun playNext(track: LibraryTrack) = enqueue(track, first = true)
    fun enqueueTrack(track: LibraryTrack) = enqueue(track, first = false)

    fun playFromUpNext(index: Int) = playFromUpNextImpl(index)
    fun removeFromUpNext(index: Int) = removeFromUpNextImpl(index)
    fun moveUpNext(fromIndex: Int, toIndex: Int) = playbackQueue.moveUpNext(fromIndex, toIndex)
    fun clearUpNext() = clearUpNextImpl()

    fun removeTrackFromLibrary(track: LibraryTrack) = removeTrackFromLibraryImpl(track)

    // ---- Custom Local Playlists ----

    fun createPlaylist(name: String, initialTracks: List<LibraryTrack> = emptyList()) = createPlaylistImpl(name, initialTracks)

    internal fun rememberOnlineTracks(tracks: List<LibraryTrack>) = rememberOnlineTracksImpl(tracks)

    internal val isAppVisible: Boolean get() = visible

    /** Adds the playing song to the chosen quick-add playlist, without any UI. */
    internal fun quickAddActiveTrack(): app.dazzit.player.core.QuickAddOutcome = quickAddActiveTrackImpl()

    fun renamePlaylist(playlistId: String, newName: String) = playlists.renamePlaylist(playlistId, newName)

    fun toggleLikeTrack(track: LibraryTrack? = _uiState.value.activeTrack) = toggleLikeTrackImpl(track)

    fun deletePlaylist(playlistId: String) = deletePlaylistImpl(playlistId)

    fun addTrackToPlaylist(playlistId: String, track: LibraryTrack) = addTrackToPlaylistImpl(playlistId, track)

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) = playlists.removeTrackFromPlaylist(playlistId, trackId)

    fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) = playlists.moveTrackInPlaylist(playlistId, fromIndex, toIndex)

    fun importPlaylistUri(uri: Uri) = importPlaylistUriImpl(uri)

    fun exportPlaylistToUri(
        playlistName: String,
        tracks: List<LibraryTrack>,
        format: PlaylistFormat,
        targetUri: Uri,
    ) = exportPlaylistToUriImpl(playlistName, tracks, format, targetUri)

    // ---- Lyrics ----

    fun loadLrcFileForActiveTrack(lrcUri: Uri) = loadLrcFileForActiveTrackImpl(lrcUri)

    fun refreshLyricsForActiveTrack() = refreshLyricsForActiveTrackImpl()

    fun searchLyricsWithMetadata(title: String, artist: String, album: String) = searchLyricsWithMetadataImpl(title, artist, album)

    fun startSmartDj(seedTracks: List<LibraryTrack>? = null, moodPivotDelta: Int = 0) = startSmartDjImpl(seedTracks, moodPivotDelta)

    fun pivotSmartDj() = pivotSmartDjImpl()

    /**
     * Safely pauses playback only if actively playing — reads live StateFlow so Compose callers
     * (such as Iz Dazz It? snippet timers) never accidentally resume playback via stale closures.
     */
    fun pauseIfPlaying() = pauseIfPlayingImpl()

    fun stopQuizPlayback() {
        // A pending stream can start after the quiz has closed, before isPlaying becomes true.
        streamJob?.cancel()
        cancelMechanicalGate()
        pauseIfPlaying()
    }

    fun syncRecapStoryAudio(topStatId: String?, muted: Boolean, paused: Boolean) = syncRecapStoryAudioImpl(topStatId, muted, paused)

    fun exitRecapStoryAudio(allowResume: Boolean) = exitRecapStoryAudioImpl(allowResume)

    internal fun pauseForOutputLoss(pauseEnabled: Boolean = true) {
        if (castActive || outgoing.get() != null || dacItRx.get() != null) return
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
        if (castActive && _uiState.value.activeTrack != null) return cast.togglePlayPause()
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

        if (active != null && state.isPlaying && !state.isMechanicalGatePending && !castActive &&
            !state.settings.playerUiStyle.isMechanicalGateStyle && state.automixStatus.enabled &&
            state.playbackMode != PlaybackMode.REPEAT_ONE && !bypassMechanicalGate
        ) {
            val next = gaplessBridge.peekNextCandidate(active.id)
            if (next != null && localEngine.requestManualMix(active.id, next.trackId)) return
        }
        advancePlayback(manual = true, bypassMechanicalGate = bypassMechanicalGate)
    }

    internal fun recordPlayHistoryTrack(track: LibraryTrack) {
        playHistory.removeAll { it.id == track.id }
        playHistory.add(track)
        while (playHistory.size > 50) {
            playHistory.removeAt(0)
        }
    }

    internal fun maybeRememberCassetteSimulationPosition(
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
        if (castActive) {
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
        if (castDelegate.isInitialized()) cast.release()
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

    internal fun maybeSpeakDjTransition(cue: String) {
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

    internal fun onTrackFinished() {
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

    internal fun advancePlayback(manual: Boolean, bypassMechanicalGate: Boolean = false, failedTrack: LibraryTrack? = null) {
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

    internal fun markQueueStopped() {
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

    internal fun syncMediaSession(force: Boolean) {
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
            castActive -> "Casting"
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

    private fun updateDiscordConfig(settings: UserSettings) {
        if (!discordDelegate.isInitialized()) return
        val saved = settings.discordPresenceConfig
        val config = if (settings.homeFeedMode == HomeFeedMode.LOCAL) saved.copy(enabled = false) else saved
        if (config == appliedDiscordConfig) return
        runCatching {
            discordClient.updateConfig(config)
            appliedDiscordConfig = config
        }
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
        if (scrobbleDelegate.isInitialized()) {
            runCatching { scrobbleManager.updateConfig(if (local) ScrobbleConfig() else settings.scrobbleConfig) }
        }
        updateDiscordConfig(settings)
        if (!local) {
            if (wasLocal && settingsReady && settings.spotifyUnofficialEnabled) {
                spotify.hydrateIfEnabled()
                _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
            }
            return
        }
        if (wasLocal) return
        linkImport.reset()
        if (castDelegate.isInitialized()) cast.enterLocalMode()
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
        casting = castDelegate.isInitialized() && (cast.active || cast.state.value.blocksUiSounds()),
        peerSession = outgoing.get() != null || dacItRx.get() != null ||
            (widditDelegate.isInitialized() && widditController.state.value.room != null),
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

    fun setAddonSources(config: AddonSourcesConfig) = setAddonSourcesImpl(config)

    fun moveAddonSource(id: String, delta: Int) = moveAddonSourceImpl(id, delta)

    fun toggleAddonSource(id: String, enabled: Boolean) = toggleAddonSourceImpl(id, enabled)

    fun setAllowLocalHttpForModules(enabled: Boolean) = setAllowLocalHttpForModulesImpl(enabled)

    fun addAddonSourceByUrl(rawUrl: String): AddonSourceEntry? = addAddonSourceByUrlImpl(rawUrl)

    fun installWebModuleByUrl(
        rawUrl: String,
        permissionConfirmed: Boolean = false,
        onResult: (Result<AddonSourceEntry>) -> Unit = {},
    ) = installWebModuleByUrlImpl(rawUrl, permissionConfirmed, onResult)

    fun removeAddonSource(id: String) = removeAddonSourceImpl(id)

    fun probeAddonSource(entry: AddonSourceEntry, onResult: (String) -> Unit = {}) = probeAddonSourceImpl(entry, onResult)

    fun setModuleHostAllowed(moduleId: String, hostname: String, allowed: Boolean): Boolean = setModuleHostAllowedImpl(moduleId, hostname, allowed)

    fun clearModuleAuditLog(moduleId: String) = clearModuleAuditLogImpl(moduleId)

    // ---- Scrobbling (Last.fm / Libre.fm / ListenBrainz) ----

    fun setScrobbleConfig(config: ScrobbleConfig) = setScrobbleConfigImpl(config)

    fun connectAudioscrobbler(
        service: ScrobbleServiceType,
        username: String,
        password: String,
        apiKey: String,
        apiSecret: String,
        onResult: (Result<String>) -> Unit = {},
    ) = connectAudioscrobblerImpl(service, username, password, apiKey, apiSecret, onResult)

    fun connectListenBrainz(token: String, onResult: (Result<String>) -> Unit = {}) = connectListenBrainzImpl(token, onResult)

    fun disconnectScrobbleService(service: ScrobbleServiceType) = disconnectScrobbleServiceImpl(service)

    fun flushScrobbleQueue() = flushScrobbleQueueImpl()

    // ---- Discord Custom Rich Presence ----

    fun setDiscordPresenceConfig(config: DiscordPresenceConfig) = setDiscordPresenceConfigImpl(config)

    fun setDiscordGatewayToken(token: String) = setDiscordGatewayTokenImpl(token)

    fun disconnectDiscord() = disconnectDiscordImpl()

    fun clearLyricsCache() {
        viewModelScope.launch(Dispatchers.IO) {
            LyricsResolver.clearOnlineCache(getApplication())
            _uiState.update { it.copy(transientStatus = "Lyrics cache cleared") }
        }
    }

    // ---- Hardware & USB DAC Probe ----

    fun pingCore() = pingCoreImpl()

    fun cycleVerificationCheck(itemId: String) = cycleVerificationCheckImpl(itemId)

    fun resetVerificationChecklist() = resetVerificationChecklistImpl()

    fun buildVerificationReport(): String = buildVerificationReportImpl()

    fun scanOutputs() = scanOutputsImpl()

    fun tryBitPerfect(rate: Int?) = tryBitPerfectImpl(rate)

    fun clearBitPerfect() = clearBitPerfectImpl()

    fun readUsbDescriptors(takeover: Boolean) = readUsbDescriptorsImpl(takeover)

    fun playUsbTestTone(rate: Int, bits: Int, useFeedback: Boolean) = playUsbTestToneImpl(rate, bits, useFeedback)

    fun setAllowDopFallback(enabled: Boolean) = setAllowDopFallbackImpl(enabled)

    fun setUsbTakeoverEnabled(enabled: Boolean) = setUsbTakeoverEnabledImpl(enabled)

    fun readUsbHardwareVolume() = readUsbHardwareVolumeImpl()

    fun setUsbHardwareVolumeDb(gainDb: Float) = setUsbHardwareVolumeDbImpl(gainDb)

    fun setUsbHardwareMute(muted: Boolean) = setUsbHardwareMuteImpl(muted)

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

    fun setSmartLyricSyncEnabled(enabled: Boolean) = setSmartLyricSyncEnabledImpl(enabled)

    fun toggleSmartLyricModel(modelId: String, checked: Boolean) = toggleSmartLyricModelImpl(modelId, checked)

    fun downloadSmartLyricModel(info: app.dazzit.player.core.SmartLyricModelInfo) = downloadSmartLyricModelImpl(info)

    fun importSmartLyricModel(info: app.dazzit.player.core.SmartLyricModelInfo, uri: android.net.Uri) = importSmartLyricModelImpl(info, uri)

    fun deleteSmartLyricModel(modelId: String) = deleteSmartLyricModelImpl(modelId)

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

    fun setOnlineMetadataAndArtEnabled(enabled: Boolean) = setOnlineMetadataAndArtEnabledImpl(enabled)

    fun setLyricsSaveDestination(destination: LyricsSaveDestination) = setLyricsSaveDestinationImpl(destination)

    fun scanMetadataConflicts() = scanMetadataConflictsImpl()

    fun approveMetadataConflict(trackId: String) = approveMetadataConflictImpl(trackId)

    fun rejectMetadataConflict(trackId: String) = rejectMetadataConflictImpl(trackId)

    fun massApproveMetadataConflicts() = massApproveMetadataConflictsImpl()

    fun massRejectMetadataConflicts() = massRejectMetadataConflictsImpl()

    fun scanPotentialDuplicates() = scanPotentialDuplicatesImpl()

    fun approveDuplicateGroup(groupId: String, keepTrackId: String) = approveDuplicateGroupImpl(groupId, keepTrackId)

    fun rejectDuplicateGroup(groupId: String) = rejectDuplicateGroupImpl(groupId)

    fun massCleanPotentialDuplicates() = massCleanPotentialDuplicatesImpl()

    fun massRejectPotentialDuplicates() = massRejectPotentialDuplicatesImpl()

    fun applyRepairMetadataAndCover(
        track: LibraryTrack,
        title: String,
        artist: String,
        album: String,
        newCoverBytes: ByteArray?,
        newCoverUrl: String?,
    ) = applyRepairMetadataAndCoverImpl(track, title, artist, album, newCoverBytes, newCoverUrl)

    fun startBatchEnrichMatchedSongs(
        includeLyrics: Boolean,
        includeCover: Boolean,
        includeMetadata: Boolean,
        skipExisting: Boolean,
    ) = startBatchEnrichMatchedSongsImpl(includeLyrics, includeCover, includeMetadata, skipExisting)

    fun cancelBatchEnrich() = cancelBatchEnrichImpl()

    // Player-owned local file only. No system capture or change to the local output route.

    fun stopStreamSender() = stopStreamSender(lost = false)

    // ---- DAC It! sender and room controls ----

    fun toggleSenderPause() = toggleSenderPauseImpl()

    fun skipSenderTrack() = skipNext()

    fun sendLocalTrack(track: LibraryTrack, pairingUri: String, queue: Boolean): Boolean = sendLocalTrackImpl(track, pairingUri, queue)

    fun sendDacIt(track: LibraryTrack?, options: DacItOptions): Boolean = sendDacItImpl(track, options)

    fun receiveDacIt(options: DacItOptions): Boolean = receiveDacItImpl(options)

    internal val receiverExits = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.CONFLATED)

    internal val roster = RoomRoster()

    internal fun kickGuest(id: Long) { dacItTx?.hub?.kick(id) }

    internal fun guestMute(muted: Boolean) = guestMuteImpl(muted)

    fun setOfflineControls(muted: Boolean, allow: Boolean) = setOfflineControlsImpl(muted, allow)

    fun controlDacIt(code: Int) = controlDacItImpl(code)

    internal val remoteWriter = Dispatchers.IO.limitedParallelism(1)

    fun sendLocalTrackUsb(track: LibraryTrack, device: android.hardware.usb.UsbDevice, token: String, queue: Boolean): Boolean = sendLocalTrackUsbImpl(track, device, token, queue)

    // ---- P5 BPA1 Streaming Receiver ----

    fun startStreamReceiver(controlPort: Int = 0, audioPort: Int = 0): Boolean = startStreamReceiverImpl(controlPort, audioPort)

    fun stopStreamReceiver() = stopStreamReceiverImpl()

    fun rotateStreamPairingToken() = rotateStreamPairingTokenImpl()

    fun disconnectStreamPeer() = disconnectStreamPeerImpl()

    fun refreshStreamNetworkAndUsb() = refreshStreamNetworkAndUsbImpl()

    fun attachUsbAccessoryForStream() = attachUsbAccessoryForStreamImpl()

    // ---- Spotify Integration (sp_dc + client-token, Pathfinder GraphQL, canvaz-cache) ----

    fun completeSpotifySignIn(
        rawCookieOrSpDc: String,
        accessToken: String? = null,
        clientId: String? = null,
        expiresAtMs: Long = 0L,
    ): Boolean = completeSpotifySignInImpl(rawCookieOrSpDc, accessToken, clientId, expiresAtMs)

    fun syncSpotifyAccount(silent: Boolean = false) = refreshSpotifyAccount(silent, exportAfterImport = true)

    fun signOutSpotify() = signOutSpotifyImpl()

    fun clearSpotifyCanvasCache() = clearSpotifyCanvasCacheImpl()

    fun setSpotifyCanvasEnabled(enabled: Boolean) = setSpotifyCanvasEnabledImpl(enabled)

    fun setSpotifyCanvasMatchAllTracks(enabled: Boolean) = setSpotifyCanvasMatchAllTracksImpl(enabled)

    fun setSpotifyCanvasOpacity(opacity: Float) = setSpotifyCanvasOpacityImpl(opacity)

    fun setSpotifyAutoSyncPlaylists(enabled: Boolean) = setSpotifyAutoSyncPlaylistsImpl(enabled)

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
    internal fun prefetchUpcomingStreamTrack(position: Long = 0, duration: Long = 0) {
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
            val duration = minutes.toLong() * 60_000L
            val deadline = android.os.SystemClock.uptimeMillis() + duration
            // The deadline always runs. Minute-by-minute labels only matter on screen.
            withTimeoutOrNull(duration) {
                AppPowerPolicy.visible.collectLatest { shown ->
                    if (!shown) return@collectLatest
                    while (true) {
                        val left = deadline - android.os.SystemClock.uptimeMillis()
                        if (left <= 0L) break
                        val minutesLeft = ((left + 59_999L) / 60_000L).toInt()
                        _uiState.update { it.copy(sleepTimerRemainingMinutes = minutesLeft) }
                        delay((left - 1L) % 60_000L + 1L)
                    }
                }
            }
            if (_uiState.value.isPlaying) {
                togglePlayPause(bypassMechanicalGate = true)
            }
            _uiState.update { it.copy(sleepTimerRemainingMinutes = null, transientStatus = "Sleep timer paused playback") }
        }
    }

    fun startTrackRadio(seedTrack: LibraryTrack, adventurousness: Float = 0.5f) = startTrackRadioImpl(seedTrack, adventurousness)

    fun startArtistRadio(artistName: String, adventurousness: Float = 0.5f) = startArtistRadioImpl(artistName, adventurousness)

    // ---- Persistent Explore Search Session ----

    fun adoptExploreInitialQuery(initialQuery: String) = adoptExploreInitialQueryImpl(initialQuery)

    fun updateExploreDraft(draft: String) = updateExploreDraftImpl(draft)

    fun submitExploreQuery(raw: String, forceRefresh: Boolean = false) = submitExploreQueryImpl(raw, forceRefresh)

    fun updateExploreScroll(index: Int, offset: Int) = updateExploreScrollImpl(index, offset)

    fun clearExploreSearch() = clearExploreSearchImpl()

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

    fun setYoutubeMusicAutoSyncPlaylists(enabled: Boolean) = setYoutubeMusicAutoSyncPlaylistsImpl(enabled)

    fun syncYoutubeMusicPlaylists(silent: Boolean = false) = syncYoutubeMusicPlaylistsImpl(silent)

    fun exportPlaylistsToYoutubeMusic(silent: Boolean = false) = exportPlaylistsToYoutubeMusicImpl(silent)

    fun exportPlaylistsToSpotify(silent: Boolean = false) = exportPlaylistsToSpotifyImpl(silent)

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
