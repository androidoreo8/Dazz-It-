package app.dazzit.player

import app.dazzit.player.core.LyricPcmBlocks
import app.dazzit.player.core.analysisLeadFrames
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisPcmTest {
    @Test fun primingAndNegativeTimestampsOverlapAndOpusOwnsItsPreSkip() {
        assertEquals(1024, analysisLeadFrames(1024, -23_220, 44_100, false))
        assertEquals(1024, analysisLeadFrames(1024, 0, 44_100, false))
        assertEquals(480, analysisLeadFrames(0, -10_000, 48_000, false))
        assertEquals(0, analysisLeadFrames(312, -6_500, 48_000, true))
        // HE-AAC: container rate 24 kHz, SBR output rate 48 kHz.
        assertEquals(2048, analysisLeadFrames(1024, 0, 48_000, false, inputRate = 24_000))
        assertEquals(2048, analysisLeadFrames(1024, -42_667, 48_000, false, inputRate = 24_000))
        assertEquals(1024, analysisLeadFrames(1024, -21_333, 48_000, false, inputRate = 24_000))
    }

    @Test fun irregularPacketsNeverMoveTheClockAndMonoIsDuplicated() {
        val packet = FloatArray(1024) { 0.25f }
        var bytes = 0
        val blocks = LyricPcmBlocks { block ->
            assertTrue(block.size <= 4096)
            assertArrayEquals(byteArrayOf(0, 32, 0, 32), block.copyOf(4))
            bytes += block.size
            true
        }
        var remaining = 44_100 * 3 + 2112
        var trim = analysisLeadFrames(2112, 0, 44_100, false)
        while (remaining > 0) {
            val frames = minOf(remaining, packet.size)
            val drop = minOf(trim, frames)
            assertTrue(blocks.accept(packet, frames - drop, 44_100, 1))
            remaining -= frames
            trim -= drop
        }
        assertTrue(blocks.finish())
        assertEquals(3 * 8_000, bytes / 4)
    }

    @Test fun formatChangeKeepsFractionAndStereoPolarity() {
        var result = byteArrayOf()
        val blocks = LyricPcmBlocks { result = it.copyOf(); true }
        // Half a frame at 48 kHz, then half at 32 kHz.
        assertTrue(blocks.accept(floatArrayOf(1f, -1f, 1f, -1f, 1f, -1f), 3, 48_000, 2))
        assertTrue(blocks.accept(floatArrayOf(1f, -1f, 1f, -1f), 2, 32_000, 2))
        assertTrue(blocks.finish())
        assertArrayEquals(byteArrayOf(-1, 127, 0, -128), result)
    }

    @Test fun stoppedConsumerOrInvalidPcmAbortsScan() {
        val blocks = LyricPcmBlocks { false }
        assertFalse(blocks.accept(floatArrayOf(Float.NaN), 1, 8_000, 1))
        assertFalse(blocks.accept(FloatArray(1024), 1024, 8_000, 1))
    }
}
