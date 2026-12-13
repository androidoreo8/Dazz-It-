package app.dazzit.player

import android.app.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.*
import android.media.*
import android.media.session.MediaSession
import android.media.session.PlaybackState as State
import android.net.Uri
import android.os.*
import uniffi.dazzit_core.*

/** Main-thread state shared across Activity recreation. No Activity owns playback. */
internal object Playback : PlaybackObserver {
    val main = Handler(Looper.getMainLooper())
    val history = StringBuilder()
    var listener: (() -> Unit)? = null
    val player = Player().also { it.setObserver(this) }
    var active: LocalSession? = null
    var elapsed by androidx.compose.runtime.mutableLongStateOf(0L)
        private set
    var duration by androidx.compose.runtime.mutableLongStateOf(0L)
        private set
    private var counted = false
    var tuning = false
    var paused = false
    var direct = false
    var tracks = emptyList<Uri>()
    var service: PlaybackService? = null
    private var label = "IDLE"

    private var replacement: Pair<List<Uri>, Boolean>? = null

    fun select(context: Context, uris: List<Uri>, usb: Boolean) {
        val session = active
        if (session != null) {
            replacement = uris.toList() to usb
            session.stop()
        } else if (UsbProbe.busy.compareAndSet(false, true)) {
            start(context, uris, usb)
        } else append("Audio busy.")
    }

    fun stop() {
        replacement = null
        active?.stop()
    }

    fun takeReplacement() = replacement.also { replacement = null }

    fun start(context: Context, uris: List<Uri>, usb: Boolean) {
        elapsed = 0
        duration = 0
        counted = false
        tracks = uris.toList()
        direct = usb
        active = if (tuning) LocalSession.tunedSession() else LocalSession()
        paused = false
        try {
            context.startForegroundService(Intent(context, PlaybackService::class.java))
        } catch (e: Exception) {
            clear()
            append("Cannot start playback: ${e.message}")
        }
    }

    fun clear() {
        active?.close()
        active = null
        tracks = emptyList()
        paused = false
        label = "IDLE"
        service = null
        UsbProbe.busy.set(false)
        listener?.invoke()
    }

    fun pause(value: Boolean) {
        val token = active ?: return
        if (paused == value) return
        paused = value
        token.setPaused(value)
        service?.publish()
        append(if (value) "Paused" else "Resumed")
    }

    fun status(): String {
        val route = if (active == null) "Dazz-It" else if (direct) "Direct TP65" else "Android mixer"
        return "$route · " + (if (tuning) "A432 · " else "") + (if (paused) "Paused · " else "") + label
    }

    fun append(line: String) {
        main.post {
            history.append(line).append("\n\n")
            if (history.length > 32000) history.delete(0, history.length - 30000)
            listener?.invoke()
        }
    }

    override fun onStateChanged(state: PlaybackState) {
        if (state is PlaybackState.Playing) main.post {
            elapsed = state.positionMs.toLong()
            duration = state.durationMs.toLong()
            val uri = tracks.singleOrNull()
            val prefs = service?.getSharedPreferences("plays", Context.MODE_PRIVATE)
            if (!counted && uri != null && prefs != null && elapsed > 0) {
                counted = true
                val key = uri.toString()
                prefs.edit().putLong(key, System.currentTimeMillis())
                    .putInt("count:$key",prefs.getInt("count:$key",0)+1).apply()
            }
        }
        append("Rust says state: ${describe(state)}")
    }
    override fun onOutputStatusChanged(status: OutputStatus) {
        main.post { label = status.toString(); listener?.invoke() }
        append("Rust says label: $status")
    }
    override fun onTrackEnded() = append("Rust says: track ended")
    override fun onStreamStats(bufferMs: UInt, underruns: UInt) =
        append("Rust says stats: buffer=${bufferMs}ms underruns=$underruns")
    override fun onError(message: String) = append("Rust ERROR: $message")

    private fun describe(s: PlaybackState): String = when (s) {
        is PlaybackState.Stopped -> "Stopped"
        is PlaybackState.Buffering -> "Buffering"
        is PlaybackState.RenegotiatingHardware ->
            "Renegotiating to ${s.targetFormat.sampleRate} Hz / ${s.targetFormat.bitDepth} bit"
        is PlaybackState.Playing -> "Playing ${s.positionMs}/${s.durationMs} ms"
        is PlaybackState.Paused -> "Paused at ${s.positionMs} ms"
    }

}

class PlaybackService : Service() {
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val manager by lazy { getSystemService(AudioManager::class.java) }
    private var media: MediaSession? = null
    private var focus: AudioFocusRequest? = null
    private var wake: PowerManager.WakeLock? = null
    private var current: LocalSession? = null
    private var title = ""
    private val timeout = Runnable { Playback.stop() }
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!Playback.direct && intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) Playback.stop()
        }
    }
    private val controls = object : MediaSession.Callback() {
        override fun onPlay() = Playback.pause(false)
        override fun onPause() = Playback.pause(true)
        override fun onStop() { Playback.stop() }
        override fun onCustomAction(action: String, extras: Bundle?) {
            if (action == "stop") onStop()
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != null) {
            if (current == null) stopSelf(startId)
            else when (intent.action) {
                "stop" -> controls.onStop()
                "play" -> controls.onPlay()
                "pause" -> controls.onPause()
            }
            return START_NOT_STICKY
        }
        if (current != null) return START_NOT_STICKY
        val token = Playback.active ?: run { stopSelf(startId); return START_NOT_STICKY }
        current = token
        Playback.service = this
        val direct = Playback.direct
        val tracks = Playback.tracks
        title = if (tracks.size == 1) tracks.first().lastPathSegment?.substringAfterLast('/') ?: "Local audio"
            else "Queue · ${tracks.size} tracks"
        try {
            notifications.createNotificationChannel(NotificationChannel("music", "Playback", NotificationManager.IMPORTANCE_LOW))
            media = MediaSession(this, "Dazz-It").apply {
                setCallback(controls)
                setSessionActivity(openPlayer())
                setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, route()).build())
                isActive = true
            }
            publish()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { if (it < 0 && current === token) token.stop() }
                .build()
            check(manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Audio focus unavailable" }
            focus = request
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, filter, RECEIVER_NOT_EXPORTED)
            else registerReceiver(noisy, filter)
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DazzIt:Playback")
            wake?.acquire()
            Thread({
                try {
                    runTracks(tracks, direct, token)
                } catch (e: Exception) {
                    Playback.append("Playback failed: ${e.message}")
                } finally {
                    Playback.main.post { finishPlayback(token) }
                }
            }, "DazzIt-playback").start()
        } catch (e: Exception) {
            Playback.append("Playback startup failed: ${e.message}")
            finishPlayback(token)
        }
        return START_NOT_STICKY
    }

    private fun runTracks(tracks: List<Uri>, direct: Boolean, token: LocalSession) {
        val docs = mutableListOf<ParcelFileDescriptor>()
        try {
            for (uri in tracks) docs.add(contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open document"))
            val files = docs.map { it.fd }
            if (token.isTuned()) Playback.append("A=432 Hz · speed 54/55 · Processing")
            Playback.append("Queue · ${files.size} tracks · ${route()}")
            if (direct) UsbProbe(this, Playback::append).directFile { usbFd, raw ->
                Playback.append(Playback.player.playDirect(files, usbFd, raw, token))
            } else Playback.append(Playback.player.playLocal(files, token))
        } finally {
            docs.forEach { runCatching { it.close() } }
        }
    }

    private fun route() = if (Playback.direct) "Direct TP65" else "Android mixer"
    private fun openPlayer() = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE)
    private fun command(name: String) = PendingIntent.getService(this, 0,
        Intent(this, PlaybackService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    fun publish() {
        val session = media ?: return
        val paused = Playback.paused
        Playback.main.removeCallbacks(timeout)
        if (paused) Playback.main.postDelayed(timeout, 300_000L)
        session.setPlaybackState(State.Builder()
            .setActions(State.ACTION_PLAY or State.ACTION_PAUSE or State.ACTION_PLAY_PAUSE or State.ACTION_STOP)
            .addCustomAction("stop", "Stop", android.R.drawable.ic_delete)
            .setState(if (paused) State.STATE_PAUSED else State.STATE_PLAYING,
                State.PLAYBACK_POSITION_UNKNOWN, if (paused) 0f else 1f).build())
        val toggle = if (paused) Notification.Action.Builder(android.R.drawable.ic_media_play, "Resume", command("play"))
            else Notification.Action.Builder(android.R.drawable.ic_media_pause, "Pause", command("pause"))
        val note = Notification.Builder(this, "music").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title).setContentText(route()).setContentIntent(openPlayer())
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(toggle.build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_delete, "Stop", command("stop")).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
        startForeground(7, note)
    }

    private fun finishPlayback(token: LocalSession) {
        if (current !== token) return
        current = null
        Playback.main.removeCallbacks(timeout)
        runCatching { unregisterReceiver(noisy) }
        focus?.let { manager.abandonAudioFocusRequest(it) }
        focus = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        media?.release()
        media = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        val next = Playback.takeReplacement()
        Playback.clear()
        stopSelf()
        // Restart only after the old stream released USB and audio focus.
        if (next != null) Playback.select(applicationContext, next.first, next.second)
    }

    override fun onDestroy() {
        current?.stop()
        super.onDestroy()
    }
}
