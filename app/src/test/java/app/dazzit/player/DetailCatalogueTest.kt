package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.detailLibraryTracks
import app.dazzit.player.ui.screens.loadDetailCatalogue
import app.dazzit.player.ui.screens.selectedAlbumTracks
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DetailCatalogueTest {
    private fun track(id: String, artist: String, album: String, albumArtist: String = "") = LibraryTrack(
        id, "Song $id", artist, album, LocalCodec.FLAC, AudioFormat(44_100, 16, 2), 60_000L, 800,
        uri = Uri.parse("file:///music/$id.flac"), albumArtist = albumArtist,
    )

    @Test
    fun albumEditsStayInsideTheChosenRelease() {
        val library = listOf(
            track("1", "Queen", "Greatest Hits"),
            track("2", "ABBA", "Greatest Hits"),
            track("3", "Queen", "Jazz"),
            track("4", "Queen Tribute", "Greatest Hits Live"),
        )
        fun ids(title: String, artist: String) = selectedAlbumTracks(library, title, artist).map { it.id }
        assertEquals(listOf("1"), ids(" greatest hits ", "queen"))
        assertEquals(listOf("2"), ids("Greatest Hits", "ABBA"))
        assertTrue(ids("Greatest Hits", "").isEmpty())
        assertTrue(ids("", "Queen").isEmpty())
        assertTrue(ids("Greatest Hits", "Nobody").isEmpty())
    }

    @Test
    fun aGuestCreditFindsTheWholeCompilationOnlyWhenItIsUnambiguous() {
        val mix = listOf(
            track("1", "Alice", "Mix", "Various Artists"),
            track("2", "Bob", "Mix", "Various Artists"),
        )
        assertEquals(listOf("1", "2"), selectedAlbumTracks(mix, "Mix", "Bob").map { it.id })
        val other = track("3", "Bob", "Mix", "DJ Carol")
        assertTrue(selectedAlbumTracks(mix + other, "Mix", "Bob").isEmpty())
    }

    @Test
    fun localModeNeverSearchesAndDropsALateReply() = runBlocking {
        var searched = false
        assertTrue(loadDetailCatalogue({ true }) { searched = true; listOf(track("1", "A", "B")) }.isEmpty())
        assertFalse(searched)

        var local = false
        assertTrue(loadDetailCatalogue({ local }) { local = true; listOf(track("1", "A", "B")) }.isEmpty())
        assertTrue(loadDetailCatalogue({ false }) { throw IOException("offline") }.isEmpty())
        assertEquals(1, loadDetailCatalogue({ false }) { listOf(track("1", "A", "B")) }.size)
    }

    @Test
    fun localModeShowsFilesWithoutWebArtwork() {
        val file = track("1", "A", "B").copy(coverUrl = "https://example.org/cover.jpg")
        val online = file.copy(id = "yt:abc", uri = null, videoId = "abc")
        val state = DazzitUiState(queue = listOf(file, online))
        val local = state.copy(settings = state.settings.copy(homeFeedMode = HomeFeedMode.LOCAL))
        assertEquals(listOf("1" to ""), local.detailLibraryTracks().map { it.id to it.coverUrl })
        assertEquals(2, state.detailLibraryTracks().size)
    }

    @Test fun searchRowsNameTheArtistAndLeaveEpisodesOut() {
        fun run(text: String, browse: String = "") = if (browse.isEmpty()) "{\"text\":\"$text\"}" else
            "{\"text\":\"$text\",\"navigationEndpoint\":{\"browseEndpoint\":{\"browseId\":\"$browse\"}}}"
        fun column(vararg runs: String) =
            "{\"musicResponsiveListItemFlexColumnRenderer\":{\"text\":{\"runs\":[${runs.joinToString(",")}]}}}"
        fun row(id: String, vararg runs: String) = "{\"musicResponsiveListItemRenderer\":{\"playlistItemData\":" +
            "{\"videoId\":\"$id\"},\"flexColumns\":[${column(run("Title"))},${column(*runs)}]}}"
        val dot = run(" • ")
        val data = org.json.JSONObject("{\"contents\":[" + listOf(
            row("aaaaaaaaaaa", run("Song"), dot, run("Alice", "UC1"), dot, run("3:21")),
            row("bbbbbbbbbbb", run("Canción"), dot, run("Bob", "UC2"), dot, run("2:10")),
            row("ccccccccccc", run("Song"), dot, run("3:21")),
            row("ddddddddddd", run("Episode"), dot, run("A Show", "MPSP1")),
            row("eeeeeeeeeee", run("Carol"), dot, run("12M views"), dot, run("3:00")),
        ).joinToString(",") + "]}")
        val songs = app.dazzit.player.stream.parseTrackNodes(data)
        assertEquals(listOf("Alice", "Bob", "", "Carol"), songs.map { it.artist })
        assertEquals(201_000L, songs.first().durationMs)
        val card = org.json.JSONObject("{\"musicCardShelfRenderer\":{\"title\":{\"runs\":[${run("Dora", "UC3")}]}," +
            "\"contents\":[${row("fffffffffff", run("Song"), dot, run("3:09"))}]}}")
        assertEquals(listOf("Dora"), app.dazzit.player.stream.parseTrackNodes(card).map { it.artist })
        assertEquals(5, app.dazzit.player.stream.parseTrackNodes(data, episodes = true).size)
    }

    @Test fun anArtistPageKeepsOnlyThatArtistsSongs() {
        val found = listOf(track("1", "Alice", "A"), track("2", "Alice Archive", "B"), track("3", "Bob & alice", "C"))
        fun ids(name: String) = app.dazzit.player.ui.screens.artistPageTracks(found, name).map { it.id }
        assertEquals(listOf("1", "3"), ids("Alice"))
        assertEquals(listOf("2"), ids("Archive"))
        assertEquals(3, ids("Nobody").size)
    }

    @Test fun aStationKeepsTheWholeArtistLineAndOnlyRealAlbums() {
        fun run(text: String, album: Boolean = false) = if (!album) """{"text":"$text"}""" else
            """{"text":"$text","navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_1"}}}"""
        fun row(id: String, last: String) = """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[${run("Title")}]},
            "longBylineText":{"runs":[${run("One")},${run(" & ")},${run("Two")},${run(" • ")},$last]},
            "lengthText":{"runs":[${run("2:11")}]},
            "menu":{"text":{"runs":[{"text":"Go to album"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_1"}}}}}"""
        val data = org.json.JSONObject("""{"contents":[${row("LrM_Y39Gmhk", run("1.3M views"))},${row("RhRNWAbeBpE", run("Record", true))}]}""")
        val songs = app.dazzit.player.stream.parseStation(data)
        assertEquals(listOf("One & Two", "One & Two"), songs.map { it.artist })
        assertEquals(listOf("", "Record"), songs.map { it.album })
        assertEquals(131_000L, songs.first().durationMs)
    }
}
