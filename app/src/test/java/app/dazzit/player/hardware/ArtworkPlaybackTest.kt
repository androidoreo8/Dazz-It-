package app.dazzit.player.hardware

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.awaitArtworkPlayback
import app.dazzit.player.ui.canvasLookupAllowed
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import kotlin.math.*

class ArtworkPlaybackTest {
    private fun paused() = DazzitUiState(
        activeTrack = LibraryTrack("A", "Title", "Artist", "", LocalCodec.FLAC,
            AudioFormat(48000, 16, 2), 1000L, 500),
        isPlaying = false,
    )

    @Test fun canvasSearchNeedsPermissionUnlessTheSongAlreadyHasASpotifyId() {
        val restricted = paused().settings.copy(
            spotifyUnofficialEnabled = true, spotifyCanvasMatchAllTracks = false,
        )
        for (id in listOf("local:42", "yt:abcdefghijk", "spotify:", "spotify:track: ")) {
            check(!restricted.canvasLookupAllowed(id))
            check(restricted.copy(spotifyCanvasMatchAllTracks = true).canvasLookupAllowed(id))
        }
        check(restricted.canvasLookupAllowed("spotify:original"))
        check(!restricted.copy(spotifyUnofficialEnabled = false).canvasLookupAllowed("spotify:original"))
    }

    @Test fun permissionReturningRetriesTheCurrentSongButReopeningDoesNot() = runBlocking {
        for (fullFirst in listOf(false, true)) {
            val playback = ArtworkPlayback("A", fullFirst)
            playback.onNetworkPermission(false)
            check(playback.next { null } == null)
            playback.onNetworkPermission(false)
            check(playback.next { error("Still offline") } == null)
            playback.onNetworkPermission(true)
            val attempt = checkNotNull(playback.next {
                if (it == ClipStep.FULL) ArtworkClip(ClipSource.STREAM, "") else null
            })
            playback.onNetworkPermission(true)
            check(playback.next { error("Unchanged network") } === attempt)
        }
    }

    @Test fun pausePreservesEachPendingFallbackUntilResume() = runBlocking {
        val state = MutableStateFlow(paused())
        val playback = ArtworkPlayback("A")
        val probes = mutableListOf<ClipStep>()
        val resolve: suspend (ClipStep) -> ArtworkClip? = { step ->
            if (step == ClipStep.LOCAL) ArtworkClip(ClipSource.LOCAL, "file:///local")
            else {
                check(state.awaitArtworkPlayback("A"))
                probes.add(step)
                val source = if (step == ClipStep.RESOLVED) ClipSource.CANVAS else ClipSource.PREVIEW
                ArtworkClip(source, "https://example.invalid/$step")
            }
        }
        val local = checkNotNull(playback.next(resolve))
        check(local.clip.source == ClipSource.LOCAL)
        check(playback.retire(local, ClipFailure.DECODE))
        for (step in listOf(ClipStep.RESOLVED, ClipStep.PREVIEW)) {
            val pending = async(start = CoroutineStart.UNDISPATCHED) { playback.next(resolve) }
            check(!pending.isCompleted && step !in probes)
            state.value = state.value.copy(isPlaying = true)
            val attempt = checkNotNull(withTimeout(1000) { pending.await() })
            state.value = state.value.copy(isPlaying = false)
            check(playback.next(resolve) === attempt)
            check(playback.retire(attempt, ClipFailure.DECODE))
        }
        check(probes == listOf(ClipStep.RESOLVED, ClipStep.PREVIEW))
    }

    @Test fun cancelledReplacedOrLocalOnlyTrackCannotStartDeferredProbe() = runBlocking {
        val state = MutableStateFlow(paused())
        val cancelled = async(start = CoroutineStart.UNDISPATCHED) { state.awaitArtworkPlayback("A") }
        cancelled.cancelAndJoin()
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { state.awaitArtworkPlayback("A") }
        state.value = state.value.copy(activeTrack = state.value.activeTrack!!.copy(id = "B"), isPlaying = true)
        check(!withTimeout(1000) { waiting.await() })
        state.value = paused().copy(isPlaying = true, settings = state.value.settings.copy(homeFeedMode = HomeFeedMode.LOCAL))
        check(!state.awaitArtworkPlayback("A"))
        check(cancelled.isCancelled)
    }

    @Test fun fullVideoComesBeforeACachedClipAndIsNeverRetriedAfterDecoderFailure() = runBlocking {
        val playback = ArtworkPlayback("A", fullFirst = true)
        val visits = mutableListOf<ClipStep>()
        val resolve: suspend (ClipStep) -> ArtworkClip? = {
            visits.add(it)
            when (it) {
                ClipStep.FULL -> ArtworkClip(ClipSource.STREAM, "")
                ClipStep.RESOLVED -> ArtworkClip(ClipSource.CACHE, "file:///clip")
                else -> null
            }
        }
        for (source in listOf(ClipSource.STREAM, ClipSource.CACHE)) {
            val attempt = checkNotNull(playback.next(resolve))
            check(attempt.clip.source == source)
            check(playback.retire(attempt, ClipFailure.DECODE))
        }
        check(playback.next(resolve) == null)
        check(visits == listOf(ClipStep.FULL, ClipStep.LOCAL, ClipStep.RESOLVED, ClipStep.PREVIEW))
    }

    @Test fun shortModeKeepsTheFullVideoAsALastResort() = runBlocking {
        val visits = mutableListOf<ClipStep>()
        val attempt = ArtworkPlayback("A").next {
            visits.add(it)
            if (it == ClipStep.FULL) ArtworkClip(ClipSource.STREAM, "") else null
        }
        check(attempt?.clip?.source == ClipSource.STREAM)
        check(visits == listOf(ClipStep.LOCAL, ClipStep.RESOLVED, ClipStep.FULL))
    }

    @Test fun failedLocalThenCacheThenPreviewThenCover() = runBlocking {
        val playback = ArtworkPlayback("A")
        val visits = mutableListOf<ClipStep>()
        val sources = listOf(ClipSource.LOCAL, ClipSource.CACHE, ClipSource.PREVIEW)
        val resolve: suspend (ClipStep) -> ArtworkClip? = {
            visits.add(it)
            ArtworkClip(sources[it.ordinal], "file:///synthetic-${it.name}")
        }
        for ((i, reason) in listOf(ClipFailure.PREPARE, ClipFailure.DECODE, ClipFailure.NO_FRAME).withIndex()) {
            val attempt = checkNotNull(playback.next(resolve))
            check(attempt.clip.source == sources[i])
            check(playback.next(resolve) === attempt)
            attempt.fail(reason)
            attempt.fail(ClipFailure.START)
            check(attempt.failure.await() == reason)
            check(playback.retire(attempt, reason))
            check(!playback.retire(attempt, reason))
        }
        repeat(3) { check(playback.next(resolve) == null) }
        check(visits == listOf(ClipStep.LOCAL, ClipStep.RESOLVED, ClipStep.PREVIEW))
    }

    @Test fun missingOrRepeatedCandidateAndBlockedNetworkStopAtCover() = runBlocking {
        for (failure in listOf(ClipFailure.REJECTED, ClipFailure.BLOCKED)) {
            val playback = ArtworkPlayback("B")
            var lookups = 0
            val resolver: suspend (ClipStep) -> ArtworkClip? = {
                lookups++
                if (it == ClipStep.LOCAL) null else ArtworkClip(ClipSource.CANVAS, "file:///same")
            }
            val first = checkNotNull(playback.next(resolver))
            check(playback.retire(first, failure))
            check(playback.next(resolver) == null)
            check(lookups == if (failure == ClipFailure.BLOCKED) 2 else 3)
        }
    }

    @Test fun lateCallbackCannotRetireNewTrackOrReselection() = runBlocking {
        val resolve: suspend (ClipStep) -> ArtworkClip? = { ArtworkClip(ClipSource.LOCAL, "file:///same") }
        val old = checkNotNull(ArtworkPlayback("A").next(resolve))
        for (track in listOf("B", "A")) {
            val now = ArtworkPlayback(track)
            val active = checkNotNull(now.next(resolve))
            old.fail(ClipFailure.DECODE)
            check(!now.retire(old, old.failure.await()))
            check(now.current === active && !active.failure.isCompleted)
        }
    }

    @Test fun onlyMalformedUnchangedCacheIsDiscardable() {
        for (source in ClipSource.entries) {
            val clip = ArtworkClip(source, "file:///stub", 20, 50)
            for (failure in ClipFailure.entries) {
                val discard = source in setOf(ClipSource.CACHE, ClipSource.CANVAS, ClipSource.PREVIEW) &&
                    failure == ClipFailure.MALFORMED
                check(clip.canDiscard(failure, 20, 50) == discard)
                check(!clip.canDiscard(failure, 21, 50))
                check(!clip.canDiscard(failure, 20, 51))
            }
        }
    }

    @Test fun fitAndCoverPreserveAspectAndCircularFitSurvivesRotation() {
        check(artworkScale(0, 100, 16, 9, true, false) == null)
        val sizes = listOf(900 to 1600, 1600 to 900, 600 to 600)
        for ((w, h) in sizes + listOf(260 to 96, 96 to 260, 26 to 26)) {
            for ((vw, vh) in sizes) for (fit in listOf(false, true)) for (circle in listOf(false, true)) {
                val scale = checkNotNull(artworkScale(w, h, vw, vh, fit, circle))
                val width = w * scale.x
                val height = h * scale.y
                check(abs(width / height - vw.toFloat() / vh) < 0.0001f)
                if (!fit) {
                    check(width >= w - 0.001 && height >= h - 0.001)
                    check(abs(width - w) < 0.001 || abs(height - h) < 0.001)
                } else if (!circle) {
                    check(width <= w + 0.001 && height <= h + 0.001)
                    check(abs(width - w) < 0.001 || abs(height - h) < 0.001)
                } else {
                    for (angle in 0..355 step 5) for (x in listOf(-width/2, width/2)) for (y in listOf(-height/2, height/2)) {
                        val r = Math.toRadians(angle.toDouble())
                        val distance = hypot(x * cos(r) - y * sin(r), x * sin(r) + y * cos(r))
                        check(abs(distance - minOf(w, h) / 2.0) < 0.001)
                    }
                }
            }
        }
    }
}
