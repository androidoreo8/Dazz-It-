package app.dazzit.player.stream.cast

import android.content.Context
import android.net.Uri
import androidx.annotation.Keep
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.PendingResult
import com.google.android.gms.common.images.WebImage
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** The phone owns the queue, media session and short-lived LAN URLs. */
@Keep
class DazzitCastOptionsProvider : OptionsProvider {
    override fun getCastOptions(appContext: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setResumeSavedSession(false)
        .setEnableReconnectionService(false)
        .build()

    override fun getAdditionalSessionProviders(appContext: Context): List<SessionProvider>? = null
}

/** Only initialized on demand. A DAP without Play services can still discover UPnP speakers. */
internal object GoogleCastRoutes {
    private suspend fun framework(app: Context): CastContext {
        check(GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) == ConnectionResult.SUCCESS)
        return CastContext.getSharedInstance(app, Dispatchers.IO.asExecutor()).await()
    }

    private fun MediaRouter.routesFor(selector: MediaRouteSelector) =
        routes.filter { it.isEnabled && !it.isDefault && it.matchesSelector(selector) }

    private fun MediaRouter.RouteInfo.target(): CastTarget {
        val device = runCatching { extras?.let { CastDevice.getFromBundle(it) } }.getOrNull()
        return CastTarget(id, name, device?.inetAddress, device?.deviceId?.takeIf { it.isNotBlank() })
    }

    private fun MediaRouter.scan(selector: MediaRouteSelector, refresh: () -> Unit): () -> Unit {
        val listener = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        }
        addCallback(selector, listener, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        return { removeCallback(listener) }
    }

    suspend fun discover(app: Context, publish: (List<CastTarget>) -> Unit) {
        val selector = requireNotNull(framework(app).mergedSelector)
        val router = MediaRouter.getInstance(app)
        fun refresh() {
            publish(router.routesFor(selector).map { it.target() }.sortedBy { it.name.lowercase() })
        }
        val remove = router.scan(selector, ::refresh)
        try {
            refresh()
            delay(6_000)
        } finally {
            remove()
        }
    }

    suspend fun connect(app: Context, target: CastTarget, ended: (GoogleCastLink) -> Unit): GoogleCastLink {
        val cast = framework(app)
        val router = MediaRouter.getInstance(app)
        val selector = requireNotNull(cast.mergedSelector)
        return withCastRoute(
            listen = { refresh -> router.scan(selector, refresh) },
            find = { router.routesFor(selector).firstOrNull { target.matches(it.target()) } },
        ) { route ->
            val link = GoogleCastLink(cast.sessionManager, router, route, ended)
            try {
                check(withTimeoutOrNull(20_000) { link.select() } == true)
                link.keepRoute(selector)
                link
            } catch (failure: Exception) {
                link.close(false)
                throw failure
            }
        }
    }
}

internal enum class GooglePlayback { BUFFERING, PLAYING, PAUSED, FINISHED, STOPPED, FAILED, REPLACED }

internal fun googlePlayback(
    expected: String,
    reported: String?,
    playerState: Int,
    idleReason: Int,
    started: Boolean = false,
): GooglePlayback = when {
    !reported.isNullOrEmpty() && reported != expected -> GooglePlayback.REPLACED
    playerState == MediaStatus.PLAYER_STATE_IDLE -> when (idleReason) {
        // A late, anonymous end from the previous load must not skip a second song.
        MediaStatus.IDLE_REASON_FINISHED ->
            if (started || reported == expected) GooglePlayback.FINISHED else GooglePlayback.BUFFERING
        MediaStatus.IDLE_REASON_ERROR -> GooglePlayback.FAILED
        else -> GooglePlayback.STOPPED
    }
    reported == null -> GooglePlayback.BUFFERING
    playerState == MediaStatus.PLAYER_STATE_PLAYING -> GooglePlayback.PLAYING
    playerState == MediaStatus.PLAYER_STATE_PAUSED -> GooglePlayback.PAUSED
    else -> GooglePlayback.BUFFERING
}

/** SDK calls stay on the main thread. Route selection starts a session through SessionManager. */
internal class GoogleCastLink(
    private val manager: SessionManager,
    private val router: MediaRouter,
    private val route: MediaRouter.RouteInfo,
    private val ended: (GoogleCastLink) -> Unit,
) : SessionManagerListener<CastSession>, CastQueueRemote {
    private val ready = CompletableDeferred<Boolean>()
    private var session: CastSession? = null
    private val client get() = checkNotNull(session?.remoteMediaClient)
    private var closed = false

    suspend fun select(): Boolean {
        manager.addSessionManagerListener(this, CastSession::class.java)
        route.select()
        manager.currentCastSession?.takeIf { it.isConnected }?.let(::connected)
        return ready.await()
    }

    private fun connected(value: CastSession) {
        if (closed || router.selectedRoute.id != route.id || value !== manager.currentCastSession) return
        session = value
        ready.complete(value.remoteMediaClient != null)
    }

    private fun disconnected(value: CastSession) {
        if (closed || (session != null && value !== session)) return
        if (!ready.complete(false)) ended(this)
    }

    override fun onSessionStarting(session: CastSession) = Unit
    override fun onSessionStarted(session: CastSession, sessionId: String) = connected(session)
    override fun onSessionStartFailed(session: CastSession, error: Int) = disconnected(session)
    override fun onSessionEnding(session: CastSession) = Unit
    override fun onSessionEnded(session: CastSession, error: Int) = disconnected(session)
    override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
    override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = connected(session)
    override fun onSessionResumeFailed(session: CastSession, error: Int) = disconnected(session)
    override fun onSessionSuspended(session: CastSession, reason: Int) = disconnected(session)

    // Keep passive route updates for the selected device without continuing the active scan.
    private val passive = object : MediaRouter.Callback() {}

    fun keepRoute(selector: MediaRouteSelector) {
        router.addCallback(selector, passive, 0)
    }

    private var callback: RemoteMediaClient.Callback? = null

    fun onStatus(update: () -> Unit) {
        val listener = object : RemoteMediaClient.Callback() {
            override fun onQueueStatusUpdated() {
                if (!closed) runCatching { removeRetired() }
            }

            override fun onStatusUpdated() {
                if (!closed) update()
            }
        }
        // Polling remains available if registration races a disconnect.
        runCatching { client.registerCallback(listener) }.onSuccess { callback = listener }
    }

    fun close(stopReceiver: Boolean) {
        closed = true
        callback?.let { runCatching { client.unregisterCallback(it) } }
        callback = null
        runCatching { router.removeCallback(passive) }
        runCatching { manager.removeSessionManagerListener(this, CastSession::class.java) }
        runCatching {
            if (router.selectedRoute.id == route.id && (session == null || manager.currentCastSession === session)) {
                manager.endCurrentSession(stopReceiver)
            }
        }
    }

    private fun media(url: String, metadata: CastMetadata): MediaInfo {
        val tags = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(MediaMetadata.KEY_TITLE, metadata.title)
            putString(MediaMetadata.KEY_ARTIST, metadata.artist)
            putString(MediaMetadata.KEY_ALBUM_TITLE, metadata.album)
            metadata.artUrl?.takeIf { isWebImageUrl(it) }?.let { art ->
                runCatching {
                    val uri = Uri.parse(art)
                    addImage(if (metadata.artWidth > 0 && metadata.artHeight > 0) {
                        WebImage(uri, metadata.artWidth, metadata.artHeight)
                    } else WebImage(uri))
                }
            }
        }
        return MediaInfo.Builder(url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(metadata.mime)
            .setMetadata(tags)
            .apply { if (metadata.durationMs > 0) setStreamDuration(metadata.durationMs) }
            .build()
    }

    private var queueEnabled = true
    private val retired = mutableSetOf<String>()

    private suspend fun PendingResult<RemoteMediaClient.MediaChannelResult>.succeeded(): Boolean {
        val result = CompletableDeferred<Boolean>()
        setResultCallback { result.complete(it.status.isSuccess) }
        return withTimeoutOrNull(30_000) { result.await() } == true
    }

    suspend fun load(url: String, metadata: CastMetadata, positionMs: Long): Boolean {
        val info = media(url, metadata)
        val start = positionMs.coerceAtLeast(0)
        if (queueEnabled) {
            val accepted = try {
                val item = MediaQueueItem.Builder(info).setAutoplay(true).build()
                client.queueLoad(arrayOf(item), 0, MediaStatus.REPEAT_MODE_REPEAT_OFF, start, null).succeeded()
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                false
            }
            if (accepted || (reportedUrl == url && client.playerState != MediaStatus.PLAYER_STATE_IDLE)) return true
            queueEnabled = false
        }
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .setCurrentTime(start)
            .build()
        return client.load(request).succeeded()
    }

    override fun append(current: String, url: String, metadata: CastMetadata, rejected: () -> Unit) {
        runCatching {
            if (!queueEnabled || closed || reportedUrl != current) return rejected()
            val item = MediaQueueItem.Builder(media(url, metadata))
                .setAutoplay(true).setPreloadTime(20.0).build()
            client.queueAppendItem(item, null).setResultCallback { result ->
                if (closed) return@setResultCallback
                if (!result.status.isSuccess) {
                    val present = runCatching {
                        reportedUrl == url || client.mediaStatus?.queueItems?.any { it.media?.contentId == url } == true
                    }.getOrDefault(false)
                    if (!present) {
                        queueEnabled = false
                        rejected()
                    }
                }
                runCatching { removeRetired() }
            }
        }.onFailure { rejected() }
    }

    // INSERT may still be in flight when the phone edits its queue. Match by our
    // private URL, never by index or an item ID reused by a subsequent session.
    override fun remove(url: String) {
        if (closed) return
        // Only the preceding item and an outstanding INSERT can still be relevant.
        if (retired.size >= 4) retired.remove(retired.first())
        retired.add(url)
        runCatching { removeRetired() }
    }

    fun removeRetired() {
        if (retired.isEmpty()) return
        val status = client.mediaStatus ?: return
        for (item in status.queueItems) {
            val url = item.media?.contentId ?: continue
            if (item.itemId == status.currentItemId || !retired.remove(url)) continue
            runCatching {
                client.queueRemoveItem(item.itemId, null).setResultCallback {
                    if (!closed && !it.status.isSuccess) queueEnabled = false
                }
            }.onFailure { queueEnabled = false }
        }
    }

    val reportedUrl get() = client.mediaInfo?.contentId
    val loadingNext get() = (client.mediaStatus?.loadingItemId ?: MediaQueueItem.INVALID_ITEM_ID) !=
        MediaQueueItem.INVALID_ITEM_ID

    fun playback(url: String, started: Boolean): GooglePlayback =
        googlePlayback(url, reportedUrl, client.playerState, client.idleReason, started)

    val receiverAddress get() = session?.castDevice?.inetAddress
    val positionMs get() = client.approximateStreamPosition
    val durationMs get() = client.streamDuration

    fun stopMedia(url: String) {
        if (client.mediaInfo?.contentId == url) client.stop()
    }

    fun playPause(play: Boolean, failed: () -> Unit) =
        command(failed) { if (play) client.play() else client.pause() }

    fun seek(positionMs: Long, failed: () -> Unit) =
        command(failed) { client.seek(MediaSeekOptions.Builder().setPosition(positionMs).build()) }

    private fun command(failed: () -> Unit, send: () -> PendingResult<RemoteMediaClient.MediaChannelResult>) {
        runCatching { send().setResultCallback { if (!it.status.isSuccess && !closed) failed() } }
            .onFailure { failed() }
    }

    fun volume(): Int? = session?.volume?.takeIf { it in 0.0..1.0 }?.let { (it * 100).roundToInt() }
    fun setVolume(percent: Int) = checkNotNull(session).setVolume(percent.coerceIn(0, 100) / 100.0)
}
