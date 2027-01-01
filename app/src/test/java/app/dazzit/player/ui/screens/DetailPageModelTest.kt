package app.dazzit.player.ui.screens

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.*
import org.junit.Test

class DetailPageModelTest {
    private fun track(id: String, artist: String, album: String) = LibraryTrack(
        id, "Song $id", artist, album, LocalCodec.FLAC, AudioFormat(44_100, 16, 2), 60_000L, 800,
    )

    @Test fun songsAtHandOutrankLoadingAndFailure() {
        assertEquals(DetailStatus.READY, detailStatus(true, null, true))
        assertEquals(DetailStatus.READY, detailStatus(false, DetailFailure.FAILED, true))
        assertEquals(DetailStatus.LOADING, detailStatus(true, null, false))
        assertEquals(DetailStatus.OFFLINE, detailStatus(false, DetailFailure.OFFLINE, false))
        assertEquals(DetailStatus.FAILED, detailStatus(false, DetailFailure.FAILED, false))
        assertEquals(DetailStatus.EMPTY, detailStatus(false, null, false))
    }

    @Test fun summariesNeverGuess() {
        assertEquals("", detailLength(emptyList()))
        assertEquals("", detailLength(listOf(60_000L, 0L)))
        assertEquals("under 1 min", detailLength(listOf(30_000L)))
        assertEquals("45 min", detailLength(listOf(45 * 60_000L)))
        assertEquals("1 hr", detailLength(listOf(60 * 60_000L)))
        assertEquals("1 hr 12 min", detailLength(listOf(70 * 60_000L, 2 * 60_000L)))
        assertEquals("1 song", songCount(1))
        assertEquals("1999 · 2 songs", detailMeta("1999", "2 songs", ""))
        assertEquals("", releaseYear(listOf("", "soon")))
        assertEquals("1999", releaseYear(listOf("2011-03-01", "1999-01-01", "1999")))
        assertEquals("1999", releaseYear(listOf("2011", "1999")))
    }

    @Test fun onlySongsNamingTheAlbumCountAsTheAlbum() {
        val local = listOf(track("1", "Queen", "Jazz"))
        val remote = listOf(track("2", "Queen", "jazz"), track("3", "Queen", "Hot Space"), track("4", "ABBA", "Jazz"))
        val page = albumPageTracks(local, remote, "Jazz", "Queen")
        assertTrue(page.isAlbum)
        assertEquals(listOf("1", "2"), page.tracks.map { it.id })
        val search = albumPageTracks(emptyList(), listOf(track("5", "Queen", "")), "Jazz", "Queen")
        assertFalse(search.isAlbum)
        assertEquals(listOf("5"), search.tracks.map { it.id })
    }

    @Test fun releasesComeOnlyFromAlbumNames() {
        val releases = artistReleases(listOf(track("1", "A", "One"), track("2", "A", "one "), track("3", "A", "")))
        assertEquals(listOf("One"), releases.map { it.first })
        assertEquals(2, releases.single().second.size)
    }

    @Test fun headerCollapsesWithScrollOrSnaps() {
        assertEquals(0f, headerCollapse(0, 0, 200, true), 0f)
        assertEquals(0.25f, headerCollapse(0, 50, 200, true), 0.001f)
        assertEquals(1f, headerCollapse(1, 0, 200, true), 0f)
        assertEquals(0f, headerCollapse(0, 50, 200, false), 0f)
        assertEquals(1f, headerCollapse(0, 150, 200, false), 0f)
    }
}
