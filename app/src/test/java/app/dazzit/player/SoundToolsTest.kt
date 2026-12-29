package app.dazzit.player

import app.dazzit.player.hardware.releaseDeckFilter
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.dsp.ReplayGainEngine
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.ConvolutionKernel
import app.dazzit.player.core.dsp.Convolver
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.core.dsp.CrossfeedProcessor
import app.dazzit.player.core.dsp.ImpulseWave
import app.dazzit.player.core.dsp.PreferenceAxis
import app.dazzit.player.core.dsp.PreferenceChoice
import app.dazzit.player.core.dsp.PreferenceRound
import app.dazzit.player.core.dsp.PreferenceTest
import app.dazzit.player.core.dsp.PreferenceTestDepth
import app.dazzit.player.core.dsp.SoundProfilePreferenceEngine
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.audible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class SoundToolsTest {
    private val rate = 48_000

    private fun stereo(frames: Int, left: (Int) -> Float, right: (Int) -> Float) =
        FloatArray(frames * 2) { if (it % 2 == 0) left(it / 2) else right(it / 2) }

    private fun tone(hz: Double): (Int) -> Float = { n -> (0.8 * sin(2.0 * PI * hz * n / rate)).toFloat() }

    /** Loudest sample of one side once the filter has settled. */
    private fun peak(sound: FloatArray, side: Int): Float =
        (sound.size / 4 until sound.size / 2).maxOf { abs(sound[it * 2 + side]) }

    @Test
    fun crossfeedNeverChangesTheToneOfCentredSound() {
        for (level in CrossfeedLevel.entries) {
            val source = stereo(4_800, tone(90.0), tone(90.0))
            val out = source.copyOf().also { CrossfeedProcessor(level, rate).processInterleaved(it) }
            val gain = 1f / (1f + level.blend)
            for (i in out.indices) assertEquals("$level", source[i] * gain, out[i], 1e-6f)
        }
    }

    @Test
    fun crossfeedSharesBassButKeepsHighsApart() {
        fun leak(hz: Double): Float {
            val sound = stereo(9_600, tone(hz)) { 0f }
            CrossfeedProcessor(CrossfeedLevel.STRONG, rate).processInterleaved(sound)
            return peak(sound, 1) / peak(sound, 0)
        }
        assertTrue(leak(60.0) > 0.4f)
        assertTrue(leak(10_000.0) < 0.05f)
    }

    @Test
    fun crossfeedLeavesRoomForAFullScaleSide() {
        for (level in CrossfeedLevel.entries) {
            val sound = stereo(9_600, { if (it / 400 % 2 == 0) 1f else -1f }) { 0f }
            CrossfeedProcessor(level, rate).processInterleaved(sound)
            assertTrue(sound.all { abs(it) <= 1.0001f })
        }
    }

    private fun wav(channels: Int, bits: Int, frames: List<Int>, rate: Int = 48_000): ByteArray {
        val bytes = bits / 8
        val size = frames.size * bytes
        return ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16)
            putShort(1).putShort(channels.toShort()).putInt(rate).putInt(rate * channels * bytes)
            putShort((channels * bytes).toShort()).putShort(bits.toShort())
            put("data".toByteArray()).putInt(size)
            for (value in frames) repeat(bytes) { put((value shr (8 * it)).toByte()) }
        }.array()
    }

    @Test
    fun correctionFilesAreReadAndTheirSilentEndIsDropped() {
        val wave = ImpulseWave.parse(wav(2, 16, listOf(16_384, -8_192, 0, 4_096) + List(200) { 0 }))
        assertEquals(48_000, wave.sampleRate)
        assertEquals(2, wave.channels.size)
        assertEquals(2, wave.length)
        assertEquals(0.5f, wave.channels[0][0], 1e-6f)
        assertEquals(-0.25f, wave.channels[1][0], 1e-6f)
        assertEquals(0.125f, wave.channels[1][1], 1e-6f)
        assertEquals(-0.5f, ImpulseWave.parse(wav(1, 24, listOf(-4_194_304))).channels[0][0], 1e-6f)
    }

    @Test
    fun badCorrectionFilesAreRefused() {
        val good = wav(1, 16, listOf(1_000, 500))
        val bad = listOf(
            ByteArray(0), ByteArray(100), good.copyOf(40),
            wav(1, 16, List(10) { 0 }), wav(3, 16, List(9) { 5 }), wav(1, 8, List(9) { 5 }), wav(1, 16, listOf(5), rate = 100),
            wav(1, 16, List(4 * 8_000) { 9_000 }, rate = 8_000),
        )
        bad.forEachIndexed { index, bytes ->
            assertThrows("file $index", IOException::class.java) { ImpulseWave.parse(bytes) }
        }
    }

    @Test
    fun correctionMatchesPlainMathForAnyChunkSize() {
        val random = Random(7)
        val taps = 1_500
        // Quiet enough that no safety gain is applied.
        for (channels in listOf(1, 2, 4)) {
            val wave = ImpulseWave(rate, List(channels) { FloatArray(taps) { (random.nextFloat() - 0.5f) / taps } })
            val none = FloatArray(taps)
            val ll = wave.channels[0]
            val lr = if (channels == 4) wave.channels[1] else none
            val rl = if (channels == 4) wave.channels[2] else none
            val rr = when (channels) { 4 -> wave.channels[3]; 2 -> wave.channels[1]; else -> ll }
            val kernel = ConvolutionKernel.prepare(wave, rate)
            val frames = 5_000
            val input = FloatArray(frames * 2) { random.nextFloat() * 2f - 1f }
            val output = FloatArray(input.size)
            val convolver = Convolver(kernel)
            var at = 0
            while (at < input.size) {
                val part = input.copyOfRange(at, minOf(input.size, at + 2 * random.nextInt(1, 700)))
                convolver.processInterleaved(part)
                part.copyInto(output, at)
                at += part.size
            }
            for (n in 0 until frames - kernel.block step 37) {
                var left = 0.0
                var right = 0.0
                for (k in 0..minOf(n, taps - 1)) {
                    val l = input[(n - k) * 2]
                    val r = input[(n - k) * 2 + 1]
                    left += ll[k] * l + rl[k] * r
                    right += lr[k] * l + rr[k] * r
                }
                assertEquals(left.toFloat(), output[(n + kernel.block) * 2], 2e-6f)
                assertEquals(right.toFloat(), output[(n + kernel.block) * 2 + 1], 2e-6f)
            }
        }
    }

    @Test
    fun pureModeTurnsEveryEffectOffWithoutForgettingIt() {
        val chosen = UserSettings(
            graphicEqEnabled = true, toneEnabled = true, channelBalance = 0.4f,
            crossfeed = CrossfeedLevel.STRONG, impulseEnabled = true,
        )
        assertEquals(chosen, chosen.audible())
        val pure = DazzitUiState(settings = chosen.copy(pureMode = true), eqEnabled = true).audible()
        assertFalse(pure.eqEnabled)
        assertFalse(pure.settings.graphicEqEnabled)
        assertFalse(pure.settings.toneEnabled)
        assertFalse(pure.settings.impulseEnabled)
        assertEquals(0f, pure.settings.channelBalance)
        assertEquals(CrossfeedLevel.OFF, pure.settings.crossfeed)
    }

    @Test
    fun aDazzuComparisonIsHeardAloneEvenInPureMode() {
        val trial = PeqPreset("A", -3f, emptyList())
        val state = DazzitUiState(settings = UserSettings(pureMode = true, toneEnabled = true), eqAudition = trial).audible()
        assertTrue(state.eqEnabled)
        assertEquals(trial, state.eqPreset)
        assertFalse(state.settings.toneEnabled)
    }

    private fun play(depth: PreferenceTestDepth, seed: Long, choose: (PreferenceRound) -> PreferenceChoice): PreferenceTest {
        var test = PreferenceTest(depth, seed)
        var rounds = 0
        while (true) {
            val round = test.round ?: break
            test = test.answer(choose(round))
            assertTrue("The test never ends", ++rounds <= depth.totalRounds)
        }
        assertTrue(test.finished)
        return test
    }

    @Test
    fun dazzuFindsASteadyTasteAndDistrustsGuessing() {
        for (depth in PreferenceTestDepth.entries) for (seed in 1L..20L) {
            val wanted = PreferenceAxis.entries.associateWith { if (it.ordinal % 2 == 0) 4f else -4f }
            val steady = play(depth, seed) { round ->
                val goal = wanted.getValue(round.axis)
                if (abs(round.candidateAGainDb - goal) < abs(round.candidateBGainDb - goal)) PreferenceChoice.A else PreferenceChoice.B
            }
            assertEquals(1f, steady.consistency!!, 0f)
            for (axis in depth.axes) assertEquals(wanted.getValue(axis), steady.settled.getValue(axis), 1.7f)

            // The sides swap when a comparison returns, so one button all the way through contradicts itself.
            val careless = play(depth, seed) { PreferenceChoice.A }
            assertEquals(0f, careless.consistency!!, 0f)
            assertTrue(careless.trust < 0.5f)

            val indifferent = play(depth, seed) { PreferenceChoice.SAME }
            assertNull(indifferent.consistency)
            assertTrue(indifferent.settled.values.all { it == 0f })
        }
    }

    @Test
    fun bothSidesOfADazzuComparisonAreEquallyLoud() {
        val engine = SoundProfilePreferenceEngine
        val base = engine.preset("Base", emptyMap())
        for (axis in PreferenceAxis.entries) {
            val (low, high) = engine.matched(engine.preset("Low", mapOf(axis to -3f)), engine.preset("High", mapOf(axis to 3f)), base)
            assertEquals(engine.loudnessDb(low) + low.preampDb, engine.loudnessDb(high) + high.preampDb, 0.01f)
            assertTrue(low.preampDb <= 0f && high.preampDb <= 0f)
        }
    }

    @Test
    fun aSeekLeavesNoOldSoundInTheCorrection() {
        val kernel = ConvolutionKernel.prepare(ImpulseWave(rate, listOf(FloatArray(900) { 0.001f })), rate)
        val convolver = Convolver(kernel)
        convolver.processInterleaved(FloatArray(9_001 * 2) { 0.5f })
        convolver.reset()
        val silent = FloatArray(9_000 * 2)
        convolver.processInterleaved(silent)
        assertTrue(silent.all { it == 0f })
    }

    @Test
    fun aBlendEndsOnTheUntouchedSong() {
        val dry = FloatArray(2_000) { 0.25f }
        val first = FloatArray(2_000) { 0.75f }.also { releaseDeckFilter(it, dry, 2, 0f, 0.5f) }
        assertTrue(first.all { it == 0.75f })
        val last = FloatArray(2_000) { 0.75f }.also { releaseDeckFilter(it, dry, 2, 0.9f, 1f) }
        assertEquals(0.75f, last.first(), 1e-4f)
        assertEquals(0.25f, last.last(), 1e-6f)
        for (i in 2 until last.size) assertTrue(abs(last[i] - last[i - 2]) < 0.001f)
    }

    @Test
    fun loudnessMovesGentlyIntoTheNextSong() {
        for (to in listOf(-9f, 3f)) {
            val gain = ReplayGainProcessor()
            gain.configure(true, 0f)
            gain.processInPlace(FloatArray(100) { 0.5f })
            gain.configure(true, to, glide = true)
            val sound = FloatArray(rate * 2 * 3) { 0.5f }
            gain.processInPlace(sound)
            for (i in 1 until sound.size) assertTrue(abs(sound[i] - sound[i - 1]) < 0.0015f)
            assertEquals(0.5f * ReplayGainEngine.dbToLinear(to), sound.last(), 0f)
        }
    }
}
