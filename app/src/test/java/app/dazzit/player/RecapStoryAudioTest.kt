package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.RecapPlaybackSnapshot
import app.dazzit.player.ui.RecapTrackResolution
import app.dazzit.player.ui.checkRecapPreviewBlocker
import app.dazzit.player.ui.isLocalRecapCandidate
import app.dazzit.player.ui.resolveExactLocalTopTrack
import app.dazzit.player.ui.shouldRestoreRecapSnapshot
import app.dazzit.player.ui.shouldResumeRestoredPlayback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapStoryAudioTest {

    private fun track(
        id: String,
        title: String = "Song",
        artist: String = "Artist",
        videoId: String? = null,
        isReferenceTone: Boolean = false,
        streamUnavailable: Boolean = false,
    ) = LibraryTrack(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2),
        durationMs = 180_000L,
        bitrateKbps = 900,
        uri = null,
        videoId = videoId,
        isReferenceTone = isReferenceTone,
        streamUnavailable = streamUnavailable,
    )

    @Test
    fun exactIdMatchRequiresLocalSchemeAndRejectsSubstitutes() {
        val exact = track(id = "local:1", title = "Same", artist = "Band")
        val sameTitleDifferentId = track(id = "local:2", title = "Same", artist = "Band")
        val remoteScheme = track(id = "local:3")
        val ytTrack = track(id = "yt:4", videoId = "abc")
        val peerTrack = track(id = "peer:5")
        val spotifyTrack = track(id = "spotify:6")
        val byosTrack = track(id = "byos:7")
        val toneTrack = track(id = "tone:8", isReferenceTone = true)

        assertEquals(
            RecapTrackResolution.Ready(exact),
            resolveExactLocalTopTrack("local:1", listOf(exact), { "content" }, { true }),
        )
        assertEquals(
            RecapTrackResolution.Ready(exact),
            resolveExactLocalTopTrack("local:1", listOf(exact), { "FILE" }, { true }),
        )
        assertEquals(
            RecapTrackResolution.Missing,
            resolveExactLocalTopTrack("local:1", listOf(sameTitleDifferentId), { "file" }, { true }),
        )
        assertEquals(
            RecapTrackResolution.NotLocal,
            resolveExactLocalTopTrack("local:3", listOf(remoteScheme), { "https" }, { true }),
        )
        assertEquals(
            RecapTrackResolution.NotLocal,
            resolveExactLocalTopTrack("local:1", listOf(exact), { "file" }, { false }),
        )
        assertFalse(isLocalRecapCandidate(ytTrack, "file", hasUri = true))
        assertFalse(isLocalRecapCandidate(peerTrack, "file", hasUri = true))
        assertFalse(isLocalRecapCandidate(spotifyTrack, "content", hasUri = true))
        assertFalse(isLocalRecapCandidate(byosTrack, "file", hasUri = true))
        assertFalse(isLocalRecapCandidate(toneTrack, "file", hasUri = true))
    }

    @Test
    fun blockersProtectRemoteRoutesStreamsAndExclusiveOutput() {
        val local = track("local:1")
        val peer = track("peer:1")
        val tone = track("tone:1", isReferenceTone = true)

        assertNotNull(checkRecapPreviewBlocker(true, false, local, false, false))
        assertNotNull(checkRecapPreviewBlocker(false, false, peer, false, false))
        assertNotNull(checkRecapPreviewBlocker(false, true, local, false, false))
        assertNotNull(checkRecapPreviewBlocker(false, false, tone, false, false))
        assertNotNull(checkRecapPreviewBlocker(false, false, local, true, false))
        assertNotNull(checkRecapPreviewBlocker(false, false, local, false, true))
        assertNull(checkRecapPreviewBlocker(false, false, local, false, false))
    }

    @Test
    fun restoreRespectsSupersededTrackRemoteRouteAndExplicitPause() {
        val prior = track("local:prior")
        val playingSnap = RecapPlaybackSnapshot(
            track = prior,
            positionMs = 42_000L,
            durationMs = 180_000L,
            wasPlaying = true,
            pendingRestorePosMs = null,
            explicitlyPaused = false,
        )
        val pausedSnap = playingSnap.copy(explicitlyPaused = true)

        assertTrue(shouldRestoreRecapSnapshot(playingSnap, false, false, false, "local:prior"))
        assertFalse(shouldRestoreRecapSnapshot(playingSnap, true, false, false, "local:prior"))
        assertFalse(shouldRestoreRecapSnapshot(playingSnap, false, true, false, "local:prior"))
        assertFalse(shouldRestoreRecapSnapshot(playingSnap, false, false, true, "local:prior"))
        assertFalse(shouldRestoreRecapSnapshot(playingSnap, false, false, false, "local:other"))

        assertTrue(shouldResumeRestoredPlayback(playingSnap, allowResume = true))
        assertFalse(shouldResumeRestoredPlayback(playingSnap, allowResume = false))
        assertFalse(shouldResumeRestoredPlayback(pausedSnap, allowResume = true))
        assertFalse(shouldResumeRestoredPlayback(playingSnap.copy(wasPlaying = false), allowResume = true))
    }
}
