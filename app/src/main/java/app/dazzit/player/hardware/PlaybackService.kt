package app.dazzit.player.hardware

import app.dazzit.player.ui.screens.PlayerControls
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState as AndroidPlaybackState
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.dazzit.player.MainActivity
import app.dazzit.player.R
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

interface PlaybackSessionTransport {
    fun onPlayFromSession()
    fun onPauseFromSession()
    fun onSkipNextFromSession()
    fun onSkipPreviousFromSession()
    fun onSeekToFromSession(positionMs: Long)
    fun onStopFromSession()
    fun onInterruption() = onPauseFromSession()
    fun onInterruptionEnded() = onPlayFromSession()
    fun onFocusLost() {}
    fun releasesUsbOnFocusLoss(): Boolean = false
    fun onFocusGained() {}
    fun onAudioFocusDuck(duck: Boolean)
    fun onBecomingNoisy()
    fun onPersistPlaybackState() {}
}

data class MediaSessionSnapshot(
    val track: LibraryTrack?,
    val isPlaying: Boolean,
    val isPaused: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val outputStatus: OutputStatus,
    val buffering: Boolean = false,
    val route: String? = null,
    /** Only the home-screen widgets show these; the media session has its own way to like and shuffle. */
    val liked: Boolean = false,
    val playbackMode: String = "",
    val upNext: LibraryTrack? = null,
    val transportLocked: Boolean = false,
    val inRoom: Boolean = false,
) {
    internal val needsPlaybackWakeLock: Boolean
        get() = track != null && (isPlaying || (buffering && route == null)) && !isPaused && route != "Casting"

    val needsForeground: Boolean get() = route != null || (track != null && (isPlaying || (buffering && !isPaused)))

    // The quiz can hide the track while a connected route is still active.
    internal val needsRouteNotification: Boolean
        get() = route != null && (track == null || (!isPlaying && !isPaused && !buffering))
}

/**
 * Coordinates DazzitViewModel playback state with the foreground PlaybackService,
 * MediaSession, AudioFocus, and headphone/DAC becoming-noisy events.
 */
object PlaybackSessionBridge {
    @Volatile
    private var transport: PlaybackSessionTransport? = null

    @Volatile
    private var latestSnapshot: MediaSessionSnapshot = MediaSessionSnapshot(
        track = null,
        isPlaying = false,
        isPaused = false,
        positionMs = 0L,
        durationMs = 0L,
        outputStatus = OutputStatus.IDLE,
    )

    @Volatile
    private var activeService: PlaybackService? = null
    private var startPending = false

    fun registerTransport(handler: PlaybackSessionTransport?) {
        transport = handler
    }

    fun unregisterTransport(handler: PlaybackSessionTransport) {
        if (transport === handler) transport = null
    }

    @Synchronized fun attachService(service: PlaybackService?) {
        activeService = service
        if (service != null) {
            val snapshot = latestSnapshot
            if (startPending) service.acknowledgeStart(snapshot)
            startPending = false
            service.applySnapshot(snapshot)
        }
    }

    fun updateSnapshot(context: Context, snapshot: MediaSessionSnapshot) {
        latestSnapshot = snapshot
        runCatching { app.dazzit.player.widget.WidgetUpdater.publish(context, snapshot) }
        syncService(context)
    }

    @Synchronized private fun syncService(context: Context) {
        val snapshot = latestSnapshot
        val service = activeService
        if (service != null) {
            service.applySnapshot(snapshot)
        } else if (snapshot.needsForeground && !startPending) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = PlaybackService.ACTION_SYNC
            }
            try {
                startPending = ContextCompat.startForegroundService(context, intent) != null
            } catch (error: Exception) {
                android.util.Log.w("DazzItPlayback", "Media service start failed", error)
            }
        }
    }

    @Synchronized fun stopService(context: Context) {
        latestSnapshot = latestSnapshot.copy(isPlaying = false, isPaused = false, buffering = false, route = null)
        // A pending foreground start must reach the service, even if playback already ended.
        activeService?.stopPlaybackForeground()
        runCatching { app.dazzit.player.widget.WidgetUpdater.publish(context, latestSnapshot) }
    }

    internal fun currentTransport(): PlaybackSessionTransport? = transport
    internal fun currentSnapshot(): MediaSessionSnapshot = latestSnapshot
}

class PlaybackService : Service() {

    companion object {
        const val CHANNEL_ID = "dazzit_playback"
        const val NOTIFICATION_ID = 4107
        const val ACTION_SYNC = "app.dazzit.player.action.SYNC"
        private val REMOTE_OUTPUTS = setOf("Sending", "Casting")
        const val ACTION_PLAY_PAUSE = "app.dazzit.player.action.PLAY_PAUSE"
        const val ACTION_NEXT = "app.dazzit.player.action.NEXT"
        const val ACTION_PREV = "app.dazzit.player.action.PREV"
        const val ACTION_STOP = "app.dazzit.player.action.STOP"

        @Volatile
        var playAlongsideOtherApps: Boolean = false
    }

    // System media controls and legacy actions must reach the same owner as MainActivity.
    private fun playerTransport(): PlaybackSessionTransport =
        PlaybackOwner.player(application).sessionTransport

    internal var commandTarget: () -> PlaybackSessionTransport = ::playerTransport

    internal val systemControls = object : MediaSession.Callback() {
        override fun onPlay() {
            // Outputs that play elsewhere leave the phone's audio focus alone.
            if (PlaybackSessionBridge.currentSnapshot().route !in REMOTE_OUTPUTS && waitingForCall()) return
            commandTarget().onPlayFromSession()
        }
        override fun onPause() {
            resumeOnFocusGain = false
            commandTarget().onPauseFromSession()
        }
        override fun onSkipToNext() = commandTarget().onSkipNextFromSession()
        override fun onSkipToPrevious() = commandTarget().onSkipPreviousFromSession()
        override fun onSeekTo(pos: Long) = commandTarget().onSeekToFromSession(pos)
        override fun onStop() {
            if (PlaybackSessionBridge.currentSnapshot().transportLocked) return
            resumeOnFocusGain = false
            releasePlaybackWakeLock()
            try {
                commandTarget().onStopFromSession()
            } finally {
                stopPlaybackForeground()
            }
        }
        override fun onCustomAction(action: String, extras: android.os.Bundle?) =
            PlaybackShortcutRouter.dispatch(this@PlaybackService, action)
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val key = mediaButtonIntent.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)
                ?: return super.onMediaButtonEvent(mediaButtonIntent)
            if (key.action != android.view.KeyEvent.ACTION_DOWN || key.repeatCount != 0) return true
            when (key.keyCode) {
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> onPlay()
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> onPause()
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_HEADSETHOOK ->
                    if (PlaybackSessionBridge.currentSnapshot().let { it.isPlaying || it.buffering }) onPause() else onPlay()
                android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> onSkipToNext()
                android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> onSkipToPrevious()
                android.view.KeyEvent.KEYCODE_MEDIA_STOP -> onStop()
                else -> return super.onMediaButtonEvent(mediaButtonIntent)
            }
            return true
        }
    }

    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var mediaSession: MediaSession
    private val mediaAudio: AudioAttributes by lazy {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
    private var playbackWakeLock: android.os.PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var focusDelayed = false
    private var resumeOnFocusGain = false
    private var noisyRegistered = false
    private var isForegroundStarted = false
    private var foregroundRoute: String? = null
    private var waiting = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artworkJob: Job? = null
    private val publication = SessionPublication()
    private val notificationFactory by lazy { PlaybackNotificationFactory(this) }
    private var cachedArtUriKey: String? = null
    private var cachedArtBitmap: Bitmap? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                PlaybackDiagnosticsLog.record("AUDIO_BECOMING_NOISY", "Headphones/DAC disconnected")
                PlaybackSessionBridge.currentTransport()?.onBecomingNoisy()
            }
        }
    }

    internal val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        hasAudioFocus = focusAfterChange(hasAudioFocus, focusChange)
        if (focusChange != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) focusDelayed = false
        val transport = PlaybackSessionBridge.currentTransport() ?: return@OnAudioFocusChangeListener
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                transport.onAudioFocusDuck(false)
                transport.onFocusGained()
                val autoRules = app.dazzit.player.core.PlaybackAutoRulesPrefs.load(this)
                val snap = PlaybackSessionBridge.currentSnapshot()
                if (resumeOnFocusGain && autoRules.resumeOnOtherMediaStop && snap.track != null && !snap.isPlaying) {
                    resumeOnFocusGain = false
                    transport.onInterruptionEnded()
                } else {
                    resumeOnFocusGain = false
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                transport.onAudioFocusDuck(true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS -> {
                val snap = PlaybackSessionBridge.currentSnapshot()
                val transient = focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                val interrupt = inCall() || app.dazzit.player.core.PlaybackAutoRulesPrefs.load(this).pauseOnOtherMediaStart
                val usbPause = transport.releasesUsbOnFocusLoss() && snap.isPlaying
                // USB release has its own policy, independent of pausing for other apps.
                transport.onFocusLost()
                if (!transient) resumeOnFocusGain = false
                if (usbPause || (interrupt && (snap.isPlaying || snap.buffering))) {
                    PlaybackDiagnosticsLog.record(if (transient) "AUDIOFOCUS_LOSS_TRANSIENT" else "AUDIOFOCUS_LOSS", "Playback interrupted")
                    resumeOnFocusGain = transient
                    if (!usbPause) transport.onInterruption()
                }
            }
        }
    }

    private val shortcutsChanged = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key?.startsWith("slot") == true) {
            publication.reset()
            applySnapshot(PlaybackSessionBridge.currentSnapshot())
        }
    }

    // Choosing or clearing the quick-add playlist changes what that button does.
    private val quickAddChanged = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == app.dazzit.player.data.SpeedDial.PREF_QUICK_ADD) {
            publication.reset()
            applySnapshot(PlaybackSessionBridge.currentSnapshot())
        }
    }

    override fun onCreate() {
        super.onCreate()
        PlaybackDiagnosticsLog.init(this)
        app.dazzit.player.data.SpeedDial.prefs(this).registerOnSharedPreferenceChangeListener(quickAddChanged)
        PlayerControls.prefs(this).registerOnSharedPreferenceChangeListener(shortcutsChanged)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pm = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        playbackWakeLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "DazzIt:PlaybackWakeLock").apply {
            setReferenceCounted(false)
        }
        ensureNotificationChannel()

        mediaSession = MediaSession(this, "DazzItMediaSession").apply {
            setSessionActivity(PendingIntent.getActivity(this@PlaybackService, 1,
                Intent(this@PlaybackService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            setPlaybackToLocal(mediaAudio)
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(systemControls, android.os.Handler(android.os.Looper.getMainLooper()))
            isActive = true
        }

        if (!noisyRegistered) {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(noisyReceiver, filter)
            }
            noisyRegistered = true
        }

        PlaybackSessionBridge.attachService(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            Intent.ACTION_MEDIA_BUTTON -> systemControls.onMediaButtonEvent(intent)
            ACTION_PLAY_PAUSE -> if (PlaybackSessionBridge.currentSnapshot().let { it.isPlaying || it.buffering })
                systemControls.onPause() else systemControls.onPlay()
            ACTION_NEXT -> systemControls.onSkipToNext()
            ACTION_PREV -> systemControls.onSkipToPrevious()
            ACTION_STOP -> {
                commandTarget().onPersistPlaybackState()
                systemControls.onStop()
                return START_NOT_STICKY
            }
            else -> if (intent?.action?.startsWith("dock.") == true) {
                PlaybackShortcutRouter.dispatch(this, intent.action.orEmpty())
            } else {
                val snapshot = PlaybackSessionBridge.currentSnapshot()
                // A delivered intent can outlive the process that requested it.
                if (intent?.action == ACTION_SYNC) acknowledgeStart(snapshot)
                applySnapshot(snapshot)
                if (intent == null && (snapshot.track == null || (!snapshot.needsForeground && !snapshot.isPaused))) {
                    stopPlaybackForeground()
                }
            }
        }
        val snap = PlaybackSessionBridge.currentSnapshot()
        return if (snap.needsForeground) {
            START_STICKY
        } else {
            START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Persist exact last track & timestamp immediately before system may reclaim UI task.
        PlaybackSessionBridge.currentTransport()?.onPersistPlaybackState()
        val snap = PlaybackSessionBridge.currentSnapshot()
        android.util.Log.i("DazzItPlayback", "Task removed, active=${snap.needsForeground}, foreground=$isForegroundStarted")
        PlaybackDiagnosticsLog.record("onTaskRemoved", "active=${snap.needsForeground}, fg=$isForegroundStarted")
        if (snap.needsForeground) {
            // Keep foreground mediaPlayback service alive seamlessly when swiped from Recents.
            publication.reset()
            publishSessionAndNotification(snap)
        } else {
            stopPlaybackForeground()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releasePlaybackWakeLock()
        PlaybackDiagnosticsLog.record("PlaybackService.onDestroy", "fg=$isForegroundStarted")
        PlayerControls.prefs(this).unregisterOnSharedPreferenceChangeListener(shortcutsChanged)
        app.dazzit.player.data.SpeedDial.prefs(this).unregisterOnSharedPreferenceChangeListener(quickAddChanged)
        PlaybackSessionBridge.attachService(null)
        PlaybackOwner.serviceDestroyed()
        artworkJob?.cancel()
        serviceScope.cancel()
        if (noisyRegistered) {
            runCatching { unregisterReceiver(noisyReceiver) }
            noisyRegistered = false
        }
        abandonAudioFocus()
        runCatching {
            mediaSession.isActive = false
            mediaSession.release()
        }
        super.onDestroy()
    }

    fun applySnapshot(snapshot: MediaSessionSnapshot) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            serviceScope.launch { applySnapshot(PlaybackSessionBridge.currentSnapshot()) }
            return
        }
        // Casting runs entirely on the speaker. Sending and receiving still move audio here.
        if (snapshot.needsPlaybackWakeLock) acquirePlaybackWakeLock() else releasePlaybackWakeLock()
        followSpeakerVolume(snapshot.route)
        val track = snapshot.track
        if (snapshot.needsRouteNotification) {
            clearArtwork()
            publishSessionAndNotification(snapshot)
            return
        }
        if (track == null || (!snapshot.needsForeground && !snapshot.isPaused)) {
            clearArtwork()
            publication.reset()
            if (isForegroundStarted || idleStartAttempted) stopPlaybackForeground()
            return
        }

        val uriKey = track.uri?.toString()
        if (uriKey != cachedArtUriKey) {
            cachedArtUriKey = uriKey
            cachedArtBitmap = null
            artworkJob?.cancel()
            if (track.uri != null) {
                artworkJob = serviceScope.launch {
                    val bmp = ArtworkLoader.loadNotificationBitmap(applicationContext, track.uri, 512)
                    if (bmp != null && cachedArtUriKey == uriKey && PlaybackSessionBridge.currentSnapshot().track?.uri == track.uri) {
                        cachedArtBitmap = bmp
                        publishSessionAndNotification(PlaybackSessionBridge.currentSnapshot())
                    }
                }
            }
        }

        publishSessionAndNotification(snapshot)
        if (snapshot.isPlaying) {
            if (snapshot.route !in REMOTE_OUTPUTS) {
                if (waitingForCall()) commandTarget().onInterruption()
            }
            else if (snapshot.route == "Casting") abandonAudioFocus()
        }
    }

    private var speakerVolume: VolumeProvider? = null

    /** Hands the volume keys to a cast speaker, also with the screen off, and takes them back afterwards. */
    private fun followSpeakerVolume(route: String?) {
        val cast = if (route == "Casting") PlaybackOwner.player(application).cast else null
        val level = cast?.state?.value?.volume
        val current = speakerVolume
        when {
            cast == null || level == null -> if (current != null) {
                speakerVolume = null
                mediaSession.setPlaybackToLocal(mediaAudio)
            }
            current != null -> if (current.currentVolume != level) current.currentVolume = level
            else -> {
                val provider = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, 100, level) {
                    override fun onSetVolumeTo(volume: Int) {
                        val next = volume.coerceIn(0, 100)
                        cast.setVolume(next) { currentVolume = it }
                    }

                    override fun onAdjustVolume(direction: Int) {
                        if (direction == -1 || direction == 1) {
                            cast.adjustVolume(direction * 4) { currentVolume = it }
                        }
                    }
                }
                speakerVolume = provider
                mediaSession.setPlaybackToRemote(provider)
            }
        }
    }

    private fun publishSessionAndNotification(snapshot: MediaSessionSnapshot) {
        if (snapshot.needsRouteNotification) {
            if (!publication.changed(snapshot, null)) return
            waiting = true
            publication.stateChanged(AndroidPlaybackState.STATE_STOPPED, "", 0L, false, SystemClock.elapsedRealtime())
            mediaSession.setMetadata(null)
            mediaSession.setPlaybackState(AndroidPlaybackState.Builder()
                .setState(AndroidPlaybackState.STATE_STOPPED, 0L, 0f)
                .setActions(AndroidPlaybackState.ACTION_PLAY or AndroidPlaybackState.ACTION_PLAY_PAUSE or AndroidPlaybackState.ACTION_STOP).build())
            val notification = notificationFactory.buildWaitingNotification(snapshot.route, mediaSession.sessionToken)
            tryStartForeground(
                notification = notification,
                fgsType = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
            )
            return
        }
        val track = snapshot.track ?: return

        if (!mediaSession.isActive) mediaSession.isActive = true
        val stateCode = when {
            snapshot.isPlaying -> AndroidPlaybackState.STATE_PLAYING
            snapshot.isPaused -> AndroidPlaybackState.STATE_PAUSED
            snapshot.buffering -> AndroidPlaybackState.STATE_BUFFERING
            else -> AndroidPlaybackState.STATE_STOPPED
        }
        val actions = if (snapshot.transportLocked) 0L else AndroidPlaybackState.ACTION_PLAY or
            AndroidPlaybackState.ACTION_PAUSE or
            AndroidPlaybackState.ACTION_PLAY_PAUSE or
            AndroidPlaybackState.ACTION_SKIP_TO_NEXT or
            AndroidPlaybackState.ACTION_SKIP_TO_PREVIOUS or
            AndroidPlaybackState.ACTION_SEEK_TO or
            AndroidPlaybackState.ACTION_STOP

        val position = snapshot.positionMs.coerceAtLeast(0L)
        if (publication.stateChanged(stateCode, track.id, position, snapshot.isPlaying, SystemClock.elapsedRealtime(), snapshot.transportLocked)) mediaSession.setPlaybackState(
            AndroidPlaybackState.Builder()
                .setActions(actions)
                .apply {
                    val hasQuickAdd = app.dazzit.player.data.SpeedDial.load(this@PlaybackService).quickAddId != null
                    PlayerControls.actions(this@PlaybackService).filterNot { snapshot.transportLocked && it.id == "playback_mode" }.forEach {
                        addCustomAction("dock." + it.id, PlaybackShortcutRouter.label(it.id, it.label, hasQuickAdd),
                            PlaybackNotificationFactory.shortcutIcon(it.id))
                    }
                }
                .setState(
                    stateCode,
                    position,
                    if (snapshot.isPlaying) 1.0f else 0f,
                    SystemClock.elapsedRealtime(),
                )
                .build()
        )

        if (!publication.changed(snapshot, cachedArtBitmap)) return
        val metaBuilder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, track.id)
            .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, snapshot.durationMs.coerceAtLeast(track.durationMs))
        cachedArtBitmap?.let { bmp ->
            metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmp)
        }
        mediaSession.setMetadata(metaBuilder.build())

        val notification = notificationFactory.buildNotification(
            snapshot = snapshot,
            track = track,
            sessionToken = mediaSession.sessionToken,
            artBitmap = cachedArtBitmap,
        )
        if (snapshot.needsForeground) {
            if (!isForegroundStarted || foregroundRoute != snapshot.route || waiting) {
                foregroundRoute = snapshot.route
                waiting = false
                val fgsType = if (Build.VERSION.SDK_INT >= 29) {
                    if (snapshot.route != null) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    }
                } else 0
                tryStartForeground(notification, fgsType)
            } else {
                notificationManager.notify(NOTIFICATION_ID, notification)
            }
        } else if (isForegroundStarted) {
            // Keep foreground priority while paused with an active track so Android 12+/15
            // never rejects re-promotion on resume or next track in the background.
            notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    private var startAcknowledged = false
    private var idleStartAttempted = false

    internal fun acknowledgeStart(snapshot: MediaSessionSnapshot) {
        // Active playback promotes itself with the real media notification in applySnapshot.
        if (startAcknowledged || snapshot.needsForeground) return
        idleStartAttempted = true
        val notification = android.app.Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.app_name))
            .setCategory(android.app.Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .build()
        tryStartForeground(
            notification,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
            notifyOnFailure = false,
        )
    }

    private fun tryStartForeground(
        notification: android.app.Notification,
        fgsType: Int,
        notifyOnFailure: Boolean = true,
    ) {
        try {
            if (Build.VERSION.SDK_INT >= 29 && fgsType != 0) {
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundStarted = true
            startAcknowledged = true
        } catch (error: Exception) {
            isForegroundStarted = false
            android.util.Log.w("DazzItPlayback", "startForeground blocked by OS", error)
            PlaybackDiagnosticsLog.record("startForeground_blocked", "${error.javaClass.simpleName}: ${error.message.orEmpty()}")
            if (notifyOnFailure) runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
        }
    }

    private fun clearArtwork() {
        artworkJob?.cancel()
        artworkJob = null
        cachedArtBitmap = null
        cachedArtUriKey = null
    }

    fun stopPlaybackForeground() {
        idleStartAttempted = false
        releasePlaybackWakeLock()
        clearArtwork()
        publication.reset()
        abandonAudioFocus()
        if (isForegroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForegroundStarted = false
        } else {
            notificationManager.cancel(NOTIFICATION_ID)
        }
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        val existing = notificationManager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_playback),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_playback_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun waitingForCall(): Boolean {
        requestAudioFocusIfNeeded()
        if (hasAudioFocus || playAlongsideOtherApps || !inCall()) return false
        if (focusDelayed) resumeOnFocusGain = true
        return true
    }

    private fun requestAudioFocusIfNeeded() {
        if (playAlongsideOtherApps) {
            if (hasAudioFocus) abandonAudioFocus()
            return
        }
        if (hasAudioFocus) return
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
            .also { focusRequest = it }
        val res = audioManager.requestAudioFocus(req)
        hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        focusDelayed = (res == AudioManager.AUDIOFOCUS_REQUEST_DELAYED)
    }

    private fun inCall() = audioManager.mode in
        setOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)

    private fun acquirePlaybackWakeLock() {
        val wl = playbackWakeLock ?: return
        if (!wl.isHeld) {
            runCatching { wl.acquire(6 * 60 * 60 * 1000L) }
        }
    }

    private fun releasePlaybackWakeLock() {
        val wl = playbackWakeLock ?: return
        if (wl.isHeld) {
            runCatching { wl.release() }
        }
    }

    private fun abandonAudioFocus() {
        val req = focusRequest ?: return
        runCatching { audioManager.abandonAudioFocusRequest(req) }
        hasAudioFocus = false
        focusDelayed = false
    }
}

internal fun focusAfterChange(held: Boolean, change: Int): Boolean = when (change) {
    AudioManager.AUDIOFOCUS_GAIN -> true
    AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> false
    else -> held
}
