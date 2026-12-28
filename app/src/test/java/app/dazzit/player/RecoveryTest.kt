package app.dazzit.player

import app.dazzit.player.hardware.splitGenres
import app.dazzit.player.stream.rankedMatches
import app.dazzit.player.stream.spotify.SpotifyTrackItem
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.PlaylistEdits
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryTest {
    private val source = SpotifyTrackItem("1", "Paper Moon", "The Trio", "Night", 180000L).toLibraryTrack()
    private val best = source.copy(videoId = "good", id = "yt:good")

    @Test fun rejectWrongArtistEditionAndDuration() {
        val candidates = listOf(
            best.copy(videoId = "other", artist = "Other"),
            best.copy(videoId = "live", title = "Paper Moon (Live)"),
            best.copy(videoId = "long", durationMs = 250000L),
            best.copy(videoId = "alt", album = "Compilation", durationMs = 184000L),
            best, best,
        )
        assertEquals(listOf("good", "alt"), rankedMatches(source, candidates).map { it.videoId })
    }

    @Test fun genresPreserveCompoundNames() {
        assertEquals(listOf("Pop", "R&B", "Hip/Hop"), splitGenres("Pop; R&B | pop, Hip/Hop"))
    }

    @Test fun sameNameImportsKeepSeparateOrdersAcrossRefresh() {
        val state = MutableStateFlow(DazzitUiState())
        val edits = PlaylistEdits(state) {}
        val imports = listOf(Triple("spotify_1", "Mix", listOf(source, best)), Triple("ytm_2", "Mix", listOf(best)))
        edits.mergeImportedPlaylistsIntoLocal(imports)
        edits.moveTrackInPlaylist("spotify_1", 1, 0)
        edits.mergeImportedPlaylistsIntoLocal(imports)
        assertEquals(listOf(listOf(best.id, source.id), listOf(best.id)), state.value.customPlaylists.map { it.trackIds })
    }
}
