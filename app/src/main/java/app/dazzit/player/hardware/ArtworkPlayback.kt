package app.dazzit.player.hardware

import kotlinx.coroutines.CompletableDeferred
import kotlin.math.hypot

internal enum class ClipSource { LOCAL, CACHE, CANVAS, PREVIEW, STREAM }
internal enum class ClipFailure { REJECTED, PREPARE, START, DECODE, MALFORMED, NO_FRAME, BLOCKED }
internal enum class ClipStep { LOCAL, RESOLVED, PREVIEW, FULL }

internal class ArtworkClip(
    val source: ClipSource,
    val url: String,
    val cachedAt: Long? = null,
    val bytes: Long = 0,
    val picture: app.dazzit.player.stream.MusicVideoSession? = null,
) {
    fun canDiscard(failure: ClipFailure, modified: Long, length: Long): Boolean =
        failure == ClipFailure.MALFORMED && cachedAt != null && cachedAt == modified && bytes == length &&
            source in setOf(ClipSource.CACHE, ClipSource.CANVAS, ClipSource.PREVIEW)
}

// One fresh identity per attempt, even when a track is immediately selected again.
// Never include the URI in a data class, diagnostic or exception message.
class ArtworkAttempt internal constructor(internal val trackId: String, internal val clip: ArtworkClip) {
    internal val failure = CompletableDeferred<ClipFailure>()
    internal fun fail(reason: ClipFailure) { failure.complete(reason) }
}

internal class ArtworkPlayback(private val trackId: String, private val fullFirst: Boolean = false) {
    private var step: ClipStep? = if (fullFirst) ClipStep.FULL else ClipStep.LOCAL
    private val attempted = mutableSetOf<String>()
    private var networkAllowed: Boolean? = null
    var current: ArtworkAttempt? = null
        private set

    // Only restart the fallback chain. The song's player request budget lives in MusicVideoSession.
    fun onNetworkPermission(allowed: Boolean) {
        if (networkAllowed == allowed) return
        networkAllowed = allowed
        if (!allowed && current?.clip?.picture == null) return
        current = null
        attempted.clear()
        step = if (fullFirst) ClipStep.FULL else ClipStep.LOCAL
    }

    suspend fun next(resolve: suspend (ClipStep) -> ArtworkClip?): ArtworkAttempt? {
        current?.let { return it }
        while (true) {
            val request = step ?: return null
            val clip = resolve(request)
            step = when {
                request == ClipStep.FULL && fullFirst -> ClipStep.LOCAL
                request == ClipStep.LOCAL -> ClipStep.RESOLVED
                request == ClipStep.RESOLVED && clip == null && !fullFirst -> ClipStep.FULL
                request == ClipStep.RESOLVED && (clip?.source == ClipSource.CANVAS || clip?.source == ClipSource.CACHE) ->
                    ClipStep.PREVIEW
                else -> null
            }
            if (clip != null && attempted.add(clip.url)) {
                return ArtworkAttempt(trackId, clip).also { current = it }
            }
        }
    }

    fun retire(attempt: ArtworkAttempt, reason: ClipFailure): Boolean {
        if (current !== attempt) return false
        current = null
        if (reason == ClipFailure.BLOCKED && step != ClipStep.LOCAL) step = null
        return true
    }
}

/** Where the song is, so a full-length music video can follow it. */
class SongClock(val position: () -> Long, val durationMs: () -> Long, val speed: () -> Float)

/** A full video runs as long as its song. Short loops and cuts with an intro play on their own. */
internal fun followsSong(videoMs: Long, songMs: Long, fullVideo: Boolean = false): Boolean =
    songMs > 0 && videoMs > 0 && (fullVideo || videoMs > 45_000L) && kotlin.math.abs(videoMs - songMs) <= 3_000L

/** Decides when the video has to jump to stay with the song, and learns how long a jump takes to load. */
internal class VideoFollow {
    private var holdingEnd = false
    private var lastSong = -1L
    private var lastNow = 0L
    private var tries = 0
    private var quietUntil = 0L
    private var lead = 0L
    var stalled = false
        private set

    // A seek can land beyond the last frame of a slightly shorter cut. Hold
    // through pause/resume, then re-arm once playback leaves the ending.
    fun holdEnding(song: Long, duration: Long?, seek: (Long) -> Unit): Boolean {
        if (duration == null || song < duration - 500L) {
            holdingEnd = false
            return false
        }
        if (!holdingEnd) seek((duration - 1L).coerceAtLeast(0L))
        holdingEnd = true
        return true
    }

    fun reset() {
        lastSong = -1L
        lead = 0L
        stalled = false
        tries = 0
        quietUntil = 0L
    }

    fun target(now: Long, song: Long, video: Long, rate: Float = 1f): Long? {
        val expected = ((now - lastNow) * rate).toLong()
        val jumped = lastSong < 0 || song < lastSong - 300L ||
            (song != lastSong && kotlin.math.abs(song - lastSong - expected) > 1_500L)
        if (jumped) reset()
        lastSong = song
        lastNow = now
        val behind = song - video
        // Only a real discontinuity starts a new correction budget. A slow link
        // must not keep seeking, and an old buffering estimate cannot bias a seek.
        stalled = tries >= 3 && now >= quietUntil && kotlin.math.abs(behind) > 4_000L
        if (now < quietUntil || kotlin.math.abs(behind) <= (if (jumped) 100L else 750L) || tries >= 3) return null
        if (tries > 0) lead = (lead + behind).coerceIn(0L, 4_000L)
        tries++
        quietUntil = now + 4_000L
        return song + lead
    }
}

internal data class ArtworkScale(val x: Float, val y: Float)

// TextureView starts stretched to the host. Undo that stretch about the center.
// A rectangle fits a circular label only when its diagonal fits the diameter.
internal fun artworkScale(w: Int, h: Int, vw: Int, vh: Int, fit: Boolean, circle: Boolean): ArtworkScale? {
    if (minOf(w, h, vw, vh) <= 0) return null
    val sx = w.toFloat() / vw
    val sy = h.toFloat() / vh
    val uniform = when {
        !fit -> maxOf(sx, sy)
        circle -> minOf(w, h) / hypot(vw.toFloat(), vh.toFloat())
        else -> minOf(sx, sy)
    }
    return ArtworkScale(uniform / sx, uniform / sy)
}
