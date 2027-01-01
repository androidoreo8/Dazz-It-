package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibrarySelectionTest {
    private fun track(n: Int) = LibraryTrack("id$n", "Track $n", if (n < 10) "A" else "B",
        "", LocalCodec.FLAC, AudioFormat(48000, 16, 2), 1000L, 500)

    @Test fun radioUsesTheSeedSourceAndRechecksItWhenOnlineResultsArrive() {
        val local = track(0)
        val online = track(1).copy(videoId = "aaaaaaaaaaa")
        val all = listOf(local, online)
        val state = DazzitUiState(queue = all, settings = app.dazzit.player.data.UserSettings(
            homeFeedMode = app.dazzit.player.data.HomeFeedMode.MIXED))
        val mixed = state.copy(streaming = state.streaming.copy(mixed = true))
        assertEquals(all, mixed.radioCandidates(local).toList())
        assertTrue(mixed.sameQueueSource(local, online))
        val separate = mixed.copy(streaming = mixed.streaming.copy(mixed = false))
        assertEquals(listOf(local), separate.radioCandidates(local).toList())
        assertEquals(listOf(online), separate.radioCandidates(online).toList())
        assertFalse(separate.sameQueueSource(local, online))
    }

    @Test fun radioKeepsFirstCopyAndExcludesSeed() {
        val tracks = (0..9999).map(::track)
        val state = DazzitUiState(queue = tracks, savedTracks = tracks.take(100))
        val result = radioQueue(state.localCandidates(), track(0), 0.5f, kotlin.random.Random(1))
        assertEquals(tracks.slice(1..4), result.take(4))
        assertEquals(12, result.distinctBy { it.id }.size)
        assertFalse(result.contains(track(0)))
        assertEquals(tracks, mergeTracks(tracks, sequenceOf(track(2).copy(title = "duplicate"))))
    }

    @Test fun localFolderPlaylistSurvivesReloadWithOnlineHome() = kotlinx.coroutines.runBlocking {
        val tracks = listOf(track(3), track(1))
        val state = MutableStateFlow(DazzitUiState(queue = tracks))
        val repo = app.dazzit.player.data.PlaylistRepository(org.robolectric.RuntimeEnvironment.getApplication())
        var requested = false
        PlaylistEdits(state) { requested = true }.createPlaylist("Folder mix", tracks)
        assertTrue(requested)
        repo.save(state.value.customPlaylists)
        val restored = repo.load()
        assertEquals("Folder mix", restored.single().name)
        for (filter in listOf(app.dazzit.player.data.LibrarySourceFilter.LOCAL, app.dazzit.player.data.LibrarySourceFilter.ALL)) {
            val items = app.dazzit.player.ui.components.buildCategoryItems(
                queue = tracks,
                category = app.dazzit.player.ui.components.LibraryCategory.PLAYLISTS,
                sortDescending = false,
                customPlaylists = restored,
                sourceFilter = filter,
                homeFeedMode = app.dazzit.player.data.HomeFeedMode.ONLINE,
            ).second
            assertEquals(tracks, items.single { it.customPlaylistId == restored.single().id }.tracks)
        }
    }

    @Test fun importCombinesRepeatedNamesAndSavesOnlyCommittedState() {
        val state = MutableStateFlow(DazzitUiState())
        val writes = mutableListOf<List<String>>()
        val edits = PlaylistEdits(state) { writes.add(state.value.customPlaylists.single().trackIds) }
        edits.mergeImportedPlaylistsIntoLocal(listOf(
            Triple("a", "Mix", listOf(track(1), track(2))),
            Triple("b", "Mix", listOf(track(2), track(3))),
        ))
        assertEquals(listOf("id1", "id2", "id3"), writes.single())
        assertEquals(3, state.value.queue.size)
        edits.moveTrackInPlaylist("a", 2, 0)
        assertEquals(listOf("id3", "id1", "id2"), writes.last())
        assertEquals(2, writes.size)
    }
}
