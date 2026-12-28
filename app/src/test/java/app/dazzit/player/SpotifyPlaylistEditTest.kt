package app.dazzit.player

import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.stream.needsMatch
import app.dazzit.player.stream.recoveryDownloadTarget
import app.dazzit.player.stream.spotify.DuplicateSpotifyTrack
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.stream.spotify.SpotifyEditAction
import app.dazzit.player.stream.spotify.SpotifyPlaylistEdit
import app.dazzit.player.stream.spotify.SpotifySyncedPlaylist
import app.dazzit.player.stream.spotify.SpotifyTrackItem
import app.dazzit.player.stream.spotify.spotifyPlaylistIds
import app.dazzit.player.stream.updateFailedDownloads
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.PlaylistEdits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpotifyPlaylistEditTest {
    private val ids = listOf("a", "b", "c").map { it.repeat(22) }
    private val songs = ids.map { SpotifyTrackItem(it, it.take(1), "Test") }
    private val remote = SpotifySyncedPlaylist("P".repeat(22), "Mix", totalTracks = 3, tracks = songs)
    private val local = CustomPlaylist("spotify_${remote.id}", "Mix", ids.map { "spotify:$it" })

    @Test fun movesUseOriginalInsertionBoundaryAndNeverReplacePlaylist() {
        val down = SpotifyPlaylistEdit(remote, 1, SpotifyEditAction.DOWN)
        var wrote = false
        val result = down.execute(
            snapshot = { if (wrote) "after" else "before" },
            readIds = { if (wrote) listOf(ids[0], ids[2], ids[1]) else ids },
            write = { method, body ->
                assertFalse(wrote)
                assertEquals("PUT", method)
                assertEquals("before", body.getString("snapshot_id"))
                assertEquals(1, body.getInt("range_start"))
                assertEquals(1, body.getInt("range_length"))
                assertEquals(3, body.getInt("insert_before"))
                assertFalse(body.has("uris"))
                wrote = true
                "after"
            },
        )
        assertEquals(listOf(songs[0], songs[2], songs[1]), result.tracks)
        assertEquals(0, SpotifyPlaylistEdit(remote, 1, SpotifyEditAction.UP).request("v").getInt("insert_before"))
    }

    @Test fun removeUsesUriAndSnapshotAndRequiresVerifiedOrder() {
        val edit = SpotifyPlaylistEdit(remote, 0, SpotifyEditAction.REMOVE)
        var writes = 0
        val failed = runCatching {
            edit.execute({ "before" }, { ids }) { method, body ->
                writes++
                assertEquals("DELETE", method)
                assertEquals("before", body.getString("snapshot_id"))
                assertEquals("spotify:track:${ids.first()}", body.getJSONArray("items").getJSONObject(0).getString("uri"))
                "after"
            }
        }
        assertTrue(failed.exceptionOrNull() is IllegalStateException)
        assertEquals(1, writes)
    }

    @Test fun staleAndAmbiguousEditsNeverWrite() {
        val edit = SpotifyPlaylistEdit(remote, 0, SpotifyEditAction.REMOVE)
        var writes = 0
        fun attempt(request: SpotifyPlaylistEdit, order: List<String>, version: () -> String = { "v" }) =
            runCatching { request.execute(version, { order }) { _, _ -> writes++; "after" } }.exceptionOrNull()
        assertTrue(attempt(edit, ids + ids.first()) is DuplicateSpotifyTrack)
        assertTrue(attempt(edit, ids.reversed()) is IllegalStateException)
        assertTrue(attempt(edit, ids.dropLast(1)) is IllegalStateException)
        var count = 0
        assertTrue(attempt(edit, ids) { (++count).toString() } is IllegalStateException)
        assertTrue(attempt(edit.copy(action = SpotifyEditAction.UP), ids) is IllegalArgumentException)
        assertTrue(attempt(edit.copy(playlist = remote.copy(isLikedSongs = true)), ids) is IllegalArgumentException)
        assertTrue(attempt(edit.copy(playlist = remote.copy(id = "../x")), ids) is IllegalArgumentException)
        assertEquals(0, writes)
    }

    @Test fun paginatedReadsRetainPositionsAndRejectUnavailableRows() {
        fun page(offset: Int) = JSONObject().put("offset", offset).put("total", ids.size)
            .put("items", JSONArray().put(JSONObject().put("item", JSONObject()
                .put("id", ids[offset]).put("name", "Song").put("uri", "spotify:track:${ids[offset]}"))))
        assertEquals(ids, spotifyPlaylistIds(::page))
        assertEquals(ids.first(), SpotifyClient.parseWebApiPlaylistTracksJson(page(0)).single().spotifyId)
        assertTrue(runCatching { spotifyPlaylistIds { page(0) } }.isFailure)
        assertTrue(runCatching {
            spotifyPlaylistIds { offset ->
                page(offset).also { it.getJSONArray("items").getJSONObject(0).put("item", JSONObject.NULL) }
            }
        }.isFailure)
    }

    @Test fun verifiedEditsSurviveReloadAndRefreshWithoutChangingOtherCopies() = runBlocking {
        val other = local.copy(id = "unrelated")
        val state = MutableStateFlow(DazzitUiState(
            customPlaylists = listOf(local, other), spotifyPlaylists = listOf(remote),
        ))
        var saves = 0
        val edits = PlaylistEdits(state) { saves++ }
        val move = SpotifyPlaylistEdit(remote, 0, SpotifyEditAction.DOWN)
        val moved = remote.copy(tracks = move.applyTo(songs))
        edits.applySpotifyEdit(move, moved)
        val remove = SpotifyPlaylistEdit(moved, 2, SpotifyEditAction.REMOVE)
        val remaining = moved.copy(tracks = moved.tracks.dropLast(1), totalTracks = 2)
        edits.applySpotifyEdit(remove, remaining)
        assertEquals(2, saves)
        assertEquals(listOf(remaining), state.value.spotifyPlaylists)
        val repo = PlaylistRepository(ApplicationProvider.getApplicationContext())
        repo.save(state.value.customPlaylists)
        val loaded = repo.load()
        assertEquals(listOf(local.trackIds[1], local.trackIds[0]), loaded.first().trackIds)
        assertEquals(other, loaded.last())
        state.value = state.value.copy(customPlaylists = loaded)
        edits.removeTrackFromPlaylist(local.id, local.trackIds[0])
        edits.mergeImportedPlaylistsIntoLocal(listOf(Triple(local.id, "Mix", remaining.tracks.map { it.toLibraryTrack() })))
        assertEquals(listOf(local.trackIds[1]), state.value.customPlaylists.first().trackIds)
    }

    @Test fun savedMatchRepairsDownloadWithoutChangingPlaylistIdentity() {
        val missing = songs.first().toLibraryTrack().copy(streamUnavailable = true)
        val chosen = "AbCdEfGhI_1"
        assertTrue(missing.needsMatch(emptySet(), null))
        assertFalse(missing.needsMatch(emptySet(), chosen))
        assertTrue(missing.needsMatch(setOf(missing.id), chosen))
        assertEquals(missing, recoveryDownloadTarget(missing, "bad"))
        val retry = recoveryDownloadTarget(missing, chosen)
        assertEquals(missing.id, retry.id)
        assertEquals(chosen, retry.videoId)
        assertFalse(retry.streamUnavailable)
        val failures = updateFailedDownloads(listOf(missing), retry, true)
        assertEquals(listOf(retry), failures)
        assertTrue(updateFailedDownloads(failures, retry, false).isEmpty())
    }
}
