package app.dazzit.player.ui

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.integrations.widdit.WidditRoom
import app.dazzit.player.integrations.widdit.WidditQueueItem
import app.dazzit.player.integrations.widdit.afterWidditPrefix
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.integrations.widdit.WidditRoomRole
import app.dazzit.player.integrations.widdit.WidditSessionUiState
import org.junit.Assert.*
import org.junit.Test

class WidditPlaybackTest {
    private val a = LibraryTrack("a", "A", "Artist", "", LocalCodec.FLAC, AudioFormat(44100, 16, 2), 60000, 900)
    private val b = a.copy(id = "b", title = "B")
    private val state = DazzitUiState(activeTrack = a, queue = listOf(a, b), upNextQueue = listOf(b),
        smartDjUpcoming = listOf(a), playOrder = listOf(a, b), smartDjActive = true)

    @Test fun guestsNeverAutomaticallyPickTheirOwnSongEvenWithControls() {
        for (policy in WidditPlayback.entries.filter { it.followsHost }) {
            for (mode in PlaybackMode.entries) {
                val guest = state.copy(widditPlayback = policy, playbackMode = mode)
                assertNull(nextTrack(guest) { b })
                assertNull(nextTrack(guest, manual = true, recovery = true) { b })
                assertFalse(guest.canStartNextDjSet(false))
                assertFalse(policy.privateDecks)
                assertFalse(policy.canPublish(PlaybackState.Stopped) && policy.onlineGuest)
            }
        }
        assertTrue(WidditPlayback.GUEST_CONTROL.canPublish(PlaybackState.Paused(8000)))
        assertFalse(WidditPlayback.GUEST.canPublish(PlaybackState.Paused(8000)))
    }

    @Test fun repeatOneChangesNoGuestPermission() {
        // Updated owner rule applies only where a manual skip was already permitted:
        // GUEST_CONTROL may skip to the queued song, every other guest policy may not,
        // and automatic advance (including Repeat One) still never picks a local song.
        for (policy in WidditPlayback.entries.filter { it.followsHost }) {
            val guest = state.copy(widditPlayback = policy, playbackMode = PlaybackMode.REPEAT_ONE,
                smartDjActive = false, smartDjUpcoming = listOf(b))
            assertNull(policy.name, nextTrack(guest))
            assertNull(policy.name, nextTrack(guest, manual = true, recovery = true))
            val manual = nextTrack(guest, manual = true)?.track
            if (policy == WidditPlayback.GUEST_CONTROL) assertEquals(b, manual) else assertNull(policy.name, manual)
        }
    }

    @Test fun aSharedRequestBlocksPrivatePreloadsOnlyUntilConsumed() {
        val host = WidditSessionUiState(role = WidditRoomRole.HOST, room = WidditRoom())
        assertTrue(host.playbackPolicy().privateDecks)
        val request = WidditRoom(sharedQueue = listOf(mapOf("id" to "b")))
        assertFalse(host.copy(room = request).playbackPolicy().privateDecks)
        assertFalse(WidditPlayback.OFFLINE_HOST.privateDecks)
    }

    @Test fun sharedPreviewSkipsMissingSongsAndLeavesPrivateListsAlone() {
        val request = WidditQueueItem(id = "another-phone", title = "A", artist = "Artist")
        val items = listOf(WidditQueueItem(id = "missing"), request, request)
        val playable = a.copy(videoId = "abcdefghijk")
        val host = state.copy(activeTrack = b, queue = listOf(playable, b), widditPlayback = WidditPlayback.HOST_SHARED,
            playbackMode = PlaybackMode.REPEAT_ONE)
        val pick = host.sharedPick(items)
        assertEquals(WidditNext(playable, 2), pick)
        assertTrue(host.widditPlayback.canPreload)
        val preview = TransitionPreview()
        repeat(3) {
            assertEquals(playable, preview.mixTarget(host.copy(widditNext = pick), SmartSessionMemory()))
        }
        assertEquals(listOf(b), host.upNextQueue)
        assertNull(host.sharedPick(items.take(1)))
        assertEquals(listOf(request), items.afterWidditPrefix(items.take(2)))
    }

    @Test fun consumptionKeepsConcurrentAppendsAndRejectsAChangedHead() {
        val first = WidditQueueItem(id = "a")
        val second = WidditQueueItem(id = "b")
        val prefix = listOf(first)
        assertEquals(listOf(second), (prefix + second).afterWidditPrefix(prefix))
        assertEquals(listOf(second), listOf(second).afterWidditPrefix(prefix))
        assertEquals(prefix, (prefix + first).afterWidditPrefix(prefix))
    }

    @Test fun offlineControlsNeverAllowReplacingTheReceiverWithLocalPlayback() {
        val offline = state.copy(widditPlayback = WidditPlayback.OFFLINE_GUEST)
        assertTrue(offline.transportLocked)
        assertFalse(offline.copy(guestControl = true).transportLocked)
        assertTrue(offline.copy(guestControl = true).selectionLocked)
        assertTrue(state.copy(widditPlayback = WidditPlayback.GUEST).selectionLocked)
        assertFalse(state.copy(widditPlayback = WidditPlayback.GUEST_CONTROL).selectionLocked)
    }

    @Test fun onlyAudibleStartsCountAndSwitchingCopiesDoesNotCountAgain() {
        val plays = WidditPlays()
        val id = widditPeerSongId("A", "Singer", "Album", 60000)
        plays.prepare("failed", false)
        plays.prepare(id, false)
        assertFalse(plays.heard("failed"))
        assertTrue(plays.heard(id))
        assertFalse(plays.heard(id))
        plays.prepare(widditPeerSongId("A", "Singer", "Album", 60000), true)
        assertFalse(plays.heard(id))
        plays.prepare(id, false)
        assertTrue(plays.heard(id))
        plays.reset(id)
        plays.prepare(id, true)
        assertFalse(plays.heard(id))
    }

    @Test fun remoteRepeatIsDistinctFromACorrectionOrLateResume() {
        val guest = state.copy(widditPlayback = WidditPlayback.GUEST, positionMs = 59900, durationMs = 60000)
        assertTrue(guest.roomRestart("a", 500))
        assertFalse(guest.roomRestart("a", 35000))
        assertFalse(guest.copy(positionMs = 15000).roomRestart("a", 0))
        assertFalse(guest.roomRestart("b", 0))
    }

    @Test fun changingPermissionsRefreshesMediaActionsEvenWhenPaused() {
        val session = app.dazzit.player.hardware.SessionPublication()
        assertTrue(session.stateChanged(2, "a", 500L, false, 0L))
        assertTrue(session.stateChanged(2, "a", 500L, false, 1L, locked = true))
        assertFalse(session.stateChanged(2, "a", 500L, false, 2L, locked = true))
        assertTrue(session.stateChanged(2, "a", 500L, false, 3L))
    }

    @Test fun roomClockBypassesSpeedAndPitchWithoutEditingTheProfile() {
        val saved = Tuning432Settings(enabled = true, referenceHz = 415.0, tempo = 1.2f)
        for (policy in WidditPlayback.entries.filter { it.joined }) {
            assertEquals(1.0, policy.tuning(saved).playbackRatio, 0.0)
            assertEquals(1.0, policy.tuning(saved).pitchRatio, 0.0)
        }
        assertSame(saved, WidditPlayback.SOLO.tuning(saved))
    }

    @Test fun disconnectingReceiverRestoresThePersonalSongPaused() {
        val saved = WidditPersonalQueue(state.copy(positionMs = 7000, durationMs = a.durationMs))
        val restored = saved.restore(state.copy(activeTrack = b.copy(id = "peer:widdit:track"),
            widditPlayback = WidditPlayback.OFFLINE_GUEST, isPlaying = true))
        assertEquals(a, restored.activeTrack)
        assertEquals(PlaybackState.Paused(7000), restored.playbackState)
        assertFalse(restored.isPlaying)
    }

    @Test fun leaveRestoresSeparateDjAndRepeatListsWithoutUndoingHostPlayback() {
        val saved = WidditPersonalQueue(state)
        val restored = saved.restore(state.copy(activeTrack = b, widditPlayback = WidditPlayback.HOST,
            playOrder = emptyList(), smartDjActive = false, upNextQueue = emptyList(), smartDjUpcoming = emptyList()))
        assertEquals(state.copy(activeTrack = b), restored)
    }

    @Test fun onlineGuestLeaveRestoresPersonalSongPausedOnceRoomChangedPlayback() {
        for (policy in listOf(WidditPlayback.GUEST, WidditPlayback.GUEST_CONTROL)) {
            val saved = WidditPersonalQueue(state.copy(positionMs = 7000, durationMs = a.durationMs))
            saved.markTouched()
            val restored = saved.restore(state.copy(activeTrack = b, positionMs = 31000,
                widditPlayback = policy, isPlaying = true,
                playOrder = emptyList(), smartDjActive = false, upNextQueue = emptyList(), smartDjUpcoming = emptyList()))
            assertEquals(a, restored.activeTrack)
            assertEquals(7000L, restored.positionMs)
            assertEquals(a.durationMs, restored.durationMs)
            assertEquals(PlaybackState.Paused(7000), restored.playbackState)
            assertFalse(restored.isPlaying)
            assertEquals(listOf(b), restored.upNextQueue)
            assertEquals(listOf(a, b), restored.playOrder)
            assertTrue(restored.smartDjActive)
            assertEquals(WidditPlayback.SOLO, restored.widditPlayback)
        }
    }

    @Test fun onlineGuestWhoNeverLoadedARoomSongKeepsTheirSongUntouched() {
        for (policy in listOf(WidditPlayback.GUEST, WidditPlayback.GUEST_CONTROL)) {
            val joined = state.copy(activeTrack = a, positionMs = 12000, durationMs = a.durationMs,
                isPlaying = true, playbackState = PlaybackState.Playing(12000, a.durationMs))
            val saved = WidditPersonalQueue(joined)
            val leaving = joined.copy(positionMs = 15000, widditPlayback = policy)
            assertFalse(saved.shouldRestorePlayback(leaving))
            val restored = saved.restore(leaving)
            assertEquals(a, restored.activeTrack)
            assertEquals(15000L, restored.positionMs)
            assertTrue(restored.isPlaying)
            assertEquals(PlaybackState.Playing(12000, a.durationMs), restored.playbackState)
            assertEquals(WidditPlayback.SOLO, restored.widditPlayback)
        }
    }
}
