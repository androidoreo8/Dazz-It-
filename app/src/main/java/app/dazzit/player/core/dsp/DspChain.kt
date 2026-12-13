package app.dazzit.player.core.dsp

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import kotlin.math.abs

/**
 * Combines Parametric EQ, 10-band ISO Graphic EQ, and Bass/Treble Tone Shelves
 * into a unified biquad chain, frequency response curve, and fidelity truth check.
 */
data class DspToneAndGraphicState(
    val graphicEqEnabled: Boolean = false,
    val graphicEqBandsDb: List<Float> = DEFAULT_GRAPHIC_GAINS,
    val toneEnabled: Boolean = false,
    val bassDb: Float = 0.0f,
    val trebleDb: Float = 0.0f,
    val ditherMode: DitherMode = DitherMode.AUTO,
) {
    fun normalized(): DspToneAndGraphicState {
        val fixedBands = List(GRAPHIC_EQ_FREQS_HZ.size) { idx ->
            (graphicEqBandsDb.getOrNull(idx) ?: 0.0f).coerceIn(-12.0f, 12.0f)
        }
        return copy(
            graphicEqBandsDb = fixedBands,
            bassDb = bassDb.coerceIn(-12.0f, 12.0f),
            trebleDb = trebleDb.coerceIn(-12.0f, 12.0f),
        )
    }

    companion object {
        val GRAPHIC_EQ_FREQS_HZ: List<Float> = listOf(
            31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
        )

        val GRAPHIC_EQ_LABELS: List<String> = listOf(
            "31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"
        )

        val DEFAULT_GRAPHIC_GAINS: List<Float> = List(GRAPHIC_EQ_FREQS_HZ.size) { 0.0f }

        val GRAPHIC_PRESETS: List<Pair<String, List<Float>>> = listOf(
            "Flat" to List(10) { 0.0f },
            "Warm Bass" to listOf(4.5f, 3.5f, 2.0f, 0.5f, 0.0f, 0.0f, -0.5f, -0.5f, 0.0f, 0.5f),
            "Vocal Lift" to listOf(-1.5f, -1.0f, 0.0f, 1.5f, 2.5f, 3.0f, 2.5f, 1.5f, 0.0f, -0.5f),
            "Acoustic" to listOf(2.0f, 1.5f, 0.5f, 0.0f, 1.0f, 1.5f, 2.0f, 2.5f, 2.0f, 1.0f),
            "V-Shape" to listOf(4.0f, 3.0f, 1.0f, -1.5f, -2.5f, -2.0f, 0.5f, 2.5f, 3.5f, 4.0f),
        )
    }
}

object DspChainComposer {
    private const val BASS_SHELF_HZ = 100.0f
    private const val TREBLE_SHELF_HZ = 10_000.0f
    private const val SHELF_Q = 0.707f
    private const val GRAPHIC_BAND_Q = 1.414f

    /**
     * Composes active Parametric EQ, 10-band Graphic EQ, and Bass/Treble Tone controls
     * into an effective [PeqPreset] for unified curve display, headroom recommendation,
     * and real-time biquad execution. Returns null only when no DSP stages are active.
     */
    fun composeEffectivePreset(
        peqEnabled: Boolean,
        peqPreset: PeqPreset,
        extras: DspToneAndGraphicState,
    ): PeqPreset? {
        val norm = extras.normalized()
        val combinedBands = mutableListOf<PeqBand>()
        var preampDb = 0.0f

        if (peqEnabled) {
            preampDb += peqPreset.preampDb
            combinedBands += peqPreset.bands.filter { it.enabled }
        }

        if (norm.graphicEqEnabled) {
            DspToneAndGraphicState.GRAPHIC_EQ_FREQS_HZ.forEachIndexed { idx, freq ->
                val gain = norm.graphicEqBandsDb[idx]
                if (abs(gain) > 0.01f) {
                    combinedBands += PeqBand(
                        enabled = true,
                        kind = FilterKind.PEAKING,
                        freqHz = freq,
                        gainDb = gain,
                        q = GRAPHIC_BAND_Q,
                    )
                }
            }
        }

        if (norm.toneEnabled) {
            if (abs(norm.bassDb) > 0.01f) {
                combinedBands += PeqBand(
                    enabled = true,
                    kind = FilterKind.LOW_SHELF,
                    freqHz = BASS_SHELF_HZ,
                    gainDb = norm.bassDb,
                    q = SHELF_Q,
                )
            }
            if (abs(norm.trebleDb) > 0.01f) {
                combinedBands += PeqBand(
                    enabled = true,
                    kind = FilterKind.HIGH_SHELF,
                    freqHz = TREBLE_SHELF_HZ,
                    gainDb = norm.trebleDb,
                    q = SHELF_Q,
                )
            }
        }

        if (combinedBands.isEmpty() && abs(preampDb) <= 0.01f) {
            return null
        }

        return PeqPreset(
            name = peqPreset.name,
            preampDb = preampDb,
            bands = combinedBands,
        )
    }

    fun changesAudio(
        peqEnabled: Boolean,
        peqPreset: PeqPreset,
        extras: DspToneAndGraphicState,
    ): Boolean {
        if (PcmDither.isAudiblyChanging(extras.ditherMode)) return true
        val composed = composeEffectivePreset(peqEnabled, peqPreset, extras) ?: return false
        return PeqEngine.changesAudio(composed)
    }
}
