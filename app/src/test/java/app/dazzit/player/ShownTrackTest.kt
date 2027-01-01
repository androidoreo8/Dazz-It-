package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.MechanicalGateKind
import app.dazzit.player.ui.TrackTransitionEvent
import app.dazzit.player.ui.screens.studioPreviewState
import app.dazzit.player.ui.shownTrack
import app.dazzit.player.ui.withShownTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShownTrackTest {
    private val first = LibraryTrack("a", "A", "", "", LocalCodec.FLAC, AudioFormat(44100, 16, 2), 5000L, 800)
    private val second = first.copy(id = "b")

    @Test fun bothPlayersNameTheSongPlayWouldStartWhenNothingIsChosen() {
        val state = DazzitUiState(queue = listOf(first, second))
        assertEquals(first, state.shownTrack)
        assertEquals(first, state.withShownTrack().activeTrack)
        assertEquals(5000L, state.withShownTrack().durationMs)
    }

    @Test fun aChosenSongIsNeverReplaced() {
        val state = DazzitUiState(activeTrack = second, queue = listOf(first, second))
        assertEquals(second, state.shownTrack)
        assertSame(state, state.withShownTrack())
    }

    @Test fun anEmptyLibraryShowsNothing() {
        assertNull(DazzitUiState().withShownTrack().activeTrack)
    }

    @Test fun studioUsesTheSameSongAndKeepsTheSampleOutOfTheLibrary() {
        val queued = DazzitUiState(queue = listOf(first, second))
        val preview = queued.studioPreviewState("sample")
        assertSame(first, preview.activeTrack)
        assertEquals(first.durationMs, preview.durationMs)
        assertSame(second, queued.copy(activeTrack = second).studioPreviewState("sample").activeTrack)

        val empty = DazzitUiState()
        val example = empty.studioPreviewState("sample")
        assertEquals("sample", example.activeTrack?.coverUrl)
        assertTrue(example.positionMs in 1L until example.durationMs)
        assertFalse(example.activeLyrics?.lines.isNullOrEmpty())
        assertNull(empty.shownTrack)
        assertTrue(empty.queue.isEmpty())
    }

    @Test fun studioPreservesAppearanceWithoutTakingOverPlaybackOrTimers() {
        val state = DazzitUiState(
            activeTrack = first, positionMs = 1200L, durationMs = 4900L,
            mechanicalGateToken = 47L, mechanicalGateKind = MechanicalGateKind.RESUME,
            isMechanicalGatePending = true, trackTransitionEvent = TrackTransitionEvent(eventId = 4L),
            lyricsLookupFailedPromptToken = 3, activeSpotifyCanvasUrl = "video",
            cassetteSimulationPositionsMs = mapOf(first.id to 2500L),
        )
        val preview = state.studioPreviewState("sample")
        assertEquals(state.settings.copy(controlsFadeSeconds = 0, textFadeSeconds = 0), preview.settings)
        assertEquals(state.positionMs, preview.positionMs)
        assertEquals(state.durationMs, preview.durationMs)
        assertFalse(preview.isMechanicalGatePending)
        assertEquals(MechanicalGateKind.NONE, preview.mechanicalGateKind)
        assertEquals(0L, preview.mechanicalGateToken)
        assertEquals(0L, preview.trackTransitionEvent.eventId)
        assertEquals(0, preview.lyricsLookupFailedPromptToken)
        assertNull(preview.activeSpotifyCanvasUrl)
        assertTrue(preview.cassetteSimulationPositionsMs.isEmpty())
        assertTrue(state.isMechanicalGatePending)
    }
}
