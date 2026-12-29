package app.dazzit.player.widget

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.ListeningSessionEntry
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.TrackStatEntry
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetShelfTest {
    private fun track(id: String, album: String, artist: String = "Artist", added: Long = 0L) = LibraryTrack(
        id = id, title = "Song $id", artist = artist, album = album, codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2), durationMs = 1_000L, bitrateKbps = 900, addedAtMs = added,
    )

    private val tracks = listOf(
        track("a", "One", added = 1L),
        track("b", "One", added = 5L),
        track("c", "Two", "Other", added = 3L),
        track("d", "", "Other", added = 2L),
    )

    private fun played(id: String) = ListeningSessionEntry(id, "", "", "", "FLAC", true)

    private fun counted(id: String, plays: Int) = TrackStatEntry(id, "", "", "", "FLAC", true, 44_100, 16, plays)

    private fun titles(library: ShelfLibrary, source: WidgetSource, playlist: String = "") =
        WidgetShelf.items(library, source, playlist).map { it.key }

    @Test
    fun recentSongsAreNotRepeatedOrMissing() {
        val library = ShelfLibrary(tracks, stats = ListeningStatsData(playLog = listOf("c", "a", "c", "gone", "b").map(::played)))
        assertEquals(listOf("song:c", "song:a", "song:b"), titles(library, WidgetSource.RECENT))
        // Tapping one plays on into the rest.
        assertEquals(listOf("a", "b"), WidgetShelf.items(library, WidgetSource.RECENT, "")[1].tracks.map { it.id })
    }

    @Test
    fun mostPlayedStartsWithTheFavourite() {
        val counts = listOf(counted("a", 2), counted("b", 9), counted("c", 0)).associateBy { it.id }
        assertEquals(listOf("song:b", "song:a"), titles(ShelfLibrary(tracks, stats = ListeningStatsData(tracks = counts)), WidgetSource.MOST_PLAYED))
    }

    @Test
    fun newAlbumsShowOneCoverEach() {
        assertEquals(listOf("song:b", "song:c", "song:d"), titles(ShelfLibrary(tracks), WidgetSource.ADDED))
    }

    @Test
    fun aPlaylistKeepsItsOrderAndAMissingOneIsEmpty() {
        val library = ShelfLibrary(tracks, playlists = listOf(CustomPlaylist("p", "Mix", listOf("d", "a", "gone"))))
        assertEquals(listOf("song:d", "song:a"), titles(library, WidgetSource.PLAYLIST, "p"))
        assertTrue(titles(library, WidgetSource.PLAYLIST, "deleted").isEmpty())
    }

    @Test
    fun artistsHoldAllTheirSongs() {
        val items = WidgetShelf.items(ShelfLibrary(tracks), WidgetSource.ARTISTS, "")
        assertEquals(listOf("Artist", "Other"), items.map { it.title })
        assertEquals("2 songs", items.first().subtitle)
        assertEquals(listOf("a", "b"), items.first().tracks.map { it.id })
    }

    @Test
    fun aPinnedSongShowsUpInSpeedDial() {
        val library = ShelfLibrary(tracks, pins = listOf(SpeedDialPin(PinKind.SONG, "c", "Song c")))
        assertEquals(listOf("SONG:c"), titles(library, WidgetSource.SPEED_DIAL))
    }
}
