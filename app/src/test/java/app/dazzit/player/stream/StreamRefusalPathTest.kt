package app.dazzit.player.stream

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StreamRefusalPathTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val id = "aaaaaaaaaaa"
    private val track = LibraryTrack("yt:$id", "Song", "Artist", "Album", LocalCodec.AAC,
        AudioFormat(44100, 16, 2), 100_000L, 128, videoId = id)
    private val signedIn = InnerTubeSession("fixture", "fixture")
    private val login = """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in PRIVATE"}}"""
    private val results = listOf(id, "bbbbbbbbbbb").joinToString(",", """{"items":[""", "]}") {
        """{"musicTwoRowItemRenderer":{"playlistItemData":{"videoId":"$it"},
            "title":{"runs":[{"text":"Song"}]},"subtitle":{"runs":[{"text":"Artist"}]}}}"""
    }

    private fun playable(expire: Long = 4_000_000_000L) =
        """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[
           {"mimeType":"audio/mp4","url":"https://media.googlevideo.com/file?expire=$expire","bitrate":128000}]}}"""

    // Stub only the HTTP boundary. Count the requests actually sent and observe whether
    // the interceptor attached authorization, without recording URLs or credentials.
    private class Replies(val reply: (Int) -> Pair<Int, String>) : (String) -> HttpURLConnection {
        val authorized = CopyOnWriteArrayList<Boolean>()
        override fun invoke(address: String) = object : HttpURLConnection(URL(address)) {
            private val response by lazy {
                authorized.add(getRequestProperty("Authorization") != null)
                reply(authorized.size)
            }
            override fun getResponseCode() = response.first
            override fun getOutputStream() = ByteArrayOutputStream()
            override fun getInputStream() = response.second.byteInputStream()
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun disconnect() = Unit
        }
    }

    @Before fun emptyLinks() {
        invalidateResolvedStreamCache(id)
        invalidateResolvedStreamCache("bbbbbbbbbbb")
    }

    @Test fun guest401EndsTheRequestAndResolverLoops() {
        val http = Replies { 401 to "" }
        var attempts = 0
        val failure = assertThrows(YouTubeAccessDenied::class.java) {
            StreamSettings().resolve {
                attempts++
                resolveStream(id, it, null, http)
            }
        }
        assertEquals(401, failure.statusCode)
        assertEquals(false, failure.usedSavedSession)
        assertEquals(1, attempts)
        assertEquals(listOf(false), http.authorized)
    }

    @Test fun fullDownloadDenialStaysTypedAndGuestEvenAfterSignedInResolution() {
        for (code in listOf(401, 403)) {
            val http = Replies { if (it == 1) 200 to playable() else code to "" }
            val songs = SongCache(app, http) {}
            val failure = assertThrows(YouTubeAccessDenied::class.java) {
                songs.prepare(track, StreamSettings(mode = CacheMode.FULL), EmptyCoroutineContext, signedIn) {}
            }
            assertEquals(code, failure.statusCode)
            assertEquals(false, failure.usedSavedSession)
            assertEquals(listOf(true, false), http.authorized)
        }
    }

    @Test fun refusalBelongsToTheAttemptThatReturnedThePlayerResponse() {
        for (useGuest in listOf(false, true)) {
            val http = Replies { if (useGuest && it <= 3) 503 to "" else 200 to login }
            val error = assertThrows(PlayerRefusal::class.java) { resolveStream(id, Resolver.InnerTube, signedIn, http) }
            assertEquals(if (useGuest) listOf(true, true, true, false) else listOf(true), http.authorized)
            assertEquals(!useGuest, error.usedSavedSession)
            assertFalse(error.message.orEmpty().contains("PRIVATE"))
            assertEquals(!useGuest, playbackRefusalMessage(error, signedIn, signedIn).contains("saved account"))
        }
    }

    @Test fun rejectedOldSessionDoesNotWarnAboutTheNewAccount() {
        val http = Replies { 401 to "" }
        val error = assertThrows(InnerTubeSessionExpiredException::class.java) {
            resolveStream(id, Resolver.InnerTube, signedIn, http)
        }
        assertEquals(listOf(true), http.authorized)
        assertTrue(playbackRefusalMessage(error, signedIn, signedIn).contains("401"))
        val changed = playbackRefusalMessage(error, signedIn, signedIn.copy(pageId = "other"))
        assertFalse(changed.contains("401"))
        assertFalse(changed.contains("Sign in"))
    }

    @Test fun pictureRefusalStopsBeforeReadingFormatsOrTryingAnotherClient() = runBlocking {
        for (formats in listOf("[]", """[{"itag":135,"url":"https://media.googlevideo.com/file"}]""")) {
            var calls = 0
            val url = InnerTubeMedia.pictureUrl(id, { true }) { _, _ ->
                calls++
                """{"playabilityStatus":{"status":"UNPLAYABLE"},"streamingData":{"adaptiveFormats":$formats}}"""
            }
            assertNull(url)
            assertEquals(1, calls)
        }
    }

    @Test fun linkExpiresAtProviderDeadlineAndRefreshUsesTheSameSession() {
        var now = 100_000L
        val http = Replies { 200 to playable(if (it == 1) 101L else 200L) }
        fun resolve() = resolveStream(id, Resolver.InnerTube, signedIn, http) { now }
        val first = resolve()
        now = 100_999L
        assertTrue(first === resolve())
        now = 101_000L
        assertTrue(first !== resolve())
        assertEquals(listOf(true, true), http.authorized)
        invalidateResolvedStreamCache(id)
        val expired = Replies { 200 to playable(99L) }
        assertThrows(IOException::class.java) { resolveStream(id, Resolver.InnerTube, signedIn, expired) { now } }
    }

    @Test fun searchStopsAtRefusalEvenAfterAnEmptyResultAndPreservesTransientRetries() {
        for (code in listOf(401, 403)) {
            val http = Replies { if (it == 1) 200 to "{}" else code to "" }
            val error = assertThrows(IOException::class.java) { searchCatalogueRanked("Song", signedIn, open = http) }
            assertTrue(error.isTerminalProviderRefusal())
            assertEquals(listOf(true, true), http.authorized)
        }
        val retry = Replies { if (it == 1) 429 to "" else 200 to results }
        assertEquals(2, searchCatalogueRanked("Song", signedIn, open = retry).tracks.size)
        assertEquals(listOf(true, true), retry.authorized)
        val cancelled = Replies { throw CancellationException() }
        assertThrows(CancellationException::class.java) { searchCatalogueRanked("Song", open = cancelled) }
        assertEquals(1, cancelled.authorized.size)
    }

    private fun await(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!done() && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper(16L, TimeUnit.MILLISECONDS)
            Thread.sleep(10L)
        }
        assertTrue("Expected player state was never reached", done())
    }

    private fun player(http: Replies): DazzitViewModel {
        val vm = DazzitViewModel(app, http)
        await { vm.uiState.value.isStartupReady }
        vm.onlineScope.setEnabled(true)
        vm._uiState.update {
            it.copy(
                settings = it.settings.copy(homeFeedMode = HomeFeedMode.MIXED, playerUiStyle = PlayerUiStyle.DEFAULT),
                streaming = StreamSettings(preferLocal = false),
                automixStatus = it.automixStatus.copy(enabled = true),
                activeTrack = track.copy(id = "current", videoId = null, isReferenceTone = true),
                upNextQueue = listOf(track),
                smartDjUpcoming = listOf(track),
            )
        }
        return vm
    }

    @Test fun introDenialStopsPreparationLaterTicksAndAutomaticAdvanceButAllowsPlay() {
        val http = Replies { if (it == 1) 200 to playable() else 403 to "" }
        val vm = player(http)
        vm.prefetchUpcomingStreamTrack(70_000L, 100_000L)
        await { vm.introJob?.isCompleted == true }
        assertEquals(2, http.authorized.size)
        vm.prefetchUpcomingStreamTrack(80_000L, 100_000L)
        vm.advancePlayback(manual = false)
        await { vm.streamJob?.isCompleted == true }
        assertEquals(2, http.authorized.size)
        assertEquals(listOf(track), vm.uiState.value.upNextQueue)
        assertTrue(vm.uiState.value.transientStatus.orEmpty().contains("403"))
        vm.playFromUpNext(0)
        await { vm.streamJob?.isCompleted == true }
        assertEquals(3, http.authorized.size)
    }

    private fun signInOffline(vm: DazzitViewModel) {
        // Keep the profile fetch offline. Only the player uses our test transport.
        vm.onlineScope.setEnabled(false)
        assertTrue(vm.musicLogin.completeCookieSignIn("SAPISID=fixture"))
        vm.onlineScope.setEnabled(true)
    }

    @Test fun initialPreloadRefusalSurvivesTicksUntilTheSessionChanges() {
        val http = Replies { 401 to "" }
        val vm = player(http)
        vm.prefetchUpcomingStreamTrack()
        await { vm.introJob?.isCompleted == true }
        vm.prefetchUpcomingStreamTrack(70_000L, 100_000L)
        await { vm.introJob?.isCompleted == true }
        assertEquals(listOf(false), http.authorized)
        signInOffline(vm)
        try {
            vm.prefetchUpcomingStreamTrack(75_000L, 100_000L)
            await { vm.introJob?.isCompleted == true }
            assertEquals(listOf(false, true), http.authorized)
        } finally {
            vm.musicLogin.signOut(clearWebViewCookies = false)
        }
    }

    @Test fun accountChangeDiscardsAPreparedCrossfade() {
        val vm = player(Replies { error("Expected a cache hit") })
        signInOffline(vm)
        val dir = File(app.cacheDir, "songs/$id")
        dir.mkdirs()
        try {
            File(dir, "audio").writeBytes(byteArrayOf(1))
            File(dir, "track.json").writeText(
                """{"title":"Song","artist":"Artist","album":"Album","codec":"AAC","rate":44100,"duration":100000,"kbps":128}""",
            )
            vm.prefetchUpcomingStreamTrack(70_000L, 100_000L)
            await { vm.introJob?.isCompleted == true }
            val candidate = requireNotNull(vm.gaplessBridge.peekNextCandidate("current"))
            assertTrue(candidate.streamed)
            vm.musicLogin.signOut(clearWebViewCookies = false)
            assertNull(vm.streamDeck.get())
            assertNull(vm.gaplessBridge.peekNextCandidate("current"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun matchingRefusalRestoresOriginalQueueAndNeverMarksSourceUnavailable() {
        var saved = false
        val http = Replies { if (!saved && it == 1) 200 to results else 200 to login }
        val vm = player(http)
        for (sourceId in listOf("spotify:match", "deezer:match", "yt:ccccccccccc")) {
            val source = track.copy(id = sourceId, videoId = if (sourceId.startsWith("yt:")) "ccccccccccc" else null)
            saved = source.videoId != null
            if (saved) vm.saveMatch(source, track, play = false)
            val queue = listOf(source, track)
            vm._uiState.update { it.copy(upNextQueue = queue, smartDjUpcoming = queue) }
            http.authorized.clear()
            vm.playFromUpNext(0)
            await { vm.streamJob?.isCompleted == true }
            assertEquals(if (source.videoId == null) 2 else 1, http.authorized.size)
            assertEquals(queue, vm.uiState.value.upNextQueue)
            assertEquals(queue, vm.uiState.value.smartDjUpcoming)
            assertFalse(UnavailableTracksStore.isUnavailable(source.id, source.videoId))
            assertTrue(vm.uiState.value.transientStatus.orEmpty().contains("Sign in"))
        }
    }

    @Test fun exploreDoesNotRestartARefusedSearch() {
        val http = Replies { 403 to "" }
        val vm = player(http)
        vm.adoptExploreInitialQuery("Song")
        await { vm.exploreSearchJob?.isCompleted == true }
        assertFalse(vm.exploreSearchState.value.isSearching)
        assertEquals(listOf(false), http.authorized)
    }

    @Test fun timeoutsStillAllowAnotherCandidateButCancellationStopsPreload() {
        val http = Replies { if (it == 1) throw java.net.SocketTimeoutException() else 200 to playable() }
        val songs = SongCache(app, http) {}
        val candidates = searchCatalogueRanked("Song", open = Replies { 200 to results }).tracks
        val match = songs.verifiedMatch(track, candidates, StreamSettings(fallback = false), null) {}
        assertEquals("bbbbbbbbbbb", match?.videoId)
        assertEquals(2, http.authorized.size)
        val cancelled = Replies { throw CancellationException() }
        val preload = SongCache(app, cancelled) {}
        assertThrows(CancellationException::class.java) { preload.prefetchStream(id, StreamSettings()) }
        assertEquals(1, cancelled.authorized.size)
    }

    @Test fun repairAndDownloadStopOnFirstRefusedCandidate() {
        val http = Replies { if (it == 1) 200 to results else 403 to "" }
        val vm = player(http)
        val source = track.copy(id = "deezer:repair", videoId = null, streamUnavailable = true)
        vm._uiState.update { it.copy(queue = listOf(source, source.copy(id = "spotify:second"))) }
        vm.repairMissing()
        await { vm.uiState.value.transientStatus.orEmpty().contains("declined") }
        assertEquals(2, http.authorized.size)
        assertNull(vm.savedMatchId(source))
        http.authorized.clear()
        vm.downloadStreamTrack(source)
        await { vm.failedDownloads.value.any { it.id == source.id } }
        assertEquals(2, http.authorized.size)
    }
}
