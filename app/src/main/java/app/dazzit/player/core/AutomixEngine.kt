package app.dazzit.player.core

import android.content.Context
import android.net.Uri
import android.util.LruCache
import app.dazzit.player.data.DixxitBandMutes
import app.dazzit.player.data.DixxitPreset
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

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
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val introImmediate: Boolean = false,
    val introSilenceVerified: Boolean = false,
    val introAttackSharpness: Float = 0f,
    val introBassRatio: Float = 0f,
    val outroBassRatio: Float = 0f,
    val introVocalDensity: Float = 0f,
    val outroVocalDensity: Float = 0f,
    val introRhythmDensity: Float = 0f,
    val outroRhythmDensity: Float = 0f,
    val introBrightness: Float = 0f,
    val outroBrightness: Float = 0f,
    val outroFadeSlope: Float = 0f,
    val introRmsDb: Float = -100f,
    val outroRmsDb: Float = -100f,
    val introSustained: Boolean = false,
    val keyConfidence: Float = 0f,
    val bpmConfidence: Float = 0f,
)

typealias AutoMixRateMismatchPolicy = uniffi.dazzit_core.AutoMixRateMismatchPolicy

private fun AudioFormat.nativeFormat() = uniffi.dazzit_core.AudioFormat(
    sampleRate.toUInt(), bitDepth.toUShort(), channels.toUByte(),
)

fun decideMixRatePolicy(
    policy: AutoMixRateMismatchPolicy, deckA: AudioFormat, deckB: AudioFormat, exclusiveHardwareSink: Boolean,
) = uniffi.dazzit_core.automixDecideRatePolicy(policy, deckA.nativeFormat(), deckB.nativeFormat(), exclusiveHardwareSink)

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
    val outroCueMs: Long? = null,
    val buffering: Boolean = false,
    /** Speed the next song starts at so its beat matches, 1 for unchanged. */
    val nextSpeed: Float? = null,
    val mixLengthMs: Long? = null,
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

fun matchingBpm(a: Float, b: Float): Float = when {
    abs(a - b * 2f) < abs(a - b) -> b * 2f
    abs(a - b / 2f) < abs(a - b) -> b / 2f
    else -> b
}

fun TrackMixProfile?.allowsGradualIntro(): Boolean =
    this != null && introSilenceVerified && !introImmediate && trimStartMs > 0 &&
        introAttackSharpness < 0.48f && introVocalDensity < 0.42f &&
        ((introRhythmDensity >= 0.35f && bpmConfidence >= 0.25f) ||
            (introSustained && introRhythmDensity < 0.18f && introBrightness < 0.35f))

/** Previewing a pair never changes the history. Only an audible transition commits a pick. */
class MixStyleSelector {
    private var last: DixxitPreset? = null
    private var previous: DixxitPreset? = null

    @Synchronized fun played(style: DixxitPreset) {
        previous = last
        last = style
    }

    @Synchronized fun choose(a: TrackMixProfile?, b: TrackMixProfile?): DixxitPreset {
        if (a == null || b == null) return DixxitPreset.CLEAN_HANDOFF
        val gap = abs(a.bpm - matchingBpm(a.bpm, b.bpm)) / a.bpm.coerceAtLeast(1f)
        val confident = minOf(a.bpmConfidence, b.bpmConfidence) >= 0.25f
        val close = confident && gap <= 0.09f
        val key = if (minOf(a.keyConfidence, b.keyConfidence) >= 0.15f)
            camelotCompatibility(a.key, b.key) else 0.55f
        val gradual = b.allowsGradualIntro()
        val scores = linkedMapOf(DixxitPreset.CLEAN_HANDOFF to if (gradual) 35f else 74f)
        if (a.outroFadeSlope > 0.48f) scores[DixxitPreset.TAIL_GLIDE] = 89f + a.outroFadeSlope * 12
        if (b.introRmsDb > -40f && a.outroRmsDb > -55f &&
            (b.introRmsDb - a.outroRmsDb >= 5f || b.introAttackSharpness >= 0.68f)
        ) scores[DixxitPreset.ENERGY_LIFT] = 91f + b.introAttackSharpness * 4
        if ((key < 0.35f || confident && gap > 0.17f) &&
            (a.outroRhythmDensity > 0.5f || a.outroRmsDb > -12f)
        ) scores[DixxitPreset.ECHO_DROP] = 101f
        if ((close || key > 0.8f) && minOf(a.outroVocalDensity, b.introVocalDensity) > 0.48f)
            scores[DixxitPreset.VOCAL_POCKET] = 99f
        if (gradual) {
            scores[DixxitPreset.SMOOTH_BLEND] = if (close) 78f else 66f
            scores[DixxitPreset.FILTER_RIDE] = 66f + 14 * abs(a.outroBrightness - b.introBrightness)
            if (close && key >= 0.85f && a.outroVocalDensity < 0.5f)
                scores[DixxitPreset.HARMONIC_BLEND] = 92f
            if (close && minOf(a.outroRhythmDensity, b.introRhythmDensity) >= 0.4f &&
                minOf(a.outroBassRatio, b.introBassRatio) >= 0.35f)
                scores[DixxitPreset.CLUB_BASS_SWAP] = 103f
        }
        return scores.maxBy { (style, score) ->
            score - when (style) { last -> 7f; previous -> 3f; else -> 0f }
        }.key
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
        DixxitPreset.CLEAN_HANDOFF -> "Handing over"
        DixxitPreset.TAIL_GLIDE -> "Riding the tail"
        DixxitPreset.HARMONIC_BLEND -> "Harmonic blend"
        DixxitPreset.ENERGY_LIFT -> if (p < 0.7f) "Making room" else "Energy lift"
        DixxitPreset.VOCAL_POCKET -> "Clearing vocals"
        DixxitPreset.CLUB_BASS_SWAP -> if (p < 0.7f) "Trading bass" else "Handing over"
        DixxitPreset.FILTER_RIDE -> "Filter wash"
        DixxitPreset.ECHO_DROP -> if (p < 0.62f) "Echo tail" else "Dropping in"
        DixxitPreset.SMOOTH_BLEND -> "Blending"
        DixxitPreset.CUSTOM -> when {
            p < 0.75f -> "Mixing"
            else -> "Handing over"
        }
    }
}

/** Complementary one-pole bands sum exactly to dry. All gains and wash poles ramp per frame. */
class AutomixDeckFilter(private val maxChannels: Int = 2) {
    private val low = FloatArray(maxChannels)
    private val body = FloatArray(maxChannels)
    private val lp = FloatArray(maxChannels)
    private val hp = FloatArray(maxChannels)
    private var bass = 1f
    private var mid = 1f
    private var air = 1f
    private var lpPole = 1f
    private var hpPole = 0f
    private var lpWet = 0f
    private var hpWet = 0f

    private fun pole(hz: Float, rate: Int) = (1.0 - kotlin.math.exp(-2 * PI * hz / rate)).toFloat()
    private fun gain(db: Float) = if (db == 0f) 1f else 10f.pow(db.coerceIn(-36f, 4f) / 20f)

    fun process(
        samples: FloatArray, sampleCount: Int, channels: Int, sampleRateHz: Int,
        mutes: DixxitBandMutes, lpCutoffHz: Float = 20_000f, lowShelfDb: Float = 0f,
        highShelfDb: Float = 0f, hpCutoffHz: Float = 0f, midDb: Float = 0f, wet: Float = 1f,
    ) {
        if (channels !in 1..maxChannels) return
        val frames = minOf(sampleCount, samples.size) / channels
        if (frames == 0) return
        val sr = sampleRateHz.coerceAtLeast(8000)
        val lowPole = pole(160f, sr)
        val bodyPole = pole(3300f, sr)
        val amount = wet.coerceIn(0f, 1f)
        val db = ((if (mutes.lows) 0.03f else gain(lowShelfDb)) - 1f) * amount
        val dm = ((if (mutes.mids) 0.03f else gain(midDb)) - 1f) * amount
        val da = ((if (mutes.highs) 0.03f else gain(highShelfDb)) - 1f) * amount
        val dl = pole(lpCutoffHz.coerceIn(300f, sr * 0.45f), sr) - lpPole
        val dh = pole(hpCutoffHz.coerceIn(25f, sr * 0.4f), sr) - hpPole
        val wl = ((18000f - lpCutoffHz) / 5000f).coerceIn(0f, 1f) * amount
        val wh = (hpCutoffHz / 120f).coerceIn(0f, 1f) * amount
        val b0 = bass
        val m0 = mid
        val a0 = air
        val l0 = lpPole
        val h0 = hpPole
        val lw0 = lpWet
        val hw0 = hpWet
        for (frame in 0 until frames) {
            val t = (frame + 1f) / frames
            bass = b0 + (1f + db - b0) * t
            mid = m0 + (1f + dm - m0) * t
            air = a0 + (1f + da - a0) * t
            lpPole = l0 + dl * t
            hpPole = h0 + dh * t
            lpWet = lw0 + (wl - lw0) * t
            hpWet = hw0 + (wh - hw0) * t
            for (c in 0 until channels) {
                val i = frame * channels + c
                val x = samples[i]
                low[c] += lowPole * (x - low[c])
                body[c] += bodyPole * (x - body[c])
                var y = x + low[c] * (bass - mid) + body[c] * (mid - air) + x * (air - 1f)
                lp[c] += lpPole * (y - lp[c])
                y += (lp[c] - y) * lpWet
                hp[c] += hpPole * (y - hp[c])
                samples[i] = y - hp[c] * hpWet
            }
        }
    }
}

/**
 * Lightweight stereo Mid-channel vocal pocket ducker (~300 Hz–3.5 kHz).
 * Gently attenuates centered vocal energy on the outgoing deck while leaving
 * stereo side instruments (L-R) wide and natural. Costs < 1% CPU.
 */
class AutomixVocalDucker {
    private var lastAmount = 0f
    private var lpLow = 0f
    private var lpHigh = 0f

    fun reset() {
        lastAmount = 0f
        lpLow = 0f
        lpHigh = 0f
    }

    fun process(samples: FloatArray, sampleCount: Int, channels: Int, sampleRateHz: Int, duckAmount: Float) {
        val amt = duckAmount.coerceIn(0f, 0.72f)
        if (channels < 2 || (amt == 0f && lastAmount == 0f)) return
        val from = lastAmount
        lastAmount = amt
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
            val duckedMid = mid - vocalBand * (from + (amt - from) * (i + channels) / sampleCount)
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

    // The producer is interrupted on stop. Do not poll a full ring during pre-cue.
    fun awaitSpace() = synchronized(lock) {
        while (count == data.size) lock.wait()
    }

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
            lock.notifyAll()
            return toRead
        }
    }

    fun clear() {
        synchronized(lock) {
            readPos = 0
            writePos = 0
            count = 0
            lock.notifyAll()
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
        val excess = abs(sum) - 0.92f
        deck1[i] = if (excess <= 0f) sum else kotlin.math.sign(sum) * (0.92f + 0.08f * excess / (0.08f + excess))
    }
}

/**
 * Clean-room onset-flux + autocorrelation BPM, RMS loudness, and 12-bin chroma Camelot key estimator.
 * Decodes a single ~18 s window from ~25% into the track on a background dispatcher and caches
 * results in memory per URI.
 */
object AutomixBpmAnalyzer {
    private val cache = LruCache<String, TrackMixProfile>(256)

    fun getCachedProfile(uri: Uri?): TrackMixProfile? = uri?.let { cache.get(it.toString()) }
    fun getCachedBpm(uri: Uri?): Float? = getCachedProfile(uri)?.bpm

    suspend fun analyzeBpm(context: Context, uri: Uri, durationMs: Long): Float? =
        analyzeProfile(context, uri, durationMs)?.bpm

    suspend fun analyzeProfile(context: Context, uri: Uri, durationMs: Long): TrackMixProfile? =
        withContext(QuietWork) {
            val key = uri.toString()
            app.dazzit.player.core.MixCueCache.load(context, uri, durationMs)?.let { cache.put(key, it); return@withContext it }
            val job = coroutineContext[kotlinx.coroutines.Job]
            val profile = runCatching { estimateProfileFromAudio(context, uri, durationMs) { job?.isActive != false } }.getOrNull()
                ?.let { MixCueCache.withEdges(context, uri, it) }
            if (profile != null && profile.bpm in 60f..200f) {
                cache.put(key, profile)
                app.dazzit.player.core.MixCueCache.save(context, uri, durationMs, profile)
                profile
            } else {
                null
            }
        }

    private fun estimateProfileFromAudio(
        context: Context, uri: Uri, durationMs: Long, canContinue: () -> Boolean,
    ): TrackMixProfile? {
        val startMs = if (durationMs > 30_000L) (durationMs * 0.25).toLong() else 0L
        // 10 ms energy hop -> 100 Hz onset envelope, collect up to 18 s (1800 hops)
        val maxHops = 1_800
        val energyEnv = FloatArray(maxHops)
        var hopIdx = 0
        var accEnergy = 0.0
        var accFrames = 0
        var totalSq = 0.0
        var totalSamples = 0L

        // Signed Goertzel recurrence carries phase across decoder blocks. Sum power
        // across short windows so notes at different phases cannot cancel.
        val chroma = DoubleArray(12)
        val coeff = DoubleArray(24)
        val prev = DoubleArray(24)
        val older = DoubleArray(24)
        var stride = 1
        var rate = 0
        var downsample = 0.0

        val ok = decodeAnalysisAudio(context, uri, startUs = startMs * 1000L, canContinue = canContinue) { pcm, frames, sr, ch ->
            if (rate != sr) {
                rate = sr
                stride = (sr / 4000).coerceAtLeast(1)
                for (bin in coeff.indices) {
                    val hz = 130.8128 * 2.0.pow(bin / 12.0)
                    coeff[bin] = 2 * cos(2 * PI * hz * stride / sr)
                }
            }
            val hopFrames = sr / 100
            for (f in 0 until frames) {
                if (hopIdx >= maxHops) break
                val s = if (ch == 1) pcm[f] else (pcm[f * ch] + pcm[f * ch + 1]) * 0.5f
                val sq = (s * s).toDouble()
                accEnergy += sq
                totalSq += sq
                totalSamples++
                downsample += s
                if (totalSamples % stride == 0L) {
                    for (bin in coeff.indices) {
                        val next = downsample / stride + coeff[bin] * prev[bin] - older[bin]
                        older[bin] = prev[bin]
                        prev[bin] = next
                    }
                    downsample = 0.0
                }
                accFrames++
                if (accFrames >= hopFrames) {
                    if (hopIdx < maxHops) {
                        energyEnv[hopIdx++] = sqrt(accEnergy / accFrames).toFloat()
                    }
                    if (hopIdx % 30 == 0) {
                        for (bin in coeff.indices) {
                            val x = prev[bin]
                            val y = older[bin]
                            chroma[bin % 12] += (x * x + y * y - coeff[bin] * x * y).coerceAtLeast(0.0)
                        }
                        prev.fill(0.0)
                        older.fill(0.0)
                    }
                    accEnergy = 0.0
                    accFrames = 0
                }
            }
            hopIdx < maxHops
        }
        if (!canContinue() || (!ok && hopIdx < maxHops)) return null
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
        val firstBeatOffsetMs = (startMs + bestPhase * 10L) % (beatPeriodHops * 10L)
        val power = flux.sumOf { (it * it).toDouble() } / hopIdx
        val confidence = (bestScore / power.coerceAtLeast(1e-10)).toFloat().coerceIn(0f, 1f)

        val (detectedKey, keyConfidence) = MixKeyDetector.detect(chroma)
        return TrackMixProfile(
            bpm = roundedBpm,
            key = detectedKey,
            keyConfidence = keyConfidence,
            bpmConfidence = confidence,
            rmsDb = rmsDb,
            firstBeatOffsetMs = firstBeatOffsetMs,
        )
    }
}

/** Compare centered, unit-length templates so the higher mean of the minor profile
 * cannot turn flat/noisy audio into a confident minor-key match. */
internal object MixKeyDetector {
    private fun normalized(values: FloatArray): FloatArray {
        val mean = values.average().toFloat()
        val length = sqrt(values.sumOf { val v = (it - mean).toDouble(); v * v }).toFloat()
        if (length < 1e-6f) return FloatArray(values.size)
        return FloatArray(values.size) { (values[it] - mean) / length }
    }

    // Krumhansl-Schmuckler major & minor pitch-class profiles (public music-theory constants)
    private val MAJOR_PROFILE = normalized(floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f))
    private val MINOR_PROFILE = normalized(floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f))
    // Pitch class (C=0..B=11) -> Camelot wheel number
    private val MAJOR_CAMELOT = intArrayOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
    private val MINOR_CAMELOT = intArrayOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)

    fun detect(chroma: DoubleArray): Pair<CamelotKey?, Float> {
        val sum = chroma.sum()
        if (!sum.isFinite() || sum <= 1e-6) return null to 0f
        val norm = normalized(FloatArray(12) { (chroma[it] / sum).toFloat() })
        var bestScore = Float.NEGATIVE_INFINITY
        var runnerUp = Float.NEGATIVE_INFINITY
        var bestKey: CamelotKey? = null
        for (root in 0 until 12) {
            var maj = 0f
            var min = 0f
            for (i in 0 until 12) {
                val c = norm[(root + i) % 12]
                maj += c * MAJOR_PROFILE[i]
                min += c * MINOR_PROFILE[i]
            }
            for (minor in 0..1) {
                val score = if (minor == 1) min else maj
                if (score > bestScore) {
                    runnerUp = bestScore
                    bestScore = score
                    bestKey = if (minor == 1) CamelotKey(MINOR_CAMELOT[root], 'A')
                        else CamelotKey(MAJOR_CAMELOT[root], 'B')
                } else runnerUp = maxOf(runnerUp, score)
            }
        }
        if (bestScore <= 0.2f || bestScore - runnerUp <= 1e-5f) return null to 0f
        return bestKey to ((bestScore - runnerUp) * 4f).coerceIn(0f, 1f)
    }
}
