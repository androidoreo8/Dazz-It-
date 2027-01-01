package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.shownTrack
import app.dazzit.player.ui.withShownTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
}
