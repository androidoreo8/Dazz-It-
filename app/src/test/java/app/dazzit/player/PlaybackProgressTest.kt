package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PowerState
import app.dazzit.player.data.PersistedPlaybackCheckpoint
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.hardware.SessionPublication
import app.dazzit.player.ui.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackProgressTest {
    private val originalPower = AppPowerPolicy.state.value
    private val track = LibraryTrack("a", "One", "Artist", "Album", LocalCodec.FLAC,
        AudioFormat(44100, 16, 2), 60000L, 780, Uri.parse("content://library/a"),
        cueStartMs = 20000L, cueEndMs = 80000L, replayGainTrackDb = -2.5f)

    @After fun restorePowerPolicy() {
        AppPowerPolicy.update { originalPower }
    }

    @Test fun notificationIgnoresPositionButPublishesArtControlsAndRoute() {
        val state = MediaSessionSnapshot(track, true, false, 0L, 60000L, OutputStatus.PROCESSING)
        val gate = SessionPublication()
        assertTrue(gate.changed(state, null))
        repeat(1000) { assertFalse(gate.changed(state.copy(positionMs = it * 50L), null)) }
        val cover = Any()
        assertTrue(gate.changed(state, cover))
        assertFalse(gate.changed(state, cover))
        assertTrue(gate.changed(state.copy(route = "Sending"), cover))
        assertTrue(gate.changed(state.copy(route = "Sending", isPlaying = false, isPaused = true), cover))
        assertTrue(gate.changed(state.copy(outputStatus = OutputStatus.LOSSY), cover))
        gate.reset()
        assertTrue(gate.changed(state, cover))
    }

    @Test fun systemOnlyHearsAboutThePositionWhenItDrifts() {
        val gate = SessionPublication()
        assertTrue(gate.stateChanged(3, "a", 0L, true, 1_000L))
        repeat(60) { assertFalse(gate.stateChanged(3, "a", it * 1_000L, true, 1_100L + it * 1_000L)) }
        assertTrue(gate.stateChanged(3, "a", 90_000L, true, 62_000L))
        assertTrue(gate.stateChanged(2, "a", 90_000L, false, 62_100L))
        assertFalse(gate.stateChanged(2, "a", 90_000L, false, 99_000L))
        assertTrue(gate.stateChanged(3, "b", 0L, true, 99_100L))
        gate.reset()
        assertTrue(gate.stateChanged(3, "b", 0L, true, 99_100L))
    }

    @Test fun longPlaybackFlushesAtPowerPolicyIntervalsAndOnTransportChanges() {
        val recorded = mutableListOf<Pair<String, Long>>()
        val progress = PlaybackProgress { item, ms -> recorded.add(item.id to ms) }
        progress.begin(track)
        var position = 0L
        val foreground = PowerState(appVisible = true, screenInteractive = true, playing = true)
        val background = foreground.copy(appVisible = false)
        val screenOff = background.copy(screenInteractive = false)
        for ((mode, seconds) in listOf(foreground to 90, background to 120, screenOff to 120)) {
            AppPowerPolicy.update { mode }
            val before = recorded.size
            repeat(seconds - 1) {
                position += 1_000L
                progress.advance("a", position)
            }
            assertEquals(before, recorded.size)
            position += 1_000L
            progress.advance("a", position)
            assertEquals(before + 1, recorded.size)
            assertEquals("a" to seconds * 1_000L, recorded.last())
        }
        // Immediate flushes on track change, pause, and stop.
        progress.advance("a", position + 750L)
        progress.begin(track.copy(id = "b"))
        progress.advance("b", 400L)
        progress.flush() // pause
        progress.advance("b", 1_000L)
        progress.flush() // stop
        assertEquals(listOf("a" to 750L, "b" to 400L, "b" to 600L), recorded.takeLast(3))
    }

    @Test fun progressIgnoresDiscontinuitiesAndFlushesOnlyOnce() {
        val recorded = mutableListOf<Pair<String, Long>>()
        val progress = PlaybackProgress { item, ms -> recorded.add(item.id to ms) }
        progress.begin(track)
        progress.advance("a", 1000)
        progress.seek(20000)
        progress.advance("a", 30000)
        progress.advance("a", 31000)
        progress.begin(track.copy(id = "b"))
        progress.advance("a", 32000)
        progress.advance("b", 2500)
        progress.advance("b", 5000)
        progress.flush()
        assertEquals(listOf("a" to 1000L, "a" to 1000L, "b" to 5000L), recorded)
    }

    @Test fun checkpointRetainsCueAndGainAndSkipsRemoteRoutes() {
        val writes = mutableListOf<PersistedPlaybackCheckpoint>()
        val checkpoints = PlaybackCheckpoints { writes.add(it) }
        val state = DazzitUiState(activeTrack = track, durationMs = 60000, positionMs = 2000)
        checkpoints.persist(state, false, 10)
        checkpoints.persist(state, false, 11)
        checkpoints.persist(state.copy(activeTrack = track.copy(id = "peer:1")), true, 12)
        val (restored, position) = checkNotNull(checkpoints.restore(writes.single()))
        assertEquals(2000L, position)
        assertEquals(track.cueStartMs, restored.cueStartMs)
        assertEquals(track.cueEndMs, restored.cueEndMs)
        assertEquals(track.replayGainTrackDb, restored.replayGainTrackDb)
        assertEquals(60000L, boundedPosition(90000L, 60000L))
        assertEquals(90000L, boundedPosition(90000L, 0L))
        assertEquals(0L, boundedPosition(-10L, 0L))
    }
}
