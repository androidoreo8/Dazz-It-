package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PlaylistProvider
import app.dazzit.player.data.LinkedTrackStore
import app.dazzit.player.data.LinkedTracks
import app.dazzit.player.stream.DeezerPlaylistApi
import app.dazzit.player.stream.LinkImportException
import app.dazzit.player.stream.YoutubeMusicLinkPlaylist
import app.dazzit.player.stream.findPlaylistLink
import app.dazzit.player.stream.isCatalogOnlyTrackId
import app.dazzit.player.stream.matchLinkedTracks
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaylistLinkImportTest {

    private fun track(id: String, title: String, artist: String, ms: Long = 200_000L, album: String = "") =
        LibraryTrack(
            id = id, title = title, artist = artist, album = album, codec = LocalCodec.FLAC,
            format = AudioFormat(44_100, 16, 2), durationMs = ms, bitrateKbps = 0,
        )

    private fun row(id: Int, title: String) =
        """{"id":$id,"title":"$title","duration":354,"artist":{"name":"Queen"},
           "album":{"title":"A Night at the Opera","cover_big":"https://example.invalid/c.jpg"}}"""

    @Test
    fun findsALinkInsideSharedText() {
        val link = findPlaylistLink("Listen to this: https://www.deezer.com/en/playlist/908622995.")
        assertNotNull(link)
        assertEquals(PlaylistProvider.DEEZER, link!!.provider)
        assertEquals("908622995", link.playlistId)
        assertNull(findPlaylistLink("no link here"))
        assertNull(findPlaylistLink("https://example.com/playlist/1"))
        assertNull(findPlaylistLink("file:///playlist/1"))
    }

    @Test
    fun readsDeezerRowsAndSkipsBrokenOnes() {
        val page = DeezerPlaylistApi.parsePage(
            """{"data":[${row(1, "Bohemian Rhapsody")},{"id":2,"title":""}],"total":2}""",
        )
        assertEquals(2, page.rows)
        assertEquals(2, page.total)
        val only = page.tracks.single()
        assertEquals("deezer:1", only.id)
        assertEquals("Queen", only.artist)
        assertEquals("A Night at the Opera", only.album)
        assertEquals(354_000L, only.durationMs)
        assertNull(only.uri)
        assertNull(only.videoId)
        assertTrue(isCatalogOnlyTrackId(only.id))
    }

    @Test
    fun deezerErrorRepliesAreReported() {
        assertThrows(LinkImportException::class.java) {
            DeezerPlaylistApi.parsePage("""{"error":{"type":"DataException","message":"no data","code":800}}""")
        }
        assertThrows(LinkImportException::class.java) { DeezerPlaylistApi.parsePage("<html>") }
    }

    @Test
    fun followsDeezerPagesByIndexAndHonoursTheLimit() = runBlocking {
        val asked = mutableListOf<String>()
        val get: suspend (String) -> String = { url ->
            asked += url
            when {
                !url.contains("/tracks") -> """{"title":"Road trip"}"""
                url.contains("index=0&") ->
                    """{"data":[${row(1, "One")},${row(2, "Two")}],"total":3,"next":"https://evil.invalid/"}"""
                else -> """{"data":[${row(3, "Three")}],"total":3}"""
            }
        }
        val all = DeezerPlaylistApi.fetch("42", get = get)
        assertEquals("Road trip", all.name)
        assertEquals(listOf("deezer:1", "deezer:2", "deezer:3"), all.tracks.map { it.id })
        assertFalse(all.truncated)
        assertTrue(asked.all { it.startsWith("https://api.deezer.com/playlist/42") })
        assertEquals(3, asked.size)

        val short = DeezerPlaylistApi.fetch("42", maxTracks = 2, get = get)
        assertEquals(2, short.tracks.size)
        assertTrue(short.truncated)
    }

    @Test
    fun matchesLooselyAndListsMisses() {
        val library = listOf(
            track("a", "Bohemian Rhapsody (Remastered 2011)", "Queen", 355_000L),
            track("b", "Deja Vu", "Beyonce"),
            track("c", "Empire State of Mind", "Jay-Z"),
            track("d", "Song", "Band"),
            track("e", "Long One", "Band", 500_000L),
        )
        val source = listOf(
            track("deezer:1", "Bohemian Rhapsody - Remastered", "Queen", 354_000L),
            track("deezer:2", "Déjà Vu", "Beyoncé"),
            track("deezer:3", "Empire State of Mind (feat. Alicia Keys)", "Jay-Z, Alicia Keys"),
            track("deezer:4", "Song (Live)", "Band"),
            track("deezer:5", "Long One", "Band", 200_000L),
            track("deezer:6", "Missing", "Nobody"),
        )
        val result = matchLinkedTracks(source, library)
        assertEquals(3, result.matched)
        assertEquals(listOf("a", "b", "c", "deezer:4", "deezer:5", "deezer:6"), result.entries.map { it.id })
        assertEquals(listOf("deezer:4", "deezer:5", "deezer:6"), result.misses.map { it.id })
    }

    @Test
    fun prefersTheCopyFromTheSameAlbum() {
        val library = listOf(
            track("hits", "Song", "Band", album = "Greatest Hits"),
            track("debut", "Song", "Band", album = "Debut"),
        )
        val result = matchLinkedTracks(listOf(track("deezer:1", "Song", "Band", album = "Debut")), library)
        assertEquals("debut", result.entries.single().id)
    }

    @Test
    fun readsTheYoutubeShelfAndItsContinuation() {
        val first = JSONObject(
            """{"contents":{"musicPlaylistShelfRenderer":{"contents":[
               {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next-1"}}}}]}}}""",
        )
        val shelf = YoutubeMusicLinkPlaylist.shelf(first)!!
        assertEquals("next-1", YoutubeMusicLinkPlaylist.continuationToken(shelf))
        val more = JSONObject(
            """{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[]}}]}""",
        )
        assertNotNull(YoutubeMusicLinkPlaylist.continuationRows(more))
        assertNull(YoutubeMusicLinkPlaylist.continuationRows(JSONObject("{}")))
    }

    @Test
    fun onlySongsThatCanBeFoundAgainAreRemembered() {
        assertTrue(LinkedTracks.isRememberable(track("deezer:1", "A", "B")))
        assertTrue(LinkedTracks.isRememberable(track("spotify:x", "A", "B")))
        assertTrue(LinkedTracks.isRememberable(track("yt:abc", "A", "B").copy(videoId = "abc")))
        assertFalse(LinkedTracks.isRememberable(track("file", "A", "B")))
    }

    @Test
    fun rememberedSongsSurviveAReload() = runBlocking {
        val file = File.createTempFile("linked", ".json").apply { delete() }
        try {
            val first = LinkedTracks.from(track("deezer:1", "One", "B"))
            val second = LinkedTracks.from(track("deezer:2", "Two", "B"))
            LinkedTrackStore(file).remember(listOf(first))
            LinkedTrackStore(file).remember(listOf(second))
            LinkedTrackStore(file).remember(listOf(first.copy(title = "Renamed")))
            val loaded = LinkedTrackStore(file).load()
            assertEquals(listOf("deezer:2", "deezer:1"), loaded.map { it.id })
            assertEquals("Renamed", loaded.last().toLibraryTrack().title)
            assertNull(LinkedTracks.decode("not json"))
        } finally {
            file.delete()
        }
    }
}
