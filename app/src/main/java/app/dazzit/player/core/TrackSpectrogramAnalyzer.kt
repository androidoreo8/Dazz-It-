package app.dazzit.player.core

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.util.LruCache
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * 2D logarithmic time x frequency spectrogram dataset for a track.
 * [matrixDb] is column-major (`col * freqBins + bin`) with dBFS values in `MIN_SPECTRUM_DB..0f`.
 */
data class TrackSpectrogramData(
    val trackId: String,
    val columns: Int,
    val freqBins: Int,
    val matrixDb: FloatArray,
    val minFreqHz: Float = LiveAudioTelemetrySnapshot.MIN_FREQ_HZ,
    val maxFreqHz: Float = 24_000f,
    val sampleRateHz: Int = 48_000,
    val durationMs: Long = 0L,
    val estimatedCutoffHz: Float? = null,
    val isLiveRolling: Boolean = false,
) {
    fun getDb(col: Int, bin: Int): Float {
        if (col !in 0 until columns || bin !in 0 until freqBins) {
            return LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
        }
        val idx = col * freqBins + bin
        return if (idx in matrixDb.indices) matrixDb[idx] else LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
    }
}

/**
 * Offline & rolling PCM spectrogram generator for the Audio Pipeline static spectrogram card.
 *
 * Uses zero extra permissions (decodes Dazz It!'s own user-selected/library tracks via MediaExtractor
 * + MediaCodec, and falls back smoothly to rolling internal PCM telemetry for active network streams).
 */
object TrackSpectrogramAnalyzer {

    const val DEFAULT_COLUMNS = 72
    const val DEFAULT_FREQ_BINS = 64
    private const val WINDOW_SIZE = 1024

    private val hannWindow = FloatArray(WINDOW_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (WINDOW_SIZE - 1)))).toFloat()
    }

    private val cache = object : LruCache<String, TrackSpectrogramData>(4) {}

    fun getCached(trackId: String): TrackSpectrogramData? = synchronized(cache) { cache.get(trackId) }

    fun clearCache() {
        synchronized(cache) { cache.evictAll() }
    }

    /**
     * Loads or computes a static full-track spectrogram for local audio files.
     * Returns `null` for network streams or when OS media extraction is unavailable (caller then
     * smoothly renders live rolling PCM history from [LiveAudioTelemetryBus]).
     */
    suspend fun analyzeLocalTrack(
        context: Context,
        track: LibraryTrack?,
        columns: Int = DEFAULT_COLUMNS,
        freqBins: Int = DEFAULT_FREQ_BINS,
    ): TrackSpectrogramData? = withContext(Dispatchers.IO) {
        if (track == null || track.videoId != null || track.isReferenceTone) return@withContext null
        val uri = track.uri ?: return@withContext null
        getCached(track.id)?.let { if (!it.isLiveRolling) return@withContext it }

        val decoded = decodeTrackSpectrogram(
            context = context,
            trackId = track.id,
            uri = uri,
            fallbackDurationMs = track.durationMs,
            fallbackSampleRateHz = track.format.sampleRate,
            columns = columns,
            freqBins = freqBins,
        )
        if (decoded != null) {
            synchronized(cache) { cache.put(track.id, decoded) }
        }
        decoded
    }

    /**
     * Pure JVM-testable spectrogram builder from normalized mono float PCM frames.
     */
    fun buildFromMonoPcm(
        trackId: String,
        samples: FloatArray,
        sampleRateHz: Int,
        durationMs: Long,
        columns: Int = DEFAULT_COLUMNS,
        freqBins: Int = DEFAULT_FREQ_BINS,
    ): TrackSpectrogramData {
        val sr = sampleRateHz.coerceAtLeast(8_000)
        val nyquist = (sr / 2f).coerceAtLeast(4_000f)
        val matrix = FloatArray(columns * freqBins) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
        if (samples.isEmpty() || columns <= 0 || freqBins <= 0) {
            return TrackSpectrogramData(
                trackId = trackId,
                columns = columns,
                freqBins = freqBins,
                matrixDb = matrix,
                minFreqHz = LiveAudioTelemetrySnapshot.MIN_FREQ_HZ,
                maxFreqHz = nyquist,
                sampleRateHz = sr,
                durationMs = durationMs,
                estimatedCutoffHz = null,
                isLiveRolling = false,
            )
        }

        val real = FloatArray(WINDOW_SIZE)
        val imag = FloatArray(WINDOW_SIZE)
        val magDb = FloatArray(WINDOW_SIZE / 2 + 1)
        val avgMagDb = FloatArray(WINDOW_SIZE / 2 + 1)
        val minF = LiveAudioTelemetrySnapshot.MIN_FREQ_HZ

        for (col in 0 until columns) {
            val frac = if (columns == 1) 0f else col.toFloat() / (columns - 1).toFloat()
            val maxStart = (samples.size - WINDOW_SIZE).coerceAtLeast(0)
            val start = (frac * maxStart).toInt().coerceIn(0, maxStart)

            for (i in 0 until WINDOW_SIZE) {
                val s = if (start + i < samples.size) samples[start + i] else 0f
                real[i] = s * hannWindow[i]
                imag[i] = 0f
            }

            LiveAudioTelemetryBus.fftRadix2(real, imag)

            val norm = WINDOW_SIZE * 0.25f
            val half = WINDOW_SIZE / 2
            for (k in 0..half) {
                val mag = hypot(real[k].toDouble(), imag[k].toDouble()).toFloat() / norm
                val db = if (!mag.isFinite() || mag <= 1e-7f) {
                    LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
                } else {
                    (20.0 * log10(mag.toDouble())).toFloat()
                        .coerceIn(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB, 0f)
                }
                magDb[k] = db
                avgMagDb[k] += db / columns.toFloat()
            }

            val logSlice = LiveAudioTelemetryBus.mapToLogBins(
                magDb = magDb,
                sampleRateHz = sr,
                binCount = freqBins,
                minFreqHz = minF,
                maxFreqHz = nyquist,
                fftSize = WINDOW_SIZE,
            )
            val colOffset = col * freqBins
            for (b in 0 until freqBins) {
                matrix[colOffset + b] = logSlice[b]
            }
        }

        val cutoff = LiveAudioTelemetryBus.estimateHighFrequencyCutoff(
            magDb = avgMagDb,
            sampleRateHz = sr,
            fftSize = WINDOW_SIZE,
        )

        return TrackSpectrogramData(
            trackId = trackId,
            columns = columns,
            freqBins = freqBins,
            matrixDb = matrix,
            minFreqHz = minF,
            maxFreqHz = nyquist,
            sampleRateHz = sr,
            durationMs = durationMs,
            estimatedCutoffHz = cutoff,
            isLiveRolling = false,
        )
    }

    private fun decodeTrackSpectrogram(
        context: Context,
        trackId: String,
        uri: Uri,
        fallbackDurationMs: Long,
        fallbackSampleRateHz: Int,
        columns: Int,
        freqBins: Int,
    ): TrackSpectrogramData? {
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
                (fallbackDurationMs.coerceAtLeast(0L)) * 1000L
            }
            if (durationUs <= 0L) return null

            extractor.selectTrack(audioTrackIdx)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            var sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                fallbackSampleRateHz
            }.coerceAtLeast(8_000)
            var channels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }.coerceAtLeast(1)
            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                android.media.AudioFormat.ENCODING_PCM_16BIT
            }

            val nyquist = (sampleRate / 2f).coerceAtLeast(4_000f)
            val minF = LiveAudioTelemetrySnapshot.MIN_FREQ_HZ
            val matrix = FloatArray(columns * freqBins) { LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB }
            val avgMagDb = FloatArray(WINDOW_SIZE / 2 + 1)
            var populatedCols = 0

            val real = FloatArray(WINDOW_SIZE)
            val imag = FloatArray(WINDOW_SIZE)
            val magDb = FloatArray(WINDOW_SIZE / 2 + 1)
            val scratchMono = FloatArray(WINDOW_SIZE)
            val info = MediaCodec.BufferInfo()

            for (col in 0 until columns) {
                val targetUs = ((durationUs * col.toDouble()) / columns.toDouble()).toLong()
                    .coerceIn(0L, max(0L, durationUs - 50_000L))
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                runCatching { codec.flush() }

                var collected = 0
                var sawEos = false
                var iterations = 0
                while (collected < WINDOW_SIZE && !sawEos && iterations < 16) {
                    iterations++
                    val inIdx = codec.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            sawEos = true
                        } else {
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                sampleSize,
                                extractor.sampleTime,
                                0,
                            )
                            extractor.advance()
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 6_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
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
                            val bytesPerSample = when (pcmEncoding) {
                                android.media.AudioFormat.ENCODING_PCM_FLOAT -> 4
                                android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                android.media.AudioFormat.ENCODING_PCM_32BIT -> 4
                                else -> 2
                            }
                            val frameBytes = bytesPerSample * channels
                            while (collected < WINDOW_SIZE && outBuf.remaining() >= frameBytes) {
                                var monoSum = 0f
                                for (c in 0 until channels) {
                                    val s = when (pcmEncoding) {
                                        android.media.AudioFormat.ENCODING_PCM_FLOAT -> outBuf.float
                                        android.media.AudioFormat.ENCODING_PCM_32BIT -> outBuf.int / 2147483648f
                                        android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                            val b0 = outBuf.get().toInt() and 0xFF
                                            val b1 = outBuf.get().toInt() and 0xFF
                                            val b2 = outBuf.get().toInt()
                                            ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                                        }
                                        else -> outBuf.short / 32768f
                                    }
                                    monoSum += s
                                }
                                scratchMono[collected++] = monoSum / channels.toFloat()
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawEos = true
                        }
                    }
                }

                if (collected > 64) {
                    populatedCols++
                    for (i in 0 until WINDOW_SIZE) {
                        val s = if (i < collected) scratchMono[i] else 0f
                        real[i] = s * hannWindow[i]
                        imag[i] = 0f
                    }
                    LiveAudioTelemetryBus.fftRadix2(real, imag)
                    val norm = WINDOW_SIZE * 0.25f
                    val half = WINDOW_SIZE / 2
                    for (k in 0..half) {
                        val mag = hypot(real[k].toDouble(), imag[k].toDouble()).toFloat() / norm
                        val db = if (!mag.isFinite() || mag <= 1e-7f) {
                            LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB
                        } else {
                            (20.0 * log10(mag.toDouble())).toFloat()
                                .coerceIn(LiveAudioTelemetrySnapshot.MIN_SPECTRUM_DB, 0f)
                        }
                        magDb[k] = db
                        avgMagDb[k] += db
                    }
                    val logSlice = LiveAudioTelemetryBus.mapToLogBins(
                        magDb = magDb,
                        sampleRateHz = sampleRate,
                        binCount = freqBins,
                        minFreqHz = minF,
                        maxFreqHz = (sampleRate / 2f).coerceAtLeast(4_000f),
                        fftSize = WINDOW_SIZE,
                    )
                    val colOffset = col * freqBins
                    for (b in 0 until freqBins) {
                        matrix[colOffset + b] = logSlice[b]
                    }
                }
            }

            if (populatedCols <= 0) return null
            for (k in avgMagDb.indices) {
                avgMagDb[k] /= populatedCols.toFloat()
            }
            val cutoff = LiveAudioTelemetryBus.estimateHighFrequencyCutoff(
                magDb = avgMagDb,
                sampleRateHz = sampleRate,
                fftSize = WINDOW_SIZE,
            )

            TrackSpectrogramData(
                trackId = trackId,
                columns = columns,
                freqBins = freqBins,
                matrixDb = matrix,
                minFreqHz = minF,
                maxFreqHz = (sampleRate / 2f).coerceAtLeast(4_000f),
                sampleRateHz = sampleRate,
                durationMs = (durationUs / 1000L).coerceAtLeast(fallbackDurationMs),
                estimatedCutoffHz = cutoff,
                isLiveRolling = false,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
