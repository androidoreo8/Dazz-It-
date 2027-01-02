package app.dazzit.player.stream.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import app.dazzit.player.ui.LibraryTrack
import java.io.IOException
import java.net.InetAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Network exceptions may contain full signed URLs. Only a fixed message may reach the host.
internal fun prepareCastItem(prepare: () -> CastItem): CastItem = try {
    prepare()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    throw IOException(CastSources.NOT_CASTABLE)
}

/** The cast Wi-Fi lock is only held while an open session is actively playing or loading. */
internal fun castWifiLockNeeded(sessionOpen: Boolean, closed: Boolean, wantPlaying: Boolean): Boolean =
    sessionOpen && !closed && wantPlaying

/**
 * Plays the app's queue on a UPnP or Google Cast receiver. Call on the main thread.
 * Blocking UPnP commands run on a single background lane.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CastController(
    context: Context,
    private val scope: CoroutineScope,
    private val host: Host,
) {
    interface Host {
        val localOnly: Boolean
        val maxKbps: Int
        fun castStarted(track: LibraryTrack, positionMs: Long)

        /** Stops local output and reports what was playing, or null if casting can't start now. */
        fun castBegin(): Start?

        /** A copy of the track stored on this phone, if there is one. */
        fun localCopy(track: LibraryTrack): LibraryTrack?

        /** Resolve personal server credentials only for the upstream request, on IO. */
        fun resolveCastTrack(track: LibraryTrack): LibraryTrack = track

        fun castShow(track: LibraryTrack, positionMs: Long, durationMs: Long, playing: Boolean, buffering: Boolean)
        val castChanges: Flow<*>
        fun castPreview(): CastPreview<LibraryTrack>?
        fun castTrackEnded()

        /** Back to local playback, paused at [positionMs]. */
        fun castEnd(track: LibraryTrack?, positionMs: Long, message: String?)
        fun castMessage(message: String)
    }

    class Start(val track: LibraryTrack?, val positionMs: Long, val playing: Boolean)

    private class Session(val renderer: CastTarget, upnp: MediaRenderer?, val google: GoogleCastLink?) {
        // Read the Cast SDK only on the main thread. Resolve UPnP hosts on the command lane.
        val googleAddress = google?.receiverAddress
        val upnpHost = upnp?.transportUrl?.host
        val receiverQueue = google?.let { CastReceiverQueue(it) }
        val preload = CastPreload<LibraryTrack, CastItem> { receiverQueue?.discard() }
        var watchJob: Job? = null
        var signal: Job? = null
        var serving: Job? = null
        var countStart = false
        private val upnpControl = upnp?.let { RendererControl(it) }
        val control get() = checkNotNull(upnpControl)

        @Volatile var url: String? = null
        @Volatile var closed = false
        var track: LibraryTrack? = null
        var positionMs = 0L
        var durationMs = 0L
        var wantPlaying = false
        var loaded = false
        var started = false
        var sawPosition = false
        var sawOwnAddress = false
        var stoppedPolls = 0
        var foreignPolls = 0
        var failures = 0
        var stamp = 0
        var quietUntil = 0L
        var loadJob: Job? = null
        var pollJob: Job? = null
        var seekJob: Job? = null
        lateinit var volume: CastVolume
    }

    private val app = context.applicationContext
    private val commands = Dispatchers.IO.limitedParallelism(1)
    private val cleanup = CoroutineScope(SupervisorJob() + commands)
    private val mutableState = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = mutableState.asStateFlow()
    private var session: Session? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var discovery: Job? = null
    private var connection: Job? = null

    fun enterLocalMode() {
        discovery?.cancel()
        mutableState.update { it.copy(searching = false, searched = false, renderers = emptyList(),
            googleDevices = emptyList(), googleUnavailable = false, googleFailures = emptySet()) }
        stop(LOCAL_MODE)
    }

    val active: Boolean get() = session != null
    val googleActive: Boolean get() = session?.google != null

    // A rapid second skip can replace a loading song before the receiver plays it.
    val heardCurrent: Boolean get() = session?.countStart == false

    fun discover() {
        if (mutableState.value.searching) return
        val problem = when {
            host.localOnly -> LOCAL_MODE
            RendererDiscovery.lanAddress(app) == null -> "Connect to Wi-Fi first"
            else -> null
        }
        if (problem != null) {
            mutableState.update { it.copy(searched = true, renderers = emptyList(), googleDevices = emptyList(), message = problem) }
            return
        }
        mutableState.update { it.copy(searching = true, message = null, googleUnavailable = false) }
        discovery = scope.launch {
            val scan = launch {
                try {
                    val available = withTimeoutOrNull(12_000) {
                        GoogleCastRoutes.discover(app) { devices ->
                            if (isActive && !host.localOnly) mutableState.update { it.copy(googleDevices = devices) }
                        }
                        true
                    }
                    check(available == true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    mutableState.update { it.copy(googleUnavailable = true, googleDevices = emptyList()) }
                }
            }
            val found = withContext(Dispatchers.IO) {
                runCatching { RendererDiscovery.discover(app) { isActive && !host.localOnly } }.getOrDefault(emptyList())
            }
            mutableState.update { it.copy(renderers = found) }
            scan.join()
            mutableState.update { it.copy(searching = false, searched = true) }
        }
    }

    fun cancelConnection() {
        connection?.cancel()
        connection = null
        mutableState.update { it.copy(connecting = null) }
    }

    fun connectGoogle(target: CastTarget) {
        if (host.localOnly) return report(LOCAL_MODE)
        if (RendererDiscovery.lanAddress(app) == null) return report("Connect to Wi-Fi first")
        if (target.matches(session?.renderer) || target.matches(mutableState.value.connecting)) return
        cancelConnection()
        val wasPlaying = session?.wantPlaying == true
        if (session?.google != null) stop()
        mutableState.update { it.copy(connecting = target, message = null) }
        connection = scope.launch {
            val link = try {
                GoogleCastRoutes.connect(app, target) { lost ->
                    if (session?.google === lost) stop("Disconnected from ${target.name}", stopRenderer = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(connecting = null, googleFailures = it.googleFailures + target.identity) }
                return@launch report("Couldn't connect to ${target.name}")
            }
            connection = null
            mutableState.update { it.copy(connecting = null, googleFailures = it.googleFailures - target.identity) }
            if (host.localOnly) return@launch link.close(false)
            begin(Session(target, null, link), wasPlaying)
        }
    }

    fun connect(renderer: MediaRenderer) {
        cancelConnection()
        if (host.localOnly) return report(LOCAL_MODE)
        if (RendererDiscovery.lanAddress(app) == null) return report("Connect to Wi-Fi first")
        if (session?.renderer?.udn == renderer.udn) return
        begin(Session(CastTarget(renderer.udn, renderer.name), renderer, null), session?.wantPlaying == true)
    }

    private fun begin(next: Session, wasPlaying: Boolean) {
        if (session != null) stop(null)
        val start = host.castBegin() ?: run {
            next.google?.close(false)
            return
        }
        session = next
        next.volume = speakerVolume(next)
        val track = start.track
        mutableState.update { it.copy(target = next.renderer, volume = null, message = null,
            waitingForPlay = track != null && !start.playing && !wasPlaying) }
        if (track != null) {
            if (start.playing || wasPlaying) {
                load(track, start.positionMs, true)
            } else {
                next.track = track
                next.positionMs = start.positionMs
                next.durationMs = track.durationMs
                show(next)
            }
        }
        // Moving the playing song from the phone is a continuation.
        next.countStart = false
        syncWifiLock(next)
        if (next.google != null) {
            next.watchJob = scope.launch {
                host.castChanges.collect { next.preload.validate() }
            }
            next.google.onStatus { readGoogle(next, next.google) }
            next.pollJob = scope.launch { pollGoogle(next, next.google) }
            return
        }
        scope.launch { next.volume.refresh() }
        next.pollJob = scope.launch { poll(next) }
    }

    /** Puts [track] on the renderer. With [autoPlay] off it is only remembered until Play. */
    fun load(track: LibraryTrack, positionMs: Long, autoPlay: Boolean) {
        val current = session ?: return
        if (host.localOnly) return stop(LOCAL_MODE)
        current.loadJob?.cancel()
        current.seekJob?.cancel()
        val prepared = current.preload.begin(track)
        val adopted = current.receiverQueue?.take(prepared?.signal)
        // Keep the old stream readable during a skip, until the replacing load is ready.
        if (current.signal !== current.serving) current.signal?.cancel()
        current.signal = prepared?.signal
        mutableState.update { it.copy(waitingForPlay = !autoPlay, message = null) }
        current.countStart = true
        current.stamp++
        current.track = track
        current.positionMs = positionMs
        current.durationMs = track.durationMs
        current.wantPlaying = autoPlay
        current.loaded = false
        current.started = false
        current.sawPosition = false
        current.sawOwnAddress = false
        current.stoppedPolls = 0
        current.foreignPolls = 0
        syncWifiLock(current)
        if (adopted != null && autoPlay && positionMs == 0L) {
            // The receiver is already on this exact stream. readGoogle will mirror
            // its real state and count the start only once PLAYING is confirmed.
            current.url = adopted
            current.serving = current.signal
            current.loaded = true
            current.quietUntil = 0L
            return
        }
        host.castShow(track, positionMs, track.durationMs, autoPlay, autoPlay)
        if (!autoPlay) return silence(current)
        val preparation = prepared ?: prepare(current, track)
        val signal = preparation.signal
        current.signal = signal
        current.loadJob = scope.launch {
            try {
                val item = preparation.await()
                if (host.localOnly) return@launch stop(LOCAL_MODE)
                if (item == null) {
                    silence(current)
                    return@launch giveUp(current, CastSources.NOT_CASTABLE)
                }
                val ready = if (item.directUrl != null) item else withContext(commands) {
                    publish(current, signal, item)
                }
                if (host.localOnly) return@launch stop(LOCAL_MODE)
                val url = requireNotNull(ready.directUrl)
                val metadata = ready.metadata
                val previous = current.url
                current.serving?.cancel()
                current.serving = signal
                current.url = url
                val google = current.google
                val start = current.positionMs
                if (google != null) {
                    if (!google.load(url, metadata, start)) {
                        previous?.let { runCatching { google.stopMedia(it) } }
                        silence(current)
                        return@launch giveUp(current, "${current.renderer.name} can't play this track")
                    }
                    current.loaded = true
                    current.quietUntil = 0L
                } else {
                    val cannotSeek = withContext(commands) { send(current, url, metadata, start, signal) }
                    current.loaded = true
                    current.quietUntil = SystemClock.elapsedRealtime() + SETTLE_MS
                    if (cannotSeek && current.positionMs == start) {
                        current.positionMs = 0
                        host.castMessage("${current.renderer.name} can't seek")
                    }
                    show(current)
                    if (cannotSeek && current.positionMs == 0L) return@launch
                }
                if (current.positionMs != start) {
                    seekLoaded(current, current.positionMs)
                } else if (google != null && google.reportedUrl == url) {
                    // The status callback can precede the LOAD result.
                    readGoogle(current, google)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RendererRefused) {
                if (current.signal === signal) {
                    silence(current)
                    giveUp(current, "${current.renderer.name} can't play this track")
                }
            } catch (e: Exception) {
                if (session === current && current.signal === signal) stop("Couldn't reach ${current.renderer.name}")
            }
        }
    }

    private fun publish(current: Session, signal: Job, item: CastItem): CastItem {
        signal.ensureActive()
        val published = server(current, signal).publish(requireNotNull(item.source), item.cover)
        val metadata = published.coverUrl?.let { coverUrl ->
            item.metadata.copy(
                artUrl = coverUrl,
                artWidth = item.cover?.width ?: 0,
                artHeight = item.cover?.height ?: 0,
            )
        } ?: item.metadata
        return CastItem(null, published.audioUrl, metadata)
    }

    private fun prepare(current: Session, track: LibraryTrack) = CastPreparation(scope) { signal ->
        val item = prepareCastItem {
            check(!host.localOnly && !current.closed && signal.isActive)
            val google = current.google != null
            if (track.videoId != null || track.id.startsWith("yt:")) {
                return@prepareCastItem prepareYouTubeCast(track, google, host.maxKbps, signal) { host.localOnly }
            }
            val resolved = host.resolveCastTrack(track)
            val playable = if (!google && CastSources.route(resolved, false) == CastRoute.NONE) {
                host.localCopy(track) ?: resolved
            } else resolved
            CastSources.prepare(app, playable, host.localOnly, google)
        }
        // Give each Google item its own server before INSERT. Keep UPnP publication
        // on the command lane at load time, including its direct handover route.
        if (current.google == null) item else prepareCastItem {
            check(!current.closed && !host.localOnly)
            publish(current, signal, item)
        }
    }

    private fun preload(current: Session) {
        val remaining = if (current.wantPlaying) current.durationMs - current.positionMs else 0L
        val preparation = current.preload.update(remaining, host::castPreview) { prepare(current, it) } ?: return
        val queue = current.receiverQueue ?: return
        val url = current.url ?: return
        scope.launch {
            val item = preparation.await() ?: return@launch
            if (session !== current || current.url != url || !current.loaded || !current.wantPlaying ||
                host.localOnly || !current.preload.owns(preparation)) return@launch
            queue.offer(url, preparation.signal, item.directUrl ?: return@launch, item.metadata)
        }
    }

    fun togglePlayPause() {
        val current = session ?: return
        val track = current.track ?: return
        current.stamp++
        if (current.loadJob?.isActive == true) {
            current.loadJob?.cancel()
            current.wantPlaying = false
            current.loaded = false
            syncWifiLock(current)
            silence(current)
            show(current)
            return
        }
        if (!current.loaded) return load(track, current.positionMs, true)
        val play = !current.wantPlaying
        current.wantPlaying = play
        current.quietUntil = SystemClock.elapsedRealtime() + SETTLE_MS
        syncWifiLock(current)
        show(current)
        current.google?.let { google ->
            val stamp = current.stamp
            return google.playPause(play) {
                if (session === current && current.stamp == stamp) report("Couldn't change playback")
            }
        }
        val signal = current.signal
        command(current) {
            if (play) {
                current.control.play()
            } else {
                try {
                    current.control.pause()
                } catch (e: RendererRefused) {
                    // Some renderers can't pause; stop and reload on the next Play.
                    current.control.stop()
                    signal?.cancel()
                    current.loaded = false
                }
            }
            Unit
        }
    }

    fun seekTo(positionMs: Long) {
        val current = session ?: return
        if (current.track == null) return
        current.preload.discard()
        val limit = if (current.durationMs > 0) current.durationMs else Long.MAX_VALUE
        val target = positionMs.coerceIn(0L, limit)
        current.positionMs = target
        current.stamp++
        current.quietUntil = SystemClock.elapsedRealtime() + SETTLE_MS
        // An in-flight load will apply the latest position without resolving another stream.
        show(current, buffering = current.loadJob?.isActive == true)
        if (current.loaded) seekLoaded(current, target)
    }

    private fun seekLoaded(current: Session, target: Long) {
        current.quietUntil = SystemClock.elapsedRealtime() + SETTLE_MS
        current.seekJob?.cancel()
        current.google?.let { google ->
            val stamp = current.stamp
            return google.seek(target) {
                if (session === current && current.stamp == stamp) report("Couldn't seek on this speaker")
            }
        }
        current.seekJob = command(current) { current.control.seek(target) }
    }

    fun setVolume(percent: Int, onLevel: (Int) -> Unit = {}) {
        session?.volume?.set(percent, onLevel)
    }

    fun adjustVolume(step: Int, onLevel: (Int) -> Unit = {}) {
        session?.volume?.adjust(step, onLevel)
    }

    private fun speakerVolume(current: Session) = CastVolume(
        scope = scope,
        now = SystemClock::elapsedRealtime,
        read = {
            if (current.google != null) current.google.volume()
            else withContext(commands) { if (current.closed) null else current.control.volume() }
        },
        write = { level ->
            if (current.google != null) current.google.setVolume(level)
            else withContext(commands) { if (!current.closed) current.control.setVolume(level) }
        },
        display = { level -> if (session === current) mutableState.update { it.copy(volume = level) } },
        failed = { if (session === current) host.castMessage("Couldn't confirm speaker volume") },
    )

    /** Ends casting and hands playback back to the phone, paused. */
    fun stop(message: String? = null, stopRenderer: Boolean = true) {
        cancelConnection()
        releaseWifi()
        val current = session ?: return
        session = null
        close(current, stopRenderer)
        mutableState.update { it.copy(target = null, volume = null, message = message) }
        host.castEnd(current.track, current.positionMs, message)
    }

    /** Ends casting without touching the player, for app shutdown and full stops. */
    fun release() {
        cancelConnection()
        discovery?.cancel()
        releaseWifi()
        mutableState.update { it.copy(searching = false) }
        val current = session ?: return
        session = null
        close(current, true)
        mutableState.update { it.copy(target = null, volume = null, message = null) }
    }

    private fun close(old: Session, stopRenderer: Boolean) {
        old.closed = true
        old.loadJob?.cancel()
        old.pollJob?.cancel()
        old.watchJob?.cancel()
        old.seekJob?.cancel()
        old.volume.close()
        revoke(old)
        releaseWifi()
        if (old.google != null) {
            old.google.close(stopRenderer)
            return
        }
        cleanup.launch {
            // Only stop a renderer that was given something to play.
            if (stopRenderer && old.url != null) runCatching { old.control.stop() }
        }
    }

    /** Runs on the command lane. Returns true when the renderer would not seek. */
    private suspend fun send(current: Session, url: String, metadata: CastMetadata, positionMs: Long, signal: Job): Boolean {
        val operation = currentCoroutineContext()
        fun checkActive() {
            operation.ensureActive()
            if (current.closed || !signal.isActive) throw CancellationException()
        }
        current.control.replaceUri(url, metadata, ::checkActive)
        checkActive()
        try {
            current.control.play()
        } catch (e: RendererRefused) {
            // A renderer may have continued playing as soon as it accepted the new URI.
            if (current.control.state() != TransportState.PLAYING) throw e
        }
        if (positionMs <= 2_000) return false
        var attempts = 0
        while (attempts++ < 20 && current.control.state() != TransportState.PLAYING) delay(250)
        checkActive()
        return try {
            current.control.seek(positionMs)
            false
        } catch (e: RendererRefused) {
            true
        }
    }

    private fun server(current: Session, signal: Job): CastMediaServer {
        val address = RendererDiscovery.lanAddress(app) ?: throw IOException("Connect to Wi-Fi first")
        val receiver = current.googleAddress ?: InetAddress.getByName(requireNotNull(current.upnpHost))
        require(LanHttp.isLocalAddress(receiver))
        val created = CastMediaServer(address, receiver)
        signal.invokeOnCompletion { created.close() }
        if (!signal.isActive) throw CancellationException()
        return created
    }

    private fun revoke(current: Session) {
        current.preload.discard()
        current.serving?.cancel()
        current.serving = null
        current.signal?.cancel()
        current.signal = null
    }

    private fun giveUp(current: Session, message: String) {
        if (session !== current) return
        revoke(current)
        current.wantPlaying = false
        current.loaded = false
        syncWifiLock(current)
        show(current)
        mutableState.update { it.copy(message = message) }
        host.castMessage(message)
    }

    private fun silence(current: Session) {
        revoke(current)
        if (session === current || session == null) releaseWifi()
        current.google?.let { google ->
            current.url?.let { url -> runCatching { google.stopMedia(url) } }
            current.url = null
            return
        }
        // Checked on the command lane, so a load still in flight is stopped too.
        command(current) { if (current.url != null) current.control.stop() }
    }

    private fun command(current: Session, block: () -> Unit): Job = scope.launch {
        try {
            withContext(commands) { if (!current.closed) block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RendererRefused) {
            if (session === current) host.castMessage("${current.renderer.name} refused that")
        } catch (e: Exception) {
            if (session === current) {
                releaseWifi()
                host.castMessage("${current.renderer.name} is not responding")
            }
        }
    }

    private fun show(current: Session, buffering: Boolean = false) {
        if (session !== current) return
        val track = current.track ?: return
        host.castShow(track, current.positionMs, current.durationMs, current.wantPlaying, buffering)
    }

    private fun report(message: String) {
        mutableState.update { it.copy(message = message) }
        host.castMessage(message)
    }

    private suspend fun pollGoogle(current: Session, google: GoogleCastLink) {
        try {
            while (session === current) {
                readGoogle(current, google)
                val nearEnd = current.wantPlaying && current.durationMs > 0 &&
                    current.durationMs - current.positionMs in 0L..3_000L
                if (!nearEnd) current.volume.refresh()
                delay(if (nearEnd) 150L else 750L)
            }
        } finally {
            val active = session
            if (active === current || active == null) releaseWifi()
        }
    }

    // Status callbacks and the progress poll share one main-thread completion gate.
    private fun readGoogle(current: Session, google: GoogleCastLink) {
        if (session !== current) return
        if (host.localOnly) return stop(LOCAL_MODE)
        val url = current.url ?: return
        current.preload.validate()
        val now = SystemClock.elapsedRealtime()
        val queue = checkNotNull(current.receiverQueue)
        try {
            google.removeRetired()
            val reported = google.reportedUrl
            if (queue.wasDiscarded(url, reported)) {
                // An edit crossed an already buffered advance. Stop the stale item
                // and ask the phone again, respecting pause, seek and sleep.
                google.stopMedia(requireNotNull(reported))
                if (!current.loaded) return // A manual replacement is already in flight.
                if (!current.wantPlaying || now < current.quietUntil) {
                    val count = current.countStart
                    current.track?.let { load(it, current.positionMs, current.wantPlaying) }
                    current.countStart = count
                } else finished(current)
                syncWifiLock(current)
                return
            }
            if (!current.loaded) return
            val next = reported != null && queue.matches(reported)
            val state = if (next) google.playback(requireNotNull(reported), false)
                else google.playback(url, current.started)
            // Let a confirmed end through the seek/play settling window, but never
            // an old finish after a seek back or a request to pause.
            if (now < current.quietUntil && !(state == GooglePlayback.FINISHED && reported == url &&
                    current.wantPlaying && current.durationMs > 0 && current.positionMs >= current.durationMs - 1_500L)
            ) return
            if (state == GooglePlayback.FINISHED || (state == GooglePlayback.STOPPED && google.loadingNext)) {
                if (queue.waitingForNext(now, google.loadingNext)) return
            }
            if (next && (state == GooglePlayback.PLAYING || state == GooglePlayback.PAUSED ||
                    state == GooglePlayback.BUFFERING)) {
                queue.advance { finished(current) }
                if (session !== current || current.url != reported || !current.loaded) {
                    if (session === current) google.stopMedia(requireNotNull(reported))
                    syncWifiLock(current)
                    return
                }
                google.remove(url)
            }
            when (state) {
                GooglePlayback.BUFFERING -> show(current, buffering = true)
                GooglePlayback.PLAYING, GooglePlayback.PAUSED -> {
                    current.wantPlaying = state == GooglePlayback.PLAYING
                    current.positionMs = google.positionMs.coerceAtLeast(0)
                    if (google.durationMs > 0) current.durationMs = google.durationMs
                    if (current.wantPlaying) {
                        current.started = true
                        confirmedPlaying(current)
                    }
                    show(current)
                    preload(current)
                }
                GooglePlayback.REPLACED ->
                    return stop("Another app took over ${current.renderer.name}", stopRenderer = false)
                GooglePlayback.FINISHED -> finished(current)
                GooglePlayback.FAILED -> if (next) finished(current)
                    else giveUp(current, "${current.renderer.name} can't play this track")
                GooglePlayback.STOPPED -> {
                    current.loaded = false
                    current.wantPlaying = false
                    revoke(current)
                    show(current)
                }
            }
        } catch (_: IllegalStateException) {
            return stop("Lost ${current.renderer.name}", stopRenderer = false)
        }
        syncWifiLock(current)
    }

    private fun finished(current: Session) {
        current.loaded = false
        current.started = false
        current.wantPlaying = false
        current.positionMs = 0
        current.url = null
        current.serving?.cancel()
        current.serving = null
        current.signal = null
        current.preload.finish(host::castTrackEnded)
    }

    private suspend fun poll(current: Session) {
        try {
            while (session === current) {
                val nearEnd = current.wantPlaying && current.durationMs > 0 &&
                    current.durationMs - current.positionMs in 0L..3_000L
                delay(if (nearEnd) 250L else 1_000L)
                if (session !== current) return
                if (host.localOnly) return stop(LOCAL_MODE)
                syncWifiLock(current)
                current.preload.validate()
                if (current.loadJob?.isActive == true) continue
                val stamp = current.stamp
                val loaded = current.loaded
                val reading = try {
                    withContext(commands) {
                        val transport = current.control.state()
                        val position = if (loaded && transport != TransportState.STOPPED && !current.closed) {
                            runCatching { current.control.position() }.getOrNull()
                        } else null
                        transport to position
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (++current.failures >= MAX_FAILURES) {
                        return stop("Lost ${current.renderer.name}", stopRenderer = false)
                    }
                    continue
                }
                current.failures = 0
                if (stamp != current.stamp || session !== current) continue
                if (loaded && SystemClock.elapsedRealtime() >= current.quietUntil) {
                    follow(current, reading.first, reading.second)
                }
                if (!nearEnd && session === current && current.loadJob?.isActive != true) current.volume.refresh()
            }
        } finally {
            val active = session
            if (active === current || active == null) releaseWifi()
        }
    }

    /** Mirrors what the renderer reports and notices the end of a track. */
    private fun follow(current: Session, transport: TransportState, position: RendererPosition?) {
        val reported = position?.trackUri.orEmpty()
        if (reported == current.url) {
            current.sawOwnAddress = true
            current.foreignPolls = 0
        } else if (current.sawOwnAddress && reported.startsWith("http")) {
            if (++current.foreignPolls >= 3) {
                stop("Another app took over ${current.renderer.name}", stopRenderer = false)
            }
            return
        }
        when (transport) {
            TransportState.BUSY -> if (current.wantPlaying) show(current, buffering = true)
            TransportState.PLAYING -> {
                current.started = true
                current.wantPlaying = true
                readPosition(current, position)
                confirmedPlaying(current)
                show(current)
                preload(current)
            }
            TransportState.PAUSED -> if (current.started) {
                current.wantPlaying = false
                readPosition(current, position)
                show(current)
            }
            TransportState.STOPPED -> {
                if (!current.started) {
                    if (current.wantPlaying && ++current.stoppedPolls >= 8) {
                        giveUp(current, "${current.renderer.name} can't play this track")
                    }
                    syncWifiLock(current)
                    return
                }
                val ended = current.wantPlaying && (!current.sawPosition || current.durationMs <= 0 ||
                    current.positionMs >= current.durationMs - END_WINDOW_MS)
                if (ended) {
                    finished(current)
                } else {
                    revoke(current)
                    current.loaded = false
                    current.started = false
                    current.wantPlaying = false
                    show(current)
                }
            }
        }
        syncWifiLock(current)
    }

    private fun confirmedPlaying(current: Session) {
        if (!current.countStart) return
        current.countStart = false
        current.track?.let { host.castStarted(it, current.positionMs) }
    }

    private fun readPosition(current: Session, position: RendererPosition?) {
        val duration = position?.durationMs ?: 0L
        if (current.durationMs <= 0 && duration > 0) current.durationMs = duration
        val at = position?.positionMs ?: return
        // Some renderers report zero as a track ends, which would hide that it finished.
        if (at == 0L && current.sawPosition) return
        if (at > 0) current.sawPosition = true
        current.positionMs = if (current.durationMs > 0) at.coerceAtMost(current.durationMs) else at
    }

    private fun syncWifiLock(current: Session) {
        if (session !== current || current.closed) return
        if (castWifiLockNeeded(sessionOpen = true, closed = current.closed, wantPlaying = current.wantPlaying)) {
            holdWifi()
        } else {
            releaseWifi()
        }
    }

    @Suppress("DEPRECATION")
    private fun holdWifi() {
        // Keeps Wi-Fi awake with the screen off while the renderer pulls the song.
        runCatching {
            val lock = wifiLock ?: app.getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "dazzit_cast")
                ?.apply { setReferenceCounted(false) }
                ?.also { wifiLock = it }
            if (lock != null && !lock.isHeld) lock.acquire()
        }
    }

    private fun releaseWifi() {
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
    }

    private companion object {
        const val LOCAL_MODE = "Switch to Mixed to cast"
        const val SETTLE_MS = 1_500L
        const val END_WINDOW_MS = 4_000L
        const val MAX_FAILURES = 5
    }
}
