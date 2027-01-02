package app.dazzit.player.stream

import android.app.Application
import android.net.Uri
import app.dazzit.player.hardware.StreamDownloadCandidate
import app.dazzit.player.hardware.StreamDownloadManager
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.beginTrackSelection
import app.dazzit.player.ui.matchOfflineRecording
import app.dazzit.player.ui.readerRefusal
import app.dazzit.player.ui.skipUnreadable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.data.CustomPlaylist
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
        for (code in listOf(401, 403, 429)) {
            val http = Replies { if (it % 2 == 1) 200 to playable() else code to "" }
            val songs = SongCache(app, http) {}
            val failure = assertThrows(YouTubeAccessDenied::class.java) {
                songs.prepare(track, StreamSettings(mode = CacheMode.FULL), EmptyCoroutineContext,
                    StreamAttempt(signedIn, songs)) {}
            }
            assertEquals(code, failure.statusCode)
            assertEquals(false, failure.usedSavedSession)
            assertEquals(List(if (code == 403) 6 else 2) { it % 2 == 0 }, http.authorized)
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

    @Test fun qualityLimitsSelectDifferentFormatsAndKeepSeparateCachedLinks() {
        val formats = listOf(48_000, 64_001, 96_000, 192_000).joinToString(",") {
            """{"mimeType":"audio/mp4","url":"https://media.googlevideo.com/file","bitrate":$it}"""
        }
        val http = Replies { 200 to """{"streamingData":{"adaptiveFormats":[$formats]}}""" }
        fun resolve(limit: Int) = resolveStream(id, Resolver.InnerTube, open = http, maxKbps = limit)
        val low = resolve(64)
        assertEquals(48, low.kbps)
        assertEquals(192, resolve(256).kbps)
        assertEquals(96, resolve(128).kbps)
        assertEquals(48, resolve(32).kbps)
        assertEquals(192, resolve(0).kbps)
        assertSame(low, resolve(64))
        assertEquals(5, http.authorized.size)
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
        for (code in listOf(401, 403, 429)) {
            val http = Replies { if (it == 1) 200 to "{}" else code to "" }
            val error = assertThrows(IOException::class.java) { searchCatalogueRanked("Song", signedIn, open = http) }
            assertTrue(error.isTerminalProviderRefusal())
            assertEquals(listOf(true, true), http.authorized)
        }
        val retry = Replies { if (it == 1) 503 to "" else 200 to results }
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

    @Test fun delayedArtistRadioCannotUndoAClearOrANewerSelection() {
        for (clear in listOf(true, false)) {
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val vm = player(Replies {
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                200 to results
            })
            vm.clearUpNext()
            val original = vm.uiState.value.activeTrack
            vm.startArtistRadio("Absent artist")
            val job = requireNotNull(vm.radioJob)
            try {
                await { started.count == 0L }
                if (clear) vm.clearUpNext() else vm.beginTrackSelection()
            } finally {
                release.countDown()
            }
            await { job.isCompleted }
            assertEquals(!clear, job.isCancelled)
            assertTrue(vm.uiState.value.upNextQueue.isEmpty())
            assertEquals(original, vm.uiState.value.activeTrack)
            assertNull(vm.streamJob)
        }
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

    private fun cachedSong(): File {
        val dir = File(app.cacheDir, "songs/$id")
        dir.mkdirs()
        File(dir, "audio").writeBytes(byteArrayOf(1))
        File(dir, "track.json").writeText(
            """{"title":"Song","artist":"Artist","album":"Album","codec":"AAC","rate":44100,"duration":100000,"kbps":128}""",
        )
        return dir
    }

    @Test fun accountChangeDiscardsAPreparedCrossfade() {
        val vm = player(Replies { error("Expected a cache hit") })
        signInOffline(vm)
        val dir = cachedSong()
        try {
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

    @Test fun cachedReplacementKeepsItsTitleAfterCommitAndSignOut() {
        val vm = player(Replies { error("Expected a cache hit") })
        signInOffline(vm)
        val dir = cachedSong()
        try {
            val source = track.copy(id = "spotify:original", videoId = null)
            vm.saveMatch(source, track, play = false)
            vm._uiState.update { it.copy(upNextQueue = listOf(source)) }
            vm.prefetchUpcomingStreamTrack(70_000L, 100_000L)
            await { vm.introJob?.isCompleted == true }
            val candidate = requireNotNull(vm.gaplessBridge.peekNextCandidate("current"))
            assertTrue(vm.gaplessBridge.commitStream(candidate))
            vm.musicLogin.signOut(clearWebViewCookies = false)
            val committed = requireNotNull(vm.mixClaims.committedTrack(candidate.streamToken))
            assertEquals(source.id, committed.id)
            assertEquals(id, committed.videoId)
            assertEquals("Song", committed.title)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun signOutWhileMatchingDiscardsPreparedAudioAndRestoresQueue() {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val http = Replies {
            started.countDown()
            check(resume.await(5, TimeUnit.SECONDS))
            200 to results
        }
        val vm = player(http)
        signInOffline(vm)
        val dir = cachedSong()
        val original = track.copy(id = "spotify:pending", videoId = null)
        try {
            vm._uiState.update { it.copy(upNextQueue = listOf(original), smartDjUpcoming = listOf(original)) }
            vm.playFromUpNext(0)
            await { started.count == 0L }
            vm.musicLogin.signOut(clearWebViewCookies = false)
            resume.countDown()
            await { vm.streamJob?.isCompleted == true }
            assertEquals("current", vm.uiState.value.activeTrack?.id)
            assertEquals(listOf(original), vm.uiState.value.upNextQueue)
            assertTrue(vm.uiState.value.transientStatus.orEmpty().contains("changed"))
            assertEquals(listOf(true), http.authorized)
        } finally {
            resume.countDown()
            dir.deleteRecursively()
        }
    }

    @Test fun signOutBeforeDirectCacheHandoffRestoresTheConsumedSong() {
        val vm = player(Replies { error("Expected a cache hit") })
        signInOffline(vm)
        val dir = cachedSong()
        try {
            // IO can finish, but its main-thread continuation has not yet run.
            vm.playFromUpNext(0)
            vm.musicLogin.signOut(clearWebViewCookies = false)
            await { vm.streamJob?.isCompleted == true }
            assertEquals("current", vm.uiState.value.activeTrack?.id)
            assertEquals(listOf(track), vm.uiState.value.upNextQueue)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun savedReplacementUsesOneVideoForPreviewAndAutomaticSelection() {
        val http = Replies { 403 to "" }
        val vm = player(http)
        val source = track.copy(id = "deezer:replacement", videoId = null)
        vm.saveMatch(source, track, play = false)
        vm._uiState.update { it.copy(upNextQueue = listOf(source), smartDjUpcoming = listOf(source)) }
        vm.prefetchUpcomingStreamTrack()
        await { vm.introJob?.isCompleted == true }
        assertTrue(vm.streamPreloads.refusals.containsKey(id))
        vm.advancePlayback(manual = false)
        await { vm.streamJob?.isCompleted == true }
        assertEquals(1, http.authorized.size)
        assertEquals(listOf(source), vm.uiState.value.upNextQueue)
        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test fun decoderRecoveryDoesNotCountAsPressingPlay() {
        val http = Replies { 403 to "" }
        val vm = player(http)
        vm.prefetchUpcomingStreamTrack()
        await { vm.introJob?.isCompleted == true }
        vm._uiState.update { it.copy(isPlaying = true) }
        vm.skipUnreadable(requireNotNull(vm.uiState.value.activeTrack))
        await { vm.streamJob?.isCompleted == true }
        assertEquals(1, http.authorized.size)
        assertFalse(vm.uiState.value.isPlaying)
        assertEquals(listOf(track), vm.uiState.value.upNextQueue)
        assertTrue(vm.uiState.value.transientStatus.orEmpty().contains("403"))
    }

    @Test fun advanceKeepsWaitingForASlowPreloadWithoutADuplicate() {
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val http = Replies {
            started.countDown()
            check(finish.await(10, TimeUnit.SECONDS))
            403 to ""
        }
        val vm = player(http)
        val memory = vm.smartMemory
        try {
            vm.prefetchUpcomingStreamTrack()
            await { started.count == 0L }
            vm._uiState.update { it.copy(isPlaying = true) }
            vm.onTrackFinished()
            await { vm.waitingAdvance != null }
            // Well past the old 1.5 second limit on the main thread's clock.
            ShadowLooper.idleMainLooper(5L, TimeUnit.SECONDS)
            assertTrue(vm.streamJob?.isActive == true)
            val waiting = PlaybackSessionBridge.currentSnapshot()
            assertTrue(waiting.buffering && waiting.needsForeground)
            assertFalse(waiting.isPlaying)
            assertEquals("current", waiting.track?.id)
            assertSame(memory, vm.smartMemory)
            assertEquals(1, http.authorized.size)
        } finally {
            finish.countDown()
        }
        await { vm.streamJob?.isCompleted == true }
        assertFalse(PlaybackSessionBridge.currentSnapshot().needsForeground)
        assertEquals(PlaybackState.Stopped, vm.uiState.value.playbackState)
        assertTrue(vm.streamPreloads.refusals.containsKey(id))
        assertEquals(1, http.authorized.size)
        assertEquals(listOf(track), vm.uiState.value.upNextQueue)
        assertTrue(vm.uiState.value.transientStatus.orEmpty().contains("403"))
    }

    @Test fun pauseDuringCatalogResolutionCancelsTheAdvance() {
        val finish = CountDownLatch(1)
        val vm = player(Replies {
            check(finish.await(10, TimeUnit.SECONDS))
            403 to ""
        })
        val catalog = track.copy(id = "spotify:catalog", videoId = null)
        vm._uiState.update { it.copy(isPlaying = true, upNextQueue = listOf(catalog), smartDjUpcoming = listOf(catalog)) }
        try {
            vm.onTrackFinished()
            assertTrue(PlaybackSessionBridge.currentSnapshot().buffering)
            vm.sessionTransport.onPauseFromSession()
            await { vm.uiState.value.playbackState is PlaybackState.Stopped }
            assertFalse(PlaybackSessionBridge.currentSnapshot().needsForeground)
        } finally { finish.countDown() }
        await { vm.streamJob?.isCompleted == true }
        assertFalse(vm.uiState.value.isPlaying)
        assertEquals(listOf(catalog), vm.uiState.value.upNextQueue)
    }

    @Test fun unconfiguredServerAdvanceStopsCleanlyWithoutPlaying() {
        val vm = player(Replies { 500 to "" })
        val memory = vm.smartMemory
        val server = track.copy(id = "subsonic:missing:song1", videoId = null, uri = null)
        vm._uiState.update { it.copy(isPlaying = true, upNextQueue = listOf(server), smartDjUpcoming = listOf(server)) }
        vm.onTrackFinished()
        assertFalse(vm.uiState.value.isPlaying)
        assertEquals(PlaybackState.Stopped, vm.uiState.value.playbackState)
        assertFalse(PlaybackSessionBridge.currentSnapshot().needsForeground)
        assertSame(memory, vm.smartMemory)
        assertTrue(vm.uiState.value.transientStatus.orEmpty().contains("music server"))
    }

    @Test fun passingTroubleInAPreloadStillGetsANormalTry() {
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        lateinit var vm: DazzitViewModel
        val http = Replies {
            started.countDown()
            check(finish.await(10, TimeUnit.SECONDS))
            // Only the normal attempt, after the preload has ended, sees the refusal.
            if (vm.streamPreloads.running.isEmpty()) {
                assertTrue(PlaybackSessionBridge.currentSnapshot().buffering)
                403 to ""
            } else 503 to ""
        }
        vm = player(http)
        try {
            vm.prefetchUpcomingStreamTrack()
            await { started.count == 0L }
            vm.advancePlayback(manual = false)
            await { vm.waitingAdvance != null }
        } finally {
            finish.countDown()
        }
        await { vm.streamJob?.isCompleted == true }
        assertTrue(vm.streamPreloads.refusals.containsKey(id))
        assertEquals(listOf(track), vm.uiState.value.upNextQueue)
    }

    @Test fun anotherActionEndsTheWaitAndGivesTheSongBack() {
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val http = Replies {
            started.countDown()
            check(finish.await(10, TimeUnit.SECONDS))
            403 to ""
        }
        val vm = player(http)
        try {
            vm.prefetchUpcomingStreamTrack()
            await { started.count == 0L }
            vm.advancePlayback(manual = false)
            await { vm.waitingAdvance != null }
            vm.seekTo(0L)
            await { vm.streamJob?.isCompleted == true }
            assertEquals(listOf(track), vm.uiState.value.upNextQueue)
            assertEquals("current", vm.uiState.value.activeTrack?.id)
        } finally {
            finish.countDown()
        }
    }

    @Test fun deckSkipsCountFromTheSongTheAdvanceIsWaitingFor() {
        val second = track.copy(id = "yt:bbbbbbbbbbb", title = "Second", videoId = "bbbbbbbbbbb")
        for (next in listOf(true, false)) {
            val started = CountDownLatch(1)
            val finish = CountDownLatch(1)
            val http = Replies {
                started.countDown()
                check(finish.await(10, TimeUnit.SECONDS))
                403 to ""
            }
            val vm = player(http)
            vm._uiState.update {
                it.copy(settings = it.settings.copy(playerUiStyle = PlayerUiStyle.VINYL),
                    upNextQueue = listOf(track, second), smartDjUpcoming = listOf(track, second))
            }
            try {
                vm.prefetchUpcomingStreamTrack()
                await { started.count == 0L }
                vm.advancePlayback(manual = false)
                await { vm.waitingAdvance != null }
                assertEquals(track.id, vm.pendingDeckLoad?.track?.id)
                vm.skipFromDeck(if (next) 1 else -1, resume = false)
                if (next) {
                    assertEquals(second.id, vm.pendingDeckLoad?.track?.id)
                    assertEquals(emptyList<LibraryTrack>(), vm.uiState.value.upNextQueue)
                } else {
                    await { vm.streamJob?.isCompleted == true }
                    assertNull(vm.pendingDeckLoad)
                    assertEquals(listOf(track, second), vm.uiState.value.upNextQueue)
                    assertEquals("current", vm.uiState.value.activeTrack?.id)
                }
            } finally {
                finish.countDown()
            }
        }
    }

    @Test fun rateLimitEndsARangeReadButServerTroubleDoesNotBecomeARefusal() {
        val stream = Stream("https://media.googlevideo.com/file", LocalCodec.AAC, 128, 44100)
        for (code in listOf(429, 503)) {
            val temp = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "range").toFile()
            val http = Replies { code to "" }
            val error = assertThrows(IOException::class.java) { openRanges(stream, CacheMode.AUTO, temp, open = http)?.close() }
            assertEquals(code == 429, error.isTerminalProviderRefusal())
            assertEquals(1, http.authorized.size)
        }
        assertEquals("YouTube is limiting requests. Try again later.",
            playbackFailureMessage(YouTubeAccessDenied(429, false), PlaybackAuthOutcome.GUEST))
    }

    @Test fun serverTroubleDuringMatchingNeverMarksTheSongUnavailable() {
        val vm = player(Replies { 503 to "" })
        val source = track.copy(id = "spotify:busy", videoId = null)
        vm._uiState.update { it.copy(upNextQueue = listOf(source), smartDjUpcoming = listOf(source)) }
        vm.playFromUpNext(0)
        await { vm.streamJob?.isCompleted == true }
        assertEquals(listOf(source), vm.uiState.value.upNextQueue)
        assertFalse(UnavailableTracksStore.isUnavailable(source.id, source.videoId))
    }

    @Test fun rateLimitStopsTheRestOfADownloadBatch() {
        val http = Replies { 429 to "" }
        val vm = player(http)
        vm.batchDownloadTracks(listOf(track, track.copy(id = "yt:bbbbbbbbbbb", videoId = "bbbbbbbbbbb")))
        await { vm.uiState.value.transientStatus.orEmpty().contains("limiting") }
        assertEquals(1, http.authorized.size)
    }

    @Test fun unknownDurationStillFindsTheSameDownloadedVideo() {
        val copy = track.copy(id = "dl:$id", uri = Uri.parse("file:///music/song.m4a"))
        val state = DazzitUiState(savedTracks = listOf(copy))
        assertEquals(copy, state.matchOfflineRecording(track.copy(durationMs = 0L)))
        assertNull(state.matchOfflineRecording(track.copy(durationMs = 0L, videoId = "bbbbbbbbbbb", title = "Other")))
    }

    @Test fun accountSwitchClosesOnlyUncommittedClaimsAndPreservesThePlayingTitle() {
        val vm = player(Replies { error("All bytes are warm") })
        for (commit in listOf(false, true)) {
            signInOffline(vm)
            val temp = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "claim").toFile()
            val stream = Stream("https://media.googlevideo.com/file", LocalCodec.AAC, 128, 44100)
            val reader = requireNotNull(vm.songs.openReader(id, stream, StreamSettings(), temp,
                StreamIntro(stream.url, 3L, byteArrayOf(1, 2, 3), 0L), onRefusal = vm.readerRefusal(vm.streamPreloads, id)))
            val prepared = track.copy(uri = Uri.fromFile(File(temp, "audio")))
            vm.streamDeck.set(StreamDeck("current", prepared, reader, vm.streamPreloads.scope))
            val candidate = requireNotNull(vm.gaplessBridge.peekNextCandidate("current"))
            val source = requireNotNull(vm.gaplessBridge.claimStream(candidate))
            try {
                if (commit) assertTrue(vm.gaplessBridge.commitStream(candidate))
                vm.musicLogin.signOut(clearWebViewCookies = false)
                assertEquals(commit, vm.gaplessBridge.streamAllowed(candidate.streamToken))
                assertEquals(if (commit) 3 else -1, source.readAt(0, ByteArray(3), 0, 3))
                assertEquals(if (commit) prepared else null, vm.mixClaims.committedTrack(candidate.streamToken))
                assertFalse(vm.gaplessBridge.commitStream(candidate))
            } finally {
                source.close()
            }
        }
    }

    @Test fun lateRange403EvictsTheDeckAndTheLinkAndReportsOnce() {
        val release = CountDownLatch(1)
        val http = Replies {
            if (it == 2) {
                check(release.await(5, TimeUnit.SECONDS))
                403 to ""
            } else 200 to playable()
        }
        val vm = player(http)
        val stream = resolveStream(id, Resolver.InnerTube, open = http)
        val temp = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "later").toFile()
        val reports = AtomicInteger()
        val report = vm.readerRefusal(vm.streamPreloads, id)
        val reader = requireNotNull(vm.songs.openReader(id, stream, StreamSettings(), temp,
            StreamIntro(stream.url, BLOCK * 2L, ByteArray(BLOCK), 0L)) {
            report(it)
            reports.incrementAndGet()
        })
        reader.use {
            vm.streamDeck.set(StreamDeck("current", track.copy(uri = Uri.fromFile(File(temp, "audio"))),
                reader, vm.streamPreloads.scope))
            release.countDown()
            await { reports.get() > 0 }
            assertEquals(1, reports.get())
            assertNull(vm.streamDeck.get())
            assertTrue(vm.streamPreloads.refusals[id].orEmpty().contains("403"))
            vm.prefetchUpcomingStreamTrack()
            assertEquals(2, http.authorized.size)
            assertTrue(stream !== resolveStream(id, Resolver.InnerTube, open = http))
            assertEquals(3, http.authorized.size)
        }
    }

    @Test fun guestLinksDoNotSurviveSignInAndSignOut() {
        val http = Replies { 200 to playable() }
        val vm = player(http)
        val first = resolveStream(id, Resolver.InnerTube, open = http)
        signInOffline(vm)
        vm.musicLogin.signOut(clearWebViewCookies = false)
        assertTrue(first !== resolveStream(id, Resolver.InnerTube, open = http))
        assertEquals(listOf(false, false), http.authorized)
    }

    @Test fun terminalRefusalEvictsOnlyTheLastFailedResolution() {
        val http = Replies { 200 to playable() }
        fun resolve() = resolveStream(id, Resolver.InnerTube, open = http)
        val first = resolve()
        var last = first
        val renewing = RenewingLink(first) { resolve().also { last = it } }
        assertThrows(YouTubeAccessDenied::class.java) {
            renewing.use(id) { throw YouTubeAccessDenied(403, false) }
        }
        assertEquals(3, http.authorized.size)
        val newer = resolve()
        assertNotSame(last, newer)
        assertThrows(YouTubeAccessDenied::class.java) {
            RenewingLink(last, null).use(id) { throw YouTubeAccessDenied(403, false) }
        }
        assertSame(newer, resolve())
    }

    @Test fun aLinkThatDiesMidSongIsRenewedTwiceAtMost() {
        fun link(name: String) = Stream("https://media.example/$name", LocalCodec.OPUS, 128, 48_000)
        val denied = YouTubeAccessDenied(403, usedSavedSession = false)
        var asked = 0
        val renewing = RenewingLink(link("old")) { asked++; link("new$asked") }
        fun fetch(dead: Set<String>) = renewing.use {
            it.url.substringAfterLast('/').also { name -> if (name in dead) throw denied }
        }
        assertEquals("old", fetch(emptySet()))
        assertEquals("new1", fetch(setOf("old")))
        assertEquals("new1", fetch(setOf("old")))
        assertEquals("new2", fetch(setOf("old", "new1")))
        assertEquals(2, asked)
        assertEquals("new4", fetch(setOf("new2", "new3")))
        assertEquals(4, asked)
        // Two new links refused in a row: final, without asking again.
        assertThrows(YouTubeAccessDenied::class.java) { fetch(setOf("new4", "new5", "new6")) }
        assertEquals(6, asked)
        val limited = RenewingLink(link("old")) { error("must not ask") }
        assertThrows(YouTubeAccessDenied::class.java) { limited.use { throw YouTubeAccessDenied(429, usedSavedSession = false) } }
        assertThrows(YouTubeAccessDenied::class.java) { RenewingLink(link("old"), null).use { throw denied } }
    }

    @Test fun retainedReaderDoesNotSendAnExpiredLink() {
        val http = Replies { 200 to playable(101L) }
        val stream = resolveStream(id, Resolver.InnerTube, open = http) { 100_000L }
        val temp = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "expired").toFile()
        val reader = requireNotNull(openRanges(stream, CacheMode.AUTO, temp,
            intro = StreamIntro(stream.url, BLOCK * 2L, ByteArray(BLOCK), 0L), open = http) { 101_000L })
        reader.use {
            val failure = assertThrows(IOException::class.java) {
                reader.read(BLOCK.toLong(), ByteArray(1), 0, 1)
            }
            assertTrue(failure.cause is ExpiredStreamLink)
            assertEquals(1, http.authorized.size)
        }
    }

    @Test fun signOutDuringDownloadMatchingStopsBeforeTheNextRequest() {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val http = Replies {
            started.countDown()
            check(resume.await(5, TimeUnit.SECONDS))
            200 to results
        }
        val vm = player(http)
        signInOffline(vm)
        val source = track.copy(id = "deezer:pending", videoId = null)
        try {
            vm.downloadStreamTrack(source)
            await { started.count == 0L }
            vm.musicLogin.signOut(clearWebViewCookies = false)
        } finally {
            resume.countDown()
        }
        Thread.sleep(300L)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(true), http.authorized)
        // The account changed, so nothing failed. The batch was simply dropped.
        assertTrue(vm.failedDownloads.value.none { it.id == source.id })
        assertNull(vm.uiState.value.activeDownloadLabel)
    }

    @Test fun downloadRefusalEscapesCandidateCollectionWithoutLeakingDetails() {
        val http = Replies { 403 to "" }
        val vm = player(http)
        assertThrows(YouTubeAccessDenied::class.java) {
            runBlocking {
                StreamDownloadManager.downloadTrack(app, track, vm.uiState.value.settings.copy(webModulesEnabled = false),
                    StreamSettings(), StreamAttempt(signedIn, vm.songs), vm.moduleSecurityRepo)
            }
        }
        assertEquals(listOf(true), http.authorized)
        val candidate = StreamDownloadCandidate("music", "https://example.org/PRIVATE", LocalCodec.AAC,
            44100, 16, 128, "audio/mp4", "m4a", headers = mapOf("Authorization" to "PRIVATE"))
        assertFalse(candidate.toString().contains("PRIVATE"))
        assertFalse(signedIn.toString().contains("fixture"))
        assertFalse(InnerTubeCookieParser.validate("SAPISID=fixture").toString().contains("fixture"))
    }

    @Test fun playlistRefusalsStopBrowsingAndCannotBecomeUnmatchedSongs() {
        val browse = Replies { if (it == 1) 200 to "{}" else 403 to "" }
        assertThrows(YouTubeAccessDenied::class.java) {
            runBlocking { YoutubeMusicPlaylistSync.importPlaylists(signedIn, open = browse) }
        }
        assertEquals(listOf(true, true), browse.authorized)
        val export = Replies { if (it == 1) 200 to """{"gridRenderer":{"items":[]}}""" else 403 to "" }
        val playlist = CustomPlaylist("p", "Offline", listOf("local"))
        assertThrows(YouTubeAccessDenied::class.java) {
            runBlocking {
                YoutubeMusicPlaylistSync.exportPlaylists(signedIn, listOf(playlist),
                    mapOf("local" to track.copy(id = "local", videoId = null)), open = export)
            }
        }
        assertEquals(listOf(true, true), export.authorized)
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
        val match = songs.verifiedMatch(track, candidates, StreamSettings(fallback = false),
            StreamAttempt(null, songs)) {}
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
        await { vm.uiState.value.transientStatus.orEmpty().contains("403") }
        assertEquals(2, http.authorized.size)
        assertNull(vm.savedMatchId(source))
        http.authorized.clear()
        vm.downloadStreamTrack(source)
        await { vm.failedDownloads.value.any { it.id == source.id } }
        assertEquals(2, http.authorized.size)
    }
}
