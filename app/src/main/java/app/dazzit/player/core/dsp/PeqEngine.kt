package app.dazzit.player.core.dsp

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

/**
 * Parametric EQ: AutoEq / Equalizer APO text import/export, real-time processor,
 * and frequency response curve calculation.
 */
object PeqEngine {
    const val MAX_BANDS: Int = 64
    const val MIN_FREQ_HZ: Float = 1.0f
    const val MAX_FREQ_HZ: Float = 28_000.0f
    const val MIN_Q: Float = 0.05f
    const val MAX_Q: Float = 40.0f
    const val MAX_UI_GAIN_DB: Float = 30.0f
    internal const val MAX_ABS_GAIN_DB: Float = 40.0f
    val DEFAULT_Q: Float = 1.41f

    private fun err(msg: String): Nothing = throw DazzitException.InvalidPreset(msg)

    private fun numberAfter(tokens: List<String>, key: String): Float? {
        val idx = tokens.indexOfFirst { it.equals(key, ignoreCase = true) }
        if (idx == -1) return null
        val raw = tokens.getOrNull(idx + 1) ?: err("missing value after $key")
        val cleaned = raw
            .replace("Hz", "", ignoreCase = true)
            .replace("dB", "", ignoreCase = true)
            .replace(',', '.')
        return cleaned.toFloatOrNull()
            ?: err("bad number after $key: $raw")
    }

    internal fun kindFromCode(code: String): FilterKind? = when (
        code.uppercase(Locale.US).replace("_", "").replace("-", "").replace(" ", "")
    ) {
        "PK", "PEQ", "PEAK", "PEAKING", "BELL" -> FilterKind.PEAKING
        "LS", "LSC", "LSQ", "LOWSHELF" -> FilterKind.LOW_SHELF
        "HS", "HSC", "HSQ", "HIGHSHELF" -> FilterKind.HIGH_SHELF
        "LP", "LPQ", "LOWPASS" -> FilterKind.LOW_PASS
        "HP", "HPQ", "HIGHPASS" -> FilterKind.HIGH_PASS
        "BP", "BANDPASS" -> FilterKind.BAND_PASS
        "NO", "NOTCH" -> FilterKind.NOTCH
        else -> null
    }

    fun parseText(name: String, text: String): PeqPreset {
        var preampDb = 0.0f
        val bands = mutableListOf<PeqBand>()
        val whitespaceRegex = Regex("\\s+")

        text.lines().forEachIndexed { idx, raw ->
            val line = raw.trim().trimStart('\uFEFF')
            val lineno = idx + 1
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val lower = line.lowercase(Locale.US)

            if (lower.startsWith("preamp")) {
                val afterColon = line.substringAfter(':', line)
                val tokens = afterColon.trim().split(whitespaceRegex).filter { it.isNotEmpty() }
                val rawNum = if (tokens.firstOrNull()?.lowercase(Locale.US)?.startsWith("preamp") == true) {
                    tokens.getOrNull(1)
                } else {
                    tokens.firstOrNull()
                } ?: err("line $lineno: missing preamp value")
                preampDb = rawNum.replace("dB", "", ignoreCase = true).replace(',', '.').toFloatOrNull()
                    ?: err("line $lineno: bad preamp value $rawNum")
                if (!preampDb.isFinite() || abs(preampDb) > MAX_ABS_GAIN_DB) {
                    err("line $lineno: preamp out of range")
                }
                return@forEachIndexed
            }

            if (lower.startsWith("filter")) {
                val afterColon = line.substringAfter(':', "")
                val tokens = afterColon.trim().split(whitespaceRegex).filter { it.isNotEmpty() }
                if (tokens.size < 2) {
                    err("line $lineno: incomplete filter line")
                }
                val enabled = when (tokens[0].uppercase(Locale.US)) {
                    "ON" -> true
                    "OFF" -> false
                    else -> err("line $lineno: expected ON/OFF, got ${tokens[0]}")
                }
                // Unused Equalizer APO slots have no frequency or gain.
                if (!enabled && tokens[1].equals("None", ignoreCase = true)) return@forEachIndexed
                val kind = kindFromCode(tokens[1])
                    ?: err("line $lineno: unsupported filter type ${tokens[1]}")
                val freqHz = numberAfter(tokens, "Fc")
                    ?: err("line $lineno: missing Fc")
                val gainDb = numberAfter(tokens, "Gain") ?: 0.0f
                val q = numberAfter(tokens, "Q") ?: DEFAULT_Q

                if (freqHz !in MIN_FREQ_HZ..40_000.0f) {
                    err("line $lineno: frequency out of range")
                }
                if (!gainDb.isFinite() || abs(gainDb) > MAX_ABS_GAIN_DB) {
                    err("line $lineno: gain out of range")
                }
                if (!q.isFinite() || q !in MIN_Q..100.0f) {
                    err("line $lineno: Q out of range")
                }
                if (bands.size >= MAX_BANDS) {
                    err("too many filters (max $MAX_BANDS)")
                }
                bands.add(
                    PeqBand(
                        enabled = enabled,
                        kind = kind,
                        freqHz = freqHz,
                        gainDb = gainDb,
                        q = q,
                    )
                )
            }
        }

        if (bands.isEmpty()) {
            err("no filters found")
        }
        return PeqPreset(name = name, preampDb = preampDb, bands = bands)
    }

    fun toText(preset: PeqPreset): String = buildString {
        append(String.format(Locale.US, "Preamp: %.1f dB\n", preset.preampDb))
        preset.bands.forEachIndexed { index, b ->
            val freqStr = if (b.freqHz % 1.0f == 0.0f) {
                b.freqHz.toInt().toString()
            } else {
                String.format(Locale.US, "%.1f", b.freqHz)
            }
            append(
                String.format(
                    Locale.US,
                    "Filter %d: %s %s Fc %s Hz Gain %.1f dB Q %.2f\n",
                    index + 1,
                    if (b.enabled) "ON" else "OFF",
                    b.kind.code,
                    freqStr,
                    b.gainDb,
                    b.q,
                )
            )
        }
    }

    fun changesAudio(preset: PeqPreset): Boolean {
        if (preset.preampDb != 0.0f) return true
        return preset.bands.any { b ->
            b.enabled && (
                b.gainDb != 0.0f ||
                    (b.kind != FilterKind.PEAKING && b.kind != FilterKind.LOW_SHELF && b.kind != FilterKind.HIGH_SHELF)
                )
        }
    }

    private fun designed(preset: PeqPreset, fs: Double): List<Biquad> =
        preset.bands
            .asSequence()
            .filter { it.enabled }
            .mapNotNull { b ->
                Biquad.design(
                    kind = b.kind,
                    fs = fs,
                    f0 = b.freqHz.toDouble(),
                    gainDb = b.gainDb.toDouble(),
                    q = b.q.toDouble(),
                )
            }
            .toList()

    fun responseDb(preset: PeqPreset, sampleRate: Int, freqHz: Float): Float {
        val fs = sampleRate.toDouble()
        var total = preset.preampDb.toDouble()
        for (f in designed(preset, fs)) {
            total += f.responseDb(fs, freqHz.toDouble())
        }
        return total.toFloat()
    }

    fun recommendedPreampDb(preset: PeqPreset, sampleRate: Int): Float {
        val fs = sampleRate.toDouble()
        val filters = designed(preset, fs)
        val top = fs * 0.5
        var peak = 0.0
        fun measure(f: Double) {
            var sum = 0.0
            for (b in filters) {
                sum += b.responseDb(fs, f)
            }
            if (sum > peak) peak = sum
        }
        measure(0.0)
        for (i in 0..480) measure(top.pow(i.toDouble() / 480.0))
        // High-Q boosts can lie entirely between two points of the logarithmic sweep.
        for (band in preset.bands) {
            if (band.enabled && band.freqHz < top) measure(band.freqHz.toDouble())
        }
        return (-peak).toFloat()
    }

    /**
     * Clean flat starting state for Parametric EQ.
     * Pre-bundled EQ presets are intentionally omitted per user preference; users start flat
     * or import their own AutoEq / Equalizer APO profiles.
     */
    fun flatDefault(): PeqPreset = PeqPreset(
        name = "Flat",
        preampDb = 0.0f,
        bands = listOf(
            PeqBand(true, FilterKind.LOW_SHELF, 105f, 0.0f, 0.71f),
            PeqBand(true, FilterKind.PEAKING, 1000f, 0.0f, 1.0f),
            PeqBand(true, FilterKind.HIGH_SHELF, 10000f, 0.0f, 0.71f),
        ),
    )

    val builtInPresets: List<PeqPreset> = emptyList()
}

/**
 * Real-time interleaved float PCM processor.
 */
class PeqProcessor(
    preset: PeqPreset,
    sampleRate: Int,
    channels: Int,
) {
    private val filters: Array<Biquad> = preset.bands
        .filter { it.enabled }
        .mapNotNull { b ->
            Biquad.design(
                kind = b.kind,
                fs = sampleRate.toDouble(),
                f0 = b.freqHz.toDouble(),
                gainDb = b.gainDb.toDouble(),
                q = b.q.toDouble(),
            )
        }
        .toTypedArray()
    private val channelCount: Int = channels.coerceAtLeast(1)
    private val states: Array<Array<BiquadState>> =
        Array(channelCount) { Array(filters.size) { BiquadState() } }
    private val preamp: Float = 10.0f.pow(preset.preampDb / 20.0f)

    fun processInterleaved(samples: FloatArray, sampleCount: Int = samples.size) {
        val usable = sampleCount - (sampleCount % channelCount)
        // Each filter only depends on the one before it, so running them one after another over the whole
        // block gives the same samples as running them all for each sample, for much less work.
        for (i in 0 until usable) samples[i] *= preamp
        for (ch in 0 until channelCount) {
            val chStates = states[ch]
            for (fIdx in filters.indices) {
                chStates[fIdx].processRun(filters[fIdx], samples, ch, usable, channelCount)
            }
        }
        for (i in 0 until usable) samples[i] = softLimitSample(samples[i])
    }

    companion object {
        private const val KNEE_THRESHOLD = 0.98f
        private const val KNEE_HEADROOM = 0.02f

        /**
         * Transparent peak guard: signals within [-0.98, 0.98] pass untouched;
         * peaks above 0.98 smoothly asymptotically approach 1.0 without hard clipping.
         */
        fun softLimitSample(x: Float): Float {
            if (!x.isFinite()) return 0f
            val ax = kotlin.math.abs(x)
            if (ax <= KNEE_THRESHOLD) return x
            val over = (ax - KNEE_THRESHOLD) / KNEE_HEADROOM
            val limited = KNEE_THRESHOLD + KNEE_HEADROOM * (over / (1.0f + over))
            return if (x < 0f) -limited else limited
        }
    }
}
