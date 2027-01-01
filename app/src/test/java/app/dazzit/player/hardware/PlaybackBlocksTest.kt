package app.dazzit.player.hardware

import android.media.AudioFormat as AndroidFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.AutoMixRateMismatchPolicy
import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.Biquad
import app.dazzit.player.core.dsp.BiquadState
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.PcmFloatReader
import app.dazzit.player.core.dsp.PeqProcessor
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.dsp.glideGain
import app.dazzit.player.core.dsp.rustReadFrames
import app.dazzit.player.core.dsp.writePcmBlock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.dazzit_core.AutoMixPhase
import uniffi.dazzit_core.MixRateDecision

/** Reused buffers, longer blocks and faster loops must leave every sample exactly as it was. */
class PlaybackBlocksTest {
    private val rate = 44_100
    private val preset = PeqPreset(
        "Test", 1.5f,
        listOf(
            PeqBand(true, FilterKind.LOW_SHELF, 105f, 6f, 0.7f),
            PeqBand(false, FilterKind.PEAKING, 400f, 9f, 1f),
            PeqBand(true, FilterKind.PEAKING, 2_800f, -4.5f, 1.4f),
            PeqBand(true, FilterKind.HIGH_SHELF, 9_000f, 5f, 0.7f),
        ),
    )

    private fun noise(samples: Int, seed: Int = 7) = Random(seed).let { r -> FloatArray(samples) { r.nextFloat() * 2f - 1f } }

    private fun assertSameSamples(expected: FloatArray, actual: FloatArray) = assertArrayEquals(
        IntArray(expected.size) { expected[it].toRawBits() }, IntArray(actual.size) { actual[it].toRawBits() },
    )

    /** Feeds [sound] through [process] in blocks of the given sizes, over and over. */
    private fun inBlocks(sound: FloatArray, vararg sizes: Int, process: (FloatArray) -> Unit): FloatArray {
        val out = FloatArray(sound.size)
        var at = 0
        var turn = 0
        while (at < sound.size) {
            val block = sound.copyOfRange(at, minOf(sound.size, at + sizes[turn++ % sizes.size]))
            process(block)
            block.copyInto(out, at)
            at += block.size
        }
        return out
    }

    /** The conversion playback used before its buffers were reused. */
    private fun oldFloats(buf: ByteBuffer, byteCount: Int, encoding: Int): FloatArray = when (encoding) {
        AndroidFormat.ENCODING_PCM_FLOAT -> FloatArray(byteCount / 4).also { buf.asFloatBuffer().get(it) }
        AndroidFormat.ENCODING_PCM_32BIT -> {
            val ints = IntArray(byteCount / 4)
            buf.asIntBuffer().get(ints)
            FloatArray(ints.size) { ints[it] / Int.MAX_VALUE.toFloat() }
        }
        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> FloatArray(byteCount / 3) { i ->
            val idx = buf.position() + i * 3
            val b0 = buf.get(idx).toInt() and 0xFF
            val b1 = buf.get(idx + 1).toInt() and 0xFF
            ((buf.get(idx + 2).toInt() shl 16) or (b1 shl 8) or b0) / 8388608.0f
        }
        else -> {
            val shorts = ShortArray(byteCount / 2)
            buf.asShortBuffer().get(shorts)
            FloatArray(shorts.size) { shorts[it] / 32768.0f }
        }
    }

    @Test
    fun shortWritesResumeAtTheFirstUnwrittenSample() {
        val seen = mutableListOf<Pair<Int, Int>>()
        writePcmBlock(10) { at, left ->
            seen += at to left
            minOf(4, left)
        }
        assertEquals(listOf(0 to 10, 4 to 6, 8 to 2), seen)
        org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            writePcmBlock(10) { _, _ -> 0 }
        }
    }

    @Test
    fun reusedBuffersReadTheSameSamples() {
        for (encoding in listOf(
            AndroidFormat.ENCODING_PCM_16BIT, AndroidFormat.ENCODING_PCM_24BIT_PACKED,
            AndroidFormat.ENCODING_PCM_32BIT, AndroidFormat.ENCODING_PCM_FLOAT,
        )) {
            val reader = PcmFloatReader()
            // A shorter block after a longer one must not carry old samples along.
            for ((turn, count) in listOf(4_608, 4_608, 1_200, 24, 9_216).withIndex()) {
                val offset = 12
                val pcm = ByteBuffer.allocateDirect(offset + count + 8).order(ByteOrder.LITTLE_ENDIAN)
                if (encoding == AndroidFormat.ENCODING_PCM_FLOAT) {
                    pcm.position(offset)
                    pcm.asFloatBuffer().put(noise(count / 4, turn))
                } else {
                    pcm.put(Random(turn).nextBytes(offset + count + 8))
                }
                pcm.position(offset)
                pcm.limit(offset + count)
                val expected = oldFloats(pcm, count, encoding)
                val actual = reader.read(pcm, count, encoding)
                assertEquals("The effects go by the array's size", expected.size, actual.size)
                assertSameSamples(expected, actual)
                assertEquals(offset, pcm.position())
            }
        }
    }

    @Test
    fun onlyBlocksOfTheSameSizeShareAnArray() {
        val reader = PcmFloatReader()
        val pcm = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        val first = reader.read(pcm, 64, AndroidFormat.ENCODING_PCM_16BIT)
        assertSame(first, reader.read(pcm, 64, AndroidFormat.ENCODING_PCM_16BIT))
        assertNotSame(first, reader.read(pcm, 32, AndroidFormat.ENCODING_PCM_16BIT))
    }

    @Test
    fun equalizerMatchesTheSampleBySampleVersion() {
        for (channels in 1..2) {
            // In stereo one spare sample checks that an incomplete last frame is left alone.
            val source = noise(20_000 * channels + channels - 1)
            val filters = preset.bands.filter { it.enabled }.map {
                Biquad.design(it.kind, rate.toDouble(), it.freqHz.toDouble(), it.gainDb.toDouble(), it.q.toDouble())!!
            }
            val states = Array(channels) { Array(filters.size) { BiquadState() } }
            val preamp = 10.0f.pow(preset.preampDb / 20.0f)
            val expected = source.copyOf()
            for (i in 0 until source.size - source.size % channels) {
                var x = source[i] * preamp
                filters.forEachIndexed { f, filter -> x = states[i % channels][f].process(filter, x) }
                expected[i] = PeqProcessor.softLimitSample(x)
            }
            for (block in listOf(2_048, 2_304, 8_192)) {
                val eq = PeqProcessor(preset, rate, channels)
                assertSameSamples(expected, inBlocks(source, block) { eq.processInterleaved(it) })
            }
        }
    }

    @Test
    fun seekDiscardsFilterHistoryAndDelayedAudio() {
        for (channels in 1..2) {
            val chain = PcmEffects()
            fun process(block: FloatArray) {
                chain.update(rate, channels, preset, TubeAmpSettings(), R2rDacSettings(), Tuning432Settings(enabled = true))
                chain.process(block)
            }
            process(noise(8_192 * channels))
            chain.afterSeek()
            val silence = FloatArray(4_096 * channels)
            process(silence)
            assertTrue(silence.all { it == 0f })
        }
    }

    @Test
    fun gainGlideMatchesTheOldLoopInAnyBlockSize() {
        val source = noise(12_000)
        for ((from, target) in listOf(0.05f to 1f, 1f to 0.2f, 0.68f to 0.68f)) {
            var old = from
            val expected = FloatArray(source.size) {
                old += (target - old) * 0.0025f
                source[it] * old
            }
            for (block in listOf(2_048, 4_096, 12_000)) {
                var gain = from
                assertSameSamples(expected, inBlocks(source, block) { gain = glideGain(it, gain, target) })
                assertEquals(old.toRawBits(), gain.toRawBits())
            }
        }
    }

    @Test
    fun replayGainAloneUsesTheChainAndDisablingItRestoresExactBypass() {
        val gain = ReplayGainProcessor()
        PcmEffects(gain).use { effects ->
            fun update() = effects.update(
                rate, 2, null, TubeAmpSettings(), R2rDacSettings(), Tuning432Settings(),
            )
            gain.configure(true, -6.0206f)
            assertTrue(update())
            val stereo = FloatArray(20_000) { if (it % 2 == 0) 0.5f else -0.5f }
            effects.process(stereo)
            assertEquals(0.25f, stereo[0], 1e-6f)
            assertEquals(-0.25f, stereo.last(), 1e-6f)
            gain.configure(false, 0f)
            assertTrue(!update())
            val original = floatArrayOf(-0f, Float.fromBits(1), Float.fromBits(0x7fc00001), 1.2f)
            val actual = original.copyOf()
            effects.process(actual)
            assertSameSamples(original, actual)
        }
    }

    @Test
    fun effectsSoundTheSameInLongerBlocks() {
        val source = noise(rate * 2)
        fun play(vararg sizes: Int): FloatArray {
            val gain = ReplayGainProcessor()
            val effects = PcmEffects(gain)
            gain.configure(enabled = true, gainDb = -3f)
            gain.processInPlace(FloatArray(0))
            gain.configure(enabled = true, gainDb = -7f, glide = true)
            return inBlocks(source, *sizes) {
                effects.update(
                    rate, 2, preset, TubeAmpSettings(enabled = true), R2rDacSettings(enabled = true),
                    Tuning432Settings(enabled = true),
                )
                effects.process(it)
            }
        }
        val crossfeed = PcmEffects.globalCrossfeed
        val compressor = PcmEffects.globalCompressorMode
        val limiter = PcmEffects.globalOutputLimiter
        val balance = PcmEffects.globalChannelBalance
        try {
            PcmEffects.globalCrossfeed = CrossfeedLevel.MEDIUM
            PcmEffects.globalCompressorMode = EasyEqCompressorMode.NIGHT
            PcmEffects.globalOutputLimiter = true
            PcmEffects.globalChannelBalance = 0.2f
            val short = play(2_048)
            assertSameSamples(short, play(4_096))
            assertSameSamples(short, play(8_192, 2_048))
        } finally {
            PcmEffects.globalCrossfeed = crossfeed
            PcmEffects.globalCompressorMode = compressor
            PcmEffects.globalOutputLimiter = limiter
            PcmEffects.globalChannelBalance = balance
        }
    }

    @Test
    fun rustBlocksStayShortEnoughToPauseQuickly() {
        assertEquals(1_024, rustReadFrames(8_000, fadingIn = false))
        assertEquals(2_048, rustReadFrames(44_100, fadingIn = false))
        assertEquals(2_048, rustReadFrames(48_000, fadingIn = false))
        assertEquals(4_096, rustReadFrames(96_000, fadingIn = false))
        assertEquals(8_192, rustReadFrames(192_000, fadingIn = false))
        for (hz in listOf(22_050, 32_000, 44_100, 88_200, 176_400, 352_800, 384_000, 768_000)) {
            assertEquals("A fade steps once per block", 1_024, rustReadFrames(hz, fadingIn = true))
            assertTrue("$hz", rustReadFrames(hz, fadingIn = false) * 1_000L / hz < 50L)
        }
    }

    @Test
    fun mixRateIsAskedAgainOnlyWhenSomethingChanged() {
        val asked = mutableListOf<Pair<Int, Int>>()
        val memo = MixRateMemo { _, a, b, exclusive ->
            asked += a.sampleRate to b.sampleRate
            MixRateDecision(!exclusive, a != b, exclusive, false, AutoMixPhase.CROSSFADING)
        }
        val cd = AudioFormat(44_100, 16, 2)
        val hiRes = AudioFormat(96_000, 24, 2)
        val seamless = AutoMixRateMismatchPolicy.SEAMLESS_RESAMPLE
        val first = memo.decide(seamless, cd, hiRes, false)
        repeat(50) { assertSame(first, memo.decide(seamless, cd.copy(), hiRes, false)) }
        assertEquals(1, asked.size)
        assertEquals(false, memo.decide(seamless, cd, hiRes, true).allowCrossfade)
        memo.decide(AutoMixRateMismatchPolicy.STRICT_NATIVE_RELOCK, cd, hiRes, true)
        memo.decide(AutoMixRateMismatchPolicy.STRICT_NATIVE_RELOCK, hiRes, cd, true)
        assertEquals(4, asked.size)
    }
}
