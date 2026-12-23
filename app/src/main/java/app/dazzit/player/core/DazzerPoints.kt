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

        var points = 0f
        // 1. Source fidelity (max 45)
        points += if (isLossless) {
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
        points += when {
            sr >= 176_400 -> 15f
            sr >= 88_200 -> 13f
            sr >= 48_000 -> 10f
            sr >= 44_100 -> 8f
            else -> 3f
        }
        points += when {
            track.codec.isDsd() -> 10f
            bits >= 32 -> 10f
            bits >= 24 -> 9f
            bits >= 16 -> 6f
            else -> 2f
        }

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
        points += drScore

        if (hasClipping) points -= 8f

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
        return DazzerPointsResult(score = finalScore, grade = grade, summary = summary)
    }
}
