package app.dazzit.player.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibraryFilterQuery
import app.dazzit.player.data.LibrarySavedViewsStore
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.integrations.widdit.WidditRoom
import app.dazzit.player.stream.StreamSettings
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidditOnlineFixesTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val personal = LibraryTrack(
        "local-a", "Personal Song", "Artist A", "Album",
        LocalCodec.FLAC, AudioFormat(44_100, 16, 2), 180_000L, 900,
    )
    private val hostTrack = LibraryTrack(
        "local-b", "Host Song", "Artist B", "Album",
        LocalCodec.FLAC, AudioFormat(44_100, 16, 2), 200_000L, 900,
    )

    private class Replies(val reply: (String) -> Pair<Int, String>) : (String) -> HttpURLConnection {
        val urls = CopyOnWriteArrayList<String>()
        override fun invoke(address: String) = object : HttpURLConnection(URL(address)) {
            private val response by lazy {
                urls.add(address)
                reply(address)
            }
            override fun getResponseCode() = response.first
            override fun getOutputStream() = ByteArrayOutputStream()
            override fun getInputStream() = response.second.byteInputStream()
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun disconnect() = Unit
        }
    }

    private fun await(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!done() && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper(16L, TimeUnit.MILLISECONDS)
            Thread.sleep(10L)
        }
        assertTrue("Expected player state was never reached", done())
    }

    private fun player(http: Replies = Replies { 503 to "" }): DazzitViewModel {
        val vm = DazzitViewModel(app, http)
        await { vm.uiState.value.isStartupReady }
        vm.onlineScope.setEnabled(true)
        vm._uiState.update {
            it.copy(
                settings = it.settings.copy(homeFeedMode = HomeFeedMode.MIXED, playerUiStyle = PlayerUiStyle.DEFAULT),
                streaming = StreamSettings(preferLocal = false),
            )
        }
        return vm
    }

    @Test fun clampSeekPositionMsPreservesPositionWhenDurationUnknown() {
        assertEquals(45_000L, clampSeekPositionMs(45_000L, 0L))
        assertEquals(45_000L, clampSeekPositionMs(45_000L, -1L))
        assertEquals(0L, clampSeekPositionMs(-500L, 0L))
        assertEquals(120_000L, clampSeekPositionMs(150_000L, 120_000L))
        assertEquals(30_000L, clampSeekPositionMs(30_000L, 120_000L))
    }

    @Test fun roomResumeDeckLoadUsesRoomSyncAndLiveRoomPosition() {
        val room = WidditRoom(
            roomCode = "ABCDEF",
            trackId = "yt:aaaaaaaaaaa",
            trackDurationMs = 180_000L,
            playing = true,
            positionMs = 10_000L,
            playbackEpochMs = 1_000L,
        )
        val load = roomResumeDeckLoad(personal, room, fallbackPositionMs = 2_000L, nowEpochMs = 6_000L)
        assertTrue(load.roomSync)
        assertTrue(load.resume)
        assertEquals(15_000L, load.startPositionMs)

        val fallback = roomResumeDeckLoad(personal, room = null, fallbackPositionMs = 4_000L, nowEpochMs = 6_000L)
        assertTrue(fallback.roomSync)
        assertEquals(4_000L, fallback.startPositionMs)
    }

    @Test fun damagedSavedViewsJsonLoadsEmptyAndPreservesPrefsUntilSave() {
        val prefs = app.getSharedPreferences("dazzit_library_saved_views", Context.MODE_PRIVATE)
        prefs.edit().putString("views", "{corrupt").commit()
        val loadedField = LibrarySavedViewsStore.javaClass.getDeclaredField("loaded")
        loadedField.isAccessible = true
        loadedField.setBoolean(LibrarySavedViewsStore, false)

        val loaded = LibrarySavedViewsStore.ensureLoaded(app)
        assertEquals(emptyList<Any>(), loaded)
        assertEquals("{corrupt", prefs.getString("views", null))

        LibrarySavedViewsStore.create(app, "Saved", LibraryFilterQuery(onlyLossless = true))
        val afterSave = prefs.getString("views", null).orEmpty()
        assertTrue(afterSave.contains("Saved"))
    }

    @Test fun onlineGuestLeaveRestoresPausedCheckpointWithoutCountingAPlay() {
        for (policy in listOf(WidditPlayback.GUEST, WidditPlayback.GUEST_CONTROL)) {
            val vm = player()
            vm._uiState.update {
                it.copy(
                    activeTrack = personal,
                    positionMs = 42_000L,
                    durationMs = personal.durationMs,
                    isPlaying = true,
                    playbackState = PlaybackState.Playing(42_000L, personal.durationMs),
                )
            }
            vm.setWidditPlayback(policy)
            vm.widditPersonalQueue?.markTouched()
            vm._uiState.update {
                it.copy(
                    activeTrack = hostTrack,
                    positionMs = 15_000L,
                    durationMs = hostTrack.durationMs,
                    isPlaying = true,
                    playbackState = PlaybackState.Playing(15_000L, hostTrack.durationMs),
                )
            }
            vm.setWidditPlayback(WidditPlayback.SOLO)

            val st = vm.uiState.value
            assertEquals(WidditPlayback.SOLO, st.widditPlayback)
            assertEquals(personal, st.activeTrack)
            assertEquals(42_000L, st.positionMs)
            assertFalse(st.isPlaying)
            assertEquals(PlaybackState.Paused(42_000L), st.playbackState)
            assertEquals(42_000L, vm.restoredCheckpointPendingStartMs)
            assertNull(vm.widditPersonalQueue)
        }
    }

    @Test fun onlineGuestUntouchedAndHostKeepCurrentSongOnLeave() {
        val guestVm = player()
        guestVm._uiState.update {
            it.copy(
                activeTrack = personal,
                positionMs = 12_000L,
                durationMs = personal.durationMs,
                isPlaying = true,
                playbackState = PlaybackState.Playing(12_000L, personal.durationMs),
            )
        }
        guestVm.setWidditPlayback(WidditPlayback.GUEST)
        guestVm.setWidditPlayback(WidditPlayback.SOLO)
        assertEquals(personal, guestVm.uiState.value.activeTrack)
        assertTrue(guestVm.uiState.value.isPlaying)
        assertNull(guestVm.restoredCheckpointPendingStartMs)

        val hostVm = player()
        hostVm._uiState.update {
            it.copy(
                activeTrack = personal,
                positionMs = 12_000L,
                durationMs = personal.durationMs,
                isPlaying = true,
                playbackState = PlaybackState.Playing(12_000L, personal.durationMs),
            )
        }
        hostVm.setWidditPlayback(WidditPlayback.HOST)
        hostVm._uiState.update { it.copy(activeTrack = hostTrack, positionMs = 20_000L, isPlaying = true) }
        hostVm.setWidditPlayback(WidditPlayback.SOLO)
        assertEquals(hostTrack, hostVm.uiState.value.activeTrack)
        assertTrue(hostVm.uiState.value.isPlaying)
        assertNull(hostVm.restoredCheckpointPendingStartMs)
    }

    @Test fun refusedGuestSongShowsMessageStopsPreviousAndStillTriesNextSong() {
        val refusedId = "bbbbbbbbbbb"
        val nextId = "ccccccccccc"
        val http = Replies {
            200 to """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in"}}"""
        }
        val vm = player(http)
        vm._uiState.update {
            it.copy(
                activeTrack = personal,
                positionMs = 25_000L,
                durationMs = personal.durationMs,
                isPlaying = true,
                playbackState = PlaybackState.Playing(25_000L, personal.durationMs),
            )
        }
        vm.setWidditPlayback(WidditPlayback.GUEST)

        vm.applyWidditRoomSync(
            WidditRoom(
                roomCode = "ABCDEF",
                trackId = "yt:$refusedId",
                trackTitle = "Refused Song",
                trackArtist = "Artist",
                trackDurationMs = 180_000L,
                playing = true,
                positionMs = 5_000L,
                playbackEpochMs = System.currentTimeMillis(),
            ),
        )
        assertFalse(vm.uiState.value.isPlaying)
        await { vm.streamJob?.isCompleted == true }
        val firstMessage = vm.uiState.value.transientStatus.orEmpty()
        assertNotNull(vm.uiState.value.currentYouTubeOffer)
        assertTrue(firstMessage.contains("Sign in", ignoreCase = true))
        assertFalse(vm.uiState.value.isPlaying)
        val requestsAfterFirst = http.urls.size
        assertTrue(requestsAfterFirst >= 1)

        vm.applyWidditRoomSync(
            WidditRoom(
                roomCode = "ABCDEF",
                trackId = "yt:$nextId",
                trackTitle = "Next Song",
                trackArtist = "Artist",
                trackDurationMs = 180_000L,
                playing = true,
                positionMs = 0L,
                playbackEpochMs = System.currentTimeMillis(),
            ),
        )
        await { vm.streamJob?.isCompleted == true }
        assertTrue(http.urls.size > requestsAfterFirst)
    }
}
