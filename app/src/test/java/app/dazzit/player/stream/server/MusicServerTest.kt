package app.dazzit.player.stream.server

import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LinkedTracks
import app.dazzit.player.data.PlaylistCodec
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.data.UserSettings
import app.dazzit.player.stream.JellyfinServerConfig
import app.dazzit.player.stream.SubsonicServerConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MusicServerTest {
    private val subsonic = SubsonicServerConfig("home", "Navidrome", "https://music.example.org", "alice", "hunter2")
    private val jellyfin =
        JellyfinServerConfig("den", "Jellyfin", "https://jelly.example.org", "alice", "tok3n", "user1")
    private val song = ServerSong("s:1", "So What", "Miles Davis", "Kind of Blue", 562_000L, 2_822,
        192_000, 24, 2, "flac", "audio/flac", replayGainTrackDb = -4.2f)

    private fun assertPrivate(text: String) {
        for (secret in listOf("hunter2", "tok3n", "alice", "example.org")) {
            assertFalse("$secret in $text", secret in text)
        }
    }

    @Test
    fun referencesKeepTheSongIdAndRejectAddresses() {
        val ref = ServerLinks.parse("subsonic:home:s:1")!!
        assertEquals(ServerLinks.Ref(ServerKind.SUBSONIC, "home", "s:1"), ref)
        assertNull(ServerLinks.parse("subsonic:home:"))
        assertNull(ServerLinks.parse("local:home:1"))
        assertNull(ServerLinks.parse("subsonic:https://music.example.org/rest/stream?id=1"))
        assertNull(ServerLinks.parse("jellyfin:den:1?api_key=tok3n"))
    }

    @Test
    fun signedAddressesAreHiddenFromLogs() {
        assertPrivate(ServerLinks.redact("Failed https://music.example.org/rest/stream.view?u=alice&t=abc&s=def now"))
        assertPrivate(ServerLinks.redact("https://alice:hunter2@music.example.org/a"))
        assertEquals("see https://example.com/help", ServerLinks.redact("see https://example.com/help"))
        assertPrivate(subsonic.toString())
        assertPrivate(jellyfin.toString())
    }

    @Test
    fun playlistsAndSavedTracksCarryNoSignInData() {
        for (server in listOf(SubsonicServer(subsonic), JellyfinServer(jellyfin))) {
            val track = server.toTrack(song)
            assertNull(track.uri)
            assertEquals("", track.coverUrl)
            assertPrivate(track.toString())
            for (format in PlaylistFormat.entries) assertPrivate(PlaylistCodec.export("Mix", listOf(track), format))

            assertTrue(LinkedTracks.isRememberable(track))
            val saved = LinkedTracks.from(track)
            assertPrivate(Json.encodeToString(saved))
            val restored = saved.toLibraryTrack()
            assertEquals(track.id, restored.id)
            assertEquals(track.format, restored.format)
            assertEquals(track.replayGainTrackDb, restored.replayGainTrackDb)
        }
    }

    @Test
    fun localModeAndOtherServersResolveToNothing() {
        val online = UserSettings(subsonicServersJson = Json.encodeToString(listOf(subsonic)))
        val ref = ServerLinks.Ref(ServerKind.SUBSONIC, "home", "s:1")
        assertNotNull(online.resolveServer(ref))
        assertNull(online.resolveServer(ref.copy(serverId = "other")))
        assertNull(online.resolveServer(ref.copy(kind = ServerKind.JELLYFIN)))
        assertNull(online.copy(homeFeedMode = HomeFeedMode.LOCAL).resolveServer(ref))
        assertNull(UserSettings(subsonicServersJson = "broken").resolveServer(ref))
    }

    @Test
    fun albumPagesStopAtTheEnd() = runBlocking {
        fun reply(count: Int) = """{"subsonic-response":{"status":"ok","albumList2":{"album":[""" +
            (1..count).joinToString(",") { """{"id":"a$it","name":"Album $it"}""" } + "]}}}"
        var rows = 2
        val server = SubsonicServer(subsonic) { reply(rows) }
        assertEquals(12, server.albums(AlbumSort.NEWEST, 10, 2).nextOffset)
        assertNull(server.albums(AlbumSort.RANDOM, 0, 2).nextOffset)
        rows = 1
        assertNull(server.albums(AlbumSort.NEWEST, 12, 2).nextOffset)

        val jelly = JellyfinServer(jellyfin) { _, _ ->
            """{"Items":[{"Id":"a","Name":"Miles"},{"Id":"b","Name":"Nina"}],"TotalRecordCount":3}"""
        }
        assertEquals(2, jelly.artists(0, 2).nextOffset)
        assertNull(jelly.artists(1, 2).nextOffset)
    }

    @Test
    fun errorsShownToTheUserHoldNoAddress() {
        assertPrivate(safeServerError(IOException("https://music.example.org/?u=alice&t=1")).message!!)
        val wrong = """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"alice hunter2"}}}"""
        val error = assertThrows(ServerError::class.java) {
            runBlocking { SubsonicServer(subsonic) { wrong }.ping() }
        }
        assertEquals("Wrong username or password", error.message)
        assertThrows(ServerError::class.java) { serverAddress("https://alice:hunter2@music.example.org", ServerKind.JELLYFIN) }
    }

    @Test fun playlistPagesKeepRepeatedEntriesAndExplicitGenres() = runBlocking {
        val server = JellyfinServer(jellyfin) { url, _ ->
            check("Limit=200" in url)
            if ("StartIndex=0&" in url) {
                """{"TotalRecordCount":3,"Items":[{"Id":"a","Genres":["A/B","Grid","grid"]},{"Id":"b"}]}"""
            } else {
                check("StartIndex=2&" in url)
                """{"TotalRecordCount":3,"Items":[{"Id":"a"}]}"""
            }
        }
        val songs = server.playlistSongs("sample")
        check(songs.map { it.id } == listOf("a", "b", "a"))
        check(songs.first().genres == listOf("A/B", "Grid"))
        val saved = LinkedTracks.from(server.toTrack(songs.first()))
        check(saved.toLibraryTrack().genres == songs.first().genres)
    }

    @Test fun interruptedPlaylistPageDoesNotReturnPartialSuccess() = runBlocking {
        val server = JellyfinServer(jellyfin) { _, _ -> """{"TotalRecordCount":2,"Items":[]}""" }
        check(runCatching { server.playlistSongs("sample") }.exceptionOrNull() is ServerError)
    }
}
