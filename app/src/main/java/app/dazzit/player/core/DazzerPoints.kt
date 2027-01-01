package app.dazzit.player.core

import app.dazzit.player.core.LocalCodec
import android.content.Context
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Display modes for Dazzer Points positioned below the audio fidelity pill.
 * - NUMBER_ONLY: circular badge with numeric score (e.g. 92)
 * - GRADE_ONLY: circular badge with letter grade (e.g. A+)
 * - BOTH: pill badge with grade + score (e.g. A+ · 92)
 */
enum class DazzerPointsDisplayMode(val title: String) {
    OFF("Off"),
    NUMBER_ONLY("Number"),
    GRADE_ONLY("Grade"),
    BOTH("Both"),
}

data class DazzerPointsResult(
    val score: Int,
    val grade: String,
    val summary: String,
    val sourceScore: Int = 0,
    val sourceMax: Int = 35,
    val headroomScore: Int = 0,
    val headroomMax: Int = 20,
    val dynamicsScore: Int = 0,
    val dynamicsMax: Int = 45,
    val clippingPenalty: Int = 0,
    val isLossless: Boolean = false,
    val codecLabel: String = "",
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int? = null,
    val dynamicRangeDb: Float? = null,
    val hasClipping: Boolean = false,
    val masteringNotes: List<String> = emptyList(),
)

object DazzerPointsState {
    private const val PREFS = "dazzit_dazzer_points_prefs"
    private const val KEY_MODE = "display_mode"
    private const val KEY_PLAY_COUNT_PILL = "show_play_count_pill"

    private val _displayMode = MutableStateFlow(DazzerPointsDisplayMode.OFF)
    val displayMode: StateFlow<DazzerPointsDisplayMode> = _displayMode.asStateFlow()

    private val _showPlayCountPill = MutableStateFlow(false)
    val showPlayCountPill: StateFlow<Boolean> = _showPlayCountPill.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val savedMode = prefs.getString(KEY_MODE, null)
            _displayMode.value = DazzerPointsDisplayMode.entries
                .firstOrNull { it.name == savedMode }
                ?: DazzerPointsDisplayMode.OFF
            _showPlayCountPill.value = prefs.getBoolean(KEY_PLAY_COUNT_PILL, false)
            loaded = true
        }
    }

    fun setDisplayMode(mode: DazzerPointsDisplayMode, context: Context? = null) {
        _displayMode.value = mode
        context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_MODE, mode.name)
            ?.apply()
    }

    fun setShowPlayCountPill(enabled: Boolean, context: Context? = null) {
        _showPlayCountPill.value = enabled
        context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            ?.edit()
            ?.putBoolean(KEY_PLAY_COUNT_PILL, enabled)
            ?.apply()
    }

    fun cycle(context: Context? = null): DazzerPointsDisplayMode {
        val next = when (_displayMode.value) {
            DazzerPointsDisplayMode.OFF -> DazzerPointsDisplayMode.NUMBER_ONLY
            DazzerPointsDisplayMode.NUMBER_ONLY -> DazzerPointsDisplayMode.GRADE_ONLY
            DazzerPointsDisplayMode.GRADE_ONLY -> DazzerPointsDisplayMode.BOTH
            DazzerPointsDisplayMode.BOTH -> DazzerPointsDisplayMode.OFF
        }
        setDisplayMode(next, context)
        return next
    }
}

/**
 * Computes an honest composite audio quality score ("Dazzer Points", 0..100)
 * combining container/lossless fidelity, sample rate, bit depth, bitrate,
 * and optional waveform dynamic range / clipping metrics.
 */
object DazzerPointsEngine {
    fun scoreTrack(
        track: LibraryTrack?,
        dynamicRangeDb: Float? = null,
        hasClipping: Boolean = false,
    ): DazzerPointsResult? {
        if (track == null) return null
        val isLossless = when (track.codec) {
            LocalCodec.FLAC, LocalCodec.WAV, LocalCodec.ALAC, LocalCodec.DSF, LocalCodec.DFF -> true
            else -> false
        }
        val sr = track.format.sampleRate.coerceAtLeast(8_000)
        val bits = track.format.bitDepth.coerceAtLeast(1)

        // 1. Source & codec transparency (max 35) — no double-counting sr/bitDepth
        val codecEfficiency = when (track.codec) {
            LocalCodec.OPUS -> 1.45f
            LocalCodec.AAC -> 1.20f
            LocalCodec.OGG -> 1.15f
            else -> 1.00f
        }
        val rawKbps = track.bitrateKbps ?: 128
        val effectiveKbps = (rawKbps * codecEfficiency).roundToInt()
        val sourcePoints = if (isLossless) {
            35f
        } else {
            when {
                effectiveKbps >= 320 -> 29f
                effectiveKbps >= 256 -> 25f
                effectiveKbps >= 192 -> 21f
                effectiveKbps >= 144 -> 16f
                else -> 10f
            }
        }

        // 2. Resolution headroom (max 20) — counted once here
        val srPoints = when {
            sr >= 176_400 -> 10f
            sr >= 88_200 -> 9f
            sr >= 48_000 -> 7.5f
            sr >= 44_100 -> 6.5f
            else -> 2f
        }
        val bitPoints = when {
            track.codec.isDsd() -> 10f
            bits >= 32 -> 10f
            bits >= 24 -> 9f
            bits >= 16 -> 6f
            else -> 2f
        }
        val headroomPoints = (srPoints + bitPoints).coerceIn(0f, 20f)

        // 3. Mastering dynamics (max 45) — largest factor so dynamic CDs beat brickwalled hi-res
        val drScore = if (dynamicRangeDb != null && dynamicRangeDb > 0f) {
            when {
                dynamicRangeDb >= 14f -> 45f
                dynamicRangeDb >= 12f -> 41f
                dynamicRangeDb >= 10f -> 36f
                dynamicRangeDb >= 8f -> 30f
                dynamicRangeDb >= 6f -> 22f
                dynamicRangeDb >= 4f -> 14f
                else -> 8f
            }
        } else {
            // Neutral baseline until a full DR scan runs
            if (isLossless) 30f else 25f
        }
        val clipPenalty = if (hasClipping) 12f else 0f
        val points = sourcePoints + headroomPoints + drScore - clipPenalty

        val finalScore = points.roundToInt().coerceIn(0, 100)
        val grade = when {
            finalScore >= 96 -> "S+"
            finalScore >= 91 -> "S"
            finalScore >= 85 -> "A+"
            finalScore >= 77 -> "A"
            finalScore >= 68 -> "B+"
            finalScore >= 58 -> "B"
            finalScore >= 45 -> "C"
            else -> "D"
        }
        val summary = buildString {
            append(if (isLossless) "Lossless" else "Lossy")
            append(", ${sr / 1000} kHz, ${bits}-bit")
            if (dynamicRangeDb != null && dynamicRangeDb > 0f) {
                append(", DR${dynamicRangeDb.roundToInt()}")
            }
            if (hasClipping) append(", Clipped")
        }
        val notes = buildList {
            if (isLossless) {
                add("Lossless container preserves full studio PCM or DSD data without perceptual compression.")
            } else {
                add(
                    when {
                        track.codec == LocalCodec.OPUS ->
                            "Opus (${rawKbps} kbps, ≈${effectiveKbps} kbps eq.) is significantly more efficient than MP3."
                        track.codec == LocalCodec.AAC ->
                            "AAC (${rawKbps} kbps, ≈${effectiveKbps} kbps eq.) outperforms legacy MP3 at the same bitrate."
                        effectiveKbps >= 256 ->
                            "High-bitrate lossy stream (${rawKbps} kbps) — transparent for most listeners."
                        else ->
                            "Lossy compression discards high-frequency and quiet detail to reduce file size."
                    },
                )
            }
            if (track.codec.isDsd() || bits >= 24) {
                add("Extended bit-depth headroom keeps quantization noise well below the audible floor.")
            }
            if (dynamicRangeDb != null && dynamicRangeDb > 0f) {
                add(
                    when {
                        dynamicRangeDb >= 12f -> "Wide dynamic range (DR${dynamicRangeDb.roundToInt()}) — breathable, uncrowded master."
                        dynamicRangeDb >= 8f -> "Balanced dynamic range (DR${dynamicRangeDb.roundToInt()}) — typical modern master."
                        else -> "Compressed dynamic range (DR${dynamicRangeDb.roundToInt()}) — heavily limited and loud master."
                    },
                )
            } else {
                add("Using neutral baseline for mastering dynamics until a full DR scan runs.")
            }
            if (hasClipping) add("Digital clipping detected (−12 pts penalty).")
        }
        return DazzerPointsResult(
            score = finalScore,
            grade = grade,
            summary = summary,
            sourceScore = sourcePoints.roundToInt(),
            sourceMax = 35,
            headroomScore = headroomPoints.roundToInt(),
            headroomMax = 20,
            dynamicsScore = drScore.roundToInt(),
            dynamicsMax = 45,
            clippingPenalty = clipPenalty.roundToInt(),
            isLossless = isLossless,
            codecLabel = track.codec.name,
            sampleRateHz = sr,
            bitDepth = bits,
            bitrateKbps = track.bitrateKbps?.takeIf { it > 0 },
            dynamicRangeDb = dynamicRangeDb,
            hasClipping = hasClipping,
            masteringNotes = notes,
        )
    }
}
