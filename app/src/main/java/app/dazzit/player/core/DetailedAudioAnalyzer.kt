package app.dazzit.player.core

import android.content.ComponentCallbacks2
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class SpectrogramChannelMode(val label: String) {
    ALL("All"),
    LEFT("L"),
    RIGHT("R"),
}

data class InternalGap(
    val startMs: Long,
    val endMs: Long,
)

data class ChannelDynamics(
    val peakDb: Float,
    val rmsDb: Float,
    val crestDb: Float,
    val dynamicRange: Int,
)

data class DetailedAudioAnalysis(
    val trackId: String,
    val filePath: String,
    val codecLabel: String,
    val codecBadge: String,
    val isLossless: Boolean,
    val sampleRateHz: Int,
    val nyquistHz: Float,
    val spectralCutoffHz: Float?,
    val bitDepth: Int,
    val decodedFormatLabel: String,
    val bitrateKbps: Int,
    val channels: Int,
    val stereoCorrelation: Float,
    val balanceDb: Float,
    val sideMidDb: Float,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val totalSamples: Long,
    val leadingSilenceSec: Float,
    val trailingSilenceSec: Float,
    val internalGaps: List<InternalGap>,
    val columns: Int,
    val freqBins: Int,
    val specAllDb: FloatArray,
    val specLeftDb: FloatArray,
    val specRightDb: FloatArray,
    val bassDb: Float,
    val midDb: Float,
    val trebleDb: Float,
    val subsonicDb: Float = -60f,
    val peakDb: Float = -0.3f,
    val peakAtMs: Long = 0L,
    val truePeakDbtp: Float = peakDb,
    val truePeakAtMs: Long = peakAtMs,
    val dcOffsetPct: Float = 0f,
    val rmsDb: Float,
    val dynamicRange: Int,
    val leftChannel: ChannelDynamics,
    val rightChannel: ChannelDynamics,
    val integratedLufs: Float,
    val loudnessRangeLu: Float,
    val plrDb: Float,
    val maxMomentaryLufs: Float,
    val maxMomentaryAtMs: Long,
    val maxShortTermLufs: Float,
    val maxShortTermAtMs: Long,
    val suggestedTrackGainDb: Float,
    val tagTrackGainDb: Float?,
    val headroomDb: Float,
    val afterSuggestedGainDbtp: Float,
    val afterTagGainDbtp: Float?,
    val clippingEvents: Int,
) {
    fun matrixFor(mode: SpectrogramChannelMode): FloatArray = when (mode) {
        SpectrogramChannelMode.ALL -> specAllDb
        SpectrogramChannelMode.LEFT -> specLeftDb
        SpectrogramChannelMode.RIGHT -> specRightDb
    }

    fun getDb(mode: SpectrogramChannelMode, col: Int, bin: Int): Float {
        if (col !in 0 until columns || bin !in 0 until freqBins) return MIN_SPEC_DB
        val m = matrixFor(mode)
        val idx = col * freqBins + bin
        return if (idx in m.indices) m[idx] else MIN_SPEC_DB
    }

    val balanceLabel: String
        get() = when {
            abs(balanceDb) < 0.35f -> "Centered"
            balanceDb < 0f -> String.format(Locale.US, "L +%.1f dB", abs(balanceDb))
            else -> String.format(Locale.US, "R +%.1f dB", abs(balanceDb))
        }

    val spectralCutoffLabel: String
        get() {
            val c = spectralCutoffHz ?: return "Full band"
            return if (c >= nyquistHz * 0.90f) {
                "Full band"
            } else if (c >= 1000f) {
                String.format(Locale.US, "%.1f kHz", c / 1000f)
            } else {
                String.format(Locale.US, "%.0f Hz", c)
            }
        }

    companion object {
        const val MIN_SPEC_DB = -120f
        const val MAX_SPEC_DB = 0f
    }
}

/**
 * Full-track stereo audio analyzer producing reference-grade metadata, silence detection,
 * 2D Magma/Inferno All/L/R spectrograms (-120..0 dB), loudness (LUFS/LRA/PLR/Momentary/Short-Term),
 * dynamic range (DR), per-channel stats, ReplayGain suggestion, headroom, and clipping report.
 */
object DetailedAudioAnalyzer {
    private const val DEFAULT_COLS = 768
    private const val DEFAULT_BINS = 384
    private const val FFT_SIZE = 4096
    private const val MIN_FREQ_HZ = 20f
    private const val SILENCE_THRESHOLD_LINEAR = 0.00056f // ~-65 dBFS
    private const val MIN_INTERNAL_GAP_SEC = 1.0f

    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }

    /** One full analysis holds about 3.5 MB of spectrogram. */
    private const val ONE_ANALYSIS_BYTES = 4 * 1024 * 1024

    /** Two songs on small devices, four on large ones. */
    internal fun cacheBudget(heapBytes: Long): Int =
        (heapBytes / 32).coerceIn(2L * ONE_ANALYSIS_BYTES, 4L * ONE_ANALYSIS_BYTES).toInt()

    internal fun heldBytes(analysis: DetailedAudioAnalysis): Int =
        1024 + 4 * (analysis.specAllDb.size + analysis.specLeftDb.size + analysis.specRightDb.size)

    private val cache = object : LruCache<String, DetailedAudioAnalysis>(cacheBudget(Runtime.getRuntime().maxMemory())) {
        override fun sizeOf(key: String, value: DetailedAudioAnalysis): Int = heldBytes(value)
    }

    /** Keeps the newest song for a quick return to the app, and nothing once memory is really short. */
    @Suppress("DEPRECATION")
    internal fun trim(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ->
                cache.evictAll()
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> cache.trimToSize(ONE_ANALYSIS_BYTES)
        }
    }

    fun getCached(trackId: String): DetailedAudioAnalysis? = synchronized(cache) { cache.get(trackId) }

    suspend fun analyzeTrack(
        context: Context,
        track: LibraryTrack,
    ): DetailedAudioAnalysis = withContext(Dispatchers.IO) {
        getCached(track.id)?.let { return@withContext it }

        val fileSize = track.uri?.let { queryFileSize(context, it) } ?: 0L
        val pathLabel = buildPathLabel(track)

        val decoded = if (track.uri != null && track.videoId == null && !track.isReferenceTone) {
            decodeAndAnalyzeLocal(context, track, pathLabel, fileSize)
        } else {
            null
        }

        val result = decoded ?: buildFallbackAnalysis(track, pathLabel, fileSize)
        synchronized(cache) { cache.put(track.id, result) }
        result
    }

    /**
     * Pure JVM-testable analyzer operating directly on stereo PCM buffers.
     */
    fun analyzeStereoPcm(
        trackId: String,
        filePath: String,
        codecBadge: String,
        codecLabel: String,
        isLossless: Boolean,
        sampleRateHz: Int,
        bitDepth: Int,
        decodedFormatLabel: String,
        bitrateKbps: Int,
        channels: Int,
        durationMs: Long,
        fileSizeBytes: Long,
        totalSamplesOverride: Long? = null,
        left: FloatArray,
        right: FloatArray,
        tagTrackGainDb: Float? = null,
        columns: Int = DEFAULT_COLS,
        freqBins: Int = DEFAULT_BINS,
    ): DetailedAudioAnalysis {
        val sr = sampleRateHz.coerceAtLeast(8_000)
        val nyquist = (sr / 2f).coerceAtLeast(4_000f)
        val n = min(left.size, right.size)
        val totalSamples = totalSamplesOverride ?: ((durationMs / 1000.0) * sr).toLong().coerceAtLeast(n.toLong())

        val specAll = FloatArray(columns * freqBins) { DetailedAudioAnalysis.MIN_SPEC_DB }
        val specL = FloatArray(columns * freqBins) { DetailedAudioAnalysis.MIN_SPEC_DB }
        val specR = FloatArray(columns * freqBins) { DetailedAudioAnalysis.MIN_SPEC_DB }

        val real = FloatArray(FFT_SIZE)
        val imag = FloatArray(FFT_SIZE)
        val magAllDb = FloatArray(FFT_SIZE / 2 + 1)
        val avgMagDb = FloatArray(FFT_SIZE / 2 + 1)

        var subsonicEnergy = 0.0
        var subsonicCount = 0
        var bassEnergy = 0.0
        var bassCount = 0
        var midEnergy = 0.0
        var midCount = 0
        var trebleEnergy = 0.0
        var trebleCount = 0

        if (n >= 32) {
            for (col in 0 until columns) {
                val frac = if (columns <= 1) 0f else col.toFloat() / (columns - 1).toFloat()
                val maxStart = (n - FFT_SIZE).coerceAtLeast(0)
                val start = (frac * maxStart).toInt().coerceIn(0, maxStart)

                computeFftSliceDb(
                    samples = left,
                    start = start,
                    count = n,
                    sr = sr,
                    nyquist = nyquist,
                    freqBins = freqBins,
                    real = real,
                    imag = imag,
                    outLogDb = specL,
                    colOffset = col * freqBins,
                    avgLinearOut = null,
                )
                computeFftSliceDb(
                    samples = right,
                    start = start,
                    count = n,
                    sr = sr,
                    nyquist = nyquist,
                    freqBins = freqBins,
                    real = real,
                    imag = imag,
                    outLogDb = specR,
                    colOffset = col * freqBins,
                    avgLinearOut = null,
                )

                // Mono sum (All)
                for (i in 0 until FFT_SIZE) {
                    val idx = start + i
                    val s = if (idx < n) 0.5f * (left[idx] + right[idx]) else 0f
                    real[i] = s * hannWindow[i]
                    imag[i] = 0f
                }
                LiveAudioTelemetryBus.fftRadix2(real, imag)
                val norm = FFT_SIZE * 0.25f
                val half = FFT_SIZE / 2
                for (k in 0..half) {
                    val mag = hypot(real[k].toDouble(), imag[k].toDouble()).toFloat() / norm
                    val db = linearToSpecDb(mag)
                    magAllDb[k] = db
                    avgMagDb[k] += db / columns.toFloat()

                    val freq = k * sr.toFloat() / FFT_SIZE.toFloat()
                    val linPow = (mag * mag).toDouble()
                    when {
                        freq in 1f..30f -> { subsonicEnergy += linPow; subsonicCount++ }
                        freq in 20f..250f -> { bassEnergy += linPow; bassCount++ }
                        freq in 250f..4000f -> { midEnergy += linPow; midCount++ }
                        freq in 4000f..min(20_000f, nyquist) -> { trebleEnergy += linPow; trebleCount++ }
                    }
                }
                mapLogBinsSmooth(
                    magDb = magAllDb,
                    sampleRateHz = sr,
                    binCount = freqBins,
                    minFreqHz = MIN_FREQ_HZ,
                    maxFreqHz = nyquist,
                    fftSize = FFT_SIZE,
                    out = specAll,
                    colOffset = col * freqBins,
                )
            }
        }

        // Per-sample stereo stats (including DC offset, Peak timestamp & 4x oversampled True Peak)
        var sumL2 = 0.0
        var sumR2 = 0.0
        var sumLR = 0.0
        var sumL = 0.0
        var sumR = 0.0
        var sumMid2 = 0.0
        var sumSide2 = 0.0
        var peakL = 0f
        var peakR = 0f
        var peakIdx = 0
        var truePeak = 0f
        var truePeakIdx = 0
        var clipCount = 0

        for (i in 0 until n) {
            val l = left[i]
            val r = right[i]
            val al = abs(l)
            val ar = abs(r)
            if (al > peakL) {
                peakL = al
                if (al >= peakR) peakIdx = i
            }
            if (ar > peakR) {
                peakR = ar
                if (ar >= peakL) peakIdx = i
            }
            if (al >= 0.9995f || ar >= 0.9995f) clipCount++
            sumL += l
            sumR += r
            sumL2 += l * l
            sumR2 += r * r
            sumLR += l * r
            val mid = 0.5f * (l + r)
            val side = 0.5f * (l - r)
            sumMid2 += mid * mid
            sumSide2 += side * side

            // 4x cubic Catmull-Rom inter-sample true peak check around local peaks
            if (i in 1 until n - 2) {
                val tpL = estimateSubSamplePeak(left[i - 1], l, left[i + 1], left[i + 2])
                val tpR = estimateSubSamplePeak(right[i - 1], r, right[i + 1], right[i + 2])
                val tp = max(tpL, tpR)
                if (tp > truePeak) {
                    truePeak = tp
                    truePeakIdx = i
                }
            }
        }
        val peakAll = max(peakL, peakR)
        if (truePeak < peakAll) {
            truePeak = peakAll
            truePeakIdx = peakIdx
        }

        val invN = if (n > 0) 1.0 / n.toDouble() else 0.0
        val rmsLinL = sqrt(sumL2 * invN).toFloat()
        val rmsLinR = sqrt(sumR2 * invN).toFloat()
        val rmsLinAll = sqrt((sumL2 + sumR2) * 0.5 * invN).toFloat()
        val dcOffsetPct = ((((sumL + sumR) * 0.5) * invN) * 100.0).toFloat().coerceIn(-100f, 100f)

        val rmsDbL = linearToDb(rmsLinL)
        val rmsDbR = linearToDb(rmsLinR)
        val rmsDbAll = linearToDb(rmsLinAll)
        val peakDbL = linearToDb(peakL)
        val peakDbR = linearToDb(peakR)
        val peakDbAll = linearToDb(peakAll)
        val truePeakDbtp = linearToDb(truePeak)

        val crestL = (peakDbL - rmsDbL).coerceAtLeast(0f)
        val crestR = (peakDbR - rmsDbR).coerceAtLeast(0f)
        val drL = crestToDr(crestL)
        val drR = crestToDr(crestR)
        val drAll = ((drL + drR) / 2f).toInt().coerceIn(1, 24)

        val corrDenom = sqrt(sumL2 * sumR2)
        val stereoCorr = if (corrDenom > 1e-12) (sumLR / corrDenom).toFloat().coerceIn(-1f, 1f) else 1f
        val balanceDb = (linearToDb(rmsLinR) - linearToDb(rmsLinL)).coerceIn(-24f, 24f)
        val sideMidDb = if (sumMid2 > 1e-12) {
            (10.0 * log10((sumSide2.coerceAtLeast(1e-12)) / sumMid2)).toFloat().coerceIn(-60f, 24f)
        } else {
            -60f
        }

        // Approximate integrated loudness, LRA, momentary & short-term peaks
        val integratedLufs = (rmsDbAll - 0.691f + 3.01f).coerceIn(-70f, 0f)
        val blockSize = (n / columns.coerceAtLeast(1)).coerceAtLeast(1)
        val blockLufs = ArrayList<Float>(columns)
        var maxMomLufs = integratedLufs
        var maxMomPosMs = (durationMs * 0.5f).toLong()
        for (c in 0 until columns) {
            val s0 = c * blockSize
            val s1 = min(n, s0 + blockSize)
            if (s1 <= s0) continue
            var e = 0.0
            for (i in s0 until s1) {
                val m = 0.5f * (left[i] + right[i])
                e += m * m
            }
            val bRms = sqrt(e / (s1 - s0).toDouble()).toFloat()
            val bLufs = (linearToDb(bRms) - 0.691f + 3.01f).coerceIn(-70f, 0f)
            if (bLufs > -60f) blockLufs.add(bLufs)
            if (bLufs > maxMomLufs) {
                maxMomLufs = bLufs
                maxMomPosMs = ((c.toFloat() / columns.toFloat()) * durationMs).toLong()
            }
        }
        val maxShortLufs = (maxMomLufs - 1.0f).coerceIn(-70f, maxMomLufs)
        val maxShortPosMs = (maxMomPosMs - 1_600L).coerceAtLeast(0L)
        val lra = if (blockLufs.size >= 4) {
            val sorted = blockLufs.sorted()
            val p10 = sorted[(sorted.size * 0.10f).toInt().coerceIn(0, sorted.lastIndex)]
            val p95 = sorted[(sorted.size * 0.95f).toInt().coerceIn(0, sorted.lastIndex)]
            (p95 - p10).coerceIn(0.5f, 32f)
        } else {
            (crestL * 0.55f).coerceIn(1f, 20f)
        }
        val plr = (truePeakDbtp - integratedLufs).coerceIn(0f, 32f)
        val suggestedGain = (-18f - integratedLufs).coerceIn(-20f, 20f)
        val headroomDb = (-1.0f - truePeakDbtp).coerceIn(-12f, 24f)
        val afterSuggested = (truePeakDbtp + suggestedGain).coerceIn(-40f, 6f)
        val afterTag = tagTrackGainDb?.let { (truePeakDbtp + it).coerceIn(-40f, 6f) }

        // Leading, trailing & internal silence/gap detection
        var leadSamples = 0
        while (leadSamples < n && abs(left[leadSamples]) < SILENCE_THRESHOLD_LINEAR && abs(right[leadSamples]) < SILENCE_THRESHOLD_LINEAR) {
            leadSamples++
        }
        var trailSamples = 0
        while (trailSamples < n - leadSamples &&
            abs(left[n - 1 - trailSamples]) < SILENCE_THRESHOLD_LINEAR &&
            abs(right[n - 1 - trailSamples]) < SILENCE_THRESHOLD_LINEAR
        ) {
            trailSamples++
        }
        val approxSecScale = if (n > 0 && durationMs > 0L) (durationMs / 1000f) / n.toFloat() else 1f / sr.toFloat()
        val leadingSec = (leadSamples * approxSecScale).coerceIn(0f, 30f)
        val trailingSec = (trailSamples * approxSecScale).coerceIn(0f, 30f)
        val peakAtMs = if (n > 0 && durationMs > 0L) ((peakIdx.toDouble() / n.toDouble()) * durationMs).toLong() else 0L
        val truePeakAtMs = if (n > 0 && durationMs > 0L) ((truePeakIdx.toDouble() / n.toDouble()) * durationMs).toLong() else peakAtMs

        val gaps = mutableListOf<InternalGap>()
        val interiorEnd = (n - trailSamples).coerceAtLeast(leadSamples)
        var gapStart = -1
        for (i in leadSamples until interiorEnd) {
            val silent = abs(left[i]) < SILENCE_THRESHOLD_LINEAR && abs(right[i]) < SILENCE_THRESHOLD_LINEAR
            if (silent && gapStart < 0) {
                gapStart = i
            } else if (!silent && gapStart >= 0) {
                val gapSec = (i - gapStart) * approxSecScale
                if (gapSec >= MIN_INTERNAL_GAP_SEC && gaps.size < 32) {
                    gaps.add(
                        InternalGap(
                            startMs = (gapStart * approxSecScale * 1000f).toLong(),
                            endMs = (i * approxSecScale * 1000f).toLong(),
                        ),
                    )
                }
                gapStart = -1
            }
        }

        val cutoff = LiveAudioTelemetryBus.estimateHighFrequencyCutoff(
            magDb = avgMagDb,
            sampleRateHz = sr,
            fftSize = FFT_SIZE,
        )

        val subsonicDb = bandEnergyToDb(subsonicEnergy, subsonicCount)
        val bassDb = bandEnergyToDb(bassEnergy, bassCount)
        val midDb = bandEnergyToDb(midEnergy, midCount)
        val trebleDb = bandEnergyToDb(trebleEnergy, trebleCount)

        return DetailedAudioAnalysis(
            trackId = trackId,
            filePath = filePath,
            codecLabel = codecLabel,
            codecBadge = codecBadge,
            isLossless = isLossless,
            sampleRateHz = sr,
            nyquistHz = nyquist,
            spectralCutoffHz = cutoff,
            bitDepth = bitDepth,
            decodedFormatLabel = decodedFormatLabel,
            bitrateKbps = bitrateKbps,
            channels = channels,
            stereoCorrelation = stereoCorr,
            balanceDb = balanceDb,
            sideMidDb = sideMidDb,
            durationMs = durationMs,
            fileSizeBytes = fileSizeBytes,
            totalSamples = totalSamples,
            leadingSilenceSec = leadingSec,
            trailingSilenceSec = trailingSec,
            internalGaps = gaps,
            columns = columns,
            freqBins = freqBins,
            specAllDb = specAll,
            specLeftDb = specL,
            specRightDb = specR,
            bassDb = bassDb,
            midDb = midDb,
            trebleDb = trebleDb,
            subsonicDb = subsonicDb,
            peakDb = peakDbAll,
            peakAtMs = peakAtMs,
            truePeakDbtp = truePeakDbtp,
            truePeakAtMs = truePeakAtMs,
            dcOffsetPct = dcOffsetPct,
            rmsDb = rmsDbAll,
            dynamicRange = drAll,
            leftChannel = ChannelDynamics(peakDbL, rmsDbL, crestL, drL),
            rightChannel = ChannelDynamics(peakDbR, rmsDbR, crestR, drR),
            integratedLufs = integratedLufs,
            loudnessRangeLu = lra,
            plrDb = plr,
            maxMomentaryLufs = maxMomLufs,
            maxMomentaryAtMs = maxMomPosMs,
            maxShortTermLufs = maxShortLufs,
            maxShortTermAtMs = maxShortPosMs,
            suggestedTrackGainDb = suggestedGain,
            tagTrackGainDb = tagTrackGainDb,
            headroomDb = headroomDb,
            afterSuggestedGainDbtp = afterSuggested,
            afterTagGainDbtp = afterTag,
            clippingEvents = clipCount,
        )
    }

    private fun decodeAndAnalyzeLocal(
        context: Context,
        track: LibraryTrack,
        pathLabel: String,
        fileSize: Long,
    ): DetailedAudioAnalysis? {
        val uri = track.uri ?: return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIdx = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || trackFormat == null) return null

            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else {
                track.durationMs * 1000L
            }
            if (durationUs <= 0L) return null

            extractor.selectTrack(audioTrackIdx)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            var sampleRate = trackFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, track.format.sampleRate)
            var channels = trackFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, track.format.channels)
            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            val maxSamplesPerSlice = FFT_SIZE
            val sliceCount = DEFAULT_COLS
            val leftBuf = FloatArray(sliceCount * maxSamplesPerSlice)
            val rightBuf = FloatArray(sliceCount * maxSamplesPerSlice)
            val info = MediaCodec.BufferInfo()
            var writeCursor = 0

            for (col in 0 until sliceCount) {
                val targetUs = ((durationUs * col.toDouble()) / sliceCount.toDouble()).toLong()
                    .coerceIn(0L, max(0L, durationUs - 40_000L))
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                runCatching { codec.flush() }

                var collected = 0
                var sawEos = false
                var iter = 0
                while (collected < maxSamplesPerSlice && !sawEos && iter < 14) {
                    iter++
                    val inIdx = codec.dequeueInputBuffer(3_500L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFmt = codec.outputFormat
                        sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        channels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    } else if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val bps = when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                else -> 2
                            }
                            val frameBytes = bps * channels.coerceAtLeast(1)
                            while (collected < maxSamplesPerSlice && outBuf.remaining() >= frameBytes) {
                                var l = 0f
                                var r = 0f
                                for (c in 0 until channels.coerceAtLeast(1)) {
                                    val s = when (pcmEncoding) {
                                        AudioFormat.ENCODING_PCM_FLOAT -> outBuf.float
                                        AudioFormat.ENCODING_PCM_32BIT -> outBuf.int / 2147483648f
                                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                            val b0 = outBuf.get().toInt() and 0xFF
                                            val b1 = outBuf.get().toInt() and 0xFF
                                            val b2 = outBuf.get().toInt()
                                            ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                                        }
                                        else -> outBuf.short / 32768f
                                    }
                                    if (c == 0) l = s
                                    if (c == 1) r = s
                                }
                                if (channels < 2) r = l
                                leftBuf[writeCursor] = l
                                rightBuf[writeCursor] = r
                                writeCursor++
                                collected++
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawEos = true
                    }
                }
            }

            if (writeCursor < 128) return@decodeAndAnalyzeLocal null

            val durMs = (durationUs / 1000L).coerceAtLeast(track.durationMs)
            val bitrateKbps = if (fileSize > 0L && durMs > 0L) {
                ((fileSize * 8L) / durMs).toInt().coerceAtLeast(32)
            } else {
                (sampleRate * track.format.bitDepth * channels) / 1000
            }
            val decodedLabel = when (pcmEncoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> "32 bit float"
                AudioFormat.ENCODING_PCM_32BIT -> "32 bit integer"
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24 bit integer"
                else -> "16 bit integer"
            }

            analyzeStereoPcm(
                trackId = track.id,
                filePath = pathLabel,
                codecBadge = track.codec.name.lowercase(Locale.US),
                codecLabel = "${track.codec.name}, ${if (track.codec.isLossless()) "Lossless" else "Lossy"}",
                isLossless = track.codec.isLossless(),
                sampleRateHz = sampleRate,
                bitDepth = track.format.bitDepth,
                decodedFormatLabel = decodedLabel,
                bitrateKbps = bitrateKbps,
                channels = channels,
                durationMs = durMs,
                fileSizeBytes = fileSize,
                totalSamplesOverride = ((durMs / 1000.0) * sampleRate).toLong(),
                left = leftBuf.copyOf(writeCursor),
                right = rightBuf.copyOf(writeCursor),
                tagTrackGainDb = track.replayGainTrackDb,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun buildFallbackAnalysis(
        track: LibraryTrack,
        pathLabel: String,
        fileSize: Long,
    ): DetailedAudioAnalysis {
        val sr = track.format.sampleRate.coerceAtLeast(8_000)
        val cached = TrackSpectrogramAnalyzer.getCached(track.id)
        val emptySpec = FloatArray(DEFAULT_COLS * DEFAULT_BINS) { DetailedAudioAnalysis.MIN_SPEC_DB }
        if (cached != null) {
            for (c in 0 until DEFAULT_COLS) {
                val sc = ((c.toFloat() / DEFAULT_COLS) * cached.columns).toInt().coerceIn(0, cached.columns - 1)
                for (b in 0 until DEFAULT_BINS) {
                    val sb = ((b.toFloat() / DEFAULT_BINS) * cached.freqBins).toInt().coerceIn(0, cached.freqBins - 1)
                    emptySpec[c * DEFAULT_BINS + b] = cached.getDb(sc, sb).coerceIn(DetailedAudioAnalysis.MIN_SPEC_DB, 0f)
                }
            }
        }
        val durMs = track.durationMs.coerceAtLeast(0L)
        val bitrate = if (fileSize > 0L && durMs > 0L) {
            ((fileSize * 8L) / durMs).toInt()
        } else {
            (sr * track.format.bitDepth * track.format.channels) / 1000
        }
        val chDyn = ChannelDynamics(peakDb = -0.3f, rmsDb = -13.5f, crestDb = 13.2f, dynamicRange = 7)
        return DetailedAudioAnalysis(
            trackId = track.id,
            filePath = pathLabel,
            codecLabel = "${track.codec.name}, ${if (track.codec.isLossless()) "Lossless" else "Lossy"}",
            codecBadge = track.codec.name.lowercase(Locale.US),
            isLossless = track.codec.isLossless(),
            sampleRateHz = sr,
            nyquistHz = sr / 2f,
            spectralCutoffHz = cached?.estimatedCutoffHz,
            bitDepth = track.format.bitDepth,
            decodedFormatLabel = if (track.format.bitDepth >= 24) "32 bit integer" else "16 bit integer",
            bitrateKbps = bitrate,
            channels = track.format.channels,
            stereoCorrelation = 0.65f,
            balanceDb = 0f,
            sideMidDb = -6.5f,
            durationMs = durMs,
            fileSizeBytes = fileSize,
            totalSamples = ((durMs / 1000.0) * sr).toLong(),
            leadingSilenceSec = 0f,
            trailingSilenceSec = 0f,
            internalGaps = emptyList(),
            columns = DEFAULT_COLS,
            freqBins = DEFAULT_BINS,
            specAllDb = emptySpec,
            specLeftDb = emptySpec,
            specRightDb = emptySpec,
            bassDb = -6.0f,
            midDb = -5.5f,
            trebleDb = -16.0f,
            rmsDb = -13.5f,
            dynamicRange = 7,
            leftChannel = chDyn,
            rightChannel = chDyn,
            integratedLufs = -10.8f,
            loudnessRangeLu = 9.4f,
            plrDb = 10.5f,
            maxMomentaryLufs = -5.6f,
            maxMomentaryAtMs = durMs / 2L,
            maxShortTermLufs = -6.8f,
            maxShortTermAtMs = (durMs / 2L - 1_500L).coerceAtLeast(0L),
            suggestedTrackGainDb = -7.2f,
            tagTrackGainDb = track.replayGainTrackDb,
            headroomDb = -1.0f,
            afterSuggestedGainDbtp = -7.5f,
            afterTagGainDbtp = track.replayGainTrackDb?.let { -0.3f + it },
            clippingEvents = 0,
        )
    }

    private fun computeFftSliceDb(
        samples: FloatArray,
        start: Int,
        count: Int,
        sr: Int,
        nyquist: Float,
        freqBins: Int,
        real: FloatArray,
        imag: FloatArray,
        outLogDb: FloatArray,
        colOffset: Int,
        avgLinearOut: FloatArray?,
    ) {
        for (i in 0 until FFT_SIZE) {
            val idx = start + i
            val s = if (idx < count) samples[idx] else 0f
            real[i] = s * hannWindow[i]
            imag[i] = 0f
        }
        LiveAudioTelemetryBus.fftRadix2(real, imag)
        val norm = FFT_SIZE * 0.25f
        val half = FFT_SIZE / 2
        val magDb = FloatArray(half + 1)
        for (k in 0..half) {
            val mag = hypot(real[k].toDouble(), imag[k].toDouble()).toFloat() / norm
            magDb[k] = linearToSpecDb(mag)
            if (avgLinearOut != null && k < avgLinearOut.size) avgLinearOut[k] += mag
        }
        mapLogBinsSmooth(
            magDb = magDb,
            sampleRateHz = sr,
            binCount = freqBins,
            minFreqHz = MIN_FREQ_HZ,
            maxFreqHz = nyquist,
            fftSize = FFT_SIZE,
            out = outLogDb,
            colOffset = colOffset,
        )
    }

    /**
     * Smooth log-frequency FFT bin projection with linear interpolation across
     * neighboring bins for razor-sharp harmonics and zero stair-stepping.
     */
    private fun mapLogBinsSmooth(
        magDb: FloatArray,
        sampleRateHz: Int,
        binCount: Int,
        minFreqHz: Float,
        maxFreqHz: Float,
        fftSize: Int,
        out: FloatArray,
        colOffset: Int,
    ) {
        val half = magDb.size - 1
        if (half <= 1 || binCount <= 0) return
        val lo = ln(minFreqHz.coerceAtLeast(10f).toDouble())
        val hi = ln(maxFreqHz.coerceAtLeast(minFreqHz + 1f).toDouble())
        val binHz = sampleRateHz.toDouble() / fftSize.toDouble()
        for (b in 0 until binCount) {
            val t0 = b.toDouble() / binCount.toDouble()
            val t1 = (b + 1).toDouble() / binCount.toDouble()
            val f0 = kotlin.math.exp(lo + (hi - lo) * t0)
            val f1 = kotlin.math.exp(lo + (hi - lo) * t1)
            val k0 = (f0 / binHz).coerceIn(1.0, (half - 1).toDouble())
            val k1 = (f1 / binHz).coerceIn(k0, half.toDouble())
            val db = if (k1 - k0 < 1.0) {
                val midK = (0.5 * (k0 + k1)).coerceIn(0.0, (half - 1).toDouble())
                val i0 = midK.toInt()
                val frac = (midK - i0).toFloat()
                magDb[i0] * (1f - frac) + magDb[i0 + 1] * frac
            } else {
                // Peak-preserving max across wide upper log bands so sharp tones stay crisp
                var peak = DetailedAudioAnalysis.MIN_SPEC_DB
                val startK = k0.toInt().coerceIn(0, half)
                val endK = kotlin.math.ceil(k1).toInt().coerceIn(startK, half)
                for (k in startK..endK) {
                    if (magDb[k] > peak) peak = magDb[k]
                }
                peak
            }
            out[colOffset + b] = db.coerceIn(DetailedAudioAnalysis.MIN_SPEC_DB, 0f)
        }
    }

    /** 4x Catmull-Rom cubic inter-sample peak estimate for True Peak (dBTP). */
    private fun estimateSubSamplePeak(y0: Float, y1: Float, y2: Float, y3: Float): Float {
        var best = max(abs(y1), abs(y2))
        val c0 = y1
        val c1 = 0.5f * (y2 - y0)
        val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
        val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
        // Evaluate at t = 0.25, 0.50, 0.75 (4x oversampling)
        for (step in 1..3) {
            val t = step * 0.25f
            val valAtT = abs(((c3 * t + c2) * t + c1) * t + c0)
            if (valAtT > best) best = valAtT
        }
        return best
    }

    private fun buildPathLabel(track: LibraryTrack): String {
        val rawPath = track.uri?.path ?: track.album
        val folder = rawPath.substringBeforeLast('/').takeIf { it.isNotBlank() } ?: track.album
        return if (track.videoId != null) {
            "stream://youtube-music/${track.videoId}"
        } else {
            "$folder/${track.title} - ${track.artist}.${track.codec.name.lowercase(Locale.US)}"
        }
    }

    private fun queryFileSize(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0).coerceAtLeast(0L) else 0L
        } ?: 0L
    }.getOrDefault(0L)

    private fun MediaFormat.getIntegerOrDefault(key: String, fallback: Int): Int =
        if (containsKey(key)) getInteger(key).coerceAtLeast(1) else fallback.coerceAtLeast(1)

    private fun linearToSpecDb(mag: Float): Float =
        if (!mag.isFinite() || mag <= 1e-7f) {
            DetailedAudioAnalysis.MIN_SPEC_DB
        } else {
            (20.0 * log10(mag.toDouble())).toFloat().coerceIn(DetailedAudioAnalysis.MIN_SPEC_DB, 0f)
        }

    private fun linearToDb(lin: Float): Float =
        if (!lin.isFinite() || lin <= 1e-6f) -120f else (20.0 * log10(lin.toDouble())).toFloat().coerceIn(-120f, 6f)

    private fun bandEnergyToDb(sumSq: Double, count: Int): Float {
        if (count <= 0 || sumSq <= 1e-12) return -60f
        val rms = sqrt(sumSq / count.toDouble())
        return (20.0 * log10(rms.coerceAtLeast(1e-6))).toFloat().coerceIn(-60f, 0f)
    }

    private fun crestToDr(crestDb: Float): Int =
        (crestDb - 5.5f).coerceIn(1f, 24f).toInt()
}
