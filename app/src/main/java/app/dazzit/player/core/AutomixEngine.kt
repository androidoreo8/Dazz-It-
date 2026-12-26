package app.dazzit.player.core

import android.content.Context
import android.media.AudioFormat as AndroidFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.LruCache
import app.dazzit.player.data.DixxitBandMutes
import app.dazzit.player.data.DixxitPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Camelot Wheel harmonic notation (1A..12A minor, 1B..12B major).
 */
data class CamelotKey(val number: Int, val mode: Char) {
    val label: String get() = "$number$mode"
}

/**
 * Cached acoustic profile extracted in one fast background decode pass per URI.
 */
data class TrackMixProfile(
    val bpm: Float,
    val key: CamelotKey? = null,
    val rmsDb: Float = -14f,
    val firstBeatOffsetMs: Long = 0L,
)

/**
 * Clean-room overlap-add WSOLA pitch-preserving time-stretcher (Hann window, stereo-interleaved).
 * Adjusts Deck 2 playback tempo toward Deck 1 without changing pitch during Mixxit! blends.
 * Automatically bypassed when ratio is within ±1.5% of unity or on weak DAP chipsets.
 */
class AutomixWsolaStretcher(
    private val sampleRateHz: Int,
    private val channels: Int,
) {
    private val ch = channels.coerceIn(1, 2)
    private val windowFrames = (sampleRateHz * 0.045f).toInt().coerceIn(512, 4_096)
    private val synthesisHop = windowFrames / 2
    private val hann = FloatArray(windowFrames) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (windowFrames - 1))).toFloat()
    }

    /**
     * Stretches [src] interleaved float samples by [tempoRatio] (> 1.0 speeds up, < 1.0 slows down)
     * preserving pitch, returning an array of [outputCount] floats.
     */
    fun stretch(src: FloatArray, srcCount: Int, outputCount: Int, tempoRatio: Float): FloatArray {
        val ratio = tempoRatio.coerceIn(0.84f, 1.18f)
        if (abs(ratio - 1f) < 0.015f || srcCount < windowFrames * ch) {
            return src.copyOf(minOf(srcCount, outputCount))
        }
        val srcFrames = srcCount / ch
        val outFrames = outputCount / ch
        val out = FloatArray(outputCount)
        val norm = FloatArray(outFrames)
        val analysisHop = (synthesisHop * ratio).coerceIn(128f, windowFrames * 1.2f)
        var inPos = 0f
        var outPos = 0
        while (outPos + windowFrames <= outFrames) {
            val baseIn = inPos.toInt().coerceIn(0, (srcFrames - windowFrames).coerceAtLeast(0))
            for (w in 0 until windowFrames) {
                val gain = hann[w]
                val oIdx = (outPos + w) * ch
                val iIdx = (baseIn + w) * ch
                for (c in 0 until ch) {
                    if (iIdx + c < srcCount && oIdx + c < outputCount) {
                        out[oIdx + c] += src[iIdx + c] * gain
                    }
                }
                norm[outPos + w] += gain
            }
            outPos += synthesisHop
            inPos += analysisHop
        }
        for (f in 0 until outFrames) {
            val n = norm[f]
            if (n > 1e-4f) {
                val inv = 1f / n
                val oIdx = f * ch
                for (c in 0 until ch) {
                    if (oIdx + c < outputCount) out[oIdx + c] *= inv
                }
            }
        }
        return out
    }
}

/**
 * Live state reported by [LocalAudioEngine] during Dixxit! Automix transitions
 * and background BPM/key analysis. Rendered as a subtle pill badge on Now Playing.
 */
data class AutomixStatus(
    val enabled: Boolean = false,
    val inMix: Boolean = false,
    val ready: Boolean = false,
    val handedOver: Boolean = false,
    val startsInSec: Int? = null,
    val phaseLabel: String = "",
    val bpmFrom: Float? = null,
    val bpmTo: Float? = null,
    val keyFrom: String? = null,
    val keyTo: String? = null,
    val progress: Float = 0f,
    val nextAnalyzing: Boolean = false,
    val preset: DixxitPreset = DixxitPreset.CLUB_BASS_SWAP,
)

/**
 * Harmonic compatibility score in 0..1 based on Camelot wheel distance.
 */
fun camelotCompatibility(k1: CamelotKey?, k2: CamelotKey?): Float {
    if (k1 == null || k2 == null) return 0.55f
    if (k1.number == k2.number && k1.mode == k2.mode) return 1.0f
    if (k1.number == k2.number && k1.mode != k2.mode) return 0.92f // relative major/minor
    val rawDist = abs(k1.number - k2.number)
    val wheelDist = minOf(rawDist, 12 - rawDist)
    return when {
        wheelDist == 1 && k1.mode == k2.mode -> 0.90f
        wheelDist == 2 && k1.mode == k2.mode -> 0.65f
        wheelDist == 1 -> 0.50f
        else -> 0.22f
    }
}

/**
 * Picks the cleanest DJ transition preset automatically from BPM gap and Camelot compatibility.
 */
fun chooseAutoPreset(
    k1: CamelotKey?,
    k2: CamelotKey?,
    bpm1: Float,
    bpm2: Float,
): DixxitPreset {
    val compat = camelotCompatibility(k1, k2)
    val bpmRatioDiff = abs(bpm1 - bpm2) / maxOf(bpm1, bpm2, 60f)
    return when {
        compat >= 0.85f && bpmRatioDiff <= 0.12f -> DixxitPreset.CLUB_BASS_SWAP
        compat >= 0.60f && bpmRatioDiff <= 0.16f -> DixxitPreset.SMOOTH_BLEND
        bpmRatioDiff > 0.20f || compat < 0.35f -> DixxitPreset.ECHO_DROP
        else -> DixxitPreset.FILTER_RIDE
    }
}

/**
 * Snaps [targetMs] to the nearest musical beat boundary using [bpm] and [firstBeatOffsetMs].
 */
fun snapToNearestBeatMs(targetMs: Long, bpm: Float, firstBeatOffsetMs: Long): Long {
    val beatMs = (60_000f / bpm.coerceIn(60f, 190f)).toLong().coerceAtLeast(250L)
    val rel = (targetMs - firstBeatOffsetMs).coerceAtLeast(0L)
    val beats = kotlin.math.round(rel.toFloat() / beatMs.toFloat()).toLong()
    return (firstBeatOffsetMs + beats * beatMs).coerceAtLeast(0L)
}

/**
 * Linear gain multiplier to match Song 2 loudness to Song 1 during overlap,
 * clamped safely to ±6 dB so quiet/dynamic tracks never pump harshly.
 */
fun computeLoudnessMatchGain(rms1Db: Float, rms2Db: Float): Float {
    val deltaDb = (rms1Db - rms2Db).coerceIn(-6f, 6f)
    return 10.0.pow((deltaDb / 20.0)).toFloat().coerceIn(0.5f, 2.0f)
}

/**
 * Maps a Dixxit preset and normalized transition progress (0..1) into a short
 * human-readable phase label for the Now Playing pill badge.
 */
fun resolveAutomixPhaseLabel(preset: DixxitPreset, progress: Float): String {
    val p = progress.coerceIn(0f, 1f)
    return when (preset) {
        DixxitPreset.CLUB_BASS_SWAP -> when {
            p < 0.24f -> "Filter sweep"
            p < 0.48f -> "Clearing vocals"
            p < 0.78f -> "Swapping bass"
            else -> "Handing over"
        }
        DixxitPreset.FILTER_RIDE -> when {
            p < 0.35f -> "Filter sweep"
            p < 0.58f -> "Clearing vocals"
            p < 0.80f -> "Opening highs"
            else -> "Handing over"
        }
        DixxitPreset.ECHO_DROP -> when {
            p < 0.45f -> "Holding beat"
            p < 0.75f -> "Echo tail"
            else -> "Handing over"
        }
        DixxitPreset.SMOOTH_BLEND -> when {
            p < 0.30f -> "Matching beat"
            p < 0.55f -> "Clearing vocals"
            p < 0.80f -> "Blending"
            else -> "Handing over"
        }
        DixxitPreset.CUSTOM -> when {
            p < 0.75f -> "Mixing"
            else -> "Handing over"
        }
    }
}

/**
 * Clean-room stereo biquad filter bank for live Automix transitions.
 * Applies smooth low-cut (bass swap at ~180 Hz) and swept low-pass/high-pass
 * filtering without allocating inside the PCM loop.
 */
class AutomixDeckFilter(private val maxChannels: Int = 2) {
    // Low-cut (HPF ~180 Hz) for bass swap
    private var hpB0 = 1f; private var hpB1 = 0f; private var hpB2 = 0f
    private var hpA1 = 0f; private var hpA2 = 0f
    private val hpX1 = FloatArray(maxChannels)
    private val hpX2 = FloatArray(maxChannels)
    private val hpY1 = FloatArray(maxChannels)
    private val hpY2 = FloatArray(maxChannels)

    // Swept LPF for filter sweep / ride
    private var lpB0 = 1f; private var lpB1 = 0f; private var lpB2 = 0f
    private var lpA1 = 0f; private var lpA2 = 0f
    private val lpX1 = FloatArray(maxChannels)
    private val lpX2 = FloatArray(maxChannels)
    private val lpY1 = FloatArray(maxChannels)
    private val lpY2 = FloatArray(maxChannels)

    private var lastSampleRate = 0
    private var lastLpCutoffHz = -1f
    private var lastLpQ = 0.7071f
    private var lastHpActive = false

    fun reset() {
        hpX1.fill(0f); hpX2.fill(0f); hpY1.fill(0f); hpY2.fill(0f)
        lpX1.fill(0f); lpX2.fill(0f); lpY1.fill(0f); lpY2.fill(0f)
        lastLpCutoffHz = -1f
        lastLpQ = 0.7071f
        lastHpActive = false
    }

    /**
     * Filters [samples] in place for one deck.
     * [cutoffHz] controls the swept low-pass (>= 17_000 Hz bypasses the LPF).
     * [lpQ] adds subtle resonant DJ sweep character when > 0.71.
     * [mutes.lows] engages the 180 Hz high-pass bass swap cut.
     */
    fun process(
        samples: FloatArray,
        sampleCount: Int,
        channels: Int,
        sampleRateHz: Int,
        mutes: DixxitBandMutes,
        lpCutoffHz: Float,
        lpQ: Float = 0.7071f,
    ) {
        val ch = channels.coerceIn(1, maxChannels)
        val sr = sampleRateHz.coerceAtLeast(8_000)
        val hpActive = mutes.lows
        val clampedLp = lpCutoffHz.coerceIn(220f, sr * 0.46f)
        val clampedQ = lpQ.coerceIn(0.6f, 2.6f)
        val lpActive = clampedLp < minOf(16_500f, sr * 0.42f)
        val midScale = if (mutes.mids) 0.35f else 1f
        val highScale = if (mutes.highs) 0.55f else 1f
        val effectiveGain = midScale * highScale

        if (!hpActive && !lpActive && effectiveGain >= 0.999f) return

        if (sr != lastSampleRate || hpActive != lastHpActive) {
            if (hpActive) computeHighPass(180f, sr)
            lastHpActive = hpActive
        }
        if (sr != lastSampleRate || kotlin.math.abs(clampedLp - lastLpCutoffHz) > 35f ||
            kotlin.math.abs(clampedQ - lastLpQ) > 0.08f
        ) {
            if (lpActive) computeLowPass(clampedLp, sr, clampedQ)
            lastLpCutoffHz = clampedLp
            lastLpQ = clampedQ
        }
        lastSampleRate = sr

        var i = 0
        while (i + ch <= sampleCount) {
            for (c in 0 until ch) {
                var x = samples[i + c] * effectiveGain
                if (hpActive) {
                    val y = hpB0 * x + hpB1 * hpX1[c] + hpB2 * hpX2[c] - hpA1 * hpY1[c] - hpA2 * hpY2[c]
                    hpX2[c] = hpX1[c]; hpX1[c] = x
                    hpY2[c] = hpY1[c]; hpY1[c] = y
                    x = y
                }
                if (lpActive) {
                    val y = lpB0 * x + lpB1 * lpX1[c] + lpB2 * lpX2[c] - lpA1 * lpY1[c] - lpA2 * lpY2[c]
                    lpX2[c] = lpX1[c]; lpX1[c] = x
                    lpY2[c] = lpY1[c]; lpY1[c] = y
                    x = y
                }
                samples[i + c] = x
            }
            i += ch
        }
    }

    private fun computeHighPass(freqHz: Float, sr: Int) {
        val w0 = (2.0 * PI * freqHz / sr).toFloat()
        val cosW = cos(w0)
        val alpha = sin(w0) / (2f * 0.7071f)
        val a0 = 1f + alpha
        hpB0 = ((1f + cosW) * 0.5f) / a0
        hpB1 = (-(1f + cosW)) / a0
        hpB2 = ((1f + cosW) * 0.5f) / a0
        hpA1 = (-2f * cosW) / a0
        hpA2 = (1f - alpha) / a0
    }

    private fun computeLowPass(freqHz: Float, sr: Int, q: Float = 0.7071f) {
        val w0 = (2.0 * PI * freqHz / sr).toFloat()
        val cosW = cos(w0)
        val alpha = sin(w0) / (2f * q.coerceIn(0.6f, 2.6f))
        val a0 = 1f + alpha
        lpB0 = ((1f - cosW) * 0.5f) / a0
        lpB1 = (1f - cosW) / a0
        lpB2 = ((1f - cosW) * 0.5f) / a0
        lpA1 = (-2f * cosW) / a0
        lpA2 = (1f - alpha) / a0
    }
}

/**
 * Lightweight stereo Mid-channel vocal pocket ducker (~300 Hz–3.5 kHz).
 * Gently attenuates centered vocal energy on the outgoing deck while leaving
 * stereo side instruments (L-R) wide and natural. Costs < 1% CPU.
 */
class AutomixVocalDucker {
    private var lpLow = 0f
    private var lpHigh = 0f

    fun reset() {
        lpLow = 0f
        lpHigh = 0f
    }

    fun process(samples: FloatArray, sampleCount: Int, channels: Int, sampleRateHz: Int, duckAmount: Float) {
        val amt = duckAmount.coerceIn(0f, 0.72f)
        if (amt < 0.01f || channels < 2) return
        val sr = sampleRateHz.coerceAtLeast(8_000).toFloat()
        val aLow = (2f * PI.toFloat() * 300f / sr).coerceIn(0.005f, 0.45f)
        val aHigh = (2f * PI.toFloat() * 3_500f / sr).coerceIn(0.05f, 0.85f)
        var i = 0
        while (i + 1 < sampleCount) {
            val l = samples[i]
            val r = samples[i + 1]
            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f
            lpLow += aLow * (mid - lpLow)
            lpHigh += aHigh * (mid - lpHigh)
            val vocalBand = lpHigh - lpLow
            val duckedMid = mid - vocalBand * amt
            samples[i] = duckedMid + side
            samples[i + 1] = duckedMid - side
            i += channels
        }
    }
}

/**
 * Beat-synced stereo feedback delay line for ECHO_DROP transitions.
 * Pre-allocated lazily once per sample rate; skipped on weak DAPs or after underrun.
 */
class AutomixEchoTail(private val maxDelayMs: Int = 700) {
    private var bufL = FloatArray(0)
    private var bufR = FloatArray(0)
    private var writeIdx = 0
    private var srCached = 0

    fun reset() {
        if (bufL.isNotEmpty()) bufL.fill(0f)
        if (bufR.isNotEmpty()) bufR.fill(0f)
        writeIdx = 0
    }

    fun process(
        samples: FloatArray,
        sampleCount: Int,
        channels: Int,
        sampleRateHz: Int,
        bpm: Float,
        wetMix: Float,
        feedback: Float = 0.46f,
    ) {
        val wet = wetMix.coerceIn(0f, 0.65f)
        if (wet < 0.01f) return
        val sr = sampleRateHz.coerceIn(8_000, 192_000)
        val maxSamples = ((sr * maxDelayMs) / 1000).coerceAtLeast(1_024)
        if (srCached != sr || bufL.size < maxSamples) {
            bufL = FloatArray(maxSamples)
            bufR = FloatArray(maxSamples)
            srCached = sr
            writeIdx = 0
        }
        val halfBeatSec = (60f / bpm.coerceIn(60f, 190f)) * 0.5f
        val delaySamples = (halfBeatSec * sr).toInt().coerceIn(512, bufL.size - 1)
        val fb = feedback.coerceIn(0f, 0.62f)
        var i = 0
        while (i + channels <= sampleCount) {
            var readIdx = writeIdx - delaySamples
            if (readIdx < 0) readIdx += bufL.size
            val dL = bufL[readIdx]
            val dR = bufR[readIdx]
            val inL = samples[i]
            val inR = if (channels >= 2) samples[i + 1] else inL
            bufL[writeIdx] = inL + dR * fb
            bufR[writeIdx] = inR + dL * fb
            samples[i] = inL * (1f - wet * 0.35f) + dL * wet
            if (channels >= 2) samples[i + 1] = inR * (1f - wet * 0.35f) + dR * wet
            writeIdx++
            if (writeIdx >= bufL.size) writeIdx = 0
            i += channels
        }
    }
}

/**
 * Bounded interleaved float ring buffer for decoupling Deck 2 MediaCodec decoding
 * onto a dedicated producer thread so the AudioTrack loop never stalls.
 */
class AutomixRingBuffer(private val capacityFloats: Int) {
    private val data = FloatArray(capacityFloats.coerceAtLeast(16_384))
    private val lock = Object()
    private var readPos = 0
    private var writePos = 0
    private var count = 0
    @Volatile var finished = false

    fun available(): Int = synchronized(lock) { count }
    fun freeSpace(): Int = synchronized(lock) { data.size - count }

    fun write(src: FloatArray, offset: Int, len: Int): Int {
        if (len <= 0) return 0
        synchronized(lock) {
            val space = data.size - count
            val toWrite = minOf(len, space)
            if (toWrite <= 0) return 0
            val first = minOf(toWrite, data.size - writePos)
            System.arraycopy(src, offset, data, writePos, first)
            val rem = toWrite - first
            if (rem > 0) System.arraycopy(src, offset + first, data, 0, rem)
            writePos = (writePos + toWrite) % data.size
            count += toWrite
            return toWrite
        }
    }

    fun read(dst: FloatArray, offset: Int, len: Int): Int {
        if (len <= 0) return 0
        synchronized(lock) {
            val toRead = minOf(len, count)
            if (toRead <= 0) return 0
            val first = minOf(toRead, data.size - readPos)
            System.arraycopy(data, readPos, dst, offset, first)
            val rem = toRead - first
            if (rem > 0) System.arraycopy(data, 0, dst, offset + first, rem)
            readPos = (readPos + toRead) % data.size
            count -= toRead
            return toRead
        }
    }

    fun clear() {
        synchronized(lock) {
            readPos = 0
            writePos = 0
            count = 0
            finished = false
        }
    }
}

/**
 * Streaming fractional-phase resampler for cross-sample-rate & mono/stereo Automix overlaps.
 * Uses 4-point Hermite cubic interpolation on full-tier devices and linear interpolation on
 * weak DAPs. Tracks exact consumed native frames so handover resumes at true Track 2 position.
 */
class AutomixResampler(
    private val srcSr: Int,
    private val dstSr: Int,
    private val srcCh: Int,
    private val dstCh: Int,
    private val cubic: Boolean,
) {
    private var phase = 0.0
    private val step = srcSr.coerceAtLeast(8_000).toDouble() / dstSr.coerceAtLeast(8_000).toDouble()
    private val chMap = dstCh.coerceIn(1, 2)
    private var consumedSrcFrames = 0L

    fun totalConsumedSourceFrames(): Long = consumedSrcFrames

    fun needsResample(): Boolean = srcSr != dstSr || srcCh != dstCh

    /**
     * Resamples [src] (interleaved at [srcSr]/[srcCh]) into [dst] up to [dstSampleCount] floats
     * (interleaved at [dstSr]/[dstCh]). Returns Pair(dstFloatsWritten, srcFloatsConsumed).
     */
    fun process(src: FloatArray, srcFloatCount: Int, dst: FloatArray, dstSampleCount: Int): Pair<Int, Int> {
        val sCh = srcCh.coerceAtLeast(1)
        val dCh = chMap
        val availableSrcFrames = srcFloatCount / sCh
        val maxDstFrames = dstSampleCount / dCh
        if (availableSrcFrames <= 0 || maxDstFrames <= 0) return 0 to 0

        if (srcSr == dstSr && sCh == dCh) {
            val frames = minOf(availableSrcFrames, maxDstFrames)
            val floats = frames * dCh
            System.arraycopy(src, 0, dst, 0, floats)
            consumedSrcFrames += frames
            return floats to floats
        }

        val minTailFrames = if (cubic) 3 else 1
        var outFrames = 0
        while (outFrames < maxDstFrames) {
            val idx = phase.toInt()
            if (idx + minTailFrames >= availableSrcFrames) break
            val frac = (phase - idx).toFloat()
            val outOff = outFrames * dCh
            for (c in 0 until dCh) {
                val sc = if (c < sCh) c else 0
                val sample = if (cubic && idx >= 1) {
                    val y0 = src[(idx - 1) * sCh + sc]
                    val y1 = src[idx * sCh + sc]
                    val y2 = src[(idx + 1) * sCh + sc]
                    val y3 = src[(idx + 2) * sCh + sc]
                    hermite(y0, y1, y2, y3, frac)
                } else {
                    val y1 = src[idx * sCh + sc]
                    val y2 = src[(idx + 1).coerceAtMost(availableSrcFrames - 1) * sCh + sc]
                    y1 + (y2 - y1) * frac
                }
                dst[outOff + c] = sample
            }
            outFrames++
            phase += step
        }
        val dropFrames = phase.toInt().coerceIn(0, availableSrcFrames)
        phase -= dropFrames
        consumedSrcFrames += dropFrames
        return (outFrames * dCh) to (dropFrames * sCh)
    }

    private fun hermite(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
        val c0 = y1
        val c1 = 0.5f * (y2 - y0)
        val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
        val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
        return ((c3 * t + c2) * t + c1) * t + c0
    }
}

/**
 * Mixes outgoing [deck1] and incoming [deck2] float buffers in place with soft headroom limiting
 * so summed bass/transients never hard-clip.
 */
fun mixAutomixBuffers(
    deck1: FloatArray,
    deck2: FloatArray,
    sampleCount: Int,
    gain1: Float,
    gain2: Float,
) {
    val g1 = gain1.coerceIn(0f, 1.25f)
    val g2 = gain2.coerceIn(0f, 1.25f)
    for (i in 0 until sampleCount) {
        val s2 = if (i < deck2.size) deck2[i] else 0f
        val sum = deck1[i] * g1 + s2 * g2
        deck1[i] = if (kotlin.math.abs(sum) > 0.96f) {
            tanh(sum.toDouble()).toFloat()
        } else {
            sum
        }
    }
}

/**
 * Clean-room onset-flux + autocorrelation BPM, RMS loudness, and 12-bin chroma Camelot key estimator.
 * Decodes a single ~18 s window from ~25% into the track on a background dispatcher and caches
 * results in memory per URI.
 */
object AutomixBpmAnalyzer {
    private val cache = LruCache<String, TrackMixProfile>(256)

    // Krumhansl-Schmuckler major & minor pitch-class profiles (public music-theory constants)
    private val MAJOR_PROFILE = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
    private val MINOR_PROFILE = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)
    // Pitch class (C=0..B=11) -> Camelot wheel number
    private val MAJOR_CAMELOT = intArrayOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
    private val MINOR_CAMELOT = intArrayOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)

    fun getCachedProfile(uri: Uri?): TrackMixProfile? = uri?.let { cache.get(it.toString()) }
    fun getCachedBpm(uri: Uri?): Float? = getCachedProfile(uri)?.bpm

    suspend fun analyzeBpm(context: Context, uri: Uri, durationMs: Long): Float? =
        analyzeProfile(context, uri, durationMs)?.bpm

    suspend fun analyzeProfile(context: Context, uri: Uri, durationMs: Long): TrackMixProfile? =
        withContext(Dispatchers.IO) {
            val key = uri.toString()
            cache.get(key)?.let { return@withContext it }
            val profile = runCatching { estimateProfileFromAudio(context, uri, durationMs) }.getOrNull()
            if (profile != null && profile.bpm in 60f..200f) {
                cache.put(key, profile)
                profile
            } else {
                null
            }
        }

    private fun estimateProfileFromAudio(context: Context, uri: Uri, durationMs: Long): TrackMixProfile? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val audioTrack = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(audioTrack)
            val format = extractor.getTrackFormat(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
            val ch = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)

            val startMs = if (durationMs > 30_000L) (durationMs * 0.25).toLong() else 0L
            if (startMs > 0L) extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }

            // 10 ms energy hop -> 100 Hz onset envelope, collect up to 18 s (1800 hops)
            val hopFrames = (sr / 100).coerceAtLeast(80)
            val maxHops = 1_800
            val energyEnv = FloatArray(maxHops)
            var hopIdx = 0
            var accEnergy = 0.0
            var accFrames = 0
            var totalSq = 0.0
            var totalSamples = 0L

            // Lightweight Goertzel-style 12-pitch-class chroma across octaves 3 & 4 (subsampled every 4th hop)
            val chroma = DoubleArray(12)
            val pitchFreqs = DoubleArray(12) { pc -> 130.8128 * 2.0.pow(pc / 12.0) } // C3..B3

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var loops = 0
            while (hopIdx < maxHops && loops < 1_600) {
                loops++
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val n = extractor.readSampleData(inBuf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5_000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val enc = if (codec.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            codec.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else AndroidFormat.ENCODING_PCM_16BIT
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val frames = when (enc) {
                            AndroidFormat.ENCODING_PCM_FLOAT -> info.size / (4 * ch)
                            else -> info.size / (2 * ch)
                        }
                        for (f in 0 until frames) {
                            val s = when (enc) {
                                AndroidFormat.ENCODING_PCM_FLOAT -> outBuf.getFloat(info.offset + f * ch * 4)
                                else -> outBuf.getShort(info.offset + f * ch * 2) / 32768f
                            }
                            val sq = (s * s).toDouble()
                            accEnergy += sq
                            totalSq += sq
                            totalSamples++
                            // Accumulate DFT projection for chroma on sparse samples (every 16th frame)
                            if ((f and 15) == 0 && (hopIdx and 3) == 0) {
                                val t = (totalSamples.toDouble() / sr)
                                val w = 2.0 * PI * t
                                val sd = s.toDouble()
                                for (pc in 0 until 12) {
                                    chroma[pc] += abs(sd * cos(w * pitchFreqs[pc])) +
                                        abs(sd * cos(w * pitchFreqs[pc] * 2.0))
                                }
                            }
                            accFrames++
                            if (accFrames >= hopFrames) {
                                if (hopIdx < maxHops) {
                                    energyEnv[hopIdx++] = sqrt(accEnergy / accFrames).toFloat()
                                }
                                accEnergy = 0.0
                                accFrames = 0
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
            if (hopIdx < 300) return null

            val rms = sqrt((totalSq / totalSamples.coerceAtLeast(1)).coerceAtLeast(1e-8))
            val rmsDb = (20.0 * log10(rms)).toFloat().coerceIn(-36f, 0f)

            val flux = FloatArray(hopIdx)
            for (i in 1 until hopIdx) {
                val d = energyEnv[i] - energyEnv[i - 1]
                if (d > 0f) flux[i] = d
            }

            val minLag = 33
            val maxLag = 86
            var bestLag = 50
            var bestScore = -1.0
            for (lag in minLag..maxLag) {
                var sum = 0.0
                val count = hopIdx - lag
                var i = 0
                while (i < count) {
                    sum += flux[i] * flux[i + lag]
                    i++
                }
                val norm = sum / count.coerceAtLeast(1)
                val bpm = 6_000f / lag
                val prior = 1.0 + 0.12 * kotlin.math.exp(-((bpm - 122f) * (bpm - 122f)) / (2f * 36f * 36f))
                val score = norm * prior
                if (score > bestScore) {
                    bestScore = score
                    bestLag = lag
                }
            }
            var bpm = 6_000f / bestLag
            while (bpm < 80f) bpm *= 2f
            while (bpm > 168f) bpm *= 0.5f
            val roundedBpm = kotlin.math.round(bpm * 10f) / 10f

            // Estimate downbeat / Beat-1 phase offset modulo beat period (10 ms hops)
            val beatPeriodHops = (6_000f / roundedBpm).toInt().coerceIn(25, 100)
            var bestPhase = 0
            var bestPhaseEnergy = -1.0
            for (phase in 0 until beatPeriodHops) {
                var e = 0.0
                var k = phase
                while (k < hopIdx) {
                    e += flux[k]
                    k += beatPeriodHops
                }
                if (e > bestPhaseEnergy) {
                    bestPhaseEnergy = e
                    bestPhase = phase
                }
            }
            val firstBeatOffsetMs = bestPhase * 10L

            val detectedKey = detectCamelotKey(chroma)
            return TrackMixProfile(
                bpm = roundedBpm,
                key = detectedKey,
                rmsDb = rmsDb,
                firstBeatOffsetMs = firstBeatOffsetMs,
            )
        } finally {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun detectCamelotKey(chroma: DoubleArray): CamelotKey? {
        val sum = chroma.sum()
        if (sum <= 1e-6) return null
        val norm = FloatArray(12) { (chroma[it] / sum).toFloat() }
        var bestScore = Float.NEGATIVE_INFINITY
        var bestKey: CamelotKey? = null
        for (root in 0 until 12) {
            var maj = 0f
            var min = 0f
            for (i in 0 until 12) {
                val c = norm[(root + i) % 12]
                maj += c * MAJOR_PROFILE[i]
                min += c * MINOR_PROFILE[i]
            }
            if (maj > bestScore) {
                bestScore = maj
                bestKey = CamelotKey(MAJOR_CAMELOT[root], 'B')
            }
            if (min > bestScore) {
                bestScore = min
                bestKey = CamelotKey(MINOR_CAMELOT[root], 'A')
            }
        }
        return bestKey
    }
}
