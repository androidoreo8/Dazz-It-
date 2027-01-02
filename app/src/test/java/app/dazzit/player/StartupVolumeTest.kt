package app.dazzit.player

import app.dazzit.player.hardware.StartupVolume
import org.junit.Assert.*
import org.junit.Test

class StartupVolumeTest {
    @Test fun onlyFirstLauncherCanClaim() {
        for (fresh in listOf(false, true)) {
            val gate = StartupVolume()
            assertEquals(fresh, gate.claim(fresh))
            assertFalse(gate.claim(true))
        }
    }

    @Test fun optInAndReadback() {
        val gate = StartupVolume()
        var level = 9
        var writes = 0
        fun apply(enabled: Boolean, percent: Int) =
            gate.apply(enabled, percent, 15, { level }) { writes++; level = it }
        assertEquals(StartupVolume.Result.SKIPPED, apply(false, 10))
        assertEquals(StartupVolume.Result.SKIPPED, apply(true, 101))
        assertEquals(0, writes)
        assertEquals(StartupVolume.Result.APPLIED, apply(true, 10))
        assertEquals(1, level)
        apply(true, 10)
        assertEquals(1, writes)
        assertEquals(StartupVolume.Result.BLOCKED, gate.apply(true, 30, 15, { level }) {})
        assertEquals(StartupVolume.Result.BLOCKED, gate.apply(true, 30, 15, { level }) { throw SecurityException() })
        assertEquals(1, level)
        for (max in 1..150) for (percent in 0..100) {
            gate.apply(true, percent, max, { level }) { level = it }
            assertEquals(max * percent / 100, level)
        }
    }
}
