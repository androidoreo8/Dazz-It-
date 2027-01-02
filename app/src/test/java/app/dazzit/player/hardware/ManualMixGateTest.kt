package app.dazzit.player.hardware

import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitTempoMode
import org.junit.Assert.*
import org.junit.Test

class ManualMixGateTest {
    private val pair = DixxitMixConfig("a", "b")
    private val gate = ManualMixGate()

    @Test fun incomingBeatUsesOutgoingClockAndAccountsForTrim() {
        assertEquals(0L, beatEntryDelayMs(122f, 128f, 100L, 100L))
        assertEquals(387L, beatEntryDelayMs(122f, 128f, 100L, 0L))
        assertEquals(105L, beatEntryDelayMs(122f, 128f, 100L, 200L))
        assertEquals(0L, beatEntryDelayMs(Float.NaN, 128f, 100L, 200L))
    }

    @Test fun earlyDeckRespectsStartupAndConstrainedDevices() {
        assertEquals(10_000L, localPreloadAtMs(200_000L, true, true))
        assertEquals(172_000L, localPreloadAtMs(200_000L, true, false))
        assertEquals(195_000L, localPreloadAtMs(200_000L, false, true))
        assertEquals(1_000L, localPreloadAtMs(12_000L, true, true))
    }

    @Test
    fun aNextSongThatKeepsFailingIsNotReopenedOnEveryBuffer() {
        val retry = DeckRetry()
        var opened = 0
        for (now in 10_000L..200_000L step 25L) if (retry.due(now)) {
            opened++
            retry.dropped(now, failed = true)
        }
        assertTrue("opened $opened times", opened in 5..12)
        retry.dropped(200_000L, failed = false)
        assertFalse(retry.due(200_500L))
        assertTrue(retry.due(201_000L))
        retry.dropped(300_000L, failed = true)
        retry.reset()
        assertTrue(retry.due(0L))
    }

    @Test fun onlyTheBufferedPairCanStartOneShortBlend() {
        gate.update(pair, 152000, false)
        assertFalse(gate.request("a", "b"))
        gate.update(pair, 152000, true)
        assertFalse(gate.request("a", "c"))
        assertTrue(gate.request("a", "b"))
        assertFalse(gate.request("a", "b"))
        val blend = requireNotNull(gate.update(pair, 152010, true))
        assertEquals(154010L, blend.mixEndMs)
        assertEquals(DixxitTempoMode.ORIGINAL, blend.tempoMode)
        assertTrue(blend.evaluateAtSong1Ms(152010).inMix)
        assertNull(gate.update(blend, 152020, true))
    }

    @Test fun aRepeatPairCanNeverStartAManualBlend() {
        // Automatic Repeat One still repeats the song, but a manual skip must not
        // blend the song into its own preloaded repeat.
        gate.update(pair.copy(song2Id = "a"), 152000, true)
        assertFalse(gate.request("a", "a"))
    }

    @Test fun staleAndImminentTransitionsCannotBeRequested() {
        gate.update(pair, 152000, true)
        gate.clear()
        assertFalse(gate.request("a", "b"))
        gate.update(pair, pair.mixStartMs - 1000, true)
        assertFalse(gate.request("a", "b"))
        gate.update(pair, 152000, true)
        assertTrue(gate.request("a", "b"))
        assertNull(gate.update(pair.copy(song2Id = "c"), 152010, true))
    }
}
