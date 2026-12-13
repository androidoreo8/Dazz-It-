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
    var paused by androidx.compose.runtime.mutableStateOf(false)
        private set
    var direct = false
    var tracks by androidx.compose.runtime.mutableStateOf(emptyList<Uri>())
        private set
    var service: PlaybackService? = null
    private var label = "IDLE"

    data class Request(val queue:List<Uri>,val usb:Boolean,val index:Int=0,val offset:Long=0,
        val hold:Boolean=false,val recorded:Boolean=false,val knownDuration:Long=0)
    private var replacement: Request? = null
    private var first = 0
    private var naturalEnd=false
    var repeatMode by androidx.compose.runtime.mutableStateOf(RepeatMode.OFF)
        private set
    var shuffleNewQueues=false
    fun repeat(mode:RepeatMode) {
        val old=repeatMode
        repeatMode=mode
        if(active!=null && replacement==null && (old==RepeatMode.ONE)!=(mode==RepeatMode.ONE)) move(index,elapsed)
        service?.publish()
    }
    var index by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    val uri get()=tracks.getOrNull(index)
    val canNext get()=index+1<tracks.size || (tracks.isNotEmpty() && repeatMode==RepeatMode.ALL)

    fun skip(delta:Int) {
        val target=(replacement?.index ?: index)+delta
        if(target in tracks.indices) move(target,0)
        else if(repeatMode==RepeatMode.ALL && tracks.isNotEmpty()) move(if(target<0) tracks.lastIndex else 0,0)
        else if(target<0 && tracks.isNotEmpty()) move(0,0)
    }

    fun seek(ms:Long) {
        if(duration>0 && (replacement==null || replacement?.knownDuration!=0L)) move(index,ms.coerceIn(0,duration-1))
    }

    private fun move(target:Int,ms:Long) {
        val token=active ?: return
        if(replacement?.queue?.let {it!=tracks}==true) return
        val same=target==index
        replacement=Request(tracks,direct,target,ms,paused,same && counted,if(same) duration else 0)
        if(same) elapsed=ms
        token.stop()
    }

    fun select(context: Context, uris: List<Uri>, usb: Boolean, startIndex:Int=0) {
        if(startIndex !in uris.indices) return
        val snapshot=QueuePlan(uris.toList(),startIndex)
        val plan=if(shuffleNewQueues) snapshot.shuffled() else snapshot
        val request=Request(plan.order,usb,plan.start)
        val session = active
        if (session != null) {
            replacement = request
            session.stop()
        } else if (UsbProbe.busy.compareAndSet(false, true)) {
            prepare(request)
            start(context)
        } else append("Audio busy.")
    }

    fun stop() {
        replacement = null
        active?.stop()
    }

    fun takeReplacement(token:LocalSession):Request? {
        val pending=replacement
        replacement=null
        if(pending!=null || !naturalEnd) return pending
        val next=QueuePlan(tracks,first).after(token.completedCount().toInt(),repeatMode) ?: return null
        return Request(tracks,direct,next,hold=paused)
    }

    fun prepare(request:Request) {
        naturalEnd=false
        elapsed=request.offset
        duration=request.knownDuration
        counted=request.recorded
        tracks=request.queue
        first=request.index
        index=first
        direct=request.usb
        active=LocalSession.atPosition(request.offset.toULong(),tuning)
        paused=request.hold
        if(paused) active?.setPaused(true)
        listener?.invoke()
    }

    fun remaining()=QueuePlan(tracks,first).window(repeatMode==RepeatMode.ONE || tracks[first].scheme=="byos")

    private fun start(context:Context) {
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
        replacement=replacement?.copy(hold=value)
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

    fun sample(token:LocalSession):Boolean {
            if(replacement!=null) return false
            val cursor=token.cursor()
            if(cursor.durationMs==0uL && duration>0 && cursor.index==0u) return false
            val next=first+cursor.index.toInt()
            if(next !in tracks.indices) return false
            val changed=index!=next || duration!=cursor.durationMs.toLong()
            if(next!=index) counted=false
            index=next
            elapsed=cursor.positionMs.toLong()
            duration=cursor.durationMs.toLong()
            val uri=this.uri
            val prefs = service?.getSharedPreferences("plays", Context.MODE_PRIVATE)
            if (!counted && uri != null && prefs != null && elapsed > 0 && duration>0 && !paused) {
                counted = true
                val key = uri.toString()
                prefs.edit().putLong(key, System.currentTimeMillis())
                    .putInt("count:$key",prefs.getInt("count:$key",0)+1).apply()
            }
            return changed
    }
    override fun onStateChanged(state: PlaybackState) {
        append("Rust says state: ${describe(state)}")
    }
    override fun onOutputStatusChanged(status: OutputStatus) {
        main.post { label = status.toString(); listener?.invoke() }
        append("Rust says label: $status")
    }
    override fun onTrackEnded() {
        main.post {naturalEnd=true}
        append("Rust says: track ended")
    }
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
        override fun onSeekTo(pos:Long) = Playback.seek(pos)
        override fun onSkipToPrevious() = Playback.skip(-1)
        override fun onSkipToNext() = Playback.skip(1)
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
        begin(token)
        return START_NOT_STICKY
    }

    private val poll=object:Runnable {
        override fun run() {
            val token=current ?: return
            if(Playback.sample(token)) publish()
            Playback.main.postDelayed(this,200)
        }
    }

    private fun begin(token:LocalSession) {
        current = token
        Playback.service = this
        val direct = Playback.direct
        val tracks = Playback.remaining()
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
            Playback.main.post(poll)
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { if (it < 0 && current === token) Playback.stop() }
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
                    Playback.append(if(tracks.any {it.scheme=="byos"}) "Source playback failed. Check the link, range support and audio format." else "Playback failed: ${e.message}")
                } finally {
                    Playback.main.post { finishPlayback(token) }
                }
            }, "DazzIt-playback").start()
        } catch (e: Exception) {
            Playback.append("Playback startup failed: ${e.message}")
            finishPlayback(token)
        }
    }

    private fun runTracks(tracks: List<Uri>, direct: Boolean, token: LocalSession) {
        val docs = mutableListOf<ParcelFileDescriptor>()
        try {
            for (uri in tracks) {
                try {
                    val fd=if(uri.scheme=="byos") Byos(this).open(this,uri)
                        else contentResolver.openFileDescriptor(uri,"r") ?: error("Cannot open document")
                    docs.add(fd)
                } catch(e:Exception) {
                    if(docs.isEmpty()) throw e
                    break
                }
            }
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
        title=Playback.uri?.lastPathSegment?.substringAfterLast('/') ?: "Local audio"
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST,route())
            .putLong(MediaMetadata.METADATA_KEY_DURATION,Playback.duration).build())
        var actions=State.ACTION_PLAY or State.ACTION_PAUSE or State.ACTION_PLAY_PAUSE or State.ACTION_STOP or State.ACTION_SKIP_TO_PREVIOUS
        if(Playback.duration>0) actions=actions or State.ACTION_SEEK_TO
        if(Playback.canNext) actions=actions or State.ACTION_SKIP_TO_NEXT
        session.setPlaybackState(State.Builder()
            .setActions(actions)
            .addCustomAction("stop", "Stop", android.R.drawable.ic_delete)
            .setState(if (paused) State.STATE_PAUSED else State.STATE_PLAYING,
                Playback.elapsed, if (paused) 0f else 1f).build())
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
        Playback.main.removeCallbacks(poll)
        Playback.main.removeCallbacks(timeout)
        runCatching { unregisterReceiver(noisy) }
        focus?.let { manager.abandonAudioFocusRequest(it) }
        focus = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        media?.release()
        media = null
        val next = Playback.takeReplacement(token)
        if(next!=null) {
            Playback.active?.close()
            Playback.prepare(next)
            begin(checkNotNull(Playback.active))
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
            Playback.clear()
            stopSelf()
        }
    }

    override fun onDestroy() {
        Playback.main.removeCallbacks(poll)
        if(current!=null) Playback.stop()
        super.onDestroy()
    }
}
