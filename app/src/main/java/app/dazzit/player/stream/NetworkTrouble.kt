package app.dazzit.player.stream

import android.content.Context
import android.net.ConnectivityManager
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

private val busyServer = Regex("""HTTP (?:408|429|5\d\d)""")

/** A later empty search or bad candidate cannot disprove an earlier timeout. */
internal class MatchFailures {
    var connectionFailed = false
        private set

    fun record(error: Throwable) {
        if (error is kotlin.coroutines.cancellation.CancellationException) throw error
        if (isConnectionTrouble(error)) connectionFailed = true
    }
}

/** Why a stream resolution failed, in user-actionable terms. */
internal enum class StreamFailureAction {
    /** YouTube wants a (valid) sign-in before playing. Retryable after signing in. */
    SIGN_IN_REQUIRED,
    /** YouTube says this specific track cannot be played (removed, private, region). */
    TRACK_UNAVAILABLE,
    /** YouTube answered but gave no directly playable audio stream. */
    NO_PLAYABLE_STREAM,
    /** Anything else; no claim about the cause. */
    UNKNOWN,
}

/**
 * Classifies a stream-resolution failure from the exception chain.
 * Messages only: never includes URLs, cookies or tokens.
 */
internal fun streamFailureAction(error: Throwable): StreamFailureAction {
    var sawCipher = false
    var sawNoStream = false
    for (e in generateSequence(error) { it.cause }.take(8)) {
        val msg = e.message.orEmpty()
        val lower = msg.lowercase()
        if (lower.contains("login_required") || lower.contains("please sign in") ||
            lower.contains("sign in to confirm") || lower.contains("sign-in required") ||
            lower.contains("session expired") || lower.contains("age_restricted") ||
            lower.contains("age-restricted") || lower.contains("age verification")
        ) {
            // Age/login refusals can clear with a valid sign-in; never drop the track.
            return StreamFailureAction.SIGN_IN_REQUIRED
        }
        if (lower.contains("this video is private") || lower.contains("video is private")) {
            return StreamFailureAction.TRACK_UNAVAILABLE
        }
        if (lower.contains("cipher")) sawCipher = true
        // Generic UNPLAYABLE / "Video unavailable" is also YouTube's refusal for
        // blocked or sign-in-gated player requests (seen for known-playable
        // videos), so it must not be treated as a confirmed dead track.
        if (lower.contains("unplayable") || lower.contains("video unavailable") ||
            lower.contains("no playable") || lower.contains("no direct audio") ||
            lower.contains("no audio streams") || lower.contains("unsupported audio")
        ) {
            sawNoStream = true
        }
    }
    return when {
        sawCipher || sawNoStream -> StreamFailureAction.NO_PLAYABLE_STREAM
        else -> StreamFailureAction.UNKNOWN
    }
}

/**
 * Only a positively confirmed unavailable track is marked unavailable and
 * dropped from the queue. Sign-in refusals, unknown errors and missing-stream
 * (possibly transient or format-related) failures keep the track queued so a
 * later retry can still play it.
 */
internal fun streamFailureDropsTrack(action: StreamFailureAction): Boolean =
    action == StreamFailureAction.TRACK_UNAVAILABLE

/** Never expose raw player responses or infer an expired login from an access denial. */
internal fun playbackFailureMessage(error: Throwable, signedIn: Boolean): String {
    val action = streamFailureAction(error)
    for (cause in generateSequence(error) { it.cause }.take(8)) {
        if (cause is YouTubeAccessDenied) return "YouTube denied playback for this request (403)."
        if (cause is InnerTubeSessionExpiredException && cause.statusCode == 401)
            return "YouTube rejected this session (401). Sign in again in Sources."
        val reason = cause.message.orEmpty().lowercase()
        if ("confirm your age" in reason || "age_restricted" in reason || "age-restricted" in reason || "age verification" in reason)
            return "This track requires age verification in YouTube."
        if ("not a bot" in reason || "automated" in reason && "traffic" in reason)
            return "YouTube requested a verification check. Open YouTube to continue."
    }
    if (signedIn && action == StreamFailureAction.SIGN_IN_REQUIRED)
        return "YouTube requested sign-in despite a saved account. Check your session in Sources."
    return streamFailureMessage(action)
}

/** Short, truthful status shown when a streaming track cannot be prepared. */
internal fun streamFailureMessage(action: StreamFailureAction): String = when (action) {
    StreamFailureAction.SIGN_IN_REQUIRED ->
        "YouTube sign-in needed to stream. Sign in to YouTube Music in Settings, then try again."
    StreamFailureAction.TRACK_UNAVAILABLE -> "YouTube can't play this track"
    StreamFailureAction.NO_PLAYABLE_STREAM -> "YouTube didn't return a playable stream for this track"
    StreamFailureAction.UNKNOWN -> "Couldn't fetch this track from YouTube"
}

/**
 * Official-player fallback id: only a well-formed 11-character video id can be
 * opened in the official YouTube Music app/browser. Anything else yields null
 * (no action offered, nothing launched automatically).
 */
internal fun officialYouTubeVideoId(videoId: String?): String? =
    videoId?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }

/** Official watch URL for a validated id, or null. Never a stream URL. */
internal fun officialYouTubeWatchUrl(videoId: String?): String? =
    officialYouTubeVideoId(videoId)?.let { "https://music.youtube.com/watch?v=$it" }

/** True when a song may still exist and only the connection or the server failed. */
internal fun isConnectionTrouble(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(8).any {
        it is UnknownHostException || it is InterruptedIOException || it is SocketException || it is SSLException ||
            busyServer.containsMatchIn(it.message.orEmpty())
    }

internal fun isOffline(context: Context): Boolean =
    context.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null
