package app.dazzit.player

import app.dazzit.player.core.usb.UsbSoftwareVolume
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class UsbSoftwareVolumeTest {
    private val tone = IntArray(4_096) { i -> (1_500_000_000 * kotlin.math.sin(i * 0.05)).toInt() }

    @Test
    fun fullLevelLeavesEverySampleAlone() {
        val samples = tone.copyOf()
        UsbSoftwareVolume(24).apply(samples, 1f)
        assertArrayEquals(tone, samples)
    }

    @Test
    fun firstBlockIsNeverLouderThanAsked() {
        val samples = IntArray(512) { Int.MAX_VALUE }
        UsbSoftwareVolume(24).apply(samples, 0.1f)
        assertTrue(samples.all { it <= (Int.MAX_VALUE * 0.101).toInt() })
    }

    @Test
    fun outputLandsOnTheDacsBitDepth() {
        for (bits in listOf(16, 24)) {
            val samples = tone.copyOf()
            UsbSoftwareVolume(bits).apply(samples, 0.37f)
            val mask = (1 shl (32 - bits)) - 1
            assertTrue(samples.all { it and mask == 0 })
            val step = 1L shl (32 - bits)
            samples.forEachIndexed { i, value ->
                assertTrue(abs(value - tone[i] * 0.37) <= 2.0 * step)
            }
        }
    }

    @Test
    fun loudSamplesNeverWrapAround() {
        val volume = UsbSoftwareVolume(16)
        volume.apply(IntArray(8) { Int.MAX_VALUE }, 0.99f)
        val high = IntArray(8_192) { Int.MAX_VALUE }
        val low = IntArray(8_192) { Int.MIN_VALUE }
        volume.apply(high, 1f)
        volume.apply(low, 1f)
        assertTrue(high.all { it > 0 })
        assertTrue(low.all { it < 0 })
    }

    @Test
    fun zeroIsSilentAndBadValuesAreTreatedAsZero() {
        for (bits in listOf(16, 24, 32)) {
            val volume = UsbSoftwareVolume(bits)
            volume.apply(tone.copyOf(), 0.8f)
            for (level in listOf(0f, 0f, Float.NaN)) {
                val muted = tone.copyOf()
                volume.apply(muted, level)
                assertEquals(0, muted.count { it != 0 })
            }
        }
        val samples = tone.copyOf()
        UsbSoftwareVolume(32).apply(samples, Float.NaN)
        assertEquals(0, samples.maxOf { abs(it) })
    }
}
