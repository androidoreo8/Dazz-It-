package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.ui.*
import app.dazzit.player.ui.screens.IzDazzItMode
import app.dazzit.player.ui.screens.availableQuizModes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalOnlyPlaybackTest {
    private val file = LibraryTrack("song", "Local", "Artist", "Album", LocalCodec.FLAC,
        AudioFormat(44100, 16, 2), 60000L, 800, uri = Uri.parse("file:///music/song.flac"))
    private val online = file.copy(id = "yt:abc", uri = null, videoId = "abc")
    private val cache = online.copy(uri = Uri.parse("file:///cache/songs/abc/audio"))
    private val download = online.copy(id = "dl:abc", uri = Uri.parse("content://media/audio/1"))
    private val local = DazzitUiState(activeTrack = file, queue = listOf(file, online, download),
        playbackMode = PlaybackMode.SEQUENTIAL).let {
        it.copy(settings = it.settings.copy(homeFeedMode = HomeFeedMode.LOCAL))
    }

    @Test fun localPlaybackRequiresAnAudioSourceEvenWithAProviderId() {
        assertTrue(file.canPlayOffline())
        assertTrue(cache.canPlayOffline())
        assertTrue(download.canPlayOffline())
        assertTrue(file.copy(id = "spotify:local-match").canPlayOffline())
        assertTrue(file.copy(isReferenceTone = true, uri = null).canPlayOffline())
        assertFalse(online.canPlayOffline())
        assertFalse(online.copy(uri = Uri.parse("file:///cache/songs/.part-abc.0123/audio")).canPlayOffline())
        assertFalse(file.copy(id = "peer:art").canPlayOffline())
        assertFalse(file.copy(id = "spotify:abc", uri = null).canPlayOffline())
        assertFalse(file.copy(uri = Uri.parse("byos:catalog:abc")).canPlayOffline())
        assertFalse(file.copy(uri = Uri.parse("https://music.example/audio")).canPlayOffline())
    }

    @Test fun mixedModeCanUseDownloadsWithoutOpeningAPartialStreamOrPeerCover() {
        val part = online.copy(uri = Uri.parse("file:///cache/songs/.part-abc.0123/audio"))
        val mixed = DazzitUiState(queue = listOf(part, file.copy(id = "peer:art"), online),
            savedTracks = listOf(download))
        assertTrue(download.copy(durationMs = 0L).isOfflineDownload())
        assertFalse(part.copy(id = "dl:abc").isOfflineDownload())
        assertFalse(online.isOfflineDownload())
        assertEquals(download, mixed.matchOfflineRecording(online))
        assertNull(mixed.matchOfflineRecording(online.copy(title = "Different recording")))
        assertNull(mixed.copy(savedTracks = emptyList()).matchOfflineRecording(online))
    }

    @Test fun remotePlaceholderCannotHideACompleteSavedCopy() {
        val state = local.copy(savedTracks = listOf(cache), youtubeLikedTracks = listOf(online))
        assertEquals(cache, state.localCandidates().single { it.id == online.id })
        assertEquals(cache, buildAllTracksLookup(state)[online.id])
        val mixed = state.copy(settings = state.settings.copy(homeFeedMode = HomeFeedMode.MIXED))
        assertEquals(online, buildAllTracksLookup(mixed)[online.id])
        assertSame(state.queue, mixed.playableLibrary())
    }

    @Test fun downloadedVideoCanFollowLocalFileWithoutMixedQueue() {
        val flow = MutableStateFlow(local.copy(streaming = local.streaming.copy(mixed = false)))
        val queue = PlaybackQueue(flow)
        queue.enqueue(download, first = false)
        queue.enqueue(online, first = true)
        assertEquals(listOf(download), flow.value.upNextQueue)
        assertEquals(download, queue.take(0))
        assertEquals(download, nextTrack(flow.value)?.track)
        assertEquals(file, nextTrack(flow.value.copy(activeTrack = download, libraryRun = true), manual = true)?.track)
        assertNull(nextTrack(local.copy(activeTrack = online, playbackMode = PlaybackMode.REPEAT_ONE)))
    }

    @Test fun skipAndPreviewAgreeAcrossStaleQueueEntriesAndDjTracks() {
        val pending = listOf(online, download, online, file)
        for (dj in listOf(false, true)) {
            val flow = MutableStateFlow(local.copy(
                smartDjActive = dj, smartDjUpcoming = pending, upNextQueue = pending,
                playbackMode = if (dj) PlaybackMode.SMART_DJ else PlaybackMode.SEQUENTIAL,
            ))
            val queue = PlaybackQueue(flow)
            val memory = SmartSessionMemory()
            assertNull(queue.take(0))
            assertEquals(download, TransitionPreview().peek(flow.value, file.id, memory))
            assertEquals(download, queue.advance(false, memory)?.track)
            assertEquals(listOf(file), flow.value.upNextQueue)
            assertEquals(listOf(file), flow.value.smartDjUpcoming)
        }
    }

    @Test fun switchingToLocalInvalidatesAReservedOnlineShufflePick() {
        val preview = TransitionPreview()
        val memory = SmartSessionMemory()
        val mixed = local.copy(queue = listOf(file, online), playbackMode = PlaybackMode.SHUFFLE,
            settings = local.settings.copy(homeFeedMode = HomeFeedMode.MIXED))
        assertEquals(online, preview.peek(mixed, file.id, memory))
        val offline = local.copy(playbackMode = PlaybackMode.SHUFFLE)
        assertEquals(download, preview.peek(offline, file.id, memory))
        assertNull(nextTrack(offline) { online })
    }

    @Test fun onlineJobsStayCancelledAcrossRapidModeChanges() {
        val parent = Job()
        val scope = OnlineSessionScope(CoroutineScope(parent + Dispatchers.Unconfined))
        try {
            assertTrue(scope.launch { fail("Started before settings loaded") }.isCancelled)
            scope.setEnabled(true)
            val inFlight = scope.launch { awaitCancellation() }
            scope.setEnabled(true)
            assertTrue(inFlight.isActive)
            scope.setEnabled(false)
            assertTrue(inFlight.isCancelled)
            assertTrue(scope.launch { fail("Started in Local") }.isCancelled)
            scope.setEnabled(true)
            assertTrue(scope.launch {}.isCompleted)
            assertTrue(inFlight.isCancelled)
            assertTrue(parent.isActive)
        } finally {
            parent.cancel()
        }
    }

    @Test fun localQuizKeepsDeviceLibraryAndExcludesOnlinePools() {
        assertEquals(listOf(IzDazzItMode.LOCAL), availableQuizModes(localOnly = true))
        assertEquals(IzDazzItMode.entries, availableQuizModes(localOnly = false))
    }
}
