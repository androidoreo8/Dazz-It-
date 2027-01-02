package app.dazzit.player.stream

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uniffi.dazzit_core.YoutubeLikeQueue
import app.dazzit.player.net.withCancellableHttp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal enum class LikeResult { DONE, RETRY, AUTH }

internal fun sendYoutubeLike(
    session: InnerTubeSession, video: String, liked: Boolean, open: StreamConnection,
): LikeResult {
    if (!session.hasValidAuth || session.likeSyncId == null || officialYouTubeVideoId(video) != video) {
        return LikeResult.DONE
    }
    return try {
        val response = request(
            if (liked) "like/like" else "like/removelike",
            JSONObject().put("target", JSONObject().put("videoId", video)), session, open,
        )
        val error = response.optJSONObject("error")?.optInt("code") ?: 0
        when {
            response.optJSONObject("responseContext")?.optBoolean("loggedOut") == true ||
                error == 401 || error == 403 -> LikeResult.AUTH
            error in 500..599 || error == 408 -> LikeResult.RETRY
            else -> LikeResult.DONE
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: InnerTubeSessionExpiredException) {
        LikeResult.AUTH
    } catch (e: YouTubeAccessDenied) {
        if (e.statusCode == 429) LikeResult.DONE else LikeResult.AUTH
    } catch (e: Exception) {
        if (isConnectionTrouble(e)) LikeResult.RETRY else LikeResult.DONE
    }
}

/** Main-scope coordinator. One disk writer and at most one cancellable request. */
internal class YoutubeLikeSync(
    context: Context,
    private val scope: CoroutineScope,
    private val login: MusicLogin,
    private val open: StreamConnection,
    private val notifyUser: (String) -> Unit,
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "youtube-likes.json"))
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var queue: YoutubeLikeQueue? = null
    private var sending: Job? = null
    private var online = false
    var paused by mutableStateOf(false)
        private set

    private fun newQueue(owner: String, saved: String) = try {
        YoutubeLikeQueue(owner, saved)
    } catch (_: LinkageError) {
        // Android-only builds without the native library keep likes local.
        null
    }

    private val ready = scope.launch {
        val owner = login.session?.likeSyncId
        val saved = withContext(Dispatchers.IO) {
            runCatching { file.readFully().decodeToString() }.getOrDefault("")
        }
        if (owner != null && owner == login.session?.likeSyncId) {
            queue = newQueue(owner, saved)
            paused = queue?.paused() == true
        }
        wake.trySend(Unit)
    }

    init {
        login.onLikeSyncChanged = {
            sending?.cancel()
            queue = login.session?.likeSyncId?.let { newQueue(it, "") }
            paused = false
            wake.trySend(Unit)
        }
        scope.launch {
            ready.join()
            var saved: String? = null
            while (isActive) {
                val current = queue
                val next = if (online && sending == null) current?.reserve(System.currentTimeMillis()) else null
                val snapshot = current?.snapshot().orEmpty()
                if (saved != snapshot) {
                    val persisted = withContext(Dispatchers.IO) { persist(snapshot) }
                    if (persisted) saved = snapshot
                    if (current !== queue) continue
                    if (current != null && next != null && next.waitMs == 0L) {
                        // No send without a durable attempt count, or after consent was revoked.
                        val session = login.session
                        if (persisted && online && session?.likeSyncId != null && current.snapshot() == snapshot) {
                            send(current, session, next.videoId, next.liked)
                        } else {
                            current.complete(next.videoId, retry = persisted, authFailed = false)
                            continue
                        }
                    }
                }
                if (next != null && next.waitMs > 0L) {
                    withTimeoutOrNull(next.waitMs) { wake.receive() }
                } else wake.receive()
            }
        }
    }

    fun setOnline(value: Boolean) {
        if (value == online) return
        online = value
        if (!value) sending?.cancel()
        wake.trySend(Unit)
    }

    fun tap(trackId: String, video: String, liked: Boolean) {
        val owner = login.session?.likeSyncId ?: return
        if (!online) return
        scope.launch {
            ready.join()
            if (login.session?.likeSyncId != owner) return@launch
            queue?.tap(trackId, video, liked, System.currentTimeMillis())
            wake.trySend(Unit)
        }
    }

    private fun send(current: YoutubeLikeQueue, session: InnerTubeSession, video: String, liked: Boolean) {
        sending = scope.launch {
            var result = LikeResult.RETRY
            try {
                result = withContext(Dispatchers.IO) {
                    withCancellableHttp { sendYoutubeLike(session, video, liked, open) }
                }
            } finally {
                if (current === queue) {
                    current.complete(video, result == LikeResult.RETRY, result == LikeResult.AUTH)
                    if (current.paused()) {
                        paused = true
                        notifyUser("Sign in to YouTube Music again")
                    }
                }
                sending = null
                wake.trySend(Unit)
            }
        }
    }

    private fun persist(snapshot: String): Boolean = runCatching {
        if (snapshot.isEmpty()) file.delete() else {
            val out = file.startWrite()
            try {
                out.write(snapshot.encodeToByteArray())
                file.finishWrite(out)
            } catch (e: Exception) {
                file.failWrite(out)
                throw e
            }
        }
    }.isSuccess
}
