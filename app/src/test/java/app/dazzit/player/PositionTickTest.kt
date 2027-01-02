package app.dazzit.player

import app.dazzit.player.core.PlaybackState
import app.dazzit.player.ui.DazzitUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionTickTest {
    private val playing = DazzitUiState(
        isPlaying = true,
        positionMs = 1_000L,
        durationMs = 60_000L,
        playbackState = PlaybackState.Playing(1_000L, 60_000L),
    )

    @Test
    fun aPositionTickAloneIsSkipped() {
        val next = playing.copy(positionMs = 1_100L, playbackState = PlaybackState.Playing(1_100L, 60_000L))
        assertTrue(next.sameExceptPosition(playing))
    }

    @Test
    fun anythingElseIsShown() {
        val paused = playing.copy(isPlaying = false, playbackState = PlaybackState.Paused(1_000L))
        assertFalse(paused.sameExceptPosition(playing))
        assertFalse(playing.copy(playbackState = PlaybackState.Buffering).sameExceptPosition(playing))
        assertFalse(playing.copy(playbackState = PlaybackState.Playing(1_100L, 61_000L)).sameExceptPosition(playing))
        assertFalse(playing.copy(positionMs = 1_100L, sleepTimerRemainingMinutes = 2).sameExceptPosition(playing))
        assertFalse(playing.copy(positionMs = 1_100L, volume = 0.1f).sameExceptPosition(playing))
        assertFalse(playing.copy(positionMs = 0L, statusEvent = app.dazzit.player.ui.StatusEvent("Saved")).sameExceptPosition(playing))
    }
}
