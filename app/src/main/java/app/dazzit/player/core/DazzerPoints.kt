package app.dazzit.player.core

import app.dazzit.player.core.LocalCodec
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
    val sourceMax: Int = 45,
    val headroomScore: Int = 0,
    val headroomMax: Int = 25,
    val dynamicsScore: Int = 0,
    val dynamicsMax: Int = 30,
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
    private val _displayMode = MutableStateFlow(DazzerPointsDisplayMode.OFF)
    val displayMode: StateFlow<DazzerPointsDisplayMode> = _displayMode.asStateFlow()

    fun setDisplayMode(mode: DazzerPointsDisplayMode) {
        _displayMode.value = mode
    }

    fun cycle(): DazzerPointsDisplayMode {
        val next = when (_displayMode.value) {
            DazzerPointsDisplayMode.OFF -> DazzerPointsDisplayMode.NUMBER_ONLY
            DazzerPointsDisplayMode.NUMBER_ONLY -> DazzerPointsDisplayMode.GRADE_ONLY
            DazzerPointsDisplayMode.GRADE_ONLY -> DazzerPointsDisplayMode.BOTH
            DazzerPointsDisplayMode.BOTH -> DazzerPointsDisplayMode.OFF
        }
        _displayMode.value = next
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

        val sourcePoints = if (isLossless) {
            when {
                track.codec.isDsd() -> 45f
                bits >= 24 && sr >= 88_200 -> 44f
                bits >= 24 -> 40f
                sr >= 48_000 -> 37f
                else -> 35f
            }
        } else {
            val kbps = track.bitrateKbps ?: 128
            when {
                kbps >= 320 -> 28f
                kbps >= 256 -> 24f
                kbps >= 192 -> 20f
                kbps >= 128 -> 15f
                else -> 9f
            }
        }

        // 2. Sample rate & bit-depth headroom (max 25)
        val srPoints = when {
            sr >= 176_400 -> 15f
            sr >= 88_200 -> 13f
            sr >= 48_000 -> 10f
            sr >= 44_100 -> 8f
            else -> 3f
        }
        val bitPoints = when {
            track.codec.isDsd() -> 10f
            bits >= 32 -> 10f
            bits >= 24 -> 9f
            bits >= 16 -> 6f
            else -> 2f
        }
        val headroomPoints = srPoints + bitPoints

        // 3. Waveform dynamics (max 30) — rewards open dynamics, never brickwalled loudness
        val drScore = if (dynamicRangeDb != null && dynamicRangeDb > 0f) {
            when {
                dynamicRangeDb >= 14f -> 30f
                dynamicRangeDb >= 11f -> 26f
                dynamicRangeDb >= 8f -> 21f
                dynamicRangeDb >= 6f -> 15f
                else -> 8f
            }
        } else {
            // Honest neutral baseline when full waveform scan isn't available yet
            if (isLossless) 22f else 18f
        }
        val clipPenalty = if (hasClipping) 8f else 0f
        val points = sourcePoints + headroomPoints + drScore - clipPenalty

        val finalScore = points.roundToInt().coerceIn(0, 100)
        val grade = when {
            finalScore >= 95 -> "S+"
            finalScore >= 90 -> "S"
            finalScore >= 84 -> "A+"
            finalScore >= 76 -> "A"
            finalScore >= 68 -> "B+"
            finalScore >= 58 -> "B"
            finalScore >= 45 -> "C"
            else -> "D"
        }
        val summary = buildString {
            append(if (isLossless) "Lossless" else "Lossy")
            append(" · ${sr / 1000} kHz / ${bits}-bit")
            if (dynamicRangeDb != null && dynamicRangeDb > 0f) {
                append(" · DR${dynamicRangeDb.roundToInt()}")
            }
            if (hasClipping) append(" · Clipped")
        }
        val notes = buildList {
            if (isLossless) {
                add("Lossless container preserves full studio PCM/DSD data without perceptual compression.")
            } else {
                val kbps = track.bitrateKbps
                add(
                    if (kbps != null && kbps >= 256) "High-bitrate lossy stream (${kbps} kbps) — transparent for most listeners."
                    else "Lossy compression discards high-frequency/quiet detail to reduce file size.",
                )
            }
            if (track.codec.isDsd() || bits >= 24) {
                add("Extended bit-depth headroom keeps quantization noise well below the audible floor.")
            }
            if (dynamicRangeDb != null && dynamicRangeDb > 0f) {
                add(
                    when {
                        dynamicRangeDb >= 11f -> "Wide dynamic range (DR${dynamicRangeDb.roundToInt()}) — breathable, uncrowded master."
                        dynamicRangeDb >= 8f -> "Balanced dynamic range (DR${dynamicRangeDb.roundToInt()}) — typical modern master."
                        else -> "Compressed dynamic range (DR${dynamicRangeDb.roundToInt()}) — heavily limited/loud master.",
                    },
                )
            } else {
                add("Using neutral baseline for waveform dynamics until a full DR scan runs.")
            }
            if (hasClipping) add("Digital clipping detected (−8 pts penalty).")
        }
        return DazzerPointsResult(
            score = finalScore,
            grade = grade,
            summary = summary,
            sourceScore = sourcePoints.roundToInt(),
            sourceMax = 45,
            headroomScore = headroomPoints.roundToInt(),
            headroomMax = 25,
            dynamicsScore = drScore.roundToInt(),
            dynamicsMax = 30,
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
