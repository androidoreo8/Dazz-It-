package app.dazzit.player.core.dsp

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * Clean-room versioned JSON bundle for exporting and importing a portable DSP rack preset.
 * Schema version 1 covers EQ text, channel trims, crossfeed, loudness, limiter, dither,
 * analog color stages, and an optional size-capped convolution impulse WAV blob.
 */
@Serializable
data class DspProjectBundle(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val name: String = "Untitled DSP Project",
    val peqPresetText: String = "",
    val leftTrimDb: Float = 0f,
    val rightTrimDb: Float = 0f,
    val crossfeedLevel: String = "OFF",
    val iso226Enabled: Boolean = false,
    val iso226Strength: Float = 0.5f,
    val limiterEnabled: Boolean = false,
    val limiterCeilingDb: Float = -1.0f,
    val ditherEnabled: Boolean = false,
    val ditherShape: String = "TPDF",
    val ditherBitDepth: Int = 16,
    val tubeEnabled: Boolean = false,
    val r2rEnabled: Boolean = false,
    val irWavName: String? = null,
    val irWavBase64: String? = null,
) {
    fun clamped(): DspProjectBundle {
        val safeIr = irWavBase64?.takeIf { it.isNotBlank() && it.length <= MAX_IR_BASE64_LENGTH }
        val safeIrName = if (safeIr != null) irWavName?.trim()?.take(128)?.ifEmpty { null } else null
        return copy(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            name = name.trim().take(128).ifEmpty { "Untitled DSP Project" },
            leftTrimDb = if (leftTrimDb.isFinite()) leftTrimDb.coerceIn(-24f, 24f) else 0f,
            rightTrimDb = if (rightTrimDb.isFinite()) rightTrimDb.coerceIn(-24f, 24f) else 0f,
            crossfeedLevel = crossfeedLevel.trim().uppercase().ifEmpty { "OFF" },
            iso226Strength = if (iso226Strength.isFinite()) iso226Strength.coerceIn(0f, 1f) else 0.5f,
            limiterCeilingDb = if (limiterCeilingDb.isFinite()) limiterCeilingDb.coerceIn(-12f, 0f) else -1.0f,
            ditherShape = ditherShape.trim().uppercase().ifEmpty { "TPDF" },
            ditherBitDepth = ditherBitDepth.coerceIn(8, 32),
            irWavName = safeIrName,
            irWavBase64 = safeIr,
        )
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MAX_IR_BASE64_LENGTH = 512 * 1024 // 512 KB base64 safety cap
    }
}

private val bundleJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}

/**
 * Encodes a [DspProjectBundle] into a versioned JSON string after clamping ranges and
 * enforcing the IR base64 size cap.
 */
fun encodeBundle(bundle: DspProjectBundle): String {
    return bundleJson.encodeToString(bundle.clamped())
}

/**
 * Decodes and validates a versioned JSON string into a [DspProjectBundle].
 * Returns `null` if the JSON is malformed, uses an unsupported [DspProjectBundle.schemaVersion],
 * or carries an oversized IR base64 blob exceeding [DspProjectBundle.MAX_IR_BASE64_LENGTH].
 */
fun decodeBundle(json: String): DspProjectBundle? {
    if (json.isBlank()) return null
    val parsed = runCatching { bundleJson.decodeFromString<DspProjectBundle>(json) }.getOrNull()
        ?: return null
    if (parsed.schemaVersion != DspProjectBundle.CURRENT_SCHEMA_VERSION) return null
    val ir = parsed.irWavBase64
    if (ir != null && ir.length > DspProjectBundle.MAX_IR_BASE64_LENGTH) return null
    return parsed.clamped()
}

/**
 * Pure estimate of DSP chain latency and relative CPU load for informational display.
 * Never claims Bit-Perfect status.
 */
data class DspLatencySnapshot(
    val estimatedLatencyMs: Float,
    val activeStageCount: Int,
    val estimatedLoadPercent: Int,
    val stageBreakdown: List<Pair<String, Float>>,
)

/**
 * Estimates total DSP pipeline latency (ms) and relative CPU load (%) from enabled stages.
 */
fun estimateDspLatency(
    sampleRateHz: Int,
    bufferFrames: Int,
    hasPeq: Boolean,
    hasCrossfeed: Boolean,
    hasIso226: Boolean,
    hasLimiter: Boolean,
    limiterLookaheadMs: Float,
    hasConvolver: Boolean,
    irLengthFrames: Int,
    hasTexture: Boolean,
    hasDither: Boolean,
    weakChipset: Boolean,
): DspLatencySnapshot {
    val safeRate = sampleRateHz.coerceAtLeast(8_000).toFloat()
    val safeBuffer = bufferFrames.coerceAtLeast(0).toFloat()
    val breakdown = mutableListOf<Pair<String, Float>>()
    var activeStages = 0
    var loadPoints = 0f

    val bufferMs = (safeBuffer / safeRate) * 1000f
    if (bufferMs > 0f) {
        breakdown += "Buffer" to bufferMs
    }

    if (hasPeq) {
        activeStages++
        val ms = 0.08f
        breakdown += "PEQ" to ms
        loadPoints += 6f
    }
    if (hasCrossfeed) {
        activeStages++
        val ms = 0.12f
        breakdown += "Crossfeed" to ms
        loadPoints += 4f
    }
    if (hasIso226) {
        activeStages++
        val ms = 0.06f
        breakdown += "ISO 226" to ms
        loadPoints += 3f
    }
    if (hasLimiter) {
        activeStages++
        val safeLookahead = if (limiterLookaheadMs.isFinite()) limiterLookaheadMs.coerceIn(0f, 50f) else 0f
        breakdown += "Limiter" to safeLookahead
        loadPoints += 8f
    }
    if (hasConvolver && irLengthFrames > 0) {
        activeStages++
        val irMs = (irLengthFrames.coerceAtLeast(0).toFloat() / safeRate) * 1000f
        val effectiveConvMs = (irMs * 0.25f).coerceAtLeast(1.0f)
        breakdown += "Convolver" to effectiveConvMs
        loadPoints += (12f + (irLengthFrames / 4096f) * 8f).coerceAtMost(48f)
    }
    if (hasTexture) {
        activeStages++
        val ms = 0.05f
        breakdown += "Texture" to ms
        loadPoints += 7f
    }
    if (hasDither) {
        activeStages++
        val ms = 0.01f
        breakdown += "Dither" to ms
        loadPoints += 2f
    }

    val totalLatencyMs = breakdown.sumOf { it.second.toDouble() }.toFloat()
    val chipsetFactor = if (weakChipset) 1.65f else 1.0f
    val sampleRateFactor = (safeRate / 48_000f).coerceIn(0.75f, 4.0f)
    val loadPercent = (loadPoints * chipsetFactor * sampleRateFactor).roundToInt().coerceIn(0, 100)

    return DspLatencySnapshot(
        estimatedLatencyMs = totalLatencyMs,
        activeStageCount = activeStages,
        estimatedLoadPercent = loadPercent,
        stageBreakdown = breakdown,
    )
}
