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
)

/**
 * Clean-room adaptive blind A/B preference test engine.
 * Uses multi-axis binary-search refinement with equal-loudness gain compensation
 * and outputs a safe, clipping-free parametric EQ profile.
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

    fun buildProfile(gains: Map<PreferenceAxis, Float>): SoundProfileResult {
        val active = PreferenceAxis.entries.mapNotNull { axis ->
            val g = gains[axis] ?: 0f
            if (abs(g) < 0.25f) null else axis to g
        }
        val maxBoost = active.maxOfOrNull { max(0f, it.second) } ?: 0f
        val preampDb = if (maxBoost > 0.05f) -(maxBoost + 0.5f) else 0f
        val sb = StringBuilder()
        sb.append("# Dazz It! Clean-Room Sound Profile\n")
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
            axisGainsDb = gains,
            preampDb = preampDb,
            apoText = sb.toString(),
        )
    }
}
