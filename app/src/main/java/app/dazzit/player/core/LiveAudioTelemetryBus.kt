package app.dazzit.player.core

import android.media.AudioFormat as AndroidFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Immutable real-time snapshot produced by [LiveAudioTelemetryBus] for the Audio Pipeline
 * Stereo Level Meter and Logarithmic FFT Frequency Spectrum Analyzer.
 */
data class LiveAudioTelemetrySnapshot(
    val isActive: Boolean = false,
    val sampleRateHz: Int = 48_000,
    val leftPeakDb: Float = MIN_DB,
    val rightPeakDb: Float = MIN_DB,
    val leftRmsDb: Float = MIN_DB,
    val rightRmsDb: Float = MIN_DB,
    val leftClipped: Boolean = false,
    val rightClipped: Boolean = false,
    val spectrumBinsDb: List<Float> = List(SPECTRUM_BIN_COUNT) { MIN_SPECTRUM_DB },
    val minFreqHz: Float = MIN_FREQ_HZ,
    val maxFreqHz: Float = 24_000f,
    val estimatedCutoffHz: Float? = null,
) {
    companion object {
        const val MIN_DB = -60f
        const val MIN_SPECTRUM_DB = -72f
        const val MIN_FREQ_HZ = 20f
        const val SPECTRUM_BIN_COUNT = 48
    }
}

/**
 * Zero-permission, read-only, lock-free PCM telemetry tap fed directly by Dazz It!'s own
 * internal playback engines ([app.dazzit.player.hardware.LocalAudioEngine] and
 * [app.dazzit.player.hardware.PcmReceiverOutput]).
 *
 * Design guarantees:
 * - Never requests `RECORD_AUDIO` or performs system audio capture.
 * - Never mutates PCM samples or affects Bit-Perfect USB / Tier A output.
 * - Audio-thread pushes perform zero heap allocations.
 * - FFT computation runs ONLY when [computeSnapshot] is polled by an open visualizer UI.
 */
object LiveAudioTelemetryBus {

    internal const val FFT_SIZE = 2048
    /** Long enough for a hi-res song to be measured over the same stretch of time as a CD-rate one. */
    private const val RING_SIZE = FFT_SIZE * 4
    private const val RING_MASK = RING_SIZE - 1
    private const val CLIP_THRESHOLD = 0.998f
    private const val STALE_TIMEOUT_MS = 450L
    private const val READER_TIMEOUT_NANOS = 3_000_000_000L

    private val leftRing = FloatArray(RING_SIZE)
    private val rightRing = FloatArray(RING_SIZE)
    // Only readers take fftLock. Different analyzer widths share one FFT of the PCM block.
    private class Spectrum(val count: Int, val rate: Int, val topHz: Float) {
        /** An audible-range view joins neighbouring hi-res samples, which keeps the bass bars separate. */
        val step = if (topHz <= 24_000f) (rate / 48_000).coerceIn(1, RING_SIZE / FFT_SIZE) else 1
        val high = min(rate / 2f, topHz)
        val edges = BinEdges(rate / step, count, LiveAudioTelemetrySnapshot.MIN_FREQ_HZ, high, FFT_SIZE, FFT_SIZE / 2)
        val bins = FloatArray(count)
        val view = bins.asList()
        var atMs = 0L
        var end = 0
        var frame: LiveAudioTelemetrySnapshot? = null
        var retained: LiveAudioTelemetrySnapshot? = null
    }
    private val spectra = ArrayList<Spectrum>(4)
    private var spectrumEnd = 0
    private var spectrumRate = 0
    private var spectrumStep = 1
    private var spectrumAtMs = 0L
    private var cutoff: Float? = null
    private val writeIndex = AtomicInteger(0)
    // A new stream may start with less than a full FFT window. Zero-pad on the
    // reader side and invalidate all cached widths, even during throttling.
    @Volatile private var windowFrames = 0
    @Volatile private var streamGeneration = 0L
    private var sampledGeneration = 0L

    private val sampleRateHzRef = AtomicInteger(48_000)
    private val lastPushEpochMs = AtomicLong(0L)
    private val activeFlag = AtomicBoolean(false)

    /** When a meter or visualizer last asked. With nobody looking, playback skips all measuring. */
    @Volatile private var lastReadNanos = System.nanoTime() - READER_TIMEOUT_NANOS

    internal fun hasReaders() = watched()

    // Poll thread only. The engine supplies a copy of new frames in its opened format.
    internal fun pushNativePcm(bytes: ByteArray, rate: Int, channels: Int) {
        if (bytes.isEmpty() || channels !in 1..2 || bytes.size % (4 * channels) != 0) return
        pushPcmByteBuffer(
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN), 0, bytes.size,
            AndroidFormat.ENCODING_PCM_FLOAT, rate, channels,
        )
    }

    private fun watched() = AppPowerPolicy.isUiActivelyVisible() && System.nanoTime() - lastReadNanos < READER_TIMEOUT_NANOS

    private val leftPeakBits = AtomicInteger(0f.toRawBits())
    private val rightPeakBits = AtomicInteger(0f.toRawBits())
    private val leftRmsBits = AtomicInteger(0f.toRawBits())
    private val rightRmsBits = AtomicInteger(0f.toRawBits())

    private val leftClippedLatch = AtomicBoolean(false)
    private val rightClippedLatch = AtomicBoolean(false)

    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }

    // Reusable UI-thread / caller-synchronized FFT scratch buffers (never touched on audio thread)
    private val fftLock = Any()
    private val fftReal = FloatArray(FFT_SIZE)
    private val fftImag = FloatArray(FFT_SIZE)
    private val magDbBuf = FloatArray(FFT_SIZE / 2 + 1)

    /**
     * Read-only tap for interleaved normalized float PCM samples (`-1.0f..+1.0f`).
     * Performs zero heap allocations.
     */
    fun pushInterleavedFloat(
        samples: FloatArray,
        sampleCount: Int = samples.size,
        sampleRateHz: Int,
        channels: Int,
    ) {
        if (!watched()) return
        val ch = channels.coerceAtLeast(1)
        val total = min(sampleCount, samples.size)
        val frames = total / ch
        if (frames <= 0) return

        var peakL = 0f
        var peakR = 0f
        var sumSqL = 0.0
        var sumSqR = 0.0
        var idx = writeIndex.get()

        var frame = 0
        while (frame < frames) {
            val base = frame * ch
            val l = samples[base]
            val r = if (ch >= 2) samples[base + 1] else l
            val absL = abs(l)
            val absR = abs(r)
            if (absL > peakL) peakL = absL
            if (absR > peakR) peakR = absR
            sumSqL += (l * l).toDouble()
            sumSqR += (r * r).toDouble()

            val pos = idx and RING_MASK
            leftRing[pos] = l
            rightRing[pos] = r
            idx++
            frame++
        }

        publishMeters(
            newWriteIndex = idx,
            sampleRateHz = sampleRateHz,
            peakL = peakL,
            peakR = peakR,
            rmsL = sqrt(sumSqL / frames).toFloat(),
            rmsR = sqrt(sumSqR / frames).toFloat(),
        )
    }

    /**
     * Read-only tap for decoded [ByteBuffer] PCM (Direct USB & Tier A paths).
     * Never alters [buffer]'s position, limit, or contents. Zero heap allocations.
     */
    fun pushPcmByteBuffer(
        buffer: ByteBuffer,
        offset: Int,
        byteCount: Int,
        pcmEncoding: Int,
        sampleRateHz: Int,
        channels: Int,
    ) {
        if (!watched()) return
        val ch = channels.coerceAtLeast(1)
        val bytesPerSample = when (pcmEncoding) {
            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AndroidFormat.ENCODING_PCM_32BIT, AndroidFormat.ENCODING_PCM_FLOAT -> 4
            else -> 2
        }
        val frameStride = bytesPerSample * ch
        if (frameStride <= 0 || byteCount < frameStride) return
        val maxEnd = min(offset + byteCount, buffer.capacity())
        val frames = (maxEnd - offset) / frameStride
        if (frames <= 0) return

        var peakL = 0f
        var peakR = 0f
        var sumSqL = 0.0
        var sumSqR = 0.0
        var idx = writeIndex.get()

        var frame = 0
        while (frame < frames) {
            val base = offset + frame * frameStride
            val l = readNormalizedSample(buffer, base, pcmEncoding)
            val r = if (ch >= 2) {
                readNormalizedSample(buffer, base + bytesPerSample, pcmEncoding)
            } else {
                l
            }
            val absL = abs(l)
            val absR = abs(r)
            if (absL > peakL) peakL = absL
            if (absR > peakR) peakR = absR
            sumSqL += (l * l).toDouble()
            sumSqR += (r * r).toDouble()

            val pos = idx and RING_MASK
            leftRing[pos] = l
            rightRing[pos] = r
            idx++
            frame++
        }

        publishMeters(
            newWriteIndex = idx,
            sampleRateHz = sampleRateHz,
            peakL = peakL,
            peakR = peakR,
            rmsL = sqrt(sumSqL / frames).toFloat(),
            rmsR = sqrt(sumSqR / frames).toFloat(),
        )
    }

    /**
     * Read-only tap for MSB-justified 32-bit signed PCM arrays (BPA1 receiver streams).
     * Zero heap allocations.
     */
    fun pushMsbI32(
        samples: IntArray,
        sampleCount: Int = samples.size,
        sampleRateHz: Int,
        channels: Int,
    ) {
        if (!watched()) return
        val ch = channels.coerceAtLeast(1)
        val total = min(sampleCount, samples.size)
        val frames = total / ch
        if (frames <= 0) return

        var peakL = 0f
        var peakR = 0f
        var sumSqL = 0.0
        var sumSqR = 0.0
        var idx = writeIndex.get()
        val invScale = 1f / 2147483648f

        var frame = 0
        while (frame < frames) {
            val base = frame * ch
            val l = samples[base] * invScale
            val r = if (ch >= 2) samples[base + 1] * invScale else l
            val absL = abs(l)
            val absR = abs(r)
            if (absL > peakL) peakL = absL
            if (absR > peakR) peakR = absR
            sumSqL += (l * l).toDouble()
            sumSqR += (r * r).toDouble()

            val pos = idx and RING_MASK
            leftRing[pos] = l
            rightRing[pos] = r
            idx++
            frame++
        }

        publishMeters(
            newWriteIndex = idx,
            sampleRateHz = sampleRateHz,
            peakL = peakL,
            peakR = peakR,
            rmsL = sqrt(sumSqL / frames).toFloat(),
            rmsR = sqrt(sumSqR / frames).toFloat(),
        )
    }

    /**
     * Marks playback idle so meters and spectrum decay smoothly to silence.
     */
    fun markIdle() {
        activeFlag.set(false)
        leftPeakBits.set(0f.toRawBits())
        rightPeakBits.set(0f.toRawBits())
        leftRmsBits.set(0f.toRawBits())
        rightRmsBits.set(0f.toRawBits())
    }

    /**
     * Resets the latched L/R clipping indicators (triggered by tapping the CLIP indicator).
     */
    fun resetClips() {
        leftClippedLatch.set(false)
        rightClippedLatch.set(false)
    }

    /**
     * Full reset for deterministic unit testing.
     */
    fun resetAll() {
        AppPowerPolicy.update { it.copy(appVisible = true, screenInteractive = true) }
        lastReadNanos = System.nanoTime()
        markIdle()
        resetClips()
        leftRing.fill(0f)
        rightRing.fill(0f)
        synchronized(fftLock) { spectra.clear(); spectrumRate = 0 }
        writeIndex.set(0)
        sampleRateHzRef.set(48_000)
        lastPushEpochMs.set(0L)
    }

    /**
     * Zero-allocation stereo RMS level (0..1) for lightweight 60/120fps visualizers
     * that do not require a full FFT pass.
     */
    fun currentRmsLevel(nowEpochMs: Long = System.currentTimeMillis()): Float {
        if (!AppPowerPolicy.isUiActivelyVisible()) return 0f
        lastReadNanos = System.nanoTime()
        if (!activeFlag.get()) return 0f
        if (nowEpochMs - lastPushEpochMs.get() > STALE_TIMEOUT_MS) return 0f
        val l = Float.fromBits(leftRmsBits.get())
        val r = Float.fromBits(rightRmsBits.get())
        return ((l + r) * 0.5f).coerceIn(0f, 1f)
    }

    /**
     * Computes the current Stereo dBFS Peak/RMS levels, clip latches, 48-bin logarithmic
     * frequency spectrum (20 Hz .. Nyquist), and estimated high-frequency cutoff.
     */
    fun computeSnapshot(
        binCount: Int = LiveAudioTelemetrySnapshot.SPECTRUM_BIN_COUNT,
        nowEpochMs: Long = System.currentTimeMillis(),
        minIntervalMs: Long = AppPowerPolicy.visualizerMinIntervalMs(false),
        topHz: Float = Float.MAX_VALUE,
    ): LiveAudioTelemetrySnapshot = synchronized(fftLock) {
        val cache = sample(binCount, nowEpochMs, minIntervalMs, topHz)
        // Retained snapshots (e.g. reduced motion) must survive later frames.
        cache.retained ?: checkNotNull(cache.frame).copy(spectrumBinsDb = cache.bins.copyOf().asList())
            .also { cache.retained = it }
    }

    internal class Display(count: Int, val topHz: Float = Float.MAX_VALUE) {
        val bins = FloatArray(count)
        val view = bins.asList()
    }

    /** Hot visualizers own the display buffer. No shared mutable bins escape the lock. */
    internal fun readFrame(display: Display): LiveAudioTelemetrySnapshot =
        synchronized(fftLock) {
            val cache = sample(display.bins.size, System.currentTimeMillis(), AppPowerPolicy.visualizerMinIntervalMs(false), display.topHz)
            cache.bins.copyInto(display.bins)
            checkNotNull(cache.frame).copy(spectrumBinsDb = display.view)
        }

    private fun cachedSpectrum(count: Int, rate: Int, topHz: Float): Spectrum? {
        for (i in spectra.indices) {
            val item = spectra[i]
            if (item.count == count && item.rate == rate && item.topHz == topHz) return item
        }
        return null
    }

    private fun sample(binCount: Int, now: Long, interval: Long, topHz: Float): Spectrum {
        val visible = AppPowerPolicy.isUiActivelyVisible()
        if (visible) lastReadNanos = System.nanoTime()
        val sr = sampleRateHzRef.get().coerceAtLeast(8_000)
        val generation = streamGeneration
        if (sampledGeneration != generation) {
            for (i in spectra.indices) {
                spectra[i].frame = null
                spectra[i].retained = null
            }
            spectrumRate = 0
            sampledGeneration = generation
        }
        val cache = cachedSpectrum(binCount, sr, topHz) ?: Spectrum(binCount, sr, topHz).also {
            if (spectra.size == 8) spectra.removeAt(0)
            spectra.add(it)
        }
        val active = visible && activeFlag.get() && now - lastPushEpochMs.get() <= STALE_TIMEOUT_MS
        val end = writeIndex.get()
        val previous = cache.frame
        val leftClip = leftClippedLatch.get()
        val rightClip = rightClippedLatch.get()
        if (previous != null && previous.isActive == active &&
            (!active || end == cache.end || now - cache.atMs in 0L until interval)
        ) {
            if (previous.leftClipped != leftClip || previous.rightClipped != rightClip) {
                cache.frame = previous.copy(leftClipped = leftClip, rightClipped = rightClip)
                cache.retained = null
            }
            return cache
        }
        if (active) {
            if (sr != spectrumRate || cache.step != spectrumStep || (end != spectrumEnd && now - spectrumAtMs !in 0L until interval)) {
                transform(end, sr, cache.step)
                spectrumAtMs = now
            }
            fillLogBins(magDbBuf, cache.edges, cache.bins)
            cache.end = spectrumEnd
            cache.atMs = spectrumAtMs
        } else {
            cache.bins.fill(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB)
        }
        fun db(bits: AtomicInteger) = if (active) linearToDb(Float.fromBits(bits.get())) else LiveAudioTelemetrySnapshot.MIN_DB
        cache.retained = null
        cache.frame = LiveAudioTelemetrySnapshot(
            isActive = active, sampleRateHz = sr,
            leftPeakDb = db(leftPeakBits), rightPeakDb = db(rightPeakBits),
            leftRmsDb = db(leftRmsBits), rightRmsDb = db(rightRmsBits),
            leftClipped = leftClip, rightClipped = rightClip,
            spectrumBinsDb = cache.view, maxFreqHz = cache.high,
            estimatedCutoffHz = if (active) cutoff else null,
        )
        return cache
    }

    private fun transform(end: Int, rate: Int, step: Int) {
        val padding = FFT_SIZE - minOf(FFT_SIZE, windowFrames / step)
        fftReal.fill(0f, 0, padding)
        fftImag.fill(0f, 0, padding)
        for (i in padding until FFT_SIZE) {
            val start = end - (FFT_SIZE - i) * step
            var sum = 0f
            for (j in 0 until step) {
                val pos = (start + j) and RING_MASK
                sum += leftRing[pos] + rightRing[pos]
            }
            fftReal[i] = 0.5f * sum / step * hannWindow[i]
            fftImag[i] = 0f
        }
        fftRadix2(fftReal, fftImag)
        val norm = FFT_SIZE * 0.25f
        for (k in magDbBuf.indices) {
            val mag = hypot(fftReal[k].toDouble(), fftImag[k].toDouble()).toFloat() / norm
            magDbBuf[k] = linearToDb(mag, LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB)
        }
        cutoff = estimateHighFrequencyCutoff(magDbBuf, rate / step)
        spectrumEnd = end
        spectrumRate = rate
        spectrumStep = step
    }

    internal fun linearToDb(amplitude: Float, floorDb: Float = LiveAudioTelemetrySnapshot.MIN_DB): Float {
        if (!amplitude.isFinite() || amplitude <= 1e-7f) return floorDb
        val db = (20.0 * log10(amplitude.toDouble())).toFloat()
        return db.coerceIn(floorDb, 0f)
    }

    private fun publishMeters(
        newWriteIndex: Int,
        sampleRateHz: Int,
        peakL: Float,
        peakR: Float,
        rmsL: Float,
        rmsR: Float,
    ) {
        val now = System.currentTimeMillis()
        val restart = !activeFlag.get() || now - lastPushEpochMs.get() > STALE_TIMEOUT_MS ||
            (sampleRateHz > 0 && sampleRateHz != sampleRateHzRef.get())
        val added = (newWriteIndex - writeIndex.get()).coerceIn(0, RING_SIZE)
        windowFrames = if (restart) added else minOf(RING_SIZE, windowFrames + added)
        if (sampleRateHz > 0) sampleRateHzRef.lazySet(sampleRateHz)
        writeIndex.lazySet(newWriteIndex)
        leftPeakBits.lazySet(peakL.toRawBits())
        rightPeakBits.lazySet(peakR.toRawBits())
        leftRmsBits.lazySet(rmsL.toRawBits())
        rightRmsBits.lazySet(rmsR.toRawBits())
        if (peakL >= CLIP_THRESHOLD) leftClippedLatch.set(true)
        if (peakR >= CLIP_THRESHOLD) rightClippedLatch.set(true)
        lastPushEpochMs.lazySet(now)
        if (restart) streamGeneration++
        activeFlag.lazySet(true)
    }

    private fun readNormalizedSample(buffer: ByteBuffer, offset: Int, pcmEncoding: Int): Float {
        return when (pcmEncoding) {
            AndroidFormat.ENCODING_PCM_FLOAT -> {
                val b0 = buffer.get(offset).toInt() and 0xFF
                val b1 = buffer.get(offset + 1).toInt() and 0xFF
                val b2 = buffer.get(offset + 2).toInt() and 0xFF
                val b3 = buffer.get(offset + 3).toInt() and 0xFF
                val bits = if (buffer.order() == ByteOrder.BIG_ENDIAN) {
                    (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
                } else {
                    b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                }
                Float.fromBits(bits).coerceIn(-1.5f, 1.5f)
            }
            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                val b0 = buffer.get(offset).toInt() and 0xFF
                val b1 = buffer.get(offset + 1).toInt() and 0xFF
                val b2 = buffer.get(offset + 2).toInt()
                val s24 = (b2 shl 16) or (b1 shl 8) or b0
                s24 / 8388608f
            }
            AndroidFormat.ENCODING_PCM_32BIT -> {
                val b0 = buffer.get(offset).toInt() and 0xFF
                val b1 = buffer.get(offset + 1).toInt() and 0xFF
                val b2 = buffer.get(offset + 2).toInt() and 0xFF
                val b3 = buffer.get(offset + 3).toInt()
                val s32 = (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
                s32 / 2147483648f
            }
            else -> {
                val b0 = buffer.get(offset).toInt() and 0xFF
                val b1 = buffer.get(offset + 1).toInt()
                val s16 = (b1 shl 8) or b0
                s16 / 32768f
            }
        }
    }

    /**
     * In-place iterative Cooley-Tukey radix-2 FFT.
     */
    internal fun fftRadix2(real: FloatArray, imag: FloatArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val angleStep = -2.0 * PI / len
            val wLenRe = cos(angleStep)
            val wLenIm = sin(angleStep)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until halfLen) {
                    val uIdx = i + k
                    val vIdx = uIdx + halfLen
                    val uRe = real[uIdx].toDouble()
                    val uIm = imag[uIdx].toDouble()
                    val vRe = real[vIdx].toDouble() * wRe - imag[vIdx].toDouble() * wIm
                    val vIm = real[vIdx].toDouble() * wIm + imag[vIdx].toDouble() * wRe

                    real[uIdx] = (uRe + vRe).toFloat()
                    imag[uIdx] = (uIm + vIm).toFloat()
                    real[vIdx] = (uRe - vRe).toFloat()
                    imag[vIdx] = (uIm - vIm).toFloat()

                    val nextRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    // One immutable table per active analyzer configuration. A second reader may replace
    // the cache, but cannot change the table being used by an in-flight snapshot.
    private class BinEdges(
        val rate: Int, val count: Int, val low: Float, val high: Float, val size: Int, val half: Int,
    ) {
        val positions: FloatArray
        init {
            val start = ln(low.toDouble())
            val span = ln(max(high, low * 2f).toDouble()) - start
            val width = rate.toFloat() / size
            positions = FloatArray(count + 1) { edge ->
                val hz = kotlin.math.exp(start + span * (edge.toDouble() / count)).toFloat()
                (hz / width).coerceIn(1f, half.toFloat())
            }
        }
    }

    @Volatile private var binEdges: BinEdges? = null

    internal fun mapToLogBins(
        magDb: FloatArray,
        sampleRateHz: Int,
        binCount: Int,
        minFreqHz: Float,
        maxFreqHz: Float,
        fftSize: Int = FFT_SIZE,
    ): List<Float> {
        val half = magDb.size - 1
        if (binCount == 0) return emptyList()
        val edges = binEdges?.takeIf {
            it.rate == sampleRateHz && it.count == binCount && it.low == minFreqHz &&
                it.high == maxFreqHz && it.size == fftSize && it.half == half
        } ?: BinEdges(sampleRateHz, binCount, minFreqHz, maxFreqHz, fftSize, half).also { binEdges = it }
        val result = FloatArray(binCount)
        fillLogBins(magDb, edges, result)
        return result.asList()
    }

    private fun fillLogBins(magDb: FloatArray, edges: BinEdges, result: FloatArray) {
        val half = edges.half
        for (b in result.indices) {
            val k0 = edges.positions[b]
            val k1 = edges.positions[b + 1]
            result[b] = if (k1 - k0 < 1.15f) {
                // Smoothly interpolate across adjacent FFT bins at low frequencies so the bass
                // slope renders as a continuous studio curve instead of flat blocky staircases.
                val kMid = ((k0 + k1) * 0.5f).coerceIn(1f, half.toFloat())
                val lo = kMid.toInt().coerceIn(1, half)
                val hi = (lo + 1).coerceIn(1, half)
                val frac = (kMid - lo).coerceIn(0f, 1f)
                magDb[lo] * (1f - frac) + magDb[hi] * frac
            } else {
                val kStart = k0.toInt().coerceIn(1, half)
                val kEnd = max(kStart, kotlin.math.ceil(k1.toDouble()).toInt().coerceIn(1, half))
                var best = LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
                for (k in kStart..kEnd) {
                    if (magDb[k] > best) best = magDb[k]
                }
                best
            }
        }
    }

    internal fun estimateHighFrequencyCutoff(
        magDb: FloatArray,
        sampleRateHz: Int,
        fftSize: Int = FFT_SIZE,
    ): Float? {
        val half = magDb.size - 1
        val freqPerBin = sampleRateHz.toFloat() / fftSize.toFloat()
        if (freqPerBin <= 0f) return null

        val refStart = (300f / freqPerBin).toInt().coerceIn(1, half)
        val refEnd = (4_000f / freqPerBin).toInt().coerceIn(refStart, half)
        var refPeakDb = LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
        for (k in refStart..refEnd) {
            if (magDb[k] > refPeakDb) refPeakDb = magDb[k]
        }
        // Also check upper band peak in case a pure high-frequency test tone is playing
        var overallPeakDb = refPeakDb
        for (k in 1..half) {
            if (magDb[k] > overallPeakDb) overallPeakDb = magDb[k]
        }
        if (overallPeakDb < -64f) return null

        val thresholdDb = max(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB + 8f, overallPeakDb - 36f)
        var highestBin = -1
        for (k in half downTo 1) {
            if (magDb[k] >= thresholdDb) {
                highestBin = k
                break
            }
        }
        return if (highestBin > 0) highestBin * freqPerBin else null
    }
}
