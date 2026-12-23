package app.dazzit.player.core.dsp

import kotlin.math.abs
import kotlin.math.max

enum class PreferenceTestDepth(val label: String, val totalRounds: Int) {
    QUICK("Quick", 6),
    STANDARD("Standard", 12),
    DEEP("Deep", 20),
}

enum class PreferenceAxis(
    val title: String,
    val description: String,
    val type: String, // "LSC", "PK", "HSC"
    val freqHz: Float,
    val q: Float,
) {
    SUB_BASS("Sub-Bass Weight", "Deep rumble & sub impact", "LSC", 48f, 0.71f),
    BASS_PUNCH("Bass Punch", "Kick & bassline tightness", "PK", 105f, 1.15f),
    LOW_MID_WARMTH("Warmth", "Body & fullness on vocals/guitars", "PK", 260f, 1.25f),
    CLARITY("Mud / Clarity", "Cleanliness in lower mids", "PK", 550f, 1.35f),
    VOCAL_PRESENCE("Vocal Presence", "Forwardness & intelligibility", "PK", 2400f, 1.40f),
    TREBLE_BITE("Detail & Bite", "Crispness & snare snap", "PK", 5800f, 1.60f),
    AIR("Air & Brilliance", "Sparkle & sense of space", "HSC", 11000f, 0.71f),
}

enum class PreferenceChoice { A, SAME, B }

/**
 * Clean-room starting FR reference curve for DazzU "Find My Target Graph".
 * Users pick their IEM/headphone baseline before running the adaptive A/B test.
 */
data class TargetGraphReference(
    val id: String,
    val name: String,
    val description: String,
    val baselineOffsetsDb: Map<PreferenceAxis, Float>,
) {
    companion object {
        val BUILT_IN: List<TargetGraphReference> = listOf(
            TargetGraphReference(
                id = "neutral_diffuse",
                name = "Neutral Reference",
                description = "Flat diffuse-field baseline",
                baselineOffsetsDb = emptyMap(),
            ),
            TargetGraphReference(
                id = "studio_harman_style",
                name = "Studio Consumer",
                description = "Sub-bass lift & upper-mid pinna gain",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to 3.5f,
                    PreferenceAxis.BASS_PUNCH to 1.5f,
                    PreferenceAxis.VOCAL_PRESENCE to 1.8f,
                    PreferenceAxis.AIR to 0.5f,
                ),
            ),
            TargetGraphReference(
                id = "warm_relaxed",
                name = "Warm & Relaxed",
                description = "Fuller low-mids with gentle treble",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to 2.5f,
                    PreferenceAxis.LOW_MID_WARMTH to 1.8f,
                    PreferenceAxis.TREBLE_BITE to -1.5f,
                    PreferenceAxis.AIR to -1.0f,
                ),
            ),
            TargetGraphReference(
                id = "bright_analytic",
                name = "Bright Analytical",
                description = "Lean bass with crisp detail & air",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to -1.0f,
                    PreferenceAxis.CLARITY to 1.0f,
                    PreferenceAxis.TREBLE_BITE to 2.0f,
                    PreferenceAxis.AIR to 2.5f,
                ),
            ),
            TargetGraphReference(
                id = "v_shape_fun",
                name = "Dynamic V-Curve",
                description = "Energetic bass & airy top end",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to 4.0f,
                    PreferenceAxis.BASS_PUNCH to 2.0f,
                    PreferenceAxis.LOW_MID_WARMTH to -1.0f,
                    PreferenceAxis.TREBLE_BITE to 1.8f,
                    PreferenceAxis.AIR to 2.5f,
                ),
            ),
        )
    }
}

data class SavedTargetGraph(
    val id: String,
    val name: String,
    val referenceName: String,
    val axisGainsDb: Map<PreferenceAxis, Float>,
    val preampDb: Float,
    val apoText: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class PreferenceRound(
    val roundIndex: Int,
    val totalRounds: Int,
    val axis: PreferenceAxis,
    val candidateAGainDb: Float,
    val candidateBGainDb: Float,
    // Equal-loudness compensation offset to prevent louder-always-wins bias
    val compAGainDb: Float,
    val compBGainDb: Float,
)

data class SoundProfileResult(
    val axisGainsDb: Map<PreferenceAxis, Float>,
    val preampDb: Float,
    val apoText: String,
    val referenceName: String = "Neutral Reference",
)

/**
 * Clean-room adaptive blind A/B preference test engine.
 * Uses multi-axis binary-search refinement with equal-loudness gain compensation
 * relative to a chosen FR reference graph, and outputs a safe clipping-free target profile.
 */
object SoundProfilePreferenceEngine {

    private fun axesForDepth(depth: PreferenceTestDepth): List<PreferenceAxis> = when (depth) {
        PreferenceTestDepth.QUICK -> listOf(
            PreferenceAxis.SUB_BASS,
            PreferenceAxis.BASS_PUNCH,
            PreferenceAxis.VOCAL_PRESENCE,
            PreferenceAxis.AIR,
        )
        PreferenceTestDepth.STANDARD -> listOf(
            PreferenceAxis.SUB_BASS,
            PreferenceAxis.BASS_PUNCH,
            PreferenceAxis.LOW_MID_WARMTH,
            PreferenceAxis.VOCAL_PRESENCE,
            PreferenceAxis.TREBLE_BITE,
            PreferenceAxis.AIR,
        )
        PreferenceTestDepth.DEEP -> PreferenceAxis.entries
    }

    fun buildNextRound(
        depth: PreferenceTestDepth,
        roundIndex: Int,
        currentGains: Map<PreferenceAxis, Float>,
        axisHits: Map<PreferenceAxis, Int>,
    ): PreferenceRound {
        val axes = axesForDepth(depth)
        val axis = axes[roundIndex % axes.size]
        val hits = axisHits[axis] ?: 0
        val base = currentGains[axis] ?: 0f
        // Adaptive step narrowing: broad preference first, fine refinement on repeat passes
        val step = when (hits) {
            0 -> 3.0f
            1 -> 1.8f
            2 -> 1.0f
            else -> 0.5f
        }
        val candA = (base - step * 0.6f).coerceIn(-6.5f, 6.5f)
        val candB = (base + step * 0.8f).coerceIn(-6.5f, 6.5f)
        // Mild perceived-loudness trim so boosts don't unfairly win purely by being louder
        val compA = -max(0f, candA) * 0.32f
        val compB = -max(0f, candB) * 0.32f
        return PreferenceRound(
            roundIndex = roundIndex,
            totalRounds = depth.totalRounds,
            axis = axis,
            candidateAGainDb = candA,
            candidateBGainDb = candB,
            compAGainDb = compA,
            compBGainDb = compB,
        )
    }

    fun applyChoice(
        round: PreferenceRound,
        choice: PreferenceChoice,
        currentGains: Map<PreferenceAxis, Float>,
    ): Map<PreferenceAxis, Float> {
        val prev = currentGains[round.axis] ?: 0f
        val updated = when (choice) {
            PreferenceChoice.A -> round.candidateAGainDb
            PreferenceChoice.B -> round.candidateBGainDb
            PreferenceChoice.SAME -> (prev * 0.7f).coerceIn(-6.5f, 6.5f)
        }
        return currentGains.toMutableMap().apply { put(round.axis, updated) }
    }

    fun buildProfile(
        gains: Map<PreferenceAxis, Float>,
        reference: TargetGraphReference? = null,
    ): SoundProfileResult {
        val combined = PreferenceAxis.entries.associateWith { axis ->
            val refDb = reference?.baselineOffsetsDb?.get(axis) ?: 0f
            val deltaDb = gains[axis] ?: 0f
            (refDb + deltaDb).coerceIn(-9.0f, 9.0f)
        }
        val active = PreferenceAxis.entries.mapNotNull { axis ->
            val g = combined[axis] ?: 0f
            if (abs(g) < 0.25f) null else axis to g
        }
        val maxBoost = active.maxOfOrNull { max(0f, it.second) } ?: 0f
        val preampDb = if (maxBoost > 0.05f) -(maxBoost + 0.5f) else 0f
        val refName = reference?.name ?: "Neutral Reference"
        val sb = StringBuilder()
        sb.append("# Dazz It! Personal Target Graph ($refName)\n")
        sb.append(String.format(java.util.Locale.US, "Preamp: %.1f dB\n", preampDb))
        active.forEachIndexed { idx, (axis, gain) ->
            sb.append(
                String.format(
                    java.util.Locale.US,
                    "Filter %d: ON %s Fc %.0f Hz Gain %.1f dB Q %.2f\n",
                    idx + 1,
                    axis.type,
                    axis.freqHz,
                    gain,
                    axis.q,
                ),
            )
        }
        return SoundProfileResult(
            axisGainsDb = combined,
            preampDb = preampDb,
            apoText = sb.toString(),
            referenceName = refName,
        )
    }

    /** Serializes saved personal target graphs compactly for SharedPreferences. */
    fun encodeSavedGraphs(graphs: List<SavedTargetGraph>): String {
        return graphs.joinToString("\n---\n") { g ->
            val gainsStr = PreferenceAxis.entries.joinToString(",") { a ->
                "${a.name}=${String.format(java.util.Locale.US, "%.2f", g.axisGainsDb[a] ?: 0f)}"
            }
            listOf(
                g.id.replace("|", ""),
                g.name.replace("|", ""),
                g.referenceName.replace("|", ""),
                gainsStr,
                String.format(java.util.Locale.US, "%.2f", g.preampDb),
                g.createdAtMs.toString(),
            ).joinToString("|")
        }
    }

    fun decodeSavedGraphs(raw: String?): List<SavedTargetGraph> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split("\n---\n").mapNotNull { chunk ->
            val parts = chunk.split("|")
            if (parts.size < 6) return@mapNotNull null
            val gainsMap = mutableMapOf<PreferenceAxis, Float>()
            parts[3].split(",").forEach { kv ->
                val pair = kv.split("=")
                if (pair.size == 2) {
                    val axis = PreferenceAxis.entries.firstOrNull { it.name == pair[0] }
                    val value = pair[1].toFloatOrNull()
                    if (axis != null && value != null) gainsMap[axis] = value
                }
            }
            val result = buildProfile(gainsMap, reference = null)
            SavedTargetGraph(
                id = parts[0],
                name = parts[1].ifBlank { "My Target Graph" },
                referenceName = parts[2].ifBlank { "Neutral Reference" },
                axisGainsDb = gainsMap,
                preampDb = parts[4].toFloatOrNull() ?: result.preampDb,
                apoText = result.apoText,
                createdAtMs = parts[5].toLongOrNull() ?: 0L,
            )
        }
    }
}
