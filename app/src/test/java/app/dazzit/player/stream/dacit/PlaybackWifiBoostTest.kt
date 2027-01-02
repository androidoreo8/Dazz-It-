package app.dazzit.player.stream.dacit

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackWifiBoostTest {
    @Test fun pauseBeforeStartAndRepeatedCommandsOnlyToggleOnTransitions() {
        var held = false
        val events = mutableListOf<String>()
        val boost = PlaybackWifiBoost(
            { held },
            { held = true; events.add("acquire") },
            { held = false; events.add("release") },
        )
        boost.setPlaying(false)
        assertTrue(events.isEmpty())
        repeat(2) { boost.setPlaying(true) }
        repeat(2) { boost.setPlaying(false) }
        assertFalse(held)
        boost.setPlaying(true)
        assertTrue(held)
        boost.close()
        boost.close()
        boost.setPlaying(true)
        assertFalse(held)
        assertEquals(listOf("acquire", "release", "acquire", "release"), events)
    }

    @Test fun failedBoostDoesNotAbortPlaybackOrPreventRetry() {
        var held = false
        var attempts = 0
        val boost = PlaybackWifiBoost(
            { held },
            {
                attempts++
                if (attempts == 1) throw SecurityException()
                held = true
            },
            { held = false },
        )
        boost.setPlaying(true)
        assertFalse(held)
        boost.setPlaying(false)
        boost.setPlaying(true)
        assertTrue(held)
        boost.close()
        assertFalse(held)
    }

    @Test fun shutdownDuringResumeCannotLeaveBoostHeld() {
        val entered = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val held = AtomicBoolean()
        val releases = AtomicInteger()
        val boost = PlaybackWifiBoost(
            held::get,
            {
                entered.countDown()
                finish.await(5, TimeUnit.SECONDS)
                held.set(true)
            },
            { held.set(false); releases.incrementAndGet() },
        )
        val resume = thread(isDaemon = true) { boost.setPlaying(true) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        val shutdown = thread(isDaemon = true) { boost.close() }
        finish.countDown()
        resume.join(5000)
        shutdown.join(5000)
        assertFalse(resume.isAlive || shutdown.isAlive)
        boost.setPlaying(true)
        assertFalse(held.get())
        assertEquals(1, releases.get())
    }
}
