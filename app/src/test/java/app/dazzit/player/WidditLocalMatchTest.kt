package app.dazzit.player.ui

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.integrations.widdit.WidditRoom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidditLocalMatchTest {
    private val hostRoom = WidditRoom(
        trackId = "song:11111111-2222-3333-4444-555555555555",
        trackTitle = "Midnight Echoes",
        trackArtist = "The Harbor",
        trackAlbum = "North Coast",
        trackDurationMs = 210_000L,
        trackSource = "local",
        trackArtworkUrl = "https://untrusted.example/art.jpg",
        playing = true,
        positionMs = 45_000L,
    )

    private fun candidate(
        videoId: String? = "abcdefghijk",
        title: String = "Midnight Echoes",
        artist: String = "The Harbor",
        album: String = "North Coast",
        durationMs: Long = 210_000L,
        coverUrl: String = "https://other.example/cover.jpg",
    ) = LibraryTrack(
        id = videoId?.let { "yt:$it" } ?: "local-1",
        title = title,
        artist = artist,
        album = album,
        codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2),
        durationMs = durationMs,
        bitrateKbps = 900,
        videoId = videoId,
        coverUrl = coverUrl,
    )

    @Test fun matchesCleanedTitleArtistAndDurationWithinThreeSeconds() {
        val source = widditSourceTrack(hostRoom)!!
        val match = pickWidditOnlineMatch(
            source,
            listOf(
                candidate(videoId = "farther0001", durationMs = 213_000L, album = "Other"),
                candidate(videoId = "closest0002", title = "Midnight Echoes (Official Audio)", artist = "The Harbor - Topic", durationMs = 211_000L),
            ),
        )
        assertNotNull(match)
        assertEquals("yt:closest0002", match!!.id)
        assertEquals("closest0002", match.videoId)
        assertNull(match.uri)
        assertEquals(LocalCodec.OPUS, match.codec)
        assertFalse(match.codec.isLossless())
        assertEquals("https://i.ytimg.com/vi/closest0002/hqdefault.jpg", match.coverUrl)
        assertFalse("untrusted" in match.coverUrl)
        assertFalse("other.example" in match.coverUrl)

        val accented = widditSourceTrack(hostRoom.copy(trackTitle = "Café (2020 Remaster)", trackArtist = "Beyoncé"))!!
        val accentedHit = pickWidditOnlineMatch(
            accented,
            listOf(candidate(videoId = "accented001", title = "Cafe (Lyrics)", artist = "Beyonce - Topic", durationMs = 210_000L)),
        )
        assertEquals("accented001", accentedHit?.videoId)

        val unknownDuration = pickWidditOnlineMatch(
            widditSourceTrack(hostRoom.copy(trackDurationMs = 0L))!!,
            listOf(candidate(durationMs = 0L)),
        )
        assertEquals("abcdefghijk", unknownDuration?.videoId)

        val liveHost = widditSourceTrack(hostRoom.copy(trackTitle = "Midnight Echoes (Live)"))!!
        assertEquals(
            "live0000001",
            pickWidditOnlineMatch(liveHost, listOf(candidate(videoId = "live0000001", title = "Midnight Echoes (Live)")))?.videoId,
        )
    }

    @Test fun acceptsRepeatedTitlesAndPartialArtistsOnlyWithMatchingLengths() {
        val later = widditSourceTrack(hostRoom.copy(
            trackTitle = "\"Later\" (Rock ver.)", trackArtist = "muque", trackAlbum = "DOPE!", trackDurationMs = 187_000L))!!
        fun pick(source: LibraryTrack, title: String, artist: String, durationMs: Long) =
            pickWidditOnlineMatch(source, listOf(candidate(title = title, artist = artist, album = "", durationMs = durationMs)))
        val twice = "\"Later\" (Rock ver.) - Later (Rock ver.)"
        assertNotNull(pick(later, twice, "muque", 187_000L))
        assertNull(pick(later, twice, "muque", 0L))
        assertNull(pick(later, twice, "muque", 192_000L))
        assertNull(pick(later, "\"Later\"", "muque", 187_000L))
        assertNull(pick(later, "$twice (Live)", "muque", 187_000L))

        val shared = widditSourceTrack(hostRoom.copy(trackArtist = "The Harbor, Yona & Ngs"))!!
        assertNotNull(pick(shared, "Midnight Echoes", "The Harbor", 211_000L))
        assertNull(pick(shared, "Midnight Echoes", "The Harbor", 0L))
        assertNull(pick(shared, "Midnight Echoes", "Someone Else", 210_000L))
    }

    @Test fun rejectsVersionDurationArtistTitleAndIdMismatches() {
        val source = widditSourceTrack(hostRoom)!!
        val rejected = listOf(
            candidate(durationMs = 213_001L),
            candidate(durationMs = 200_000L),
            candidate(title = "Midnight Echoes (Live)"),
            candidate(title = "Midnight Echoes (Live at Red Rocks)"),
            candidate(title = "Midnight Echoes (Cover)"),
            candidate(title = "Midnight Echoes (Piano Covers)"),
            candidate(title = "Midnight Echoes (Tribute)"),
            candidate(title = "Midnight Echoes (Remix)"),
            candidate(title = "Midnight Echoes (DJ X Remixed)"),
            candidate(title = "Midnight Echoes (Sped Up)"),
            candidate(title = "Midnight Echoes (Speed Up)"),
            candidate(title = "Midnight Echoes (Slowed + Reverb)"),
            candidate(title = "Midnight Echoes (Nightcore)"),
            candidate(title = "Midnight Echoes (Karaoke)"),
            candidate(title = "Midnight Echoes (Instrumental)"),
            candidate(title = "Midnight Echoes (Acoustic)"),
            candidate(album = "Live at Wembley"),
            candidate(album = "Best Covers Vol. 1"),
            candidate(artist = "Someone Else"),
            candidate(artist = "Unknown Artist"),
            candidate(title = "Midnight Echoes Part 2"),
            candidate(title = "Midnight"),
            candidate(videoId = "short"),
            candidate(videoId = "bad/videoId!"),
        )
        rejected.forEach { assertNull("Should reject $it", pickWidditOnlineMatch(source, listOf(it))) }
        assertNull(pickWidditOnlineMatch(widditSourceTrack(hostRoom.copy(trackTitle = "Love"))!!, listOf(candidate(title = "Love Story"))))
        assertNull(widditSourceTrack(hostRoom.copy(trackArtist = "Unknown Artist")))
        assertNull(widditSourceTrack(hostRoom.copy(trackArtist = "")))
    }

    @Test fun refusesRoomAddressesAndNonLocalRoomEntries() {
        assertTrue(canSearchWidditRoom(hostRoom))
        assertTrue(canSearchWidditRoom(hostRoom.copy(trackId = "content://media/external/audio/media/42")))
        assertTrue(canSearchWidditRoom(hostRoom.copy(trackId = "file:///storage/emulated/0/Music/a.flac")))
        assertTrue(canSearchWidditRoom(hostRoom.copy(trackId = "dl:local-only-file")))
        listOf(
            hostRoom.copy(trackSource = "stream"),
            hostRoom.copy(trackSource = "none"),
            hostRoom.copy(trackId = ""),
            hostRoom.copy(trackId = "https://elsewhere.example/song.mp3"),
            hostRoom.copy(trackId = "http://elsewhere.example/song.mp3"),
            hostRoom.copy(trackId = "byos:1"),
            hostRoom.copy(trackId = "peer:widdit:1"),
            hostRoom.copy(trackId = "yt:short"),
            hostRoom.copy(trackId = "spotify:a/b"),
            hostRoom.copy(trackId = "spotify:42"),
            hostRoom.copy(trackArtist = ""),
            hostRoom.copy(trackArtist = "Unknown Artist"),
            hostRoom.copy(trackTitle = ""),
        ).forEach { assertFalse("Should refuse $it", canSearchWidditRoom(it)) }
    }

    @Test fun searchesOncePerSongAndIgnoresStaleCancelledResults() {
        val state = WidditRoomMatchState()
        val keyA = widditRoomSongKey(hostRoom)
        val keyASeeked = widditRoomSongKey(hostRoom.copy(positionMs = 90_000L, playing = false, playbackEpochMs = 999L))
        assertEquals(keyA, keyASeeked)
        val genA = state.begin(keyA)
        assertTrue(state.hasSearched(keyASeeked))
        assertNull(state.cachedMatch(keyASeeked))

        val keyB = widditRoomSongKey(hostRoom.copy(trackId = "song:next", trackTitle = "Next Song"))
        val genB = state.begin(keyB)
        val trackA = candidate(videoId = "trackA00001")
        val trackB = candidate(videoId = "trackB00002", title = "Next Song")
        assertFalse(state.finish(keyA, genA, trackA))
        assertTrue(state.isCurrent(keyB, genB))
        assertTrue(state.finish(keyB, genB, trackB))
        assertEquals(trackB, state.cachedMatch(keyB))
        assertTrue(state.hasSearched(keyB))
        assertFalse(state.searching)

        val keyC = widditRoomSongKey(hostRoom.copy(trackId = "song:miss", trackTitle = "Missing"))
        val genC = state.begin(keyC)
        assertTrue(state.finish(keyC, genC, null))
        assertTrue(state.hasSearched(keyC))
        assertNull(state.cachedMatch(keyC))

        val keyD = widditRoomSongKey(hostRoom.copy(trackId = "song:cancel", trackTitle = "Cancelled"))
        val genD = state.begin(keyD)
        assertTrue(state.cancelSearch())
        assertFalse(state.finish(keyD, genD, trackA))
        assertFalse(state.searching)

        state.reset()
        assertFalse(state.hasSearched(keyD))
        assertNull(state.key)
    }

    @Test fun localOnlyAndLibraryMatchesAvoidOnlineSearch() = runBlocking {
        val localFile = candidate(
            videoId = null,
            title = "Midnight Echoes (Remastered 2020)",
            artist = "The Harbor",
            durationMs = 211_000L,
        ).copy(id = "local-42", uri = Uri.parse("file:///music/midnight.flac"))
        val wrongLiveFile = localFile.copy(id = "local-live", title = "Midnight Echoes (Live)")
        val onlineState = DazzitUiState(queue = listOf(wrongLiveFile, localFile))
        assertEquals(localFile, onlineState.localWidditMatch(hostRoom))
        assertEquals(localFile, onlineState.copy(settings = onlineState.settings.copy(homeFeedMode = HomeFeedMode.LOCAL)).localWidditMatch(hostRoom))

        val onlineOnly = candidate(videoId = "abcdefghijk", title = "Midnight Echoes (Official Audio)").copy(uri = null)
        val localOnlyState = DazzitUiState(
            queue = listOf(onlineOnly),
            settings = onlineState.settings.copy(homeFeedMode = HomeFeedMode.LOCAL),
        )
        assertNull(localOnlyState.localWidditMatch(hostRoom))
        assertTrue(localOnlyState.localOnly)

        val parent = Job()
        val scope = OnlineSessionScope(CoroutineScope(parent + Dispatchers.Unconfined))
        try {
            scope.setEnabled(true)
            val started = CompletableDeferred<Unit>()
            val inFlight = scope.launch {
                started.complete(Unit)
                awaitCancellation()
            }
            started.await()
            scope.setEnabled(false)
            assertTrue(inFlight.isCancelled)
            assertTrue(scope.launch { }.isCancelled)
        } finally {
            parent.cancel()
        }
    }
}
