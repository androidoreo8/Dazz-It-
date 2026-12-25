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
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Live state reported by [LocalAudioEngine] during Dixxit! Automix transitions
 * and background BPM analysis. Rendered as a subtle pill badge on Now Playing.
 */
data class AutomixStatus(
    val enabled: Boolean = false,
    val inMix: Boolean = false,
    val phaseLabel: String = "",
    val bpmFrom: Float? = null,
    val bpmTo: Float? = null,
    val progress: Float = 0f,
    val nextAnalyzing: Boolean = false,
    val preset: DixxitPreset = DixxitPreset.CLUB_BASS_SWAP,
)

/**
 * Maps a Dixxit preset and normalized transition progress (0..1) into a short
 * human-readable phase label for the Now Playing pill badge.
 */
fun resolveAutomixPhaseLabel(preset: DixxitPreset, progress: Float): String {
    val p = progress.coerceIn(0f, 1f)
    return when (preset) {
        DixxitPreset.CLUB_BASS_SWAP -> when {
            p < 0.30f -> "Filter sweep"
            p < 0.72f -> "Swapping bass"
            else -> "Handing over"
        }
        DixxitPreset.FILTER_RIDE -> when {
            p < 0.45f -> "Filter sweep"
            p < 0.78f -> "Opening highs"
            else -> "Handing over"
        }
        DixxitPreset.ECHO_DROP -> when {
            p < 0.55f -> "Holding beat"
            p < 0.80f -> "Dropping out"
            else -> "Handing over"
        }
        DixxitPreset.SMOOTH_BLEND -> when {
            p < 0.35f -> "Matching beat"
            p < 0.75f -> "Blending"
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
    private var lastHpActive = false

    fun reset() {
        hpX1.fill(0f); hpX2.fill(0f); hpY1.fill(0f); hpY2.fill(0f)
        lpX1.fill(0f); lpX2.fill(0f); lpY1.fill(0f); lpY2.fill(0f)
        lastLpCutoffHz = -1f
        lastHpActive = false
    }

    /**
     * Filters [samples] in place for one deck.
     * [cutoffHz] controls the swept low-pass (>= 17_000 Hz bypasses the LPF).
     * [mutes.lows] engages the 180 Hz high-pass bass swap cut.
     */
    fun process(
        samples: FloatArray,
        sampleCount: Int,
        channels: Int,
        sampleRateHz: Int,
        mutes: DixxitBandMutes,
        lpCutoffHz: Float,
    ) {
        val ch = channels.coerceIn(1, maxChannels)
        val sr = sampleRateHz.coerceAtLeast(8_000)
        val hpActive = mutes.lows
        val clampedLp = lpCutoffHz.coerceIn(220f, sr * 0.46f)
        val lpActive = clampedLp < minOf(16_500f, sr * 0.42f)
        val midScale = if (mutes.mids) 0.35f else 1f
        val highScale = if (mutes.highs) 0.55f else 1f
        val effectiveGain = midScale * highScale

        if (!hpActive && !lpActive && effectiveGain >= 0.999f) return

        if (sr != lastSampleRate || hpActive != lastHpActive) {
            if (hpActive) computeHighPass(180f, sr)
            lastHpActive = hpActive
        }
        if (sr != lastSampleRate || kotlin.math.abs(clampedLp - lastLpCutoffHz) > 35f) {
            if (lpActive) computeLowPass(clampedLp, sr)
            lastLpCutoffHz = clampedLp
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

    private fun computeLowPass(freqHz: Float, sr: Int) {
        val w0 = (2.0 * PI * freqHz / sr).toFloat()
        val cosW = cos(w0)
        val alpha = sin(w0) / (2f * 0.7071f)
        val a0 = 1f + alpha
        lpB0 = ((1f - cosW) * 0.5f) / a0
        lpB1 = (1f - cosW) / a0
        lpB2 = ((1f - cosW) * 0.5f) / a0
        lpA1 = (-2f * cosW) / a0
        lpA2 = (1f - alpha) / a0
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
 * Clean-room onset-flux + autocorrelation BPM estimator.
 * Decodes a short ~18 s window from ~25% into the track (skipping intros) on a background
 * dispatcher and caches results in memory per URI.
 */
object AutomixBpmAnalyzer {
    private val cache = LruCache<String, Float>(256)

    fun getCachedBpm(uri: Uri?): Float? = uri?.let { cache.get(it.toString()) }

    suspend fun analyzeBpm(context: Context, uri: Uri, durationMs: Long): Float? =
        withContext(Dispatchers.IO) {
            val key = uri.toString()
            cache.get(key)?.let { return@withContext it }
            val estimated = runCatching { estimateFromAudio(context, uri, durationMs) }.getOrNull()
            if (estimated != null && estimated in 60f..200f) {
                cache.put(key, estimated)
                estimated
            } else {
                null
            }
        }

    private fun estimateFromAudio(context: Context, uri: Uri, durationMs: Long): Float? {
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
                            accEnergy += (s * s).toDouble()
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

            // Half-wave rectified first difference = onset flux
            val flux = FloatArray(hopIdx)
            for (i in 1 until hopIdx) {
                val d = energyEnv[i] - energyEnv[i - 1]
                if (d > 0f) flux[i] = d
            }

            // Autocorrelate over lag range corresponding to 70..180 BPM (hop = 10ms -> lag = 6000 / bpm)
            val minLag = 33  // ~182 BPM
            val maxLag = 86  // ~70 BPM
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
                // Gentle Gaussian prior around 120 BPM reduces half/double-time errors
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
            return kotlin.math.round(bpm * 10f) / 10f
        } finally {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
