package app.dazzit.player

import app.dazzit.player.core.dsp.Tuning432Processor
import app.dazzit.player.core.dsp.Tuning432Settings
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class Tuning432QualityTest {

    @Test
    fun pitchAccuracyAcrossSpeedAndSemitoneMatrix() {
        val sampleRate = 48_000
        val seconds = 2
        val totalFrames = sampleRate * seconds
        val inputFreq = 440.0
        val tempos = listOf(0.75, 0.9, 1.0, 1.1, 1.25)
        val semitones = listOf(-1.5, -0.3177, 0.0, 1.5)

        for (tempo in tempos) {
            for (st in semitones) {
                val pitchRatio = 2.0.pow(st / 12.0)
                val shiftRatio = pitchRatio / tempo
                val expectedFreq = inputFreq * shiftRatio
                val buf = generateSineMono(totalFrames, sampleRate, inputFreq, 0.4)

                val proc = Tuning432Processor(sampleRate, 1)
                proc.setShiftRatio(shiftRatio)
                proc.processPitchShiftInPlace(buf)

                assertTrue("Non-finite output for tempo=$tempo st=$st", buf.all { it.isFinite() })
                val measuredFreq = estimateFrequencyZeroCrossings(buf, sampleRate, sampleRate / 2, totalFrames)
                val errHz = abs(measuredFreq - expectedFreq)
                val errCents = 1200.0 * kotlin.math.log2((measuredFreq / expectedFreq).coerceAtLeast(1e-6))
                assertTrue(
                    "Pitch drift too high for tempo=$tempo st=$st ratio=$shiftRatio: " +
                        "expected=${"%.2f".format(expectedFreq)}Hz got=${"%.2f".format(measuredFreq)}Hz " +
                        "(err=${"%.2f".format(errHz)}Hz / ${"%.2f".format(errCents)} cents)",
                    abs(errCents) < 12.0 && errHz < 3.0,
                )
            }
        }
    }

    @Test
    fun waveformAlignmentSuppressesShimmerAndCombAmplitudeModulation() {
        val sampleRate = 48_000
        val totalFrames = sampleRate * 3
        val amp = 0.45
        // Frequencies intentionally NOT integer multiples of the delay window.
        val testFreqs = listOf(110.0, 220.0, 330.0, 440.0, 661.0, 1000.0, 3000.0)
        val ratios = listOf(0.75, 415.0 / 440.0, 432.0 / 440.0, 480.0 / 440.0, 1.25, 1.42)

        for (ratio in ratios) {
            for (freq in testFreqs) {
                val buf = generateSineMono(totalFrames, sampleRate, freq, amp)
                val proc = Tuning432Processor(sampleRate, 1)
                proc.setShiftRatio(ratio)
                proc.processPitchShiftInPlace(buf)

                // Measure RMS stability across 25 ms frames (>=2.75 cycles even at 110 Hz) after latency settles.
                val start = sampleRate / 2
                val hop = sampleRate / 40
                var minRms = Double.POSITIVE_INFINITY
                var maxRms = 0.0
                var i = start
                while (i + hop <= totalFrames) {
                    var sumSq = 0.0
                    for (j in i until i + hop) {
                        val v = buf[j].toDouble()
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / hop)
                    if (rms < minRms) minRms = rms
                    if (rms > maxRms) maxRms = rms
                    i += hop
                }
                val expectedRms = amp / sqrt(2.0)
                val dipRatio = minRms / expectedRms
                val peakRatio = maxRms / expectedRms
                assertTrue(
                    "Comb dip detected for freq=${freq}Hz ratio=$ratio: minRms/exp=${"%.3f".format(dipRatio)}",
                    dipRatio > 0.94,
                )
                assertTrue(
                    "Amplitude bump detected for freq=${freq}Hz ratio=$ratio: maxRms/exp=${"%.3f".format(peakRatio)}",
                    peakRatio < 1.06,
                )
            }
        }
    }

    @Test
    fun stereoCoherenceForInPhaseAntiPhaseQuadratureAndHardPan() {
        val sampleRate = 48_000
        val frames = sampleRate * 2
        val ratio = 1.09 // +1.5 semitones approx

        // 1. In-phase stereo: L == R must remain exact L == R.
        val inPhase = FloatArray(frames * 2)
        for (f in 0 until frames) {
            val s = (0.35 * sin(2.0 * PI * 440.0 * f / sampleRate)).toFloat()
            inPhase[f * 2] = s
            inPhase[f * 2 + 1] = s
        }
        Tuning432Processor(sampleRate, 2).apply {
            setShiftRatio(ratio)
            processPitchShiftInPlace(inPhase)
        }
        var maxInPhaseErr = 0f
        for (f in 0 until frames) {
            maxInPhaseErr = max(maxInPhaseErr, abs(inPhase[f * 2] - inPhase[f * 2 + 1]))
        }
        assertEquals("In-phase L/R diverged", 0f, maxInPhaseErr, 1e-6f)

        // 2. Anti-phase stereo: L == -R must not cancel or lose alignment.
        val antiPhase = FloatArray(frames * 2)
        for (f in 0 until frames) {
            val s = (0.35 * sin(2.0 * PI * 440.0 * f / sampleRate)).toFloat()
            antiPhase[f * 2] = s
            antiPhase[f * 2 + 1] = -s
        }
        Tuning432Processor(sampleRate, 2).apply {
            setShiftRatio(ratio)
            processPitchShiftInPlace(antiPhase)
        }
        var maxAntiPhaseErr = 0f
        var energyL = 0.0
        for (f in frames / 2 until frames) {
            val l = antiPhase[f * 2]
            val r = antiPhase[f * 2 + 1]
            maxAntiPhaseErr = max(maxAntiPhaseErr, abs(l + r))
            energyL += (l * l).toDouble()
        }
        assertEquals("Anti-phase L+R diverged", 0f, maxAntiPhaseErr, 1e-6f)
        assertTrue("Anti-phase signal collapsed", sqrt(energyL / (frames / 2)) > 0.22)

        // 3. Quadrature stereo (90 deg phase offset): L^2 + R^2 stays constant and correlation ~ 0.
        val quad = FloatArray(frames * 2)
        val amp = 0.35
        for (f in 0 until frames) {
            val angle = 2.0 * PI * 440.0 * f / sampleRate
            quad[f * 2] = (amp * sin(angle)).toFloat()
            quad[f * 2 + 1] = (amp * cos(angle)).toFloat()
        }
        Tuning432Processor(sampleRate, 2).apply {
            setShiftRatio(ratio)
            processPitchShiftInPlace(quad)
        }
        var dot = 0.0
        var eL = 0.0
        var eR = 0.0
        var minMag = Double.POSITIVE_INFINITY
        var maxMag = 0.0
        for (f in frames / 2 until frames) {
            val l = quad[f * 2].toDouble()
            val r = quad[f * 2 + 1].toDouble()
            dot += l * r
            eL += l * l
            eR += r * r
            val mag = hypot(l, r)
            if (mag < minMag) minMag = mag
            if (mag > maxMag) maxMag = mag
        }
        val corr = abs(dot / sqrt(eL * eR))
        assertTrue("Quadrature phase drifted: |corr|=$corr", corr < 0.05)
        assertTrue("Quadrature amplitude modulated: min=${minMag / amp} max=${maxMag / amp}", minMag > amp * 0.9 && maxMag < amp * 1.1)

        // 4. Hard-panned stereo: silent right channel remains strictly zero.
        val panned = FloatArray(frames * 2)
        for (f in 0 until frames) {
            panned[f * 2] = (0.35 * sin(2.0 * PI * 440.0 * f / sampleRate)).toFloat()
            panned[f * 2 + 1] = 0f
        }
        Tuning432Processor(sampleRate, 2).apply {
            setShiftRatio(ratio)
            processPitchShiftInPlace(panned)
        }
        var maxLeak = 0f
        for (f in 0 until frames) maxLeak = max(maxLeak, abs(panned[f * 2 + 1]))
        assertEquals("Stereo crosstalk leaked into silent channel", 0f, maxLeak, 0f)
    }

    @Test
    fun chunkedProcessingIsBitIdenticalAndLiveRatioChangesAreContinuous() {
        val sampleRate = 48_000
        val frames = sampleRate * 2
        val channels = 2
        val input = FloatArray(frames * channels)
        for (f in 0 until frames) {
            val t = f.toDouble() / sampleRate
            val l = (0.25 * sin(2.0 * PI * 330.0 * t) + 0.15 * sin(2.0 * PI * 660.0 * t)).toFloat()
            val r = (0.25 * sin(2.0 * PI * 440.0 * t) + 0.15 * sin(2.0 * PI * 880.0 * t)).toFloat()
            input[f * 2] = l
            input[f * 2 + 1] = r
        }

        val whole = input.copyOf()
        Tuning432Processor(sampleRate, channels).apply {
            setShiftRatio(0.88)
            processPitchShiftInPlace(whole)
        }

        val chunked = input.copyOf()
        val chunkProc = Tuning432Processor(sampleRate, channels).apply { setShiftRatio(0.88) }
        val chunkSizes = intArrayOf(1, 7, 37, 128, 513, 2048, 997, 64)
        var frameOffset = 0
        var cIdx = 0
        while (frameOffset < frames) {
            val take = chunkSizes[cIdx % chunkSizes.size].coerceAtMost(frames - frameOffset)
            val slice = chunked.copyOfRange(frameOffset * channels, (frameOffset + take) * channels)
            chunkProc.processPitchShiftInPlace(slice)
            slice.copyInto(chunked, frameOffset * channels)
            frameOffset += take
            cIdx++
        }

        assertArrayEquals("Chunked output differed from single-buffer output", whole, chunked, 0f)

        // Live ratio sweep across <1, ==1, >1 must stay continuous with no clicks/spikes.
        val sweep = generateSineStereo(frames, sampleRate, 440.0, 0.35)
        val liveProc = Tuning432Processor(sampleRate, channels)
        val schedule = listOf(0.75, 0.92, 0.9818, 1.0, 1.08, 1.25, 1.45, 1.0)
        val segFrames = frames / schedule.size
        var maxStep = 0f
        var prevL = 0f
        var prevR = 0f
        for ((idx, r) in schedule.withIndex()) {
            liveProc.setShiftRatio(r)
            val start = idx * segFrames * channels
            val end = if (idx == schedule.lastIndex) sweep.size else (idx + 1) * segFrames * channels
            val block = sweep.copyOfRange(start, end)
            liveProc.processPitchShiftInPlace(block)
            for (f in 0 until block.size / channels) {
                val l = block[f * 2]
                val rr = block[f * 2 + 1]
                if (idx > 0 || f > 0) {
                    maxStep = max(maxStep, max(abs(l - prevL), abs(rr - prevR)))
                }
                prevL = l
                prevR = rr
            }
            block.copyInto(sweep, start)
        }
        assertTrue("All samples must be finite across live ratio sweep", sweep.all { it.isFinite() })
        // Max slope of 440 Hz @ 1.45x ratio, amp 0.35 is ~0.03/sample; allow generous headroom but catch clicks.
        assertTrue("Discontinuity detected during live ratio changes: maxStep=$maxStep", maxStep < 0.12f)
    }

    @Test
    fun transientBurstsDoNotDoubleFlam() {
        val sampleRate = 48_000
        val frames = sampleRate * 2
        val input = FloatArray(frames)
        val interval = sampleRate / 4 // 4 bursts per second
        for (f in 0 until frames) {
            val local = f % interval
            if (local < sampleRate / 10) {
                val t = local.toDouble() / sampleRate
                val env = kotlin.math.exp(-t / 0.012)
                input[f] = (0.7 * env * sin(2.0 * PI * 240.0 * t)).toFloat()
            }
        }

        for (ratio in listOf(0.75, 0.9818, 1.25, 1.42)) {
            val out = input.copyOf()
            Tuning432Processor(sampleRate, 1).apply {
                setShiftRatio(ratio)
                processPitchShiftInPlace(out)
            }
            // Count distinct burst peaks (above 0.25 amplitude with 40 ms refractory).
            val minGap = (sampleRate * 0.04).roundToInt()
            val peaks = mutableListOf<Int>()
            var f = 0
            while (f < frames) {
                if (abs(out[f]) > 0.25f) {
                    var peakIdx = f
                    var peakVal = abs(out[f])
                    val scanEnd = (f + minGap).coerceAtMost(frames)
                    for (j in f until scanEnd) {
                        if (abs(out[j]) > peakVal) {
                            peakVal = abs(out[j])
                            peakIdx = j
                        }
                    }
                    peaks.add(peakIdx)
                    f = scanEnd
                } else {
                    f++
                }
            }
            // Near unity / pitch-up preserves all 8 bursts; steep 0.75x compression may skip at most 1-2 short 12 ms hits.
            val minExpected = if (ratio < 0.85) 6 else 7
            assertTrue("Missing transients for ratio=$ratio: peaks=${peaks.size}", peaks.size in minExpected..9)
            for (p in 1 until peaks.size) {
                val gapMs = (peaks[p] - peaks[p - 1]) * 1000.0 / sampleRate
                assertTrue(
                    "Transient doubled/flammed for ratio=$ratio: gap=${"%.1f".format(gapMs)}ms",
                    gapMs >= 160.0,
                )
            }
        }
    }

    @Test
    fun neutralBypassPartialSampleCountBadRatiosAndHighSampleRates() {
        // Exact neutral bypass on fresh processor
        val orig = generateSineStereo(2048, 48_000, 440.0, 0.4)
        val bypassed = orig.copyOf()
        val proc = Tuning432Processor(48_000, 2)
        proc.setShiftRatio(1.0)
        proc.processPitchShiftInPlace(bypassed)
        assertArrayEquals("Neutral bypass must be bit-exact", orig, bypassed, 0f)

        // Reset restores neutral bypass when ratio is 1.0
        proc.setShiftRatio(0.95)
        proc.processPitchShiftInPlace(orig.copyOf())
        proc.setShiftRatio(1.0)
        proc.reset()
        val afterReset = orig.copyOf()
        proc.processPitchShiftInPlace(afterReset)
        assertArrayEquals("Post-reset neutral bypass must be bit-exact", orig, afterReset, 0f)

        // Partial sampleCount preserves tail untouched
        val partial = FloatArray(1000) { if (it >= 400) 0.1234f else 0.25f }
        Tuning432Processor(48_000, 2).processPitchShiftInPlace(partial, 400)
        for (i in 400 until 1000) {
            assertEquals("Tail modified at index $i", 0.1234f, partial[i], 0f)
        }

        // Non-finite / non-positive ratios fall back safely to neutral 1.0
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -0.5)) {
            val buf = orig.copyOf()
            Tuning432Processor(48_000, 2).apply {
                setShiftRatio(bad)
                processPitchShiftInPlace(buf)
            }
            assertArrayEquals("Bad ratio $bad should bypass safely", orig, buf, 0f)
        }

        // Sample rates: 44.1 kHz, 48 kHz, 96 kHz, 192 kHz
        for (sr in listOf(44_100, 48_000, 96_000, 192_000)) {
            val buf = generateSineMono(sr * 2, sr, 440.0, 0.35)
            Tuning432Processor(sr, 1).apply {
                setShiftRatio(432.0 / 440.0)
                processPitchShiftInPlace(buf)
            }
            assertTrue("Non-finite output at sr=$sr", buf.all { it.isFinite() })
            val measured = estimateFrequencyZeroCrossings(buf, sr, sr / 2, sr * 2)
            assertEquals("Pitch mismatch at sr=$sr", 432.0, measured, 2.0)
        }

        // Legacy preset compatibility check
        val legacy = Json.decodeFromString<Tuning432Settings>("""{"enabled":true,"speedChangeEnabled":false}""")
        assertEquals(432.0 / 440.0, legacy.shiftRatio, 1e-12)
        assertEquals(44_100, legacy.playbackRateHz(44_100))
    }

    private fun generateSineMono(frames: Int, sampleRate: Int, freqHz: Double, amp: Double): FloatArray =
        FloatArray(frames) { (amp * sin(2.0 * PI * freqHz * it / sampleRate)).toFloat() }

    private fun generateSineStereo(frames: Int, sampleRate: Int, freqHz: Double, amp: Double): FloatArray {
        val out = FloatArray(frames * 2)
        for (f in 0 until frames) {
            val s = (amp * sin(2.0 * PI * freqHz * f / sampleRate)).toFloat()
            out[f * 2] = s
            out[f * 2 + 1] = s
        }
        return out
    }

    private fun estimateFrequencyZeroCrossings(
        samples: FloatArray,
        sampleRate: Int,
        start: Int,
        end: Int,
    ): Double {
        var firstCross = -1.0
        var lastCross = -1.0
        var count = 0
        for (i in (start + 1) until end) {
            val a = samples[i - 1]
            val b = samples[i]
            if (a <= 0f && b > 0f) {
                val frac = (-a / (b - a)).toDouble()
                val pos = (i - 1) + frac
                if (firstCross < 0.0) firstCross = pos
                lastCross = pos
                count++
            }
        }
        if (count < 2 || lastCross <= firstCross) return 0.0
        return (count - 1) * sampleRate / (lastCross - firstCross)
    }
}
