package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.stream.Bpa1Protocol
import app.dazzit.player.stream.Bpa1RingSession
import app.dazzit.player.stream.dacit.BufferMode
import app.dazzit.player.stream.dacit.LinkPreferences
import app.dazzit.player.ui.WidditSkipNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidditRoomAudioTest {
    private val format = AudioFormat(48_000, 16, 2)
    private val low = LinkPreferences(buffer = BufferMode.LOW)
    private val samplesPerMs = 48 * 2

    private fun Bpa1RingSession.send(sequence: Int, ms: Int = 40) {
        val pcm = ByteArray(ms * samplesPerMs * 2)
        val header = Bpa1Protocol.Bpa1Header(48_000, 16, 2, pcm.size, sequence.toUInt())
        assertEquals(ms * samplesPerMs, pushFrameBytes(header.encode() + pcm))
    }

    @Test fun roomSurvivesDelayedTcpBurstsWithDeviceQueueAlreadyFilled() {
        low.openRing(format, offlineRoom = true).use { ring ->
            var nextSend = 0
            for (now in 0..3000 step 10) {
                // Fake clock. Hold ordered sends for 250 and 200 ms, then deliver the backlog.
                if (now !in 1000 until 1250 && now !in 2000 until 2200) {
                    while (nextSend <= now) {
                        ring.send(nextSend / 40)
                        nextSend += 40
                    }
                }
                if (now < 360) {
                    assertFalse(ring.isPrimed())
                } else if (now % 20 == 0) {
                    // First 80 ms to the device, then a 20 ms blocking write every tick.
                    val count = (if (now == 360) 100 else 20) * samplesPerMs
                    assertEquals("at $now ms", count, ring.drainSamples(count).size)
                }
            }
            assertEquals(0, ring.underruns())
            assertEquals(0, ring.sequenceGaps())
        }
    }

    @Test fun starvationRequiresFullRefillButShortEndStillPlays() {
        low.openRing(format, offlineRoom = true).use { ring ->
            repeat(10) { ring.send(it) }
            repeat(2) { cycle ->
                assertEquals(400 * samplesPerMs, ring.drainSamples(400 * samplesPerMs).size)
                assertTrue(ring.drainSamples(20 * samplesPerMs).isEmpty())
                repeat(9) {
                    ring.send(10 + cycle * 10 + it)
                    assertFalse(ring.isPrimed())
                    assertTrue(ring.drainSamples(20 * samplesPerMs).isEmpty())
                }
                assertEquals(cycle + 1, ring.underruns())
                if (cycle == 0) ring.send(19) else ring.finishInput()
                assertTrue(ring.isPrimed())
            }
            assertEquals(360 * samplesPerMs, ring.drainSamples(400 * samplesPerMs).size)
            assertFalse(ring.isPrimed())
        }
    }

    @Test fun ordinaryDacItRetainsEveryBufferChoice() {
        for (mode in BufferMode.values()) {
            low.copy(buffer = mode).openRing(format, offlineRoom = false).use { ring ->
                assertEquals(mode.target, ring.targetMs())
                assertEquals(mode.capacity * samplesPerMs * 2L, ring.freeBytes())
            }
        }
    }

    @Test fun onlyRepeatedOutputSkipsDuringContinuousPlayGiveNotice() {
        val notice = WidditSkipNotice()
        notice.reset(active = true)
        assertFalse(notice.sample(0, 0))
        assertFalse(notice.sample(900, 1))
        assertFalse(notice.sample(2000, 2))
        assertFalse(notice.sample(2400, 8)) // One burst
        assertFalse(notice.sample(3500, 8))
        assertTrue(notice.sample(4000, 9))
        assertFalse(notice.sample(6000, 10))
        assertFalse(notice.sample(8000, 11))
        assertFalse(notice.sample(20000, 12))
        assertFalse(notice.sample(31000, 13)) // Previous skip expired
    }

    @Test fun pauseEndAndNewPlaybackForgetOldSkipsAndIgnoreDrain() {
        val notice = WidditSkipNotice()
        notice.reset(active = true)
        assertFalse(notice.sample(0, 0))
        assertFalse(notice.sample(2000, 1))
        notice.reset(active = false)
        assertFalse(notice.sample(3500, 2))
        notice.reset(active = true)
        assertFalse(notice.sample(4000, 3))
        assertFalse(notice.sample(5100, 4))
        assertFalse(notice.sample(6500, 5))
        notice.reset(active = true) // Seek or song change
        assertFalse(notice.sample(8000, 0))
        assertFalse(notice.sample(10000, 1))
    }
}
