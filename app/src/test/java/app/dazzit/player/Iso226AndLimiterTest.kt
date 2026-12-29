package app.dazzit.player

import app.dazzit.player.core.dsp.Iso226Loudness
import app.dazzit.player.core.dsp.Iso226LoudnessSettings
import app.dazzit.player.core.dsp.LookaheadLimiter
import app.dazzit.player.core.dsp.LookaheadLimiterSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Iso226AndLimiterTest {
    private fun loudnessSettings(attenuationDb: Float) = Iso226LoudnessSettings(
        enabled = true,
        attenuationDb = attenuationDb,
    )

    private fun powerDb(attenuationDb: Float, hz: Double): Double {
        val processor = Iso226Loudness(48_000, 1, loudnessSettings(attenuationDb))
        assertTrue(processor.isActive())
        val samples = FloatArray(9_600) { i ->
            sin(2.0 * PI * hz * i.toDouble() / 48_000.0).toFloat()
        }
        processor.process(samples)
        assertTrue(samples.all { abs(it) <= 1.0f })
        var power = 0.0
        for (i in 4_800 until samples.size) {
            val s = samples[i].toDouble()
            power += s * s
        }
        return 10.0 * log10(power)
    }

    @Test
    fun loudnessBypassIsImmediateAndPreservesBits() {
        val processor = Iso226Loudness(48_000, 2, loudnessSettings(-24.0f))
        processor.process(FloatArray(100) { 0.25f })
        val bypasses = listOf(
            loudnessSettings(0.0f),
            loudnessSettings(-0.5f),
            loudnessSettings(-48.0f).copy(enabled = false),
            loudnessSettings(-48.0f).copy(strength = 0.0f),
        )
        for (bypass in bypasses) {
            processor.setSettings(bypass)
            assertFalse(processor.isActive())
            val samples = floatArrayOf(-0.0f, 1.25f, -1.25f, Float.fromBits(0x7fc0_0001))
            val expectedBits = IntArray(samples.size) { samples[it].toRawBits() }
            processor.process(samples)
            val actualBits = IntArray(samples.size) { samples[it].toRawBits() }
            assertArrayEquals(expectedBits, actualBits)
        }
    }

    @Test
    fun loudnessBoostsBothShelvesRelativeToMidrange() {
        fun boosts(attenuationDb: Float): Pair<Double, Double> {
            val mid = powerDb(attenuationDb, 1_000.0)
            return (powerDb(attenuationDb, 30.0) - mid) to (powerDb(attenuationDb, 18_000.0) - mid)
        }
        val (low, high) = boosts(-8.0f)
        val (quietLow, quietHigh) = boosts(-40.0f)
        assertTrue("expected low boost > 1.0 dB, got $low", low > 1.0 && quietLow > low && quietLow <= 10.1)
        assertTrue("expected high boost > 0.2 dB, got $high", high > 0.2 && quietHigh > high && quietHigh <= 4.1)
        val delta = Iso226Loudness.contour(60.0, 0.433, -8.2, 26.5) -
            Iso226Loudness.contour(80.0, 0.433, -8.2, 26.5)
        assertEquals(6.0434, delta, 0.001)
    }

    @Test
    fun loudnessRetargetRampsAndPreservesTransientHeadroom() {
        val processor = Iso226Loudness(48_000, 1, loudnessSettings(-8.0f))
        val samples = FloatArray(4_800) { 0.75f }
        processor.process(samples)
        val before = samples[4_799]
        processor.setSettings(loudnessSettings(-48.0f))
        samples.fill(0.75f)
        processor.process(samples)
        assertTrue(abs(samples[0] - before) < 0.001f)
        assertTrue(abs(samples[4_799] - before) > 0.01f)
        for (i in samples.indices) {
            samples[i] = if (i % 317 < 110) 1.0f else -1.0f
        }
        processor.process(samples)
        assertTrue(samples.all { abs(it) <= 1.0f })
    }

    @Test
    fun loudnessLowSampleRateOmitsHighShelf() {
        val processor = Iso226Loudness(16_000, 2, loudnessSettings(-24.0f))
        assertTrue(processor.isActive())
        val samples = FloatArray(640) { 0.5f }
        processor.process(samples)
        assertTrue(samples.all { it.isFinite() && abs(it) <= 1.0f })
    }

    @Test
    fun limiterDisabledIsBitTransparentAndZeroLatency() {
        val limiter = LookaheadLimiter(48_000, 2, LookaheadLimiterSettings())
        val samples = floatArrayOf(-0.0f, 2.0f, Float.fromBits(0x7fc0_0001), -1.25f)
        val expectedBits = IntArray(samples.size) { samples[it].toRawBits() }
        limiter.process(samples)
        val actualBits = IntArray(samples.size) { samples[it].toRawBits() }
        assertArrayEquals(expectedBits, actualBits)
        assertFalse(limiter.isActive())
        assertEquals(0, limiter.latencyFrames())
        assertEquals(0.0f, limiter.gainReductionDb(), 0.0f)
    }

    @Test
    fun limiterDelaysLimitsAndLinksStereoAcrossBlocks() {
        val limiter = LookaheadLimiter(48_000, 2, LookaheadLimiterSettings(enabled = true))
        val n = limiter.latencyFrames()
        assertEquals(144, n)
        val ceiling = 10.0f.pow(-0.5f / 20.0f)
        val samples = FloatArray(8 * n)
        for (i in 0 until 3 * n) {
            val peak = when {
                i < n -> 2.0f
                i % 17 == 0 -> -3.0f
                else -> 0.25f
            }
            samples[2 * i] = -0.25f * peak
            samples[2 * i + 1] = peak
        }
        var offset = 0
        while (offset < samples.size) {
            val end = minOf(offset + 62, samples.size)
            val slice = samples.copyOfRange(offset, end)
            limiter.process(slice)
            slice.copyInto(samples, offset)
            offset = end
        }
        for (i in 0 until 2 * n) {
            assertEquals(0.0f, samples[i], 0.0f)
        }
        assertEquals(ceiling, samples[2 * n + 1], 1e-6f)
        assertTrue(samples.all { it.isFinite() && abs(it) <= ceiling })
        for (i in 0 until samples.size / 2) {
            assertEquals(0.0f, samples[2 * i] + 0.25f * samples[2 * i + 1], 1e-6f)
        }
        assertTrue(limiter.gainReductionDb() > 6.0f)

        limiter.reset()
        assertEquals(0.0f, limiter.gainReductionDb(), 0.0f)
        samples.fill(0.0f)
        limiter.process(samples)
        assertTrue(samples.all { it == 0.0f })
    }

    @Test
    fun limiterMonoAttackPrecedesPeakAndReleaseRecovers() {
        val limiter = LookaheadLimiter(48_000, 1, LookaheadLimiterSettings(enabled = true))
        val n = limiter.latencyFrames()
        val samples = FloatArray(3 * n) { 0.25f }
        samples[n] = 2.0f
        limiter.process(samples)
        assertTrue(samples[n] > samples[n + n / 2])
        assertTrue(samples[n + n / 2] > samples[2 * n - 1])
        assertTrue(limiter.gainReductionDb() > 6.0f)

        val tail = FloatArray(48_000)
        tail[0] = Float.NaN
        tail[1] = Float.POSITIVE_INFINITY
        limiter.process(tail)
        assertTrue(tail.all { it.isFinite() })
        assertTrue(limiter.gainReductionDb() < 0.01f)
    }
}
