package app.dazzit.player

import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.playbackNote
import app.dazzit.player.ui.statusMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackNotesTest {
    @Test fun routineNotesStayHiddenUntilTurnedOn() {
        val quiet = DazzitUiState(statusEvent = playbackNote("Locking 96 kHz..."))
        assertNull(quiet.transientStatus)
        assertEquals("Locking 96 kHz...", quiet.copy(settings = quiet.settings.copy(showPlaybackNotes = true)).transientStatus)
    }

    @Test fun everythingElseAlwaysShows() {
        assertEquals("USB DAC disconnected", DazzitUiState(statusEvent = statusMessage("USB DAC disconnected")).transientStatus)
    }
}
