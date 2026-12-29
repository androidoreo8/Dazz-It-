package app.dazzit.player

import app.dazzit.player.dap.millisUntilNextMinute
import app.dazzit.player.hardware.animatedArtworkAllowed
import app.dazzit.player.hardware.artworkVideoFetchAllowed
import app.dazzit.player.hardware.artworkVideoPlaybackAllowed
import app.dazzit.player.stream.cast.castWifiLockNeeded
import app.dazzit.player.stream.dacit.LeaseReleaseGuard
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherAndLockPowerTest {
    @Test
    fun clockDelayAlignsToTheNextWallClockMinute() {
        assertEquals(60_000L, millisUntilNextMinute(0L))
        assertEquals(59_999L, millisUntilNextMinute(1L))
        assertEquals(1L, millisUntilNextMinute(59_999L))
        assertEquals(60_000L, millisUntilNextMinute(60_000L))
        assertEquals(56_544L, millisUntilNextMinute(123_456L))
        assertEquals(1L, millisUntilNextMinute(-1L))
        assertEquals(60_000L, millisUntilNextMinute(-60_000L))
    }

    @Test
    fun playbackLeaseReleaseIsIdempotentEvenFromParallelThreads() {
        val releases = AtomicInteger(0)
        val guard = LeaseReleaseGuard { releases.incrementAndGet() }
        val threads = 8
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val workers = List(threads) {
            Thread {
                start.await()
                guard.close()
                done.countDown()
            }
        }
        workers.forEach { it.start() }
        start.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        workers.forEach { it.join(1_000L) }
        assertEquals(1, releases.get())
        assertTrue(guard.isReleased)

        guard.close()
        assertEquals(1, releases.get())
    }

    @Test
    fun artworkVideoPlaybackStopsForBackgroundWeakChipsAndScreenOff() {
        assertTrue(
            artworkVideoPlaybackAllowed(
                enabled = true,
                isPlaying = true,
                screenInteractive = true,
                lifecycleStarted = true,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoPlaybackAllowed(
                enabled = false,
                isPlaying = true,
                screenInteractive = true,
                lifecycleStarted = true,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoPlaybackAllowed(
                enabled = true,
                isPlaying = false,
                screenInteractive = true,
                lifecycleStarted = true,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoPlaybackAllowed(
                enabled = true,
                isPlaying = true,
                screenInteractive = false,
                lifecycleStarted = true,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoPlaybackAllowed(
                enabled = true,
                isPlaying = true,
                screenInteractive = true,
                lifecycleStarted = false,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoPlaybackAllowed(
                enabled = true,
                isPlaying = true,
                screenInteractive = true,
                lifecycleStarted = true,
                weakChipset = true,
                explicitOptIn = false,
            )
        )
        assertTrue(
            artworkVideoPlaybackAllowed(
                enabled = true,
                isPlaying = true,
                screenInteractive = true,
                lifecycleStarted = true,
                weakChipset = true,
                explicitOptIn = true,
            )
        )
        assertTrue(animatedArtworkAllowed(true, true, weakChipset = false, explicitOptIn = false))
        assertFalse(animatedArtworkAllowed(true, false, weakChipset = false, explicitOptIn = false))
    }

    @Test
    fun artworkVideoFetchIsSkippedWhenDisabledPausedOrWeakWithoutOptIn() {
        assertTrue(
            artworkVideoFetchAllowed(
                enabled = true,
                mayDownload = true,
                screenInteractive = true,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoFetchAllowed(
                enabled = false,
                mayDownload = true,
                screenInteractive = true,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoFetchAllowed(
                enabled = true,
                mayDownload = false,
                screenInteractive = true,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoFetchAllowed(
                enabled = true,
                mayDownload = true,
                screenInteractive = false,
                weakChipset = false,
                explicitOptIn = false,
            )
        )
        assertFalse(
            artworkVideoFetchAllowed(
                enabled = true,
                mayDownload = true,
                screenInteractive = true,
                weakChipset = true,
                explicitOptIn = false,
            )
        )
        assertTrue(
            artworkVideoFetchAllowed(
                enabled = true,
                mayDownload = true,
                screenInteractive = true,
                weakChipset = true,
                explicitOptIn = true,
            )
        )
    }

    @Test
    fun castWifiLockIsOnlyHeldWhileSessionIsActivelyPlaying() {
        assertTrue(castWifiLockNeeded(sessionOpen = true, closed = false, wantPlaying = true))
        assertFalse(castWifiLockNeeded(sessionOpen = true, closed = false, wantPlaying = false))
        assertFalse(castWifiLockNeeded(sessionOpen = true, closed = true, wantPlaying = true))
        assertFalse(castWifiLockNeeded(sessionOpen = false, closed = false, wantPlaying = true))
    }
}
