package app.dazzit.player.ui

import app.dazzit.player.stream.Bpa1ReceiverServer
import app.dazzit.player.stream.MatchFailures
import app.dazzit.player.stream.StreamAttempt
import app.dazzit.player.stream.playbackRefusalMessage
import app.dazzit.player.stream.StreamConnection
import app.dazzit.player.stream.connect
import app.dazzit.player.stream.isTerminalProviderRefusal
import app.dazzit.player.stream.ReadAhead
import app.dazzit.player.stream.Recording
import app.dazzit.player.stream.SongCache
import app.dazzit.player.stream.StreamDeck
import app.dazzit.player.stream.StreamPreloads
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.stream.searchCatalogueRanked
import app.dazzit.player.stream.likedMusic
import app.dazzit.player.stream.dacit.CMD_PAUSE
import app.dazzit.player.stream.dacit.CMD_PLAY
import app.dazzit.player.stream.dacit.DacItOptions
import app.dazzit.player.stream.dacit.DacItReceiver
import app.dazzit.player.stream.dacit.DacItReconnect
import app.dazzit.player.stream.dacit.DacItSender
import app.dazzit.player.stream.dacit.DacLink
import app.dazzit.player.stream.dacit.RoomRoster
import app.dazzit.player.stream.dacit.RouteChoice
import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.stream.spotify.SpotifyManager
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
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
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourcesConfig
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
import app.dazzit.player.hardware.AudioProbe
import app.dazzit.player.hardware.DismissedDiagnosticsState
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.PcmReceiverOutput
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.hardware.PlaybackSessionTransport
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.hardware.SmartDjVoice
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.InterfaceSoundLimiter
import app.dazzit.player.hardware.UsbDirectPcmSink
import app.dazzit.player.hardware.UsbProbe
import app.dazzit.player.ui.components.PrimaryNavTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

class DazzitViewModel internal constructor(
    application: Application,
    openStreamConnection: StreamConnection,
) : PlayerSettingsModel(application) {
    constructor(application: Application) : this(application, ::connect)

    init {
        AppPowerPolicy.initialize(application)
        app.dazzit.player.core.stems.StemPacks.initialize(application)
    }

    internal val settingsStore get() = settingsRepo
    internal val stemWork by lazy {
        app.dazzit.player.core.stems.StemWork(
            getApplication<Application>(), viewModelScope,
            { uiState.value.settings.stemAnyTime }, { uiState.value.activeTrack?.id },
        )
    }
    internal val corePlayer = DazzitCorePlayer()
    internal val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    internal val audioProbe = AudioProbe(audioManager)
    internal val localEngine = LocalAudioEngine(application, audioManager)
    @Volatile internal var usbSession = 0L
    @Volatile internal var pcmRequest: Thread? = null
    @Volatile internal var directMain: java.lang.ref.WeakReference<UsbDirectPcmSink>? = null

    internal fun ownsPcmRequest() = pcmRequest != null && pcmRequest === localEngine.playbackThread &&
        (directMain?.get()?.isNativeTransportActive == true || _uiState.value.playbackState is PlaybackState.Paused)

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
    internal val castDelegate = lazy {
        app.dazzit.player.stream.cast.CastController(getApplication<Application>(), viewModelScope, castHost())
    }
    internal val cast: app.dazzit.player.stream.cast.CastController by castDelegate
    internal val castActive get() = castDelegate.isInitialized() && cast.active

    val initialBootTab: PrimaryNavTab = settingsRepo.readInitialBootTabName().let { saved ->
        PrimaryNavTab.entries.firstOrNull { it.name == saved } ?: PrimaryNavTab.HOME
    }
    internal val statsRepo = ListeningStatsRepository(application)
    internal val libraryIndexRepo = LibraryIndexRepository(application)
    internal val playlistRepo = PlaylistRepository(application)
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
                    _uiState.update { it.copy(statusEvent = statusMessage("Could not save playlists")) }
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
    internal val scrobbleDelegate = lazy { ScrobbleManager(application) }
    internal val scrobbleManager by scrobbleDelegate
    internal val discordDelegate = lazy { DiscordPresenceClient(application) }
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
    internal val widditPlays = WidditPlays()
    internal val widditMatch = WidditRoomMatchState()
    internal var widditMatchJob: Job? = null
    internal var takingWidditRequest = false
    internal var sharedSelection: Long? = null
    @Volatile internal var hostStartPending = false
    internal var guestRequest: app.dazzit.player.integrations.widdit.WidditQueueItem? = null
    internal var guestSelection: Long? = null
    @Volatile internal var guestStartPending = false
    internal var widditPersonalQueue: WidditPersonalQueue? = null
    internal val widditDelegate = lazy {
        app.dazzit.player.integrations.widdit.WidditSessionController(
            context = application,
            scope = viewModelScope,
            getCurrentTrack = {
                val st = _uiState.value
                st.activeTrack.takeIf { st.widditPlayback.canPublish(st.playbackState) && pendingDeckLoad == null && !hostStartPending &&
                    !st.isMechanicalGatePending && st.playbackState !is PlaybackState.RenegotiatingHardware }
            },
            getIsPlaying = { _uiState.value.isPlaying },
            getPositionMs = { _uiState.value.positionMs },
            personalQueueSize = { _uiState.value.upNextQueue.size },
            onRoomChanged = {
                if (it.active && !_uiState.value.widditPlayback.onlineGuest && !_uiState.value.widditPlayback.onlineHost) {
                    if (castDelegate.isInitialized()) cast.stop()
                    leaveStreamForWiddit()
                }
                setWidditPlayback(it.playbackPolicy(), it.room)
            },
            playRequest = { playWidditRequest(it) },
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
    internal var musicVideoSession: app.dazzit.player.stream.MusicVideoSession? = null
    internal val artworkHosts = kotlinx.coroutines.flow.MutableStateFlow(emptySet<Any>())
    internal var renegotiationJob: Job? = null
    internal var conflictScanJob: Job? = null
    internal var duplicateScanJob: Job? = null
    internal var batchEnrichJob: Job? = null
    internal var autoEnrichJob: Job? = null
    private var mechanicalGateJob: Job? = null
    internal var sleepTimerJob: Job? = null
    internal var nextMechanicalGateToken: Long = 1L
    internal var isPlayerScreenExpanded: Boolean = false
    internal var restoredCheckpointPendingStartMs: Long? = null
    internal val startupPlayWish = StartupPlayWish()
    /** Completes once the settings are read and applied. */
    internal val settingsLoaded = kotlinx.coroutines.CompletableDeferred<Unit>()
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
    internal val checkpoints = PlaybackCheckpoints(settingsRepo::savePlaybackCheckpoint)
    internal val upNextStore = UpNextStore(java.io.File(application.filesDir, "up_next.json"), checkpoints)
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
    internal var pendingNative: NativeRequest? = null
    internal var visible = false
    internal var settingsReady = false
    internal var libraryIndexReady = false
    internal var playlistsReady = false
    internal var playlistsRestored = false
    internal var spotifyHydrationReady = false
    internal var accountSyncStarted = false
    internal var askedOnOpen = false
    internal var awaitingPermission = false
    internal var permissionGeneration = 0
    internal var initialUsbScanDone = false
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
                    if (!lostMain && deviceId != (activeUsb ?: connectedDac ?: approvedDac ?: pendingNative?.deviceId)) return@post
                    usbSession++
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
                            statusEvent = if (initialUsbScanDone && st.usbDacName == null) {
                                StatusEvent("USB DAC attached: ${deviceName ?: "UAC2"}")
                            } else {
                                st.statusEvent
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
                            statusEvent = statusMessage("USB DAC disconnected"),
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
    internal val playHistory = mutableListOf<LibraryTrack>()
    /** Outlives [playHistory], so stations don't suggest what was just heard. */
    internal val heardIds = LinkedHashSet<String>()
    internal var smartDjMoodPivot = 0
    internal val listening = PlaybackProgress { track, delta ->
        if (track.videoId == null || _uiState.value.settings.mergeListeningStats) {
            val date = LocalDate.now().toString()
            statsPersistScope.launch { statsRepo.recordListeningDuration(track, delta, date) }
        }
    }
    internal var lastAppliedDeviceType: OutputDeviceType? = null
    @Volatile internal var lastSessionSyncMs: Long = 0L

    internal val mainHandler = Handler(Looper.getMainLooper())
    // Ignore the initial device snapshot. An explicit USB launch is an attach event.
    internal var connectedDac: Int? = usbProbe.playbackDeviceId()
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
    internal fun dacPreferenceKey(): String? = runCatching {
        val id = usbProbe.playbackDeviceId() ?: return@runCatching null
        val manager = getApplication<Application>().getSystemService(Context.USB_SERVICE) as android.hardware.usb.UsbManager
        val device = manager.deviceList.values.firstOrNull { it.deviceId == id } ?: return@runCatching null
        PerDacUsbPrefs.deviceKey(device.vendorId, device.productId, deviceName = device.productName)
    }.getOrNull()

    /** A saved opt-out may restrict access. A remembered DAC cannot turn Direct USB back on. */
    internal fun applySavedDacPreference() {
        val saved = dacPreferenceKey()?.let { PerDacUsbPrefs.loadAll(getApplication<Application>())[it] }
        _uiState.update { it.copy(dacAppVolume = saved?.forceSoftwareVolume == true) }
        if (saved == null) return
        val enabled = _uiState.value.settings.tierBUsbExclusiveEnabled
        if (enabled && !app.dazzit.player.data.directUsbAllowed(enabled, saved.directModeEnabled)) {
            setTierBUsbExclusiveEnabled(false)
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
            pendingConnect = visible || pendingConnect
            askedOnOpen = false
            if (settingsReady) applySavedDacPreference()
            maybePromptForUsb()
        }
    }

    internal var watchingAudioDevices = false
    internal val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            checkDacConnection()
            if (directUsbId() == null) {
                DapDirectOutput.refreshRoute(getApplication(), audioManager)
                refreshActiveOutputDevice(autoApplyEq = true)
            }
            val rules = PlaybackAutoRulesPrefs.load(getApplication())
            val st = _uiState.value
            if (!st.widditPlayback.followsHost && !st.isPlaying && st.activeTrack != null && !castActive) {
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
                transportRevision++
                if (_uiState.value.transportLocked) return@post
                if (bufferingAdvance) return@post
                if (setPendingDeckPlayback(true)) return@post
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
                transportRevision++
                if (_uiState.value.transportLocked) return@post
                if (bufferingAdvance) return@post stopAndReset()
                if (setPendingDeckPlayback(false)) return@post
                if (dacItRx.get() != null) return@post controlDacIt(CMD_PAUSE)
                if (recapPreviewSession != null) {
                    pauseRecapPreview(explicit = true)
                    return@post
                }
                val st = _uiState.value
                if (st.isPlaying) togglePlayPause(bypassMechanicalGate = true)
                else if (st.isMechanicalGatePending) cancelMechanicalGate()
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
            mainHandler.post { if (!_uiState.value.transportLocked) stopAndReset() }
        }

        override fun onInterruption() {
            mainHandler.post {
                if (_uiState.value.widditPlayback.followsHost) {
                    if (_uiState.value.isPlaying) pauseLocallyForFocus()
                } else onPauseFromSession()
            }
        }

        override fun onInterruptionEnded() {
            mainHandler.post {
                if (_uiState.value.widditPlayback.onlineGuest) {
                    widditController.state.value.room?.let { applyWidditRoomSync(it) }
                } else if (!_uiState.value.widditPlayback.followsHost) onPlayFromSession()
            }
        }

        override fun releasesUsbOnFocusLoss() = !castActive &&
            _uiState.value.settings.usbPolicy.release == UsbRelease.FOCUS && directUsbId() != null

        override fun onFocusLost() {
            mainHandler.post {
                if (castActive) return@post
                val state = _uiState.value
                val autoRules = app.dazzit.player.core.PlaybackAutoRulesPrefs.load(getApplication())
                if (state.settings.usbPolicy.release == UsbRelease.FOCUS) {
                    localEngine.focusLost = true
                    if (state.isPlaying && directUsbId() != null) {
                        pauseLocallyForFocus()
                        return@post
                    }
                }
                if (autoRules.pauseOnOtherMediaStart && recapPreviewSession != null) {
                    pauseRecapPreview(explicit = true)
                    setTransientStatus("Paused for other media")
                    return@post
                }
                if (autoRules.pauseOnOtherMediaStart && state.isPlaying) {
                    pauseLocallyForFocus()
                    setTransientStatus("Paused for other media")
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
    @Volatile internal var streamPreloads = StreamPreloads()
        private set
    internal val musicLogin = app.dazzit.player.stream.MusicLogin(application, onlineScope).apply {
        onPlaybackSessionChanged = ::resetStreamSession
    }
    internal val youtubeLikeSync = app.dazzit.player.stream.YoutubeLikeSync(
        application, viewModelScope, musicLogin, openStreamConnection, ::setTransientStatus,
    )
    internal var onYoutubeLikeTap: (String, String, Boolean) -> Unit = youtubeLikeSync::tap
    internal val muzoConnect = app.dazzit.player.stream.MuzoConnect(application, onlineScope)
    private fun playbackLimitKbps(): Int {
        val settings = _uiState.value.settings
        val network = app.dazzit.player.hardware.ArtworkVideo.network(getApplication())
        return if (network == app.dazzit.player.hardware.VideoNetwork.MOBILE) settings.streamQualityCellular.maxBitrateKbps
        else settings.streamQualityWifi.maxBitrateKbps
    }

    val songs: SongCache = SongCache(application, openStreamConnection, ::playbackLimitKbps) { refreshSavedSongCount() }
    internal val exploreSearchController = ExploreSearchSessionController()
    val exploreSearchState: StateFlow<ExploreSearchSessionState> = exploreSearchController.state
    internal var exploreSearchJob: Job? = null
    internal var radioJob: Job? = null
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
    internal val noiseMonitor = DazzhhhMonitor(this)
    /** [uiState] without the position ticks. Its position is stale; pair it with [songPosition]. */
    internal val screenState: Flow<DazzitUiState> =
        _uiState.distinctUntilChanged { shown, next -> next.sameExceptPosition(shown) }
    internal val songPosition: Flow<Long> = _uiState.map { it.positionMs }
    internal val replacements = application.getSharedPreferences("track_replacements", Context.MODE_PRIVATE)
    val matchTarget = MutableStateFlow<LibraryTrack?>(null)
    val spotifyTarget = MutableStateFlow<LibraryTrack?>(null)
    private var repairJob: Job? = null

    internal suspend fun findMatches(
        track: LibraryTrack,
        failures: MatchFailures? = null,
        attempt: StreamAttempt = musicLogin.capture(songs),
    ): List<LibraryTrack> = withContext(Dispatchers.IO) {
        if (_uiState.value.localOnly) return@withContext emptyList()
        val results = searchCatalogueRanked("${track.title} ${track.artist}".trim(), attempt.session, failures, attempt).tracks
            .filter { !it.videoId.isNullOrBlank() }
        attempt.checkCurrent()
        (app.dazzit.player.stream.rankedMatches(track, results) + results).distinctBy { it.videoId }
    }

    internal fun savedMatchId(track: LibraryTrack): String? = replacements.getString(track.id, null)
    internal fun effectiveVideoId(track: LibraryTrack, replacement: String? = savedMatchId(track)): String? =
        if (track.isOfflineDownload()) null else replacement ?: track.videoId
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
        val attempt = musicLogin.capture(songs)
        repairJob = onlineScope.launch {
            var count = 0
            for ((index, track) in missing.withIndex()) {
                setTransientStatus("Checking ${index + 1} of ${missing.size}")
                try {
                    val candidates = findMatches(track, attempt = attempt).filter { it.videoId != track.videoId }
                    val picked = withContext(Dispatchers.IO) {
                        songs.verifiedMatch(track, candidates, state.streaming, attempt) { ensureActive() }
                    } ?: continue
                    attempt.checkCurrent()
                    if (replacements.contains(track.id)) continue
                    replacements.edit().putString(track.id, picked.videoId).apply()
                    store.clearAvailable(getApplication(), track.id, track.videoId)
                    count++
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    attempt.checkCurrent()
                    if (e.isTerminalProviderRefusal()) {
                        setTransientStatus(playbackRefusalMessage(e, attempt.session, musicLogin.session))
                        return@launch
                    }
                }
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
    internal val lyricOffsetPrefs = application.getSharedPreferences("track_lyric_offsets", Context.MODE_PRIVATE)
    internal val perTrackLyricOffsets = PerTrackLyricOffsetStore(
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

    internal fun clearActiveEarmagination() {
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

    internal val observer = object : PlaybackObserver {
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
            _uiState.update { it.copy(statusEvent = statusMessage(message)) }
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
    internal val bufferingAdvance: Boolean
        get() = _uiState.value.playbackState is PlaybackState.Buffering &&
            !castActive && outgoing.get() == null && dacItRx.get() == null &&
            _uiState.value.activeTrack?.id?.startsWith("peer:") == false
    // Main-thread transport commands invalidate older deck animations, even on the same song.
    internal var transportRevision = 0L
    internal var deckLoad: DeckLoad? = null
    internal val pendingDeckLoad: DeckLoad?
        get() = pendingNative?.load ?: deckLoad?.takeIf {
            streamJob?.isActive == true || renegotiationJob?.isActive == true || awaitingPermission
        }

    internal fun setPendingDeckPlayback(resume: Boolean): Boolean {
        if (_uiState.value.transportLocked) return false
        val load = pendingDeckLoad ?: return false
        load.resume = resume
        return true
    }

    internal fun skipFromDeck(delta: Int, resume: Boolean) {
        when {
            delta > 0 -> skipNextImpl(false, delta, resume)
            delta < 0 -> skipPreviousImpl(false, -delta, resume)
        }
    }

    internal var selectionId = 0L
    internal var waitingAdvance: Job? = null
    internal var resumeSource: Pair<String, Long>? = null

    internal val pcmReceiverOutput by lazy {
        PcmReceiverOutput(getApplication(), audioManager, audioProbe, usbProbe)
    }

    internal val playbackDsp by lazy { PlaybackDsp(corePlayer, localEngine, pcmReceiverOutput, impulses) }
    internal val impulses by lazy {
        app.dazzit.player.core.dsp.ImpulseLibrary(java.io.File(getApplication<Application>().filesDir, "impulses"))
    }
    internal val _impulseNames = MutableStateFlow<List<String>>(emptyList())
    val impulseNames: StateFlow<List<String>> = _impulseNames.asStateFlow()

    internal val receiverListener = createReceiverListener()

    internal val receiverServer: Bpa1ReceiverServer by lazy {
        Bpa1ReceiverServer(context = getApplication(), listener = receiverListener)
    }

    internal val startupExceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, _ ->
        // Never allow a non-fatal startup background failure to crash the app or trap the splash screen.
        _uiState.update { if (it.isStartupReady) it else it.copy(isStartupReady = true) }
    }

    internal val streamDeck = java.util.concurrent.atomic.AtomicReference<StreamDeck?>()
    internal val mixClaims = app.dazzit.player.stream.MixStreamClaims()
    internal var introRequest: Pair<String, String>? = null
    internal var lastIntroAttempt = 0L
    internal val stationRequests = StationRequests()
    internal var introJob: Job? = null

    internal var systemVolumeReceiverRegistered = false
    internal val systemVolumeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action != "android.media.VOLUME_CHANGED_ACTION") return
            val stream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
            if (stream == android.media.AudioManager.STREAM_MUSIC || stream == -1) {
                syncSystemStreamVolume()
            }
        }
    }
    internal val systemVolumeObserver = object : android.database.ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            syncSystemStreamVolume()
        }
    }

    private var mediaRescanJob: kotlinx.coroutines.Job? = null

    /** New or removed audio on the device triggers one quiet quick scan after changes settle. */
    internal val mediaLibraryObserver = object : android.database.ContentObserver(mainHandler) {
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
    private fun resetStreamSession() {
        songs.resetSession()
        streamPreloads = StreamPreloads()
        cancelStreamDeck()
        mixClaims.discardPending()
        _uiState.update { it.copy(isSyncingYoutubePlaylists = false, activeDownloadLabel = null) }
    }

    @Synchronized
    internal fun cancelStreamDeck() {
        introRequest = null
        introJob?.cancel()
        clearStreamDeck()
    }

    internal fun clearStreamDeck() {
        streamDeck.getAndSet(null)?.close()
    }

    internal val gaplessBridge = createGaplessBridge()

    fun flushListeningProgress() = listening.flush()

    fun setAppVisible(active: Boolean) {
        AppPowerPolicy.update { it.copy(appVisible = active) }
        if (active) reconnect.start()
        val opening = active && !visible
        if (opening && !awaitingPermission) askedOnOpen = false
        visible = active
        localEngine.backgroundSince = if (active) null else android.os.SystemClock.elapsedRealtime()
        if (!active) {
            pauseRecapPreview(explicit = false)
            listening.flush()
            persistPlaybackCheckpoint(force = true)
            app.dazzit.player.widget.WidgetUpdater.appHidden(getApplication())
        }
        if (opening) maybePromptForUsb()
    }

    internal fun maybePromptForUsb() {
        if (!visible || !settingsReady || askedOnOpen || awaitingPermission || pendingNative != null) return
        val state = _uiState.value
        val attached = pendingConnect
        pendingConnect = false
        if (!state.settings.usbPolicy.promptBeforePlayback(state.settings.tierBUsbExclusiveEnabled, attached)) return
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
        pendingNative = NativeRequest(null, id)
        _uiState.update { it.copy(nativePrompt = true) }
    }

    internal fun configureUsbLaunch(enable: Boolean) {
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
        configureUsbLaunch(policy.launchOnAttach(_uiState.value.settings.tierBUsbExclusiveEnabled))
        if (old.release == UsbRelease.NEVER && policy.release != old.release &&
            _uiState.value.playbackState !is PlaybackState.Paused) localEngine.releaseIdleUsb()
        localEngine.usbPolicy = policy
        _uiState.update { it.copy(settings = it.settings.copy(usbPolicy = policy)) }
        viewModelScope.launch { settingsRepo.setUsbPolicy(policy) }
    }

    fun releaseUsb() {
        usbSession++
        pendingNative = null
        _uiState.update { it.copy(nativePrompt = false) }
        val st = _uiState.value
        val activeUsbPcm = ownsPcmRequest()
        approvedDac = null
        askedOnOpen = true
        awaitingPermission = false
        permissionGeneration++
        if (activeUsbPcm) {
            if (st.activeTrack != null) restoredCheckpointPendingStartMs = st.positionMs
            localEngine.stop()
            directMain = null
            clearDirectFacts()
        }
        localEngine.releaseIdleUsb()
        if (st.activeTrack?.codec?.isDsd() == true) stopAndReset()
        else if (activeUsbPcm && st.isPlaying && st.activeTrack != null) {
            pauseMain(st.activeTrack, st)
        }
        _uiState.update { it.copy(usbLockedRateHz = null, usbSelectedAltSummary = null,
            directDsdPath = null, statusEvent = statusMessage("USB released")) }
    }

    override fun setTierABitPerfectEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(tierABitPerfectEnabled = enabled)) }
        if (!enabled) audioProbe.clearPreferredMixerIfBitPerfect()
        super.setTierABitPerfectEnabled(enabled)
    }

    fun confirmNative(accepted: Boolean) {
        val request = pendingNative ?: return
        val (track, expected) = request
        transportRevision++
        pendingNative = null
        if (track != null) deckLoad = request.approvedLoad(accepted)
        _uiState.update { it.copy(nativePrompt = false) }
        if (!accepted) {
            _uiState.update { it.copy(directDsdPath = if (track == null) it.directDsdPath else "Cancelled", statusEvent = statusMessage("USB request cancelled")) }
            return
        }
        val generation = permissionGeneration
        awaitingPermission = true
        usbProbe.requestPlaybackPermission { id ->
            if (generation != permissionGeneration) return@requestPlaybackPermission
            awaitingPermission = false
            if (track != null && deckLoad !== request.load) return@requestPlaybackPermission
            if (!_uiState.value.settings.tierBUsbExclusiveEnabled) {
                if (track != null) deckLoad = null
                return@requestPlaybackPermission
            }
            if (id == null || id != expected) {
                if (track != null) deckLoad = null
                _uiState.update { it.copy(dsdReport = "USB access denied.", statusEvent = statusMessage("USB access denied. Retry playback.")) }
            } else {
                approvedDac = id
                if (track != null) {
                    unreadable.reset()
                    choose(track, history = false, switching = false, deckLoad = request.load)
                } else setTransientStatus("USB access approved")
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

    fun refreshSavedSongCount() { storageCommands.refreshSavedSongCount() }

    fun refreshYoutubeLikedTracks() {
        if (_uiState.value.localOnly) return
        val attempt = musicLogin.capture(songs)
        val currentSession = attempt.session
        if (currentSession == null || !currentSession.hasValidAuth) {
            _uiState.update { it.copy(youtubeLikedTracks = emptyList()) }
            return
        }
        onlineScope.launch {
            val ytLiked = withContext(Dispatchers.IO) {
                runCatching { likedMusic(currentSession, attempt) }.getOrNull()
            }
            if (attempt.current && ytLiked != null) _uiState.update { it.copy(youtubeLikedTracks = ytLiked) }
        }
    }

    fun clearYoutubeLikedTracks() {
        _uiState.update { it.copy(youtubeLikedTracks = emptyList()) }
    }

    internal fun localMatch(track: LibraryTrack): LibraryTrack? =
        _uiState.value.matchOfflineRecording(track)

    fun switchSource() {
        if (_uiState.value.localOnly) return
        val current = _uiState.value.activeTrack ?: return
        streamJob?.cancel()
        val attempt = musicLogin.capture(songs)
        streamJob = onlineScope.launch {
            var refusal: String? = null
            val alternate = withContext(Dispatchers.IO) {
                if (current.videoId != null) localMatch(current.copy(durationMs = _uiState.value.durationMs))
                else {
                    val target = current.recording()
                    songs.saved().firstOrNull { target.matches(it.recording()) }
                        ?: runCatching { searchCatalogueRanked(current.title + " " + current.artist, attempt.session, open = attempt).tracks }
                            .onFailure { if (it.isTerminalProviderRefusal()) refusal = playbackRefusalMessage(it, attempt.session, musicLogin.session) }
                            .getOrNull()?.firstOrNull { target.matches(it.recording()) }
                }
            }
            if (!attempt.current || _uiState.value.activeTrack?.id != current.id) return@launch
            if (alternate == null) _uiState.update { it.copy(statusEvent = statusMessage(refusal ?: "No match found")) }
            else choose(alternate, false, true)
        }
    }

    private var playerOpenInApp = false
    private var playerOnLockScreen = false

    fun setPlayerExpanded(expanded: Boolean) {
        playerOpenInApp = expanded
        playerVisibilityChanged()
    }

    /** The lock screen shows the same player, so its deck finishes the start animation too. */
    fun setLockPlayerVisible(visible: Boolean) {
        AppPowerPolicy.update { it.copy(lockscreenVisible = visible) }
        playerOnLockScreen = visible
        playerVisibilityChanged()
    }

    internal fun deckCanAnimate(style: PlayerUiStyle, bypass: Boolean, reference: Boolean) =
        waitForDeck(style, bypass, reference, AppPowerPolicy.state.value.screenInteractive, visible, playerOnLockScreen)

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
        if (_uiState.value.transportLocked) return
        if (outgoing.get() != null) return
        if (restoreFromRecapForExplicitPlay()) return
        val st = _uiState.value
        if (!st.isMechanicalGatePending) return
        if (token != null && token != st.mechanicalGateToken) return
        transportRevision++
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
            if (!pcmReceiverOutput.resume()) return
            val resumedState = PlaybackState.Playing(st.positionMs, st.durationMs)
            corePlayer.updatePlaybackState(resumedState)
            _uiState.update { it.copy(isPlaying = true, playbackState = resumedState) }
            if (st.positionMs == 0L) scrobbleManager.onTrackSelected(track, st.durationMs)
            discordClient.onPlaybackChanged(track, playing = true, posMs = st.positionMs, durMs = st.durationMs)
            syncMediaSession(force = true)
            return
        }
        // A song restored at startup is only shown, not loaded. Resuming an empty engine plays nothing.
        if ((track.uri != null || st.playbackState is PlaybackState.Paused) && !track.isReferenceTone &&
            restoredCheckpointPendingStartMs == null && localEngine.tryResume(track.id)
        ) {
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
            if (!guestStartPending) publishGuestCommand()
        } else {
            if (st.playbackState is PlaybackState.Paused && !track.isReferenceTone) {
                restoredCheckpointPendingStartMs = restoredCheckpointPendingStartMs ?: st.positionMs
            }
            selectTrackAndPlay(track, recordInHistory = false, bypassMechanicalGate = true)
        }
    }

    fun cancelMechanicalGate() {
        if (_uiState.value.isMechanicalGatePending) transportRevision++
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
        if (_uiState.value.selectionLocked) return
        unreadable.reset()
        if (recordInHistory) {
            _uiState.update { if (it.playOrder.isEmpty() && !it.libraryRun) it else it.copy(playOrder = emptyList(), libraryRun = false) }
            startFresh()
        }
        choose(track, false, false, bypassMechanicalGate)
    }

    /** A newly chosen song or list is the first one: Previous does not leave it for an unrelated song. */
    internal fun startFresh() {
        _uiState.value.activeTrack?.let(::rememberHeard)
        playHistory.clear()
    }

    private fun rememberHeard(track: LibraryTrack) {
        heardIds.remove(track.id)
        heardIds.add(track.id)
        if (heardIds.size > 50) heardIds.remove(heardIds.first())
    }

    /** Whether a skip has somewhere to go. Players ask before they animate. 1 is next, -1 is previous. */
    fun canSkip(direction: Int): Boolean {
        val state = _uiState.value
        if (state.transportLocked) return false
        if (dacItRx.get() != null) return state.offlineRoom == null || state.guestControl
        if (direction > 0) {
            if (state.widditNext != null) return true
            val from = pendingDeckLoad?.track ?: state.activeTrack
            return state.canStartNextDjSet(manual = true) || nextTrack(state.copy(activeTrack = from), manual = true) {
                state.queue.firstOrNull { it.id != from?.id }
            } != null
        }
        val loading = pendingDeckLoad
        if (loading?.forward == true && state.activeTrack != null) return true
        if (loading == null && state.positionMs > 3000L) return false // Previous only starts this song again.
        return previousDestination(state, loading?.track ?: state.activeTrack, 1, playHistory.toMutableList(), smartMemory) != null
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

    // Only the on-screen heart can request an account change.
    internal fun tapLikeTrack(track: LibraryTrack? = _uiState.value.activeTrack) =
        toggleLikeTrackImpl(track, directTap = true)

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
        if (_uiState.value.widditPlayback.followsHost) return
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
        transportRevision++
        streamJob?.cancel()
        if (!track.id.startsWith("peer:") && !track.isReferenceTone) {
            // Even an already paused stream may now point to a disconnected DAC.
            // Seek and either Play entry point must operate on a freshly opened sink.
            restoredCheckpointPendingStartMs = state.positionMs
            localEngine.invalidateOutput()
            directMain = null
            clearDirectFacts()
        }
        if (state.isPlaying || state.isMechanicalGatePending) pauseMain(track, state)
        setTransientStatus("Paused, output disconnected")
    }

    fun togglePlayPause(bypassMechanicalGate: Boolean = false) = togglePlayPauseImpl(bypassMechanicalGate)

    fun skipNext(bypassMechanicalGate: Boolean = false) = skipNextImpl(bypassMechanicalGate)

    internal fun recordPlayHistoryTrack(track: LibraryTrack) {
        rememberHeard(track)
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

    fun skipPrevious(bypassMechanicalGate: Boolean = false) = skipPreviousImpl(bypassMechanicalGate)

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
        if (_uiState.value.selectionLocked) return
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val chosen = LibraryShuffle.pick(state, smartMemory) ?: return
        _uiState.update {
            it.copy(
                playbackMode = PlaybackMode.SMART_SHUFFLE,
                smartDjActive = false,
                statusEvent = playbackNote("Smart Shuffle: ${chosen.title}"),
            )
        }
        selectTrackAndPlay(chosen)
        _uiState.update { it.copy(libraryRun = true) }
    }

    internal val statusPillPin = androidx.compose.runtime.mutableStateOf<app.dazzit.player.ui.components.StatusPillPin?>(null)

    fun setTransientStatus(message: String?) {
        _uiState.update { it.copy(statusEvent = statusMessage(message)) }
    }

    internal fun clearTransientStatus(expected: StatusEvent) {
        _uiState.update { it.clearStatusIfCurrent(expected) }
    }

    fun dismissMiniplayer() {
        _uiState.update { it.copy(isMiniplayerVisible = false) }
    }

    fun showMiniplayer() {
        _uiState.update { it.copy(isMiniplayerVisible = true) }
    }

    fun seekTo(positionMs: Long) = seekToImpl(positionMs)

    fun stopAndReset() = stopAndResetImpl()

    fun restartTrack() {
        if (_uiState.value.transportLocked) return
        seekTo(0L)
        _uiState.update { it.copy(statusEvent = playbackNote("Restarted")) }
    }

    private fun unregisterSystemVolumeObserver() {
        if (!systemVolumeReceiverRegistered) return
        runCatching { getApplication<Application>().unregisterReceiver(systemVolumeReceiver) }
        runCatching { getApplication<Application>().contentResolver.unregisterContentObserver(systemVolumeObserver) }
        systemVolumeReceiverRegistered = false
    }

    private val usbSystemVolumeChanges = app.dazzit.player.hardware.UsbSystemVolumeChanges()

    internal fun syncSystemStreamVolume() {
        if (audioManager.isVolumeFixed) return
        val max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).coerceIn(0, max)
        val vol01 = (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
        val lowered = usbSystemVolumeChanges.observe(vol01)
        val direct = directMain?.get()?.takeIf { it.isNativeTransportActive }
        if (direct != null) {
            // A repeated Android setting notification must not undo a direct USB gesture.
            if (lowered && vol01 < _uiState.value.volume) setVolumeImpl(vol01)
            return
        }
        if (kotlin.math.abs(_uiState.value.volume - vol01) > 0.001f) {
            localEngine.setVolume(vol01)
            _uiState.update { it.copy(volume = vol01) }
            if (app.dazzit.player.data.Iso226LoudnessPrefs.state.value.enabled) syncDspChain()
        }
        app.dazzit.player.widget.WidgetUpdater.volumeChanged(getApplication())
    }

    fun setVolume(volume01: Float) = setVolumeImpl(volume01)

    fun cyclePlaybackMode(direction: Int = 1) {
        if (_uiState.value.widditPlayback.followsHost) return
        val modes = PlaybackMode.entries
        val cur = _uiState.value.playbackMode.ordinal
        val next = modes[(cur + direction + modes.size) % modes.size]
        smartDjVoice.stopSpeaking()
        localEngine.setDuckGain(1.0f)
        val picks = cycledDjPicks
        cycledDjPicks = emptySet()
        _uiState.update { it.switchMode(next, picks) }
        if (next == PlaybackMode.SMART_DJ) lineUpSmartDj()
        syncMediaSession(force = true)
    }

    /** Songs Smart DJ lined up after the mode button reached it. */
    internal var cycledDjPicks: Set<String> = emptySet()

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
                statusEvent = statusMessage(if (nextId != null) "Playback will stop after selected track" else "Stop-after cleared"),
            )
        }
    }

    fun sortUpNextByAutomixHarmony() {
        viewModelScope.launch { matchUpcomingTracks(automatic = false) }
    }

    internal suspend fun matchUpcomingTracks(automatic: Boolean) {
        val before = _uiState.value
        if (before.upNextQueue.size <= 1 || automatic && before.automixStatus.inMix) return
        val ordered = withContext(Dispatchers.Default) { harmonyOrder(before.upNextQueue, before.activeTrack) }
        if (automatic && (!app.dazzit.player.core.dsp.PureModeGate.allowsProcessing ||
                !_uiState.value.widditPlayback.privateDecks ||
                !app.dazzit.player.data.DixxitMixStore.autoEnabledFlow.value ||
                !app.dazzit.player.data.DixxitMixStore.autoSmartQueueFlow.value)) return
        _uiState.update { it.applyHarmonyOrder(before, ordered, automatic) }
        if (_uiState.value.upNextQueue === ordered && ordered.first().id != before.upNextQueue.first().id) {
            scheduleAutomixBpmAnalysis(before.activeTrack)
        }
    }

    private suspend fun harmonyOrder(queue: List<LibraryTrack>, active: LibraryTrack?): List<LibraryTrack> {
        val profiles = queue.associate { it.uri to app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(it.uri) }
        if (profiles.values.none { it != null }) return queue
        val remaining = queue.toMutableList()
        val ordered = mutableListOf<LibraryTrack>()
        var current = active ?: remaining.removeAt(0).also { ordered.add(it) }
        while (remaining.isNotEmpty()) {
            kotlin.coroutines.coroutineContext.ensureActive()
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
        if (st.widditPlayback.onlineGuest) {
            if (st.stopAfterTrackId != null && st.stopAfterTrackId == st.activeTrack?.id) {
                widditController.leaveOrEndRoom()
                return
            }
            return markQueueStopped()
        }
        val activeId = st.activeTrack?.id
        if (st.stopAfterTrackId != null && activeId != null && st.stopAfterTrackId == activeId) {
            _uiState.update { it.copy(stopAfterTrackId = null, statusEvent = statusMessage("Stopped after track")) }
            markQueueStopped()
            return
        }
        advancePlayback(manual = false)
    }

    internal fun emitTrackTransition(direction: Int, reason: TrackTransitionReason) {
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

    internal fun advancePlayback(
        manual: Boolean,
        bypassMechanicalGate: Boolean = false,
        failedTrack: LibraryTrack? = null,
        steps: Int = 1,
        deckResume: Boolean? = null,
    ) {
        val policy = _uiState.value.widditPlayback
        if (policy.onlineGuest && (!manual || failedTrack != null || policy == WidditPlayback.GUEST)) return
        val shared = takeSharedTrack()
        if (shared != null) {
            val userSkip = manual && failedTrack == null
            if (!userSkip) bufferOnlineAdvance(shared)
            emitTrackTransition(1, if (userSkip) TrackTransitionReason.MANUAL_SKIP else TrackTransitionReason.AUTO_ADVANCE)
            choose(shared, history = true, switching = false, bypassMechanicalGate = bypassMechanicalGate,
                queueAdvance = true, automatic = true, deckLoad = DeckLoad(shared, deckResume ?: true, shared = true))
            return
        }
        var consumed: QueueConsumption? = null
        val from = if (deckResume != null) pendingDeckLoad?.track else null
        val next = playbackQueue.advance(manual, smartMemory, failedTrack?.let { unreadable }, steps, from) { consumed = it }
        if (next == null) {
            if (failedTrack != null) return
            val st = _uiState.value
            if (st.canStartNextDjSet(manual)) {
                startSmartDjImpl(seedTracks = st.queue, moodPivotDelta = 1, deckResume = deckResume)
            } else if (!manual) markQueueStopped()
            else if (st.repeatsOneSong(st.activeTrack?.id)) seekTo(0L)
            return
        }
        // Decoder recovery uses manual queue policy to escape repeat-one, without a user retry.
        val userRequested = manual && failedTrack == null
        if (!userRequested && next.origin == Origin.LIBRARY) _uiState.update { it.copy(libraryRun = true) }
        // Cast replaces the track synchronously, including a receiver-side advance.
        // Publishing an intermediate state here would tear down the playing notification.
        if (!userRequested) bufferOnlineAdvance(next.track)
        if (failedTrack != null) setTransientStatus("Skipped ${failedTrack.title}. The file couldn't be played.")
        emitTrackTransition(
            direction = 1,
            reason = if (userRequested) TrackTransitionReason.MANUAL_SKIP else TrackTransitionReason.AUTO_ADVANCE,
        )
        choose(next.track, history = next.origin != Origin.REPEAT, switching = false,
            bypassMechanicalGate = bypassMechanicalGate, queueAdvance = next.origin != Origin.REPEAT, consumed = consumed,
            automatic = !userRequested,
            deckLoad = when {
                deckResume != null -> DeckLoad(next.track, deckResume)
                _uiState.value.settings.playerUiStyle.isMechanicalGateStyle -> DeckLoad(next.track, true)
                else -> null
            })
    }

    private fun bufferOnlineAdvance(next: LibraryTrack) {
        if (_uiState.value.localOnly || castActive || outgoing.get() != null) return
        if (effectiveVideoId(next) != null || next.id.startsWith("byos:") ||
            app.dazzit.player.stream.server.ServerLinks.isServerTrack(next.id) ||
            (next.uri == null && app.dazzit.player.stream.isCatalogOnlyTrackId(next.id))
        ) finishQueueTrack(PlaybackState.Buffering)
    }

    internal fun markQueueStopped() = finishQueueTrack(PlaybackState.Stopped)

    private fun finishQueueTrack(state: PlaybackState) {
        if (localEngine.mainRoutes == null && !castActive && outgoing.get() == null) clearDirectFacts()
        listening.flush()
        persistPlaybackCheckpoint(force = true)
        // Keep the finished song selected until its replacement has its own output facts.
        corePlayer.updatePlaybackState(state)
        _uiState.update { it.copy(isPlaying = false, playbackState = state) }
        syncMediaSession(force = true)
    }

    // ---- Parametric EQ ----

    internal val equalizer by lazy {
        EqualizerCommands(_uiState, viewModelScope, settingsRepo, { syncDspChain() }, ::syncMediaSession)
    }

    fun toggleEqEnabled(enabled: Boolean) = toggleEqEnabledImpl(enabled)
    fun selectEqPreset(preset: PeqPreset) = selectEqPresetImpl(preset)
    fun updatePreampDb(preampDb: Float) = equalizer.updatePreampDb(preampDb)
    fun applyRecommendedPreamp() = equalizer.applyRecommendedPreamp()
    fun updateBand(index: Int, band: PeqBand) = equalizer.updateBand(index, band)
    fun addBand() = equalizer.addBand()
    fun removeBand(index: Int) = equalizer.removeBand(index)
    fun importPeqText(name: String, text: String) : Boolean = importPeqTextImpl(name, text)
    fun exportCurrentPeqText(): String = equalizer.exportCurrentPeqText()
    fun setGraphicEqEnabled(enabled: Boolean) = setGraphicEqEnabledImpl(enabled)
    fun updateGraphicEqBand(index: Int, gainDb: Float) = equalizer.updateGraphicEqBand(index, gainDb)
    fun applyGraphicEqPreset(gainsDb: List<Float>) = equalizer.applyGraphicEqPreset(gainsDb)
    fun setToneEnabled(enabled: Boolean) = equalizer.setToneEnabled(enabled)
    fun setBassDb(bassDb: Float) = equalizer.setBassDb(bassDb)
    fun setTrebleDb(trebleDb: Float) = equalizer.setTrebleDb(trebleDb)
    fun setDitherMode(mode: DitherMode) = equalizer.setDitherMode(mode)
    fun setDitherSettings(dither: DitherSettings) = equalizer.setDitherSettings(dither)
    fun setTuning432(tuning: Tuning432Settings) {
        if (_uiState.value.widditPlayback.joined) return setTransientStatus("Widdit uses normal speed and pitch")
        equalizer.setTuning432(tuning)
    }
    fun setTubeAmp(tubeAmp: TubeAmpSettings) = equalizer.setTubeAmp(tubeAmp)
    fun setR2rDac(r2rDac: app.dazzit.player.core.dsp.R2rDacSettings) = equalizer.setR2rDac(r2rDac)
    fun setPureMode(enabled: Boolean) = equalizer.setPureMode(enabled)
    internal fun previewRoom(room: app.dazzit.player.core.dsp.Dazzmosphere?) {
        if (_uiState.value.roomPreview == room) return
        _uiState.update { it.copy(roomPreview = room) }
        // A drag or ear comparison only changes an already enabled room.
        // Leave EQ, ReplayGain and hardware negotiation alone on pointer moves.
        val heard = _uiState.value.dspExtras().dazzmosphere
        if (heard.enabled && app.dazzit.player.core.dsp.PcmEffects.globalDazzmosphere.enabled) {
            app.dazzit.player.core.dsp.PcmEffects.globalDazzmosphere = heard
        } else syncDspChain()
    }

    internal fun saveNoise(key: String, value: app.dazzit.player.core.dsp.Dazzhhh) {
        val room = _uiState.value.settings.headphoneRooms[key]
        if (room.compensation.enabled != value.enabled) noiseMonitor.retry(key)
        saveRoom(key, room.copy(compensation = value))
    }

    internal fun saveSeal(key: String, seal: app.dazzit.player.core.dsp.TipSeal) {
        val room = _uiState.value.settings.headphoneRooms[key]
        saveRoom(key, room.copy(ears = room.ears.copy(seal = seal)))
    }

    internal fun saveRoom(key: String, room: app.dazzit.player.core.dsp.Dazzmosphere) {
        val state = _uiState.value
        if (state.roomKey != key) return
        val rooms = state.settings.headphoneRooms.withRoom(key, room)
        _uiState.update { it.copy(settings = it.settings.copy(headphoneRooms = rooms), roomPreview = null) }
        syncDspChain()
        syncMediaSession(force = true)
        viewModelScope.launch { settingsRepo.setHeadphoneRooms(rooms) }
    }

    fun setCrossfeed(level: app.dazzit.player.core.dsp.CrossfeedLevel) = equalizer.setCrossfeed(level)
    fun setImpulse(enabled: Boolean, name: String = _uiState.value.settings.impulseName) = setImpulseImpl(enabled, name)

    fun refreshImpulses() = refreshImpulsesImpl()

    fun importImpulse(uri: Uri, onResult: (String?) -> Unit) = importImpulseImpl(uri, onResult)

    fun deleteImpulse(name: String) = deleteImpulseImpl(name)
    fun setChannelBalance(balance: Float) = equalizer.setChannelBalance(balance)

    fun handleDiscordOAuthRedirect(uri: android.net.Uri?) = handleDiscordOAuthRedirectImpl(uri)

    fun setXmbColorTheme(theme: app.dazzit.player.ui.theme.XmbColorTheme) = appearance.setXmbColorTheme(theme)
    fun setCustomAccent(argb: Long) = appearance.setCustomAccent(argb)
    fun setXmbGradientVariant(variant: app.dazzit.player.ui.theme.XmbGradientVariant) = appearance.setXmbGradientVariant(variant)
    fun setAppUiShell(shell: app.dazzit.player.ui.components.AppUiShell) = appearance.setAppUiShell(shell)
    fun setLibrarySortBy(sortBy: app.dazzit.player.data.LibrarySortBy) = appearance.setLibrarySortBy(sortBy)

    fun setArtworkVideo(enabled: Boolean, preferMusicVideo: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(
            trackArtworkVideoEnabled = enabled, preferMusicVideo = preferMusicVideo,
        )) }
        viewModelScope.launch { settingsRepo.setArtworkVideo(enabled, preferMusicVideo) }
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

    fun setTierBUsbExclusiveEnabled(enabled: Boolean) = setTierBUsbExclusiveEnabledImpl(enabled)

    /** Remembered for the connected DAC only. Takes effect with the next song. */
    fun setDacAppVolume(enabled: Boolean) = setDacAppVolumeImpl(enabled)

    fun setDsdOutputMode(mode: DsdOutputMode) = setDsdOutputModeImpl(mode)

    fun pinCurrentEqToActiveDevice() = pinCurrentEqToActiveDeviceImpl()

    fun unpinEqForActiveDevice() = unpinEqForActiveDeviceImpl()

    internal fun syncMediaSession(force: Boolean) = syncMediaSessionImpl(force)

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

    fun setGaplessPlaybackEnabled(enabled: Boolean) = setGaplessPlaybackEnabledImpl(enabled)

    fun setReplayGainSettings(
        mode: String,
        preampDb: Float = _uiState.value.settings.replayGainPreampDb,
        fallbackDb: Float = _uiState.value.settings.replayGainFallbackDb,
        preventClipping: Boolean = _uiState.value.settings.replayGainPreventClipping,
    ) = setReplayGainSettingsImpl(mode, preampDb, fallbackDb, preventClipping)

    override fun setHomeFeedMode(mode: HomeFeedMode) {
        // Close the gate immediately, before DataStore emits the new preference.
        if (mode == HomeFeedMode.LOCAL) {
            applyFeedSettings(_uiState.value.settings.copy(homeFeedMode = mode))
        }
        super.setHomeFeedMode(mode)
    }

    fun setSpotifyUnofficialEnabled(enabled: Boolean) = setSpotifyUnofficialEnabledImpl(enabled)

    fun setWebModulesEnabled(enabled: Boolean) = setWebModulesEnabledImpl(enabled)

    internal fun launchServerRequest(block: suspend () -> Unit): Job = onlineScope.launch {
        if (!_uiState.value.localOnly) block()
    }

    internal fun saveMusicServer(kind: ServerKind, json: String) = saveMusicServerImpl(kind, json)

    fun saveNetworkSharesJson(json: String) = saveNetworkSharesJsonImpl(json)

    // The settings observer publishes committed values, so a failed save keeps the previous sign-in.

    fun playNetworkStreamTrack(track: LibraryTrack) = playNetworkStreamTrackImpl(track)

    internal fun syncReplayGainAndReevaluateFidelity() {
        syncDspChain()
    }

    fun setTranslationOnTop(enabled: Boolean) = setTranslationOnTopImpl(enabled)

    fun setLyricTranslation(enabled: Boolean, language: String) = setLyricTranslationImpl(enabled, language)

    fun setAutoRomanizeLyrics(enabled: Boolean) = setAutoRomanizeLyricsImpl(enabled)

    internal val interfaceSoundLimiter = InterfaceSoundLimiter()

    // Consult the session owners on each event, including callbacks held by a player animation.

    fun setInterfaceSoundsEnabled(enabled: Boolean) = setInterfaceSoundsEnabledImpl(enabled)

    internal fun playInterfaceSound(sound: InterfaceSound) = playInterfaceSoundImpl(sound)

    fun playUiNavigationTick() = playUiNavigationTickImpl()

    fun playPlayerUiSfx(sfx: PlayerUiSfx) = playPlayerUiSfxImpl(sfx)

    fun setUiSoundsEnabled(enabled: Boolean) = setUiSoundsEnabledImpl(enabled)

    fun setLibraryUiSoundsEnabled(enabled: Boolean) = setLibraryUiSoundsEnabledImpl(enabled)

    fun setLibraryUiSoundChannel(channel: UiSoundOutputChannel) = setLibraryUiSoundChannelImpl(channel)

    fun setPlayerUiSoundsEnabled(enabled: Boolean) = setPlayerUiSoundsEnabledImpl(enabled)

    fun setPlayerUiSoundChannel(channel: UiSoundOutputChannel) = setPlayerUiSoundChannelImpl(channel)

    fun setUiSoundPreset(preset: UiSoundPreset) = setUiSoundPresetImpl(preset)

    fun importCustomUiSound(uri: Uri) = importCustomUiSoundImpl(uri)

    fun setOnlineLyricsEnabled(enabled: Boolean) = setOnlineLyricsEnabledImpl(enabled)

    fun setLyricsProviders(config: LyricsProvidersConfig) = setLyricsProvidersImpl(config)

    fun moveLyricProvider(id: String, delta: Int) = moveLyricProviderImpl(id, delta)

    fun toggleLyricProvider(id: String, enabled: Boolean) = toggleLyricProviderImpl(id, enabled)

    fun addCustomLyricProvider(name: String, rawUrl: String) : Boolean = addCustomLyricProviderImpl(name, rawUrl)

    fun removeCustomLyricProvider(id: String) = removeCustomLyricProviderImpl(id)

    fun setLyricsWindowStyle(style: LyricsWindowStyle) = setLyricsWindowStyleImpl(style)

    fun setLyricsBehavior(behavior: LyricsBehaviorConfig) = setLyricsBehaviorImpl(behavior)

    fun setLyricsOffsetMs(offsetMs: Int) = setLyricsOffsetMsImpl(offsetMs)

    fun setLockscreenPlayer(enabled: Boolean) = setLockscreenPlayerImpl(enabled)

    fun setActiveTrackLyricsOffsetMs(offsetMs: Int) = setActiveTrackLyricsOffsetMsImpl(offsetMs)

    fun setAddonSources(config: AddonSourcesConfig) = setAddonSourcesImpl(config)

    fun moveAddonSource(id: String, delta: Int) = moveAddonSourceImpl(id, delta)

    fun toggleAddonSource(id: String, enabled: Boolean) = toggleAddonSourceImpl(id, enabled)

    fun setAllowLocalHttpForModules(enabled: Boolean) = setAllowLocalHttpForModulesImpl(enabled)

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

    fun clearLyricsCache() = clearLyricsCacheImpl()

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
                statusEvent = statusMessage(if (available) {
                    "App update pill preview active (backend in Phase 8)"
                } else {
                    "App update pill preview cleared"
                }),
            )
        }
    }

    // ---- Performance Mode, Seamless Quality Upgrade (Pidazz It!), Smart Lyric Sync, Updater & Backup ----

    internal var qualityUpgradeJob: Job? = null
    internal val qualityUpgradeCache by lazy {
        app.dazzit.player.core.QualityUpgradeCacheStore(getApplication())
    }
    val smartLyricSyncManager by lazy {
        app.dazzit.player.core.SmartLyricSyncManager(getApplication())
    }

    fun setSurfaceFinish(finish: app.dazzit.player.data.SurfaceFinish) = setSurfaceFinishImpl(finish)

    fun setWoodSpecies(species: app.dazzit.player.data.WoodSpecies) = setWoodSpeciesImpl(species)

    fun setWoodGrain(grain: app.dazzit.player.data.WoodGrain) = setWoodGrainImpl(grain)

    fun setWoodTint(tint: app.dazzit.player.data.WoodTint) = setWoodTintImpl(tint)

    fun setCoverColoursEnabled(enabled: Boolean) = setCoverColoursEnabledImpl(enabled)
    fun setLiquidGlassEnabled(enabled: Boolean) = setLiquidGlassEnabledImpl(enabled)

    fun setWaveStrength(value: Float) = setWaveStrengthImpl(value)
    fun setWavesFollowMusic(enabled: Boolean) = setWavesFollowMusicImpl(enabled)
    fun setCardTransparency(value: Float) = setCardTransparencyImpl(value)

    fun setGlassTransparency(value: Float) = setGlassTransparencyImpl(value)

    fun setDeepPerformanceMode(enabled: Boolean) = setDeepPerformanceModeImpl(enabled)

    fun setSeamlessQualityUpgradeEnabled(enabled: Boolean) = setSeamlessQualityUpgradeEnabledImpl(enabled)

    fun setDirectSourceStreamEnabled(enabled: Boolean) = setDirectSourceStreamEnabledImpl(enabled)

    fun setSmartLyricSyncEnabled(enabled: Boolean) = setSmartLyricSyncEnabledImpl(enabled)

    fun toggleSmartLyricModel(modelId: String, checked: Boolean) = toggleSmartLyricModelImpl(modelId, checked)

    fun downloadSmartLyricModel(info: app.dazzit.player.core.SmartLyricModelInfo) = downloadSmartLyricModelImpl(info)

    fun importSmartLyricModel(info: app.dazzit.player.core.SmartLyricModelInfo, uri: android.net.Uri) = importSmartLyricModelImpl(info, uri)

    fun deleteSmartLyricModel(modelId: String) = deleteSmartLyricModelImpl(modelId)

    /** Look for a higher-quality copy of the current song in the local library. */
    fun triggerPidazzIt() = triggerPidazzItImpl()

    fun setGithubUpdaterRepoSlug(slug: String) = setGithubUpdaterRepoSlugImpl(slug)

    fun neverRemindUpdateVersion(version: String) = neverRemindUpdateVersionImpl(version)

    fun snoozeUpdateLater(hours: Long = 24L) = snoozeUpdateLaterImpl(hours)

    val backups: BackupActions by lazy {
        BackupActions(getApplication<Application>(), viewModelScope, _uiState, settingsRepo, statsRepo,
            playlistRepo, playlistWriteLock, linkedTrackStore, peqLibrary, appearance, { playlistsRestored }) { enabled, preset ->
            clearActiveEarmagination()
            _uiState.update { it.copy(eqEnabled = enabled, eqPreset = preset, eqError = null, eqAudition = null) }
            syncDspChain()
            syncMediaSession(force = true)
        }.also { actions -> actions.profileProvider = { profileSync } }
    }

    internal val profileSync: app.dazzit.player.sync.ProfileSync by lazy {
        app.dazzit.player.sync.ProfileSync(getApplication<Application>(), backups, online = {
            val current = _uiState.value
            (current.youtubeLikedTracks + current.youtubeMusicPlaylists.flatMap { it.tracks } +
                current.spotifyPlaylists.flatMap { list -> list.tracks.map { it.toLibraryTrack() } })
                .filterNot { it.isReferenceTone || it.streamUnavailable }
        }) {
            val current = _uiState.value
            (current.savedTracks + current.linkedTracks +
                current.queue.filter { it.uri?.scheme == "content" || it.uri?.scheme == "file" })
                .filterNot { it.isReferenceTone }.distinctBy { it.id }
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

    internal val pcApproval = kotlinx.coroutines.flow.MutableStateFlow<app.dazzit.player.stream.dacit.PcApprovalRequest?>(null)

    internal fun decidePcApproval(id: Long, allow: Boolean) {
        dacItRx.get()?.decidePcApproval(id, allow)
    }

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

    fun persistPlaybackCheckpoint(force: Boolean = false) = persistPlaybackCheckpointImpl(force)

    @Synchronized
    internal fun prefetchUpcomingStreamTrack(position: Long = 0, duration: Long = 0) = prefetchUpcomingStreamTrackImpl(position, duration)

    fun setPlayerDockButtonScale(scale: Float) = setPlayerDockButtonScaleImpl(scale)

    fun setUiSizeMode(mode: app.dazzit.player.ui.theme.UiSizeMode) {
        _uiState.update { st -> st.copy(settings = st.settings.copy(uiSizeMode = mode)) }
        viewModelScope.launch { settingsStore.setUiSizeMode(mode) }
    }

    fun setPlayerDockActionIds(ids: List<String>) = setPlayerDockActionIdsImpl(ids)

    fun setQueueAutoContinueEnabled(enabled: Boolean) = setQueueAutoContinueEnabledImpl(enabled)

    fun addRecentSearch(query: String) = addRecentSearchImpl(query)

    fun clearRecentSearches() = clearRecentSearchesImpl()

    fun shareTrack(track: LibraryTrack?) = shareTrackImpl(track)

    fun shareCollection(title: String, subtitle: String, tracks: List<LibraryTrack>) =
        shareCollectionImpl(title, subtitle, tracks)

    fun setSleepTimerMinutes(minutes: Int?) = setSleepTimerMinutesImpl(minutes)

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

    // Startup launches on Main.immediate and can read any of the properties above.
    init {
        initializeViewModel(application)
        viewModelScope.launch {
            AppPowerPolicy.visible.collect { active ->
                // Cover a track ending immediately before Home, screen off or lock-screen dismissal.
                val state = _uiState.value
                if (!active && state.isMechanicalGatePending) commitMechanicalPlayback(state.mechanicalGateToken)
            }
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
