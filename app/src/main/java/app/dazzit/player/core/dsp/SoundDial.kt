package app.dazzit.player.core.dsp

import app.dazzit.player.core.EasyEqRouteProfile
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

// Broad shelves add weight or air without a resonant edge. Bells distinguish kick
// from sub-bass, bring speech forward, or take the edge off the presence region.
enum class SoundIntent(val label: String, val kind: FilterKind, val hz: Float, val db: Float, val q: Float) {
    FULLER("Fuller", FilterKind.LOW_SHELF, 105f, 5f, .707f),
    PUNCHIER("Punchier", FilterKind.PEAKING, 145f, 4f, 1.1f),
    VOCAL("Vocal Forward", FilterKind.PEAKING, 1900f, 3.5f, .82f),
    SOFTER("Softer", FilterKind.PEAKING, 5200f, -4f, .75f),
    AIRIER("Airier", FilterKind.HIGH_SHELF, 9500f, 4f, .707f);

    fun band(strength: Int, rate: Int): PeqBand? {
        if (strength <= 0) return null
        // Keep the transition inside the passband even on narrow-band PCM.
        return PeqBand(true, kind, minOf(hz, rate * .4f), db * strength.coerceAtMost(100) / 100f, q)
    }
}

@Serializable
data class DialFilter(val kind: String, val hz: Float, val gain: Float, val q: Float) {
    fun valid() = kind in setOf("PEAKING", "LOW_SHELF", "HIGH_SHELF") &&
        hz in 1f..28000f && gain in -12f..12f && q in .05f..40f
}

// A route owns a separate copy. Manual profiles, the source dial and its moods stay intact.
@Serializable
data class SoundCopy(
    val rate: Int,
    val preamp: Float,
    val filters: List<DialFilter> = emptyList(),
    val graphic: List<Float> = emptyList(),
) {
    val isGraphic get() = graphic.isNotEmpty()
    fun valid() = rate in 8000..768000 && preamp in -100f..0f &&
        filters.size <= 12 && filters.all { it.valid() } &&
        (graphic.isEmpty() || (filters.isEmpty() && graphic.size == 10 && graphic.all { it in -12f..12f }))

    fun bands(fs: Int): List<PeqBand> = if (isGraphic) {
        SoundDial.graphicBands(graphic, fs)
    } else filters.filter { it.hz < fs * .5f }.map {
        PeqBand(true, FilterKind.valueOf(it.kind), it.hz, it.gain, it.q)
    }
}

data class DialConversion(val copy: SoundCopy, val rmsDb: Float, val peakDb: Float)

object SoundDial {
    fun rate(hz: Int?) = hz?.takeIf { it in 8000..768000 } ?: 48000

    internal fun graphicBands(gains: List<Float>, rate: Int) =
        DspChainComposer.composeEffectivePreset(false, PeqPreset("GEQ", 0f, emptyList()),
            DspToneAndGraphicState(graphicEqEnabled = true, graphicEqBandsDb = gains))
            ?.bands.orEmpty().filter { it.freqHz < rate * .5f }

    fun source(profile: EasyEqRouteProfile, rate: Int): PeqPreset {
        val legacy = profile.sourceBands(rate)
        val base = DspChainComposer.mergeOverlayBands(null, legacy, profile.outputLimiter, "EasyEQ")
        return apply(base, profile, rate) ?: PeqPreset("Off", 0f, emptyList())
    }

    // Roundoff at DC/Nyquist on a cut can look like a tiny boost. It must
    // neither engage the safety margin nor scale an entire cut down to zero.
    private const val PEAK_EPSILON_DB = .0001f

    private fun ceiling(preset: PeqPreset, rate: Int): Float {
        val perChannel = PeqEngine.recommendedPreampDb(preset, rate)
        if (!preset.dualChannel) return perChannel
        // RustFidelityBridge currently serializes L + R as one mono cascade.
        // Budget for that topology too, without changing either manual channel.
        val mono = PeqPreset(preset.name, 0f, preset.nativeBands())
        return minOf(perChannel, PeqEngine.recommendedPreampDb(mono, rate))
    }

    // Keep repeated volume/status syncs from redesigning the filters and
    // resetting the fallback processor (which compares presets by identity).
    private data class Cache(val base: PeqPreset?, val profile: EasyEqRouteProfile, val rate: Int, val output: PeqPreset)
    @Volatile private var recent: Cache? = null

    fun apply(base: PeqPreset?, profile: EasyEqRouteProfile, rate: Int): PeqPreset? {
        val copy = profile.activeCopy
        if (copy == null && profile.strength == 0) return base
        recent?.let { if (it.base == base && it.profile == profile && it.rate == rate) return it.output }
        val bands = copy?.bands(rate) ?: listOfNotNull(profile.intent.band(profile.strength, rate))
        if (bands.isEmpty() && (copy?.preamp ?: 0f) == 0f) return base
        val dry = base ?: PeqPreset("Sound Dial", 0f, emptyList())
        val merged = DspChainComposer.mergeOverlayBands(dry, bands, false) ?: dry
        val wet = if (merged.dualChannel) merged.copy(easyEqTail = dry.easyEqTail + bands.size) else merged
        // Compare at identical preamp. This is peak headroom, not perceived loudness.
        val safe = minOf(ceiling(dry, rate), ceiling(wet, rate))
        val preamp = minOf(dry.preampDb, copy?.preamp ?: 0f, if (safe < -PEAK_EPSILON_DB) safe - .5f else 0f)
        val output = (if (copy == null && profile.baseline) dry else wet).copy(preampDb = preamp)
        recent = Cache(base, profile, rate, output)
        return output
    }

    fun convert(profile: EasyEqRouteProfile, rate: Int, graphic: Boolean): DialConversion {
        val source = source(profile.copy(useCopy = false), rate)
        val target = PeqEngine.Response(source, rate)
        if (!graphic) {
            val filters = source.bands.map { DialFilter(it.kind.name, it.freqHz, it.gainDb, it.q) }
            // Older moods alone can have less headroom than a new copy.
            // Show the actual preamp change before Apply, even for matching filters.
            val template = SoundCopy(rate, source.preampDb, filters)
            val output = apply(null, profile.copy(useCopy = true, converted = template), rate)
            val preamp = output?.preampDb ?: 0f
            val delta = abs(preamp - source.preampDb)
            return DialConversion(template.copy(preamp = preamp), delta, delta)
        }
        // Coordinate descent over actual constant-Q sections. Re-evaluate each
        // nonlinear RBJ section after the update rather than summing label gains.
        val grid = List(161) { 20f * (minOf(20000f, rate * .48f) / 20f).pow(it / 160f) }
        val residual = FloatArray(grid.size) { target.responseDbForChannel(0, grid[it]) - source.preampDb }
        val gains = MutableList(10) { 0f }
        val basis = graphicBands(List(10) { 1f }, rate)
        fun curve(band: PeqBand, gain: Float): FloatArray {
            val response = PeqEngine.Response(PeqPreset("Fit", 0f, listOf(band.copy(gainDb = gain))), rate)
            return FloatArray(grid.size) { response.responseDbForChannel(0, grid[it]) }
        }
        val shapes = basis.map { curve(it, 1f) }
        repeat(6) {
            basis.forEachIndexed { i, band ->
                val shape = shapes[i]
                var dot = 0f
                var norm = 0f
                for (j in grid.indices) {
                    dot += residual[j] * shape[j]
                    norm += shape[j] * shape[j]
                }
                val next = (gains[i] + dot / norm.coerceAtLeast(.001f)).coerceIn(-12f, 12f)
                    .let { if (abs(it) <= .01f) 0f else it }
                if (next != gains[i]) {
                    val old = curve(band, gains[i])
                    val new = curve(band, next)
                    for (j in grid.indices) residual[j] += old[j] - new[j]
                    gains[i] = next
                }
            }
        }
        // A narrow GEQ peak can force excessive broadband attenuation. Keep
        // the fitted peak within the target budget, then measure the final chain.
        val targetPeak = -PeqEngine.recommendedPreampDb(source, rate)
        val fitPeak = -PeqEngine.recommendedPreampDb(PeqPreset("GEQ", 0f, graphicBands(gains, rate)), rate)
        if (fitPeak > targetPeak + PEAK_EPSILON_DB) {
            val scale = if (targetPeak <= PEAK_EPSILON_DB) 0f else targetPeak / fitPeak
            for (i in gains.indices) if (gains[i] > 0f) gains[i] *= scale
        }
        val preset = PeqPreset("GEQ", 0f, graphicBands(gains, rate))
        val safe = PeqEngine.recommendedPreampDb(preset, rate)
        val preamp = minOf(source.preampDb, if (safe < -PEAK_EPSILON_DB) safe - .5f else 0f)
        val actual = PeqEngine.Response(preset.copy(preampDb = preamp), rate)
        val error = grid.map { abs(target.responseDbForChannel(0, it) - actual.responseDbForChannel(0, it)) }
        return DialConversion(SoundCopy(rate, preamp, graphic = gains.toList()),
            sqrt(error.map { it * it }.average()).toFloat(), error.max())
    }
}

internal fun EasyEqRouteProfile.sourceBands(rate: Int) = buildList<PeqBand> {
    if (activeCopy != null) return@buildList
    if (enabled) {
        if (abs(bassDepth) > 0.01f) {
            add(PeqBand(true, FilterKind.LOW_SHELF, 90f, bassDepth * 7.5f, 0.707f))
        }
        if (abs(clarityAir) > 0.01f) {
            add(PeqBand(true, FilterKind.PEAKING, 2800f, clarityAir * 4.5f, 1.0f))
            add(PeqBand(true, FilterKind.HIGH_SHELF, 9500f, clarityAir * 3.5f, 0.707f))
        }
        if (abs(roomWidth) > 0.01f) {
            add(PeqBand(true, FilterKind.PEAKING, 420f, -1.2f * roomWidth, 1.1f))
            add(PeqBand(true, FilterKind.HIGH_SHELF, 11000f, 2.5f * roomWidth, 0.707f))
        }
        if (abs(loudnessComfort) > 0.01f) {
            add(PeqBand(true, FilterKind.LOW_SHELF, 70f, 3.5f * loudnessComfort, 0.707f))
            add(PeqBand(true, FilterKind.HIGH_SHELF, 10000f, 2.0f * loudnessComfort, 0.707f))
        }
        if (loudnessLevelingAgc) {
            // Gentle loudness-leveling vocal presence & peak-taming contour.
            add(PeqBand(true, FilterKind.PEAKING, 1800f, 1.5f, 0.9f))
            add(PeqBand(true, FilterKind.HIGH_SHELF, 12000f, -1.0f, 0.707f))
        }
    }
}.filter { it.freqHz < rate * .5f }

internal fun SoundCopy.exportText() = buildString {
    appendLine("Preamp: $preamp dB")
    if (isGraphic) {
        append("GraphicEQ: ")
        append(DspToneAndGraphicState.GRAPHIC_EQ_FREQS_HZ.zip(graphic).joinToString("; ") { (f, g) -> "$f $g" })
    } else if (filters.isEmpty()) {
        // The existing APO importer requires at least one filter.
        appendLine("Filter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1")
    } else bands(rate).forEachIndexed { i, band ->
        appendLine("Filter ${i + 1}: ON ${band.kind.code} Fc ${band.freqHz} Hz Gain ${band.gainDb} dB Q ${band.q}")
    }
}.trimEnd()
