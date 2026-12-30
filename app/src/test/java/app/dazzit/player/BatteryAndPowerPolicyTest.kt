package app.dazzit.player

import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PowerState
import app.dazzit.player.data.PersistedPlaybackCheckpoint
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackCheckpoints
import app.dazzit.player.ui.PlaybackProgress
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class BatteryAndPowerPolicyTest {
    private val original = AppPowerPolicy.state.value
    private val foreground = PowerState(appVisible = true, screenInteractive = true, playing = true)
    private val background = foreground.copy(appVisible = false)
    private val dark = background.copy(screenInteractive = false)
    private val track = LibraryTrack("a", "One", "Artist", "Album", LocalCodec.OPUS,
        AudioFormat(48_000, 16, 2), 300_000L, 128, videoId = "a")

    @After fun restore() {
        LiveAudioTelemetryBus.resetAll()
        AppPowerPolicy.update { original }
    }

    @Test fun foregroundHomeBackgroundAndDarkLockscreen() {
        assertTrue(foreground.isUiActivelyVisible())
        assertEquals(16L, foreground.visualizerMinIntervalMs(false))
        assertEquals(Long.MAX_VALUE, foreground.visualizerMinIntervalMs(true))
        assertEquals(1_000L, foreground.sessionPositionSyncIntervalMs())
        val home = foreground.copy(playing = false)
        assertTrue(home.wallpaperAwake(5_999))
        assertFalse(home.wallpaperAwake(6_000))
        assertFalse(home.copy(playerExpanded = true).isHomeBackdropActive())
        val weak = home.copy(weakChipset = true, maxVisualizerFps = 30)
        assertEquals(33L, weak.visualizerMinIntervalMs(false))
        assertFalse(weak.wallpaperAwake(250))
        assertTrue(weak.copy(playing = true).wallpaperAwake(250))
        assertTrue(background.shouldThrottleBackgroundPosition())
        assertFalse(background.copy(weakChipset = true).shouldRunBackgroundEnrichment())
        assertEquals(4_000L, background.sessionPositionSyncIntervalMs())
        assertFalse(background.copy(lockscreenVisible = true).shouldThrottleBackgroundPosition())
        val locked = dark.copy(lockscreenVisible = true)
        assertFalse(locked.isUiActivelyVisible())
        assertTrue(locked.shouldThrottleBackgroundPosition())
        assertEquals(Long.MAX_VALUE, locked.visualizerMinIntervalMs(false))
        assertEquals(8_000L, locked.sessionPositionSyncIntervalMs())
        assertFalse(locked.shouldRunBackgroundEnrichment())
        assertFalse(locked.copy(appVisible = true).isHomeBackdropActive())
    }

    @Test fun checkpointIntervalsAndImmediateTransportSaves() {
        val writes = mutableListOf<PersistedPlaybackCheckpoint>()
        val store = PlaybackCheckpoints { writes.add(it) }
        val state = DazzitUiState(activeTrack = track, durationMs = track.durationMs)
        var now = 0L
        store.persist(state, true, now)
        for ((mode, interval) in listOf(foreground to 15_000L, background to 30_000L, dark to 45_000L)) {
            AppPowerPolicy.update { mode }
            val before = writes.size
            now += interval
            store.persist(state, false, now - 1)
            assertEquals(before, writes.size)
            store.persist(state, false, now)
            assertEquals(before + 1, writes.size)
            store.persist(state.copy(positionMs = 42), true, ++now)
            assertEquals(before + 2, writes.size)
            assertEquals(42L, writes.last().positionMs)
        }
        store.persist(state.copy(activeTrack = track.copy(id = "b")), false, now)
        assertEquals("b", writes.last().id)
    }

    @Test fun listeningIntervalsAndFlushOnTrackChangePauseAndStop() {
        val writes = mutableListOf<Pair<String, Long>>()
        val progress = PlaybackProgress { song, ms -> writes.add(song.id to ms) }
        progress.begin(track)
        var position = 0L
        for ((mode, seconds) in listOf(foreground to 90, background to 120, dark to 120)) {
            AppPowerPolicy.update { mode }
            val before = writes.size
            repeat(seconds - 1) {
                position += 1_000
                progress.advance(track.id, position)
            }
            assertEquals(before, writes.size)
            position += 1_000
            progress.advance(track.id, position)
            assertEquals(track.id to seconds * 1_000L, writes.last())
            assertEquals(before + 1, writes.size)
        }
        progress.advance("a", position + 900)
        progress.begin(track.copy(id = "b"))
        progress.advance("b", 400)
        progress.flush() // pause
        progress.advance("b", 1_000)
        progress.flush() // stop
        progress.flush()
        assertEquals(listOf("a" to 900L, "b" to 400L, "b" to 600L), writes.takeLast(3))
    }

    @Test fun nativeMeterWindowIsReadOnlyAndFollowsVisibility() {
        val bus = LiveAudioTelemetryBus
        bus.resetAll()
        val pcm = java.nio.ByteBuffer.allocate(2048 * 8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        repeat(2048) { pcm.putFloat(if (it == 1024) 0.5f else 0f).putFloat(0f) }
        val original = pcm.array().copyOf()
        AppPowerPolicy.update { background }
        assertFalse(bus.hasReaders())
        bus.pushNativePcm(pcm.array(), 96_000, 2)
        AppPowerPolicy.update { foreground }
        assertFalse(bus.computeSnapshot().isActive)
        assertTrue(bus.hasReaders())
        bus.pushNativePcm(pcm.array(), 96_000, 2)
        val frame = bus.readFrame(LiveAudioTelemetryBus.Display(160))
        assertTrue(frame.isActive)
        assertEquals(96_000, frame.sampleRateHz)
        assertEquals(-6.02f, frame.leftPeakDb, 0.01f)
        assertEquals(-60f, frame.rightPeakDb, 0f)
        assertTrue(frame.spectrumBinsDb.any { it > -72f })
        assertArrayEquals(original, pcm.array())
        bus.markIdle()
        assertFalse(bus.computeSnapshot().isActive)
    }

    @Test fun fftCacheIsPerWidthAndUnseenSamplesAreSkipped() {
        val bus = LiveAudioTelemetryBus
        AppPowerPolicy.update { foreground.copy(weakChipset = true, maxVisualizerFps = 30) }
        bus.resetAll()
        fun push(rate: Int) = bus.pushInterleavedFloat(FloatArray(2048) { 0.5f }, sampleRateHz = rate, channels = 1)
        push(48_000)
        val now = System.currentTimeMillis()
        val first = bus.computeSnapshot(48, now)
        assertTrue(first.isActive)
        assertEquals(160, bus.computeSnapshot(160, now).spectrumBinsDb.size)
        push(48_000)
        assertSame(first, bus.computeSnapshot(48, now + 32))
        assertNotSame(first, bus.computeSnapshot(48, now + 33))
        for (mode in listOf(background, dark.copy(lockscreenVisible = true))) {
            bus.resetAll()
            AppPowerPolicy.update { mode }
            push(96_000)
            assertFalse(bus.computeSnapshot().isActive)
            assertEquals(0f, bus.currentRmsLevel(), 0f)
            AppPowerPolicy.update { foreground }
            assertFalse(bus.computeSnapshot().isActive)
            assertEquals(48_000, bus.computeSnapshot().sampleRateHz)
        }
    }
}
