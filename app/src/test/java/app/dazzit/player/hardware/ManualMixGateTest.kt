package app.dazzit.player.hardware

import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitTempoMode
import org.junit.Assert.*
import org.junit.Test

class ManualMixGateTest {
    private val pair = DixxitMixConfig("a", "b")
    private val gate = ManualMixGate()

    @Test fun earlyDeckRespectsStartupAndConstrainedDevices() {
        assertEquals(10_000L, localPreloadAtMs(200_000L, true, true))
        assertEquals(172_000L, localPreloadAtMs(200_000L, true, false))
        assertEquals(195_000L, localPreloadAtMs(200_000L, false, true))
        assertEquals(1_000L, localPreloadAtMs(12_000L, true, true))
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
