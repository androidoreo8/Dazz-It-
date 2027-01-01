package app.dazzit.player.core

import android.content.Context
import android.util.LruCache
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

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
        getCached(track.id)?.let {
            if (!it.isLiveRolling && it.columns == columns && it.freqBins == freqBins) return@withContext it
        }

        val decoded = withSpectrumWindows(
            context, uri, track.durationMs, track.format.sampleRate, 2, columns, freqBins, detailed = false,
        ) { scan, format ->
            val spectrum = scan.finishSpectrum() ?: return@withSpectrumWindows null
            TrackSpectrogramData(
                trackId = track.id,
                columns = columns,
                freqBins = freqBins,
                matrixDb = spectrum.matrix.spectrumFloats(columns, freqBins),
                maxFreqHz = format.sampleRate / 2f,
                sampleRateHz = format.sampleRate,
                durationMs = format.durationMs,
                estimatedCutoffHz = spectrum.cutoffHz,
            )
        }
        ensureActive()
        if (decoded != null) {
            synchronized(cache) { cache.put(track.id, decoded) }
        }
        decoded
    }
}
