package app.dazzit.player.hardware

import app.dazzit.player.ui.screens.PlayerControls
import android.app.Notification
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
    fun onFocusLost() {}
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
) {
    val needsForeground: Boolean get() = route != null || (track != null && (isPlaying || (buffering && !isPaused)))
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

    fun registerTransport(handler: PlaybackSessionTransport?) {
        transport = handler
    }

    fun attachService(service: PlaybackService?) {
        activeService = service
        if (service != null) {
            service.applySnapshot(latestSnapshot)
        }
    }

    fun updateSnapshot(context: Context, snapshot: MediaSessionSnapshot) {
        latestSnapshot = snapshot
        val service = activeService
        if (service != null) {
            service.applySnapshot(snapshot)
        } else if (snapshot.needsForeground) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = PlaybackService.ACTION_SYNC
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (error: Exception) {
                android.util.Log.w("DazzItPlayback", "Media service start failed", error)
            }
        }
    }

    fun stopService(context: Context) {
        latestSnapshot = latestSnapshot.copy(isPlaying = false, isPaused = false, buffering = false)
        activeService?.stopPlaybackForeground()
            ?: runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
    }

    internal fun currentTransport(): PlaybackSessionTransport? = transport
    internal fun currentSnapshot(): MediaSessionSnapshot = latestSnapshot
}

class PlaybackService : Service() {

    companion object {
        const val CHANNEL_ID = "dazzit_playback"
        const val NOTIFICATION_ID = 4107
        const val ACTION_SYNC = "app.dazzit.player.action.SYNC"
        const val ACTION_PLAY_PAUSE = "app.dazzit.player.action.PLAY_PAUSE"
        const val ACTION_NEXT = "app.dazzit.player.action.NEXT"
        const val ACTION_PREV = "app.dazzit.player.action.PREV"
        const val ACTION_STOP = "app.dazzit.player.action.STOP"
    }

    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var mediaSession: MediaSession
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var resumeOnFocusGain = false
    private var noisyRegistered = false
    private var isForegroundStarted = false
    private var foregroundRoute: String? = null
    private var waiting = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var artworkJob: Job? = null
    private val publication = SessionPublication()
    private var cachedArtUriKey: String? = null
    private var cachedArtBitmap: Bitmap? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                PlaybackSessionBridge.currentTransport()?.onBecomingNoisy()
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val transport = PlaybackSessionBridge.currentTransport() ?: return@OnAudioFocusChangeListener
        if (focusChange < 0) transport.onFocusLost()
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                transport.onAudioFocusDuck(false)
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    transport.onPlayFromSession()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                transport.onAudioFocusDuck(true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val snap = PlaybackSessionBridge.currentSnapshot()
                if (snap.isPlaying) {
                    resumeOnFocusGain = true
                    transport.onPauseFromSession()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                resumeOnFocusGain = false
                transport.onPauseFromSession()
            }
        }
    }

    private val shortcutsChanged = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key?.startsWith("slot") == true) {
            publication.reset()
            applySnapshot(PlaybackSessionBridge.currentSnapshot())
        }
    }

    private fun shortcutIcon(id: String) = when (id) {
        "like" -> android.R.drawable.btn_star_big_off
        "lyrics", "info" -> android.R.drawable.ic_menu_info_details
        "equalizer", "pipeline" -> android.R.drawable.ic_menu_preferences
        "playback_mode" -> android.R.drawable.ic_menu_rotate
        "queue", "play_next_queue" -> android.R.drawable.ic_menu_sort_by_size
        "share" -> android.R.drawable.ic_menu_share
        "open_file", "go_to_album" -> android.R.drawable.ic_menu_gallery
        "add_to_playlist" -> android.R.drawable.ic_menu_add
        "sleep_timer" -> android.R.drawable.ic_menu_recent_history
        "go_to_artist" -> android.R.drawable.ic_menu_myplaces
        "output", "dac_probe" -> android.R.drawable.ic_lock_silent_mode_off
        "start_radio", "smart_dj" -> android.R.drawable.ic_media_play
        else -> android.R.drawable.ic_menu_manage
    }

    private fun shortcut(action: String) {
        val choice = PlayerControls.actions(this).firstOrNull { action == "dock." + it.id } ?: return
        when (choice.id) {
            "like" -> PlaybackOwner.player(application).toggleLikeTrack()
            "playback_mode" -> PlaybackOwner.player(application).cyclePlaybackMode()
            else -> {
                PlayerControls.pending.value = choice.id
                runCatching { startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        PlayerControls.prefs(this).registerOnSharedPreferenceChangeListener(shortcutsChanged)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        mediaSession = MediaSession(this, "DazzItMediaSession").apply {
            setSessionActivity(PendingIntent.getActivity(this@PlaybackService, 1,
                Intent(this@PlaybackService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            setPlaybackToLocal(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSession.Callback() {
                override fun onCustomAction(action: String, extras: android.os.Bundle?) = shortcut(action)
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val key = mediaButtonIntent.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)
                        ?: return super.onMediaButtonEvent(mediaButtonIntent)
                    if (key.action != android.view.KeyEvent.ACTION_DOWN || key.repeatCount != 0) return true
                    when (key.keyCode) {
                        android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> onPlay()
                        android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> onPause()
                        android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_HEADSETHOOK ->
                            if (PlaybackSessionBridge.currentSnapshot().isPlaying) onPause() else onPlay()
                        android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> onSkipToNext()
                        android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> onSkipToPrevious()
                        android.view.KeyEvent.KEYCODE_MEDIA_STOP -> onStop()
                        else -> return super.onMediaButtonEvent(mediaButtonIntent)
                    }
                    return true
                }
                override fun onPlay() {
                    requestAudioFocusIfNeeded()
                    PlaybackSessionBridge.currentTransport()?.onPlayFromSession()
                }

                override fun onPause() {
                    resumeOnFocusGain = false
                    PlaybackSessionBridge.currentTransport()?.onPauseFromSession()
                }

                override fun onSkipToNext() {
                    PlaybackSessionBridge.currentTransport()?.onSkipNextFromSession()
                }

                override fun onSkipToPrevious() {
                    PlaybackSessionBridge.currentTransport()?.onSkipPreviousFromSession()
                }

                override fun onSeekTo(pos: Long) {
                    PlaybackSessionBridge.currentTransport()?.onSeekToFromSession(pos)
                }

                override fun onStop() {
                    resumeOnFocusGain = false
                    abandonAudioFocus()
                    PlaybackSessionBridge.currentTransport()?.onStopFromSession()
                    stopPlaybackForeground()
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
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
            Intent.ACTION_MEDIA_BUTTON -> intent.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)?.let { mediaSession.controller.dispatchMediaButtonEvent(it) }
            ACTION_PLAY_PAUSE -> {
                val snap = PlaybackSessionBridge.currentSnapshot()
                if (snap.isPlaying) {
                    resumeOnFocusGain = false
                    PlaybackSessionBridge.currentTransport()?.onPauseFromSession()
                } else {
                    requestAudioFocusIfNeeded()
                    PlaybackSessionBridge.currentTransport()?.onPlayFromSession()
                }
            }
            ACTION_NEXT -> PlaybackSessionBridge.currentTransport()?.onSkipNextFromSession()
            ACTION_PREV -> PlaybackSessionBridge.currentTransport()?.onSkipPreviousFromSession()
            ACTION_STOP -> {
                resumeOnFocusGain = false
                abandonAudioFocus()
                PlaybackSessionBridge.currentTransport()?.onPersistPlaybackState()
                PlaybackSessionBridge.currentTransport()?.onStopFromSession()
                stopPlaybackForeground()
                return START_NOT_STICKY
            }
            else -> if (intent?.action?.startsWith("dock.") == true) shortcut(intent.action.orEmpty()) else applySnapshot(PlaybackSessionBridge.currentSnapshot())
        }
        val snap = PlaybackSessionBridge.currentSnapshot()
        return if (snap.needsForeground || (snap.track != null && snap.isPaused)) {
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
        PlayerControls.prefs(this).unregisterOnSharedPreferenceChangeListener(shortcutsChanged)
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
        val track = snapshot.track
        if (snapshot.route != null && !snapshot.isPlaying && !snapshot.isPaused && (!snapshot.buffering || snapshot.track == null)) {
            clearArtwork()
            publishSessionAndNotification(snapshot)
            return
        }
        if (track == null || (!snapshot.needsForeground && !snapshot.isPaused)) {
            clearArtwork()
            publication.reset()
            if (isForegroundStarted) stopPlaybackForeground()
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
        if (snapshot.isPlaying && snapshot.route != "Sending") requestAudioFocusIfNeeded()
    }

    private fun publishSessionAndNotification(snapshot: MediaSessionSnapshot) {
        if (snapshot.route != null && !snapshot.isPlaying && !snapshot.isPaused && (!snapshot.buffering || snapshot.track == null)) {
            if (!publication.changed(snapshot, null)) return
            waiting = true
            mediaSession.setMetadata(null)
            mediaSession.setPlaybackState(AndroidPlaybackState.Builder()
                .setState(AndroidPlaybackState.STATE_STOPPED, 0L, 0f)
                .setActions(AndroidPlaybackState.ACTION_PLAY or AndroidPlaybackState.ACTION_PLAY_PAUSE or AndroidPlaybackState.ACTION_STOP).build())
            val stop = servicePendingIntent(5, ACTION_STOP)
            val notification = Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Dazz It · ${snapshot.route}")
                .setContentText("Waiting for playback")
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setStyle(Notification.MediaStyle().setMediaSession(mediaSession.sessionToken).setShowActionsInCompactView(0, 1))
                .addAction(Notification.Action.Builder(android.R.drawable.ic_media_play, "Play", servicePendingIntent(3, ACTION_PLAY_PAUSE)).build())
                .setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setOnlyAlertOnce(true).setOngoing(true)
                .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", stop).build())
                .build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else startForeground(NOTIFICATION_ID, notification)
            isForegroundStarted = true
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
        val actions = AndroidPlaybackState.ACTION_PLAY or
            AndroidPlaybackState.ACTION_PAUSE or
            AndroidPlaybackState.ACTION_PLAY_PAUSE or
            AndroidPlaybackState.ACTION_SKIP_TO_NEXT or
            AndroidPlaybackState.ACTION_SKIP_TO_PREVIOUS or
            AndroidPlaybackState.ACTION_SEEK_TO or
            AndroidPlaybackState.ACTION_STOP

        mediaSession.setPlaybackState(
            AndroidPlaybackState.Builder()
                .setActions(actions)
                .apply {
                    PlayerControls.actions(this@PlaybackService).forEach {
                        addCustomAction("dock." + it.id, it.label, shortcutIcon(it.id))
                    }
                }
                .setState(
                    stateCode,
                    snapshot.positionMs.coerceAtLeast(0L),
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

        val notification = buildNotification(snapshot, track)
        if (snapshot.needsForeground) {
            if (!isForegroundStarted || foregroundRoute != snapshot.route || waiting) {
                foregroundRoute = snapshot.route
                waiting = false
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        if (snapshot.route != null) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                isForegroundStarted = true
            } else {
                notificationManager.notify(NOTIFICATION_ID, notification)
            }
        } else if (isForegroundStarted) {
            stopForeground(STOP_FOREGROUND_DETACH)
            isForegroundStarted = false
            notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun clearArtwork() {
        artworkJob?.cancel()
        artworkJob = null
        cachedArtBitmap = null
        cachedArtUriKey = null
    }

    fun stopPlaybackForeground() {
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

    private fun buildNotification(snapshot: MediaSessionSnapshot, track: LibraryTrack): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val prevPending = servicePendingIntent(2, ACTION_PREV)
        val playPausePending = servicePendingIntent(3, ACTION_PLAY_PAUSE)
        val nextPending = servicePendingIntent(4, ACTION_NEXT)
        val stopPending = servicePendingIntent(5, ACTION_STOP)

        val fidelityTag = when (snapshot.outputStatus) {
            OutputStatus.BIT_PERFECT -> "Bit-Perfect"
            OutputStatus.PROCESSING -> "Processing"
            OutputStatus.LOSSY -> "Lossy"
            OutputStatus.IDLE -> "Idle"
        }

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track.title)
            .setContentText("${track.artist} · $fidelityTag")
            .setSubText("${track.codec.name} ${track.format.formatted()}")
            .setContentIntent(openAppIntent)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setDeleteIntent(if (snapshot.needsForeground) null else stopPending)
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(snapshot.needsForeground)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                    prevPending,
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    if (snapshot.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (snapshot.isPlaying) "Pause" else "Play",
                    playPausePending,
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next,
                    "Next",
                    nextPending,
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        PlayerControls.actions(this).forEachIndexed { i, item ->
            builder.addAction(Notification.Action.Builder(shortcutIcon(item.id), item.label,
                servicePendingIntent(20+i, "dock." + item.id)).build())
        }
        cachedArtBitmap?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    private fun servicePendingIntent(reqCode: Int, action: String): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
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

    private fun requestAudioFocusIfNeeded() {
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
    }

    private fun abandonAudioFocus() {
        val req = focusRequest ?: return
        runCatching { audioManager.abandonAudioFocusRequest(req) }
        hasAudioFocus = false
    }
}
