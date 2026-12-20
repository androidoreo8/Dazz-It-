package app.dazzit.player

import app.dazzit.player.core.PlaybackPause
import app.dazzit.player.ui.components.retainedArtBytes
import app.dazzit.player.stream.Bpa1Sender
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class PlaybackPauseTest {
    @Test fun trimReleasesMoreAfterBackgrounding() {
        assertNull(retainedArtBytes(0, 1024))
        assertEquals(512, retainedArtBytes(10, 1024))
        assertEquals(256, retainedArtBytes(20, 1024))
        assertEquals(0, retainedArtBytes(40, 1024))
        assertEquals(0, retainedArtBytes(80, 1024))
    }

    @Test(timeout = 5000)
    fun pauseBlocksUntilSignalledAndEarlyResumeIsRemembered() {
        val gate = PlaybackPause()
        val executor = Executors.newSingleThreadExecutor()
        try {
            gate.set(true)
            val waiting = CountDownLatch(1)
            val result = executor.submit {
                gate.awaitResume { waiting.countDown(); false }
            }
            assertTrue(waiting.await(2, TimeUnit.SECONDS))
            assertFalse(result.isDone)
            gate.set(false)
            result.get(2, TimeUnit.SECONDS)
            gate.set(true)
            gate.set(false)
            gate.awaitResume { false }
        } finally {
            gate.set(false)
            executor.shutdownNow()
        }
    }

    @Test(timeout = 5000)
    fun skipAndDisconnectReleasePausedSender() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            for (skip in listOf(true, false)) {
                Bpa1Sender().use { sender ->
                    sender.paused = true
                    val result = executor.submit { sender.awaitResume() }
                    if (skip) sender.next() else sender.close()
                    result.get(2, TimeUnit.SECONDS)
                    assertFalse(sender.paused)
                    assertEquals(skip, sender.consumeSwitch())
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }
}
