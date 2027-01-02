package app.dazzit.player.integrations.widdit

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidditPlaybackEchoTest {
    private fun song(id: String, playing: Boolean, at: Long) = WidditLocalPlayback(id, "Song $id", "Singer", playing, at)

    @Test fun guestOutputLossBufferingAndRecoveryAreNeverCommands() {
        val echo = WidditPlaybackEcho()
        echo.received(song("a", true, 0), 0)
        for (t in 0L..30_000L step 500) {
            assertFalse(echo.sample(song("a", t < 500, 500), t, false))
        }
        assertFalse(echo.sample(song("a", true, 50_000), 31_000, false))
        assertFalse(echo.sample(song("b", true, 0), 32_000, false))
        assertFalse(echo.sample(song("b", true, 500), 32_500, false))
    }

    @Test fun committedMixReplacesAnUnsettledSongWithoutAnEcho() {
        val echo = WidditPlaybackEcho()
        echo.received(song("a", true, 0), 0)
        echo.committed(song("b", true, 8_000), 500)
        for (t in 1_000L..20_000L step 500) {
            assertFalse(echo.sample(song("b", true, t + 7_500), t, true))
        }
    }

    @Test fun delayedQueueEchoCannotUndoAHandoffButNewRestartsStillWork() {
        val history = WidditPlaybackHistory()
        val original = WidditRoom(trackId = "a", playing = true, playbackEpochMs = 100)
        assertTrue(history.accept(original))
        assertTrue(history.remember("b|true|500|200"))
        assertTrue(history.stale(original))
        assertFalse(history.accept(original))
        assertFalse(history.accept(WidditRoom(trackId = "b", playing = true, positionMs = 500, playbackEpochMs = 200)))
        assertTrue(history.accept(original.copy(playbackEpochMs = 300)))
        history.reset()
        assertTrue(history.accept(original))
    }

    @Test fun ordinaryPlaybackSendsNothing() {
        val echo = WidditPlaybackEcho()
        for (t in 0L..30_000L step 500) assertFalse(echo.sample(song("a", true, t), t, host = true))
    }

    @Test fun hostPauseSeekAndSkipAreSentOnce() {
        val echo = WidditPlaybackEcho()
        assertFalse(echo.sample(song("a", true, 0), 0, true))
        assertFalse(echo.sample(song("a", false, 500), 500, true))
        assertTrue(echo.sample(song("a", false, 500), 1_000, true))
        assertFalse(echo.sample(song("a", false, 500), 1_500, true))
        assertTrue(echo.sample(song("a", false, 60_000), 2_000, true))
        assertFalse(echo.sample(song("a", false, 60_000), 2_500, true))
        assertFalse(echo.sample(song("b", true, 0), 3_000, true))
        assertTrue(echo.sample(song("b", true, 500), 3_500, true))
        assertFalse(echo.sample(song("b", true, 1_000), 4_000, true))
    }

    @Test fun aReceivedSkipIsNotSentBack() {
        val echo = WidditPlaybackEcho()
        echo.sample(song("a", true, 0), 0, false)
        // The same file has another ID on this phone.
        echo.received(song("remote", true, 0).copy(title = "Song b"), 100)
        assertFalse(echo.sample(song("a", true, 500), 500, false))
        assertFalse(echo.sample(song("b", false, 0), 1_000, false))
        assertFalse(echo.sample(song("b", true, 1_400), 1_500, false))
        for (t in 2_000L..20_000L step 500) assertFalse(echo.sample(song("b", true, t - 100), t, false))
        assertFalse(echo.sample(song("b", false, 20_000), 20_500, false))
        assertFalse(echo.sample(song("b", false, 20_000), 21_000, false))
    }

    @Test fun aMissingSongDoesNotPullTheRoomBack() {
        val echo = WidditPlaybackEcho()
        echo.sample(song("a", true, 0), 0, false)
        echo.received(song("missing", true, 0), 100)
        for (t in 500L..40_000L step 500) assertFalse(echo.sample(song("a", true, t), t, false))
        assertFalse(echo.sample(song("a", false, 40_000), 40_500, false))
        assertFalse(echo.sample(song("a", false, 40_000), 41_000, false))
        assertFalse(echo.sample(song("b", true, 0), 41_500, false))
        assertFalse(echo.sample(song("b", true, 500), 42_000, false))
    }

    @Test fun emptyRoomSendsTheHostsFirstSongAndSameNamedLocalSkips() {
        val echo = WidditPlaybackEcho()
        echo.received(WidditLocalPlayback("", "", "", false, 0), 0)
        val first = song("a", true, 0)
        assertFalse(echo.sample(first, 20_000, true))
        assertTrue(echo.sample(first.copy(positionMs = 500), 20_500, true))
        assertFalse(echo.sample(first.copy(id = "b"), 21_000, true))
        assertTrue(echo.sample(first.copy(id = "b", positionMs = 500), 21_500, true))
    }

    @Test fun aBufferingGuestStaysQuietButTheHostResyncs() {
        val guest = WidditPlaybackEcho()
        val host = WidditPlaybackEcho()
        guest.sample(song("a", true, 0), 0, false)
        host.sample(song("a", true, 0), 0, true)
        var sent = 0
        for (t in 500L..5_000L step 500) {
            assertFalse(guest.sample(song("a", true, 0), t, false))
            if (host.sample(song("a", true, 0), t, true)) sent++
        }
        assertTrue(sent in 1..2)
    }

    @Test fun initialCloudRoomSeedPreventsFirstSnapshotFromRewindingHost() {
        val history = WidditPlaybackHistory()
        val echo = WidditPlaybackEcho()
        val room = WidditRoom(
            roomCode = "ABCDEF",
            trackId = "yt:aaaaaaaaaaa",
            trackTitle = "Song A",
            trackArtist = "Artist",
            playing = true,
            positionMs = 12_000L,
            playbackEpochMs = 1_700_000_000_000L,
        )
        rememberInitialWidditPlayback(history, echo, room, nowElapsedMs = 1_000L)
        assertFalse(history.accept(room))
        assertFalse(echo.sample(WidditLocalPlayback("local-id", "Song A", "Artist", true, 12_500L), 1_500L, true))
        assertFalse(echo.sample(WidditLocalPlayback("local-id", "Song A", "Artist", true, 13_000L), 2_000L, true))
        assertTrue(history.accept(room.copy(positionMs = 20_000L, playbackEpochMs = 1_700_000_008_000L)))
    }

    @Test fun detachedLeaveRunsAfterParentCancelledAndTimesOut() = runBlocking {
        val parentScope = CoroutineScope(SupervisorJob())
        val leaveScope = CoroutineScope(SupervisorJob())
        val started = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        try {
            parentScope.cancel()
            val job = launchDetachedWidditLeave(leaveScope, timeoutMs = 500L) {
                started.complete(Unit)
                delay(20L)
                finished.complete(Unit)
            }
            started.await()
            job.join()
            assertTrue(finished.isCompleted)

            val timedOut = launchDetachedWidditLeave(leaveScope, timeoutMs = 30L) {
                delay(5_000L)
            }
            timedOut.join()
            assertTrue(timedOut.isCompleted)
        } finally {
            leaveScope.cancel()
        }
    }

    @Test fun guestLeaveRemovesOnlySelfAndRejectsInvalidStates() {
        val members = listOf("host", "guest1", "guest2")
        val names = mapOf<String, Any?>("host" to "Host", "guest1" to "One", "guest2" to "Two")
        val update = requireNotNull(guestLeaveFields("guest1", "host", "active", members, names))
        assertEquals(setOf("memberUids", "memberNames"), update.keys)
        assertEquals(listOf("host", "guest2"), update["memberUids"])
        assertEquals(mapOf<String, Any?>("host" to "Host", "guest2" to "Two"), update["memberNames"])

        assertNull(guestLeaveFields("host", "host", "active", members, names))
        assertNull(guestLeaveFields("guest1", "host", "closed", members, names))
        assertNull(guestLeaveFields("stranger", "host", "active", members, names))
        assertNull(guestLeaveFields("guest1", "host", "active", listOf("guest1"), mapOf("guest1" to "One")))
    }

    @Test fun sharedQueueRevertsToLatestConfirmedSnapshotOnFailure() {
        val q0 = listOf(mapOf("id" to "q0"))
        val q1 = listOf(mapOf("id" to "q1"))
        val q2 = listOf(mapOf("id" to "q2"))
        val qServer = listOf(mapOf("id" to "server"))
        val state = WidditSharedQueueState()

        val room0 = WidditRoom(sharedQueue = q0)
        val edit1 = WidditRoom(sharedQueue = q1)
        state.beginEdit(room0, edit1)
        assertEquals(q0, state.onEditFailure(edit1))

        state.beginEdit(room0, edit1)
        assertEquals(q1, state.onSnapshot(WidditRoom(sharedQueue = qServer)).sharedQueue)
        assertEquals(qServer, state.onEditFailure(edit1))

        state.beginEdit(WidditRoom(sharedQueue = qServer), edit1)
        val edit2 = WidditRoom(sharedQueue = q2)
        state.beginEdit(edit1, edit2)
        val qServer2 = listOf(mapOf("id" to "server2"))
        assertEquals(q2, state.onSnapshot(WidditRoom(sharedQueue = qServer2)).sharedQueue)
        assertNull(state.onEditFailure(edit1))
        assertEquals(qServer2, state.onEditFailure(edit2))

        state.beginEdit(WidditRoom(sharedQueue = qServer2), edit1)
        val qMerged = listOf(mapOf("id" to "merged"))
        assertEquals(qMerged, state.onEditSuccess(edit1, qMerged))
        assertEquals(qMerged, state.onSnapshot(WidditRoom(sharedQueue = qMerged)).sharedQueue)
        state.reset()
        assertEquals(q0, state.onSnapshot(room0).sharedQueue)
    }
}
