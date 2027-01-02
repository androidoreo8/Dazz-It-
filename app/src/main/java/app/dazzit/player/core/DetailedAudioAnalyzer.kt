package app.dazzit.player.core

import android.content.ComponentCallbacks2
import android.content.Context
import android.media.AudioFormat
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.SampledChannel
import uniffi.dazzit_core.SampledReport
import java.util.Locale
import kotlin.math.abs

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
            val c = spectralCutoffHz ?: return "Unknown"
            return if (c >= 1000f) {
                String.format(Locale.US, "~%.1f kHz", c / 1000f)
            } else {
                String.format(Locale.US, "~%.0f Hz", c)
            }
        }

    companion object {
        const val MIN_SPEC_DB = -120f
        const val MAX_SPEC_DB = 0f
    }
}

/**
 * Sampled stereo audio analyzer producing estimated levels, silence detection,
 * 2D Magma/Inferno All/L/R spectrograms (-120..0 dB), loudness (LUFS/LRA/PLR/Momentary/Short-Term),
 * dynamic range (DR), per-channel stats, ReplayGain suggestion, headroom, and clipping report.
 */
object DetailedAudioAnalyzer {
    private const val DEFAULT_COLS = 768
    private const val DEFAULT_BINS = 384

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
    ): DetailedAudioAnalysis? = withContext(Dispatchers.IO) {
        getCached(track.id)?.let { return@withContext it }

        val fileSize = track.uri?.let { queryFileSize(context, it) } ?: 0L
        val pathLabel = buildPathLabel(track)

        val decoded = if (track.uri != null && track.videoId == null && !track.isReferenceTone) {
            decodeAndAnalyzeLocal(context, track, pathLabel, fileSize)
        } else {
            null
        }

        val result = decoded ?: return@withContext null
        ensureActive()
        synchronized(cache) { cache.put(track.id, result) }
        result
    }

    private suspend fun decodeAndAnalyzeLocal(
        context: Context,
        track: LibraryTrack,
        pathLabel: String,
        fileSize: Long,
    ): DetailedAudioAnalysis? {
        val uri = track.uri ?: return null
        return withSpectrumWindows(
            context, uri, track.durationMs, track.format.sampleRate, track.format.channels,
            DEFAULT_COLS, DEFAULT_BINS, detailed = true,
        ) { scan, format ->
            val coroutine = currentCoroutineContext()
            do {
                coroutine.ensureActive()
            } while (scan.step(format.durationMs))
            coroutine.ensureActive()
            val report = scan.finishReport(format.durationMs, track.replayGainTrackDb)
                ?: return@withSpectrumWindows null
            buildReport(track, pathLabel, fileSize, format, report)
        }
    }

    private fun SampledChannel.toDynamics() = ChannelDynamics(peakDb, rmsDb, crestDb, dynamicRange)

    internal fun buildReport(
        track: LibraryTrack,
        pathLabel: String,
        fileSize: Long,
        format: DecodedWindows,
        report: SampledReport,
    ): DetailedAudioAnalysis {
        val sr = format.sampleRate
        val durMs = format.durationMs
        val bitrateKbps = if (fileSize > 0L && durMs > 0L) {
            ((fileSize * 8L) / durMs).toInt().coerceAtLeast(32)
        } else {
            (sr * track.format.bitDepth * format.channels) / 1000
        }
        val decodedLabel = when (format.encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> "32 bit float"
            AudioFormat.ENCODING_PCM_32BIT -> "32 bit integer"
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24 bit integer"
            else -> "16 bit integer"
        }
        return DetailedAudioAnalysis(
            trackId = track.id,
            filePath = pathLabel,
            codecBadge = track.codec.name.lowercase(Locale.US),
            codecLabel = "${track.codec.name}, ${if (track.codec.isLossless()) "Lossless" else "Lossy"}",
            isLossless = track.codec.isLossless(),
            sampleRateHz = sr,
            nyquistHz = sr / 2f,
            spectralCutoffHz = report.spectrum.cutoffHz,
            bitDepth = track.format.bitDepth,
            decodedFormatLabel = decodedLabel,
            bitrateKbps = bitrateKbps,
            channels = format.channels,
            durationMs = durMs,
            fileSizeBytes = fileSize,
            totalSamples = ((durMs / 1000.0) * sr).toLong(),
            leadingSilenceSec = report.leadingSec,
            trailingSilenceSec = report.trailingSec,
            internalGaps = report.gaps.map { InternalGap(it.startMs, it.endMs) },
            columns = DEFAULT_COLS,
            freqBins = DEFAULT_BINS,
            specAllDb = report.spectrum.matrix.spectrumFloats(DEFAULT_COLS, DEFAULT_BINS),
            specLeftDb = report.leftMatrix.spectrumFloats(DEFAULT_COLS, DEFAULT_BINS),
            specRightDb = report.rightMatrix.spectrumFloats(DEFAULT_COLS, DEFAULT_BINS),
            leftChannel = report.left.toDynamics(),
            rightChannel = report.right.toDynamics(),
            tagTrackGainDb = track.replayGainTrackDb,
            stereoCorrelation = report.stereoCorrelation,
            balanceDb = report.balanceDb,
            sideMidDb = report.sideMidDb,
            bassDb = report.bassDb,
            midDb = report.midDb,
            trebleDb = report.trebleDb,
            subsonicDb = report.subsonicDb,
            peakDb = report.peakDb,
            peakAtMs = report.peakAtMs,
            truePeakDbtp = report.truePeakDbtp,
            truePeakAtMs = report.truePeakAtMs,
            dcOffsetPct = report.dcOffsetPct,
            rmsDb = report.rmsDb,
            dynamicRange = report.dynamicRange,
            integratedLufs = report.integratedLufs,
            loudnessRangeLu = report.loudnessRangeLu,
            plrDb = report.plrDb,
            maxMomentaryLufs = report.maxMomentaryLufs,
            maxMomentaryAtMs = report.maxMomentaryAtMs,
            suggestedTrackGainDb = report.suggestedTrackGainDb,
            headroomDb = report.headroomDb,
            afterSuggestedGainDbtp = report.afterSuggestedGainDbtp,
            afterTagGainDbtp = report.afterTagGainDbtp,
            clippingEvents = report.clippingEvents,
        )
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
}
