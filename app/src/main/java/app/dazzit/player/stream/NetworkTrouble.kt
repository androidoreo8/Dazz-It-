package app.dazzit.player.stream

import android.content.Context
import android.net.ConnectivityManager
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

private val busyServer = Regex("""HTTP (?:408|5\d\d)""")

/** A later empty search or bad candidate cannot disprove an earlier timeout. */
internal class MatchFailures {
    var connectionFailed = false
        private set

    fun record(error: Throwable) {
        error.throwIfCancelledOrRefused()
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

/**
 * Which account state actually produced a playback failure, as opposed to a
 * merely saved local account. A saved account that was never sent (guest or
 * anonymous-client attempts), was rejected, or changed mid-attempt must not
 * be conflated. Carries no credential material.
 */
internal enum class PlaybackAuthOutcome {
    /** The saved session was sent and rejected by the provider (401). */
    SESSION_REJECTED,
    /** The saved session was sent and the request was refused for another reason. */
    SESSION_USED_REFUSED,
    /** The failing request was made without a saved session (guest/anonymous). */
    GUEST,
    /** The saved session changed while the attempt was in flight; do not attribute. */
    STALE_SESSION,
    /** Cannot tell which attempt produced the failure. */
    UNKNOWN,
}

/** True when the session captured at attempt start is no longer the live one (presence or credentials changed). */
internal fun playbackSessionStale(atStart: InnerTubeSession?, now: InnerTubeSession?): Boolean {
    if (atStart == null || now == null) return (atStart == null) != (now == null)
    return atStart.cookieHeader != now.cookieHeader || atStart.sapisid != now.sapisid ||
        atStart.authUser != now.authUser || atStart.pageId != now.pageId ||
        (atStart.pageId == null && InnerTubeCookieParser.extractPageIdFromDatasync(atStart.datasyncId) !=
            InnerTubeCookieParser.extractPageIdFromDatasync(now.datasyncId))
}

/** Derives the actual account outcome for a failure; never from the live saved account alone. */
internal fun playbackAuthOutcome(
    error: Throwable,
    savedSessionPresentAtStart: Boolean,
    staleSession: Boolean,
): PlaybackAuthOutcome {
    if (staleSession) return PlaybackAuthOutcome.STALE_SESSION
    for (cause in generateSequence(error) { it.cause }.take(8)) {
        when (cause) {
            is InnerTubeSessionExpiredException ->
                if (cause.statusCode == 401) return PlaybackAuthOutcome.SESSION_REJECTED
            is YouTubeAccessDenied -> return when (cause.usedSavedSession) {
                true -> PlaybackAuthOutcome.SESSION_USED_REFUSED
                false -> PlaybackAuthOutcome.GUEST
                null -> if (savedSessionPresentAtStart) PlaybackAuthOutcome.UNKNOWN else PlaybackAuthOutcome.GUEST
            }
            is PlayerRefusal -> return when (cause.usedSavedSession) {
                true -> PlaybackAuthOutcome.SESSION_USED_REFUSED
                false -> PlaybackAuthOutcome.GUEST
                null -> if (savedSessionPresentAtStart) PlaybackAuthOutcome.UNKNOWN else PlaybackAuthOutcome.GUEST
            }
            else -> Unit
        }
    }
    // No typed refusal: with no saved session at start every attempt was guest.
    return if (!savedSessionPresentAtStart) PlaybackAuthOutcome.GUEST else PlaybackAuthOutcome.UNKNOWN
}

/**
 * An explicit provider refusal (access denied, player playability refusal or
 * a rejected session) anywhere in the chain. Terminal: it must not be
 * retried through another origin, client, resolver or range request.
 * Transient transport and format failures are not terminal.
 */
internal fun Throwable.isTerminalProviderRefusal(): Boolean =
    generateSequence(this) { it.cause }.take(8).any {
        it is YouTubeAccessDenied || it is PlayerRefusal ||
            (it is InnerTubeSessionExpiredException && it.statusCode == 401)
    }

internal fun Throwable.throwIfCancelledOrRefused() {
    if (this is kotlin.coroutines.cancellation.CancellationException || isTerminalProviderRefusal()) throw this
}

internal fun playbackRefusalMessage(error: Throwable, start: InnerTubeSession?, live: InnerTubeSession?): String =
    playbackFailureMessage(
        error,
        playbackAuthOutcome(error, start?.hasValidAuth == true, playbackSessionStale(start, live)),
        signedIn = start?.hasValidAuth == true,
    )

/** Never expose raw player responses or infer an expired login from an access denial. */
internal fun playbackFailureMessage(error: Throwable, outcome: PlaybackAuthOutcome, signedIn: Boolean = false): String {
    if (outcome == PlaybackAuthOutcome.STALE_SESSION) return "YouTube account changed. Try again."
    val action = streamFailureAction(error)
    for (cause in generateSequence(error) { it.cause }.take(8)) {
        if (cause is YouTubeAccessDenied && cause.statusCode == 429)
            return "YouTube is limiting requests. Try again later."
        if (YoutubeAddOn.missing && (cause is YouTubeAccessDenied || cause is PlayerRefusal))
            return YoutubeAddOn.NEEDED
        if (cause is YouTubeAccessDenied)
            return "YouTube denied playback for this request (${cause.statusCode})."
        if (cause is InnerTubeSessionExpiredException && cause.statusCode == 401)
            return "YouTube rejected this session (401). Sign in again in Sources."
        val reason = cause.message.orEmpty().lowercase()
        if ("confirm your age" in reason || "age_restricted" in reason || "age-restricted" in reason || "age verification" in reason)
            return "This track requires age verification in YouTube."
        if ("not a bot" in reason || "automated" in reason && "traffic" in reason)
            return "YouTube requested a verification check. Open YouTube to continue."
    }
    // Only blame the saved account when this failing request actually used it.
    if (outcome == PlaybackAuthOutcome.SESSION_USED_REFUSED &&
        action == StreamFailureAction.SIGN_IN_REQUIRED)
        return "YouTube requested sign-in on the saved account used for this request. Check your session in Sources."
    // A signed-in user must not be told to sign in because a request without the account was refused.
    if (outcome == PlaybackAuthOutcome.GUEST && signedIn && action == StreamFailureAction.SIGN_IN_REQUIRED)
        return "YouTube asked for sign-in on a request sent without your account. Try again later."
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
