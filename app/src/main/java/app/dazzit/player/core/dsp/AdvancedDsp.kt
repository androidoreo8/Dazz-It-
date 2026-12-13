package app.dazzit.player.core.dsp

import app.dazzit.player.core.EqChannel
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.TextureMode
import uniffi.dazzit_core.FitOptions
import uniffi.dazzit_core.Player
import uniffi.dazzit_core.fitEqualizer
import uniffi.dazzit_core.graphicEq
import uniffi.dazzit_core.measurementCurve
import uniffi.dazzit_core.PeqPreset as NativePreset

object AdvancedDsp {
    private fun NativePreset.model(channel: EqChannel) = PeqPreset(name, preampDb, bands.map {
        PeqBand(it.enabled, FilterKind.valueOf(it.kind.name), it.freqHz, it.gainDb, it.q, channel)
    })

    fun graphic(gains: List<Float>) = graphicEq(gains).model(EqChannel.ALL)

    /** CPU work for a background dispatcher. Inputs are measurement text, never URLs. */
    fun fit(left: String, right: String?, target: String, options: FitOptions): PeqPreset {
        require(right == null || options.bands <= (PeqEngine.MAX_BANDS / 2).toUInt()) {
            "Use at most 32 bands per side in a combined preset"
        }
        val goal = measurementCurve(target)
        fun solve(text: String) = fitEqualizer(measurementCurve(text), goal, options).preset
        val a = solve(left)
        if (right == null) return a.model(EqChannel.ALL)
        val b = solve(right)
        return PeqPreset("Stereo AutoEQ", minOf(a.preampDb, b.preampDb),
            a.model(EqChannel.L).bands + b.model(EqChannel.R).bands)
    }

    internal fun channel(preset: PeqPreset, side: EqChannel) =
        preset.bands.filter { it.channel == EqChannel.ALL || it.channel == side }

    private fun PeqPreset.native(side: EqChannel) = NativePreset(name, preampDb, channel(this, side).map {
        uniffi.dazzit_core.PeqBand(it.enabled, uniffi.dazzit_core.FilterKind.valueOf(it.kind.name),
            it.freqHz, it.gainDb, it.q)
    })

    internal fun apply(player: Player, preset: PeqPreset?) {
        if (preset != null && preset.bands.any { it.channel != EqChannel.ALL }) {
            player.setStereoEq(preset.native(EqChannel.L), preset.native(EqChannel.R))
        } else {
            player.setEq(preset?.native(EqChannel.ALL))
        }
        val texture = preset?.texture?.takeUnless { it.mode == TextureMode.OFF }
        player.setTexture(texture?.mode == TextureMode.VINYL,
            (texture?.tone ?: 0).toUByte(), (texture?.grain ?: 0).toUByte())
    }
}
