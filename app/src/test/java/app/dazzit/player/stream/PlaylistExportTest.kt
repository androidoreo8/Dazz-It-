package app.dazzit.player.stream

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaylistExportTest {
    private val session = InnerTubeSession(cookieHeader = "cookie", sapisid = "id")
    private val writes = mutableListOf<Pair<String, JSONObject>>()

    private fun video(n: Int) = "video%06d".format(n)
    private val songs = (1..3).associate { n ->
        "s$n" to LibraryTrack("s$n", "Song $n", "Artist", "", LocalCodec.OPUS, AudioFormat(48_000, 16, 2),
            1_000L, 0, videoId = video(n))
    }
    private val road = CustomPlaylist("p", "Road Trip", listOf("s1", "s2", "s3"))

    private fun header(id: String, name: String) =
        """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$name"}]},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"VL$id"}}}}"""

    private fun row(n: Int) =
        """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"${video(n)}"},"flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song $n"}]}}}]}}"""

    private fun more(token: String) = """"continuations":[{"nextContinuationData":{"continuation":"$token"}}]"""

    private fun export(vararg pages: Pair<String, String>, reply: String = "{}") = runBlocking {
        val replies = pages.toMap()
        YoutubeMusicPlaylistSync.exportPlaylists(session, listOf(road), songs) { endpoint, args ->
            if (endpoint == "browse") {
                val key = args.optString("browseId").ifEmpty { args.optString("continuation") }
                JSONObject(replies.getValue(key))
            } else {
                writes += endpoint to args
                JSONObject(reply)
            }
        }
    }

    private val library = "FEmusic_liked_playlists"

    @Test
    fun aPlaylistOnALaterPageIsUpdatedInsteadOfDuplicated() {
        val report = export(
            library to """{"gridRenderer":{"items":[${header("PLother", "Other")}],${more("lib2")}}}""",
            "lib2" to """{"gridContinuation":{"items":[${header("PLroad", "road  trip")}]}}""",
            "VLPLroad" to """{"musicPlaylistShelfRenderer":{"contents":[${row(1)}],${more("songs2")}}}""",
            "songs2" to """{"musicPlaylistShelfContinuation":{"contents":[${row(2)}]}}""",
            reply = """{"status":"STATUS_SUCCEEDED"}""",
        )
        val (endpoint, body) = writes.single()
        assertEquals("browse/edit_playlist", endpoint)
        assertEquals("PLroad", body.getString("playlistId"))
        val actions = body.getJSONArray("actions")
        assertEquals(1, actions.length())
        assertEquals(video(3), actions.getJSONObject(0).getString("addedVideoId"))
        assertEquals(1, report.exportedTracks)
    }

    @Test
    fun aMissingPlaylistIsCreatedOnce() {
        val report = export(
            library to """{"gridRenderer":{"items":[${header("PLother", "Other")}]}}""",
            reply = """{"playlistId":"PLnew"}""",
        )
        assertEquals("playlist/create", writes.single().first)
        assertEquals(3, report.exportedTracks)
    }

    @Test
    fun anUnreadableLibraryOrPlaylistWritesNothing() {
        assertThrows(IllegalStateException::class.java) { export(library to """{"contents":{}}""") }
        assertThrows(IllegalStateException::class.java) {
            export(library to """{"gridRenderer":{"items":[]},"responseContext":{"loggedOut":true}}""")
        }
        assertThrows(IllegalStateException::class.java) {
            export(
                library to """{"gridRenderer":{"items":[${header("PLroad", "Road Trip")}]}}""",
                "VLPLroad" to """{"contents":{}}""",
            )
        }
        assertTrue(writes.isEmpty())
    }

    @Test
    fun aRefusedWriteIsNotReportedAsSuccess() {
        val empty = library to """{"gridRenderer":{"items":[]}}"""
        for (reply in listOf("""{"status":"STATUS_FAILED"}""", """{"error":{}}""", "{}")) {
            assertThrows(IllegalStateException::class.java) { export(empty, reply = reply) }
        }
    }

    private fun spotifyId(n: Int) = "track%017d".format(n)

    private fun spotifyPage(offset: Int, total: Int) = JSONObject().put("offset", offset).put("total", total)
        .put("items", JSONArray((offset until minOf(offset + 100, total)).map {
            JSONObject().put("track", JSONObject().put("uri", "spotify:track:${spotifyId(it)}"))
        }))

    @Test
    fun spotifyChecksEveryPageBeforeAdding() = runBlocking {
        val added = mutableListOf<List<String>>()
        val wanted = listOf(5, 150, 249, 250, 250).map { "spotify:track:${spotifyId(it)}" }
        val count = SpotifyClient.addMissingTracks(wanted, { true }, { spotifyPage(it, 250) }) { added += it }
        assertEquals(1, count)
        assertEquals(listOf(listOf("spotify:track:${spotifyId(250)}")), added)
    }

    @Test
    fun spotifyStopsBeforeWritingWhenTurnedOff() {
        var allowed = true
        var wrote = false
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                SpotifyClient.addMissingTracks(
                    listOf("spotify:track:${spotifyId(1)}"), { allowed },
                    { allowed = false; spotifyPage(it, 0) },
                ) { wrote = true }
            }
        }
        assertEquals(false, wrote)
    }
}
