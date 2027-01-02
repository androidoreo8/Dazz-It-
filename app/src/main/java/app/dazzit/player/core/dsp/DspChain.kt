package app.dazzit.player.core.dsp

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.ln

/**
 * Combines Parametric EQ, variable-band ISO Graphic EQ, and Bass/Treble Tone Shelves
 * into a unified biquad chain, frequency response curve, and fidelity truth check.
 */
data class DspToneAndGraphicState(
    val graphicEqEnabled: Boolean = false,
    val graphicEqBandsDb: List<Float> = DEFAULT_GRAPHIC_GAINS,
    val toneEnabled: Boolean = false,
    val bassDb: Float = 0.0f,
    val trebleDb: Float = 0.0f,
    val ditherMode: DitherMode = DitherMode.OFF,
    val ditherSettings: DitherSettings = DitherSettings(),
    val tuning432: Tuning432Settings = Tuning432Settings(),
    val tubeAmp: TubeAmpSettings = TubeAmpSettings(),
    val r2rDac: R2rDacSettings = R2rDacSettings(),
    val replayGain: ReplayGainSettings = ReplayGainSettings(),
    val crossfeed: CrossfeedLevel = CrossfeedLevel.OFF,
    val impulseActive: Boolean = false,
    val dazzmosphere: Dazzmosphere = Dazzmosphere.Off,
    val dazzhhh: DazzhhhLive? = null,
    val iso226Loudness: Iso226LoudnessSettings = Iso226LoudnessSettings(),
    val lookaheadLimiter: LookaheadLimiterSettings = LookaheadLimiterSettings(),
) {
    fun normalized(): DspToneAndGraphicState {
        val fixedBands = sanitize(graphicEqBandsDb)
        return copy(
            graphicEqBandsDb = fixedBands,
            bassDb = bassDb.coerceIn(-12.0f, 12.0f),
            trebleDb = trebleDb.coerceIn(-12.0f, 12.0f),
            tubeAmp = tubeAmp.clamped(),
            r2rDac = r2rDac.clamped(),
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

        fun sanitize(gains: List<Float>) = gains.take(64).map {
            if (it.isFinite()) it.coerceIn(-12f, 12f) else 0f
        }.ifEmpty { DEFAULT_GRAPHIC_GAINS }

        fun frequencies(size: Int): List<Float> {
            require(size in 1..64)
            if (size == 10) return GRAPHIC_EQ_FREQS_HZ
            if (size == 1) return listOf(1000f)
            return List(size) { 20f * 1000f.pow((it + .5f) / size) }
        }

        fun resize(gains: List<Float>, count: Int): List<Float> {
            val old = sanitize(gains)
            if (old.size == count) return old
            val hz = frequencies(old.size)
            return frequencies(count).map { f ->
                val hi = hz.indexOfFirst { it >= f }
                when (hi) {
                    -1 -> old.last()
                    0 -> old.first()
                    else -> {
                        val fraction = ln(f / hz[hi - 1]) / ln(hz[hi] / hz[hi - 1])
                        old[hi - 1] + fraction * (old[hi] - old[hi - 1])
                    }
                }
            }
        }

        // Pre-bundled EQ presets intentionally removed per user preference.
        val GRAPHIC_PRESETS: List<Pair<String, List<Float>>> = emptyList()
    }
}

object DspChainComposer {
    private const val BASS_SHELF_HZ = 100.0f
    private const val TREBLE_SHELF_HZ = 10_000.0f
    private const val SHELF_Q = 0.707f
    private const val GRAPHIC_BAND_Q = 1.414f

    /**
     * Composes active Parametric EQ, variable-band Graphic EQ, and Bass/Treble Tone controls
     * into an effective [PeqPreset] for unified curve display, headroom recommendation,
     * and real-time biquad execution. Returns null only when no EQ stages are active.
     */
    fun composeEffectivePreset(
        peqEnabled: Boolean,
        peqPreset: PeqPreset,
        extras: DspToneAndGraphicState,
    ): PeqPreset? {
        val norm = extras.normalized()
        val combinedBands = mutableListOf<PeqBand>()

        if (norm.graphicEqEnabled) {
            val count = norm.graphicEqBandsDb.size
            val ratio = 1000f.pow(1f / count)
            val bandQ = when (count) {
                1 -> 0.05f
                10 -> GRAPHIC_BAND_Q
                else -> kotlin.math.sqrt(ratio) / (ratio - 1f)
            }
            DspToneAndGraphicState.frequencies(count).forEachIndexed { idx, freq ->
                val gain = norm.graphicEqBandsDb[idx]
                if (abs(gain) > 0.01f) {
                    combinedBands += PeqBand(
                        enabled = true,
                        kind = FilterKind.PEAKING,
                        freqHz = freq,
                        gainDb = gain,
                        q = bandQ,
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

        val base = if (peqEnabled) peqPreset else PeqPreset(peqPreset.name, 0f, emptyList())
        return base.withSharedBands(combinedBands)
    }

    private fun PeqPreset.withSharedBands(shared: List<PeqBand>): PeqPreset? {
        val left = bands.filter { it.enabled } + shared
        val right = if (dualChannel) rightBands.filter { it.enabled } + shared else emptyList()
        if (left.isEmpty() && right.isEmpty() && preampDb == 0f && trimForChannel(0) == 0f && trimForChannel(1) == 0f) {
            return null
        }
        return copy(bands = left, rightBands = right)
    }

    /**
     * Merges live overlay filter bands (EasyEQ & Speaker AutoEQ) onto the composed preset
     * with optional negative headroom protection so boosted bands never clip playback.
     */
    fun mergeOverlayBands(
        base: PeqPreset?,
        extraBands: List<PeqBand>,
        applyLimiterHeadroom: Boolean = true,
        label: String = "Composed",
    ): PeqPreset? {
        if (extraBands.isEmpty()) return base
        val maxBoost = if (applyLimiterHeadroom) {
            extraBands.maxOfOrNull { it.gainDb.coerceAtLeast(0f) } ?: 0f
        } else {
            0f
        }
        val preampDb = (base?.preampDb ?: 0f) - (maxBoost * 0.85f)
        return (base ?: PeqPreset(label, 0f, emptyList()))
            .copy(preampDb = preampDb)
            .withSharedBands(extraBands.filter { it.enabled })
    }

    fun changesAudio(
        peqEnabled: Boolean,
        peqPreset: PeqPreset,
        extras: DspToneAndGraphicState,
    ): Boolean {
        if (!PureModeGate.allowsProcessing) return false
        if (nonEqActive(extras)) return true
        val composed = composeEffectivePreset(peqEnabled, peqPreset, extras) ?: return false
        return PeqEngine.changesAudio(composed)
    }

    fun nonEqActive(extras: DspToneAndGraphicState): Boolean {
        if (!PureModeGate.allowsProcessing) return false
        if (PcmDither.isAudiblyChanging(extras.ditherSettings)) return true
        if (PcmDither.isAudiblyChanging(extras.ditherMode)) return true
        if (extras.tuning432.enabled) return true
        if (extras.tubeAmp.isAudiblyChanging()) return true
        if (extras.r2rDac.isAudiblyChanging()) return true
        if (extras.dazzhhh != null) return true
        if (extras.dazzmosphere.enabled || extras.crossfeed != CrossfeedLevel.OFF || extras.impulseActive) return true
        if (PcmEffects.isIso226Active(extras.iso226Loudness)) return true
        if (extras.lookaheadLimiter.enabled) return true
        return extras.replayGain.isActive()
    }
}
