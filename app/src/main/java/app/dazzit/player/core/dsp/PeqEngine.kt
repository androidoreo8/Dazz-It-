package app.dazzit.player.core.dsp

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Parametric EQ: AutoEq / Equalizer APO text import/export, real-time processor,
 * and frequency response curve calculation.
 */
object PeqEngine {
    const val MAX_BANDS: Int = 64
    private const val MAX_ABS_GAIN_DB: Float = 40.0f
    private val DEFAULT_Q: Float = (1.0 / sqrt(2.0)).toFloat()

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

    private fun kindFromCode(code: String): FilterKind? = when (code.uppercase(Locale.US)) {
        "PK", "PEQ" -> FilterKind.PEAKING
        "LS", "LSC", "LSQ" -> FilterKind.LOW_SHELF
        "HS", "HSC", "HSQ" -> FilterKind.HIGH_SHELF
        "LP", "LPQ" -> FilterKind.LOW_PASS
        "HP", "HPQ" -> FilterKind.HIGH_PASS
        "BP" -> FilterKind.BAND_PASS
        "NO" -> FilterKind.NOTCH
        else -> null
    }

    private fun parseChannelSide(rawValue: String): String {
        val normalized = rawValue.trim().uppercase(Locale.US)
        return when {
            normalized == "L" || normalized == "LEFT" -> "L"
            normalized == "R" || normalized == "RIGHT" -> "R"
            else -> "ALL"
        }
    }

    fun parseText(name: String, text: String): PeqPreset {
        var preampDb = 0.0f
        var currentSide = "ALL"
        var leftBandCount = 0
        var rightBandCount = 0
        val bands = mutableListOf<PeqBand>()
        val whitespaceRegex = Regex("\\s+")

        text.lines().forEachIndexed { idx, raw ->
            val line = raw.trim().trimStart('\uFEFF')
            val lineno = idx + 1
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val lower = line.lowercase(Locale.US)

            if (lower.startsWith("channel")) {
                val afterColon = line.substringAfter(':', "").trim()
                val rawChannel = if (afterColon.isNotEmpty()) {
                    afterColon
                } else {
                    line.split(whitespaceRegex).drop(1).joinToString(" ")
                }
                currentSide = parseChannelSide(rawChannel)
                return@forEachIndexed
            }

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
                val kind = kindFromCode(tokens[1])
                    ?: err("line $lineno: unsupported filter type ${tokens[1]}")
                val freqHz = numberAfter(tokens, "Fc")
                    ?: err("line $lineno: missing Fc")
                val gainDb = numberAfter(tokens, "Gain") ?: 0.0f
                val q = numberAfter(tokens, "Q") ?: DEFAULT_Q

                if (freqHz !in 10.0f..40_000.0f) {
                    err("line $lineno: frequency out of range")
                }
                if (!gainDb.isFinite() || abs(gainDb) > MAX_ABS_GAIN_DB) {
                    err("line $lineno: gain out of range")
                }
                if (!q.isFinite() || q !in 0.05f..100.0f) {
                    err("line $lineno: Q out of range")
                }
                val appliesToLeft = currentSide == "ALL" || currentSide == "L"
                val appliesToRight = currentSide == "ALL" || currentSide == "R"
                if ((appliesToLeft && leftBandCount >= MAX_BANDS) || (appliesToRight && rightBandCount >= MAX_BANDS)) {
                    err("too many filters (max $MAX_BANDS per channel)")
                }
                if (appliesToLeft) leftBandCount++
                if (appliesToRight) rightBandCount++
                bands.add(
                    PeqBand(
                        enabled = enabled,
                        kind = kind,
                        freqHz = freqHz,
                        gainDb = gainDb,
                        q = q,
                        side = currentSide,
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
        val hasSplitChannels = preset.bands.any { it.side != "ALL" }
        var activeSide: String? = null
        preset.bands.forEachIndexed { index, b ->
            if (hasSplitChannels && b.side != activeSide) {
                append("Channel: ${b.side}\n")
                activeSide = b.side
            }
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

    private fun designed(preset: PeqPreset, fs: Double, sideFilter: String? = null): List<Biquad> =
        preset.bands
            .asSequence()
            .filter { b ->
                b.enabled && (sideFilter == null || b.side == "ALL" || b.side == sideFilter)
            }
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
        val hasSplit = preset.bands.any { it.side != "ALL" }
        val channelFilterSets = if (hasSplit) {
            listOf(designed(preset, fs, "L"), designed(preset, fs, "R"))
        } else {
            listOf(designed(preset, fs))
        }
        val top = min(fs * 0.5, 20_000.0)
        var peak = 0.0
        for (filters in channelFilterSets) {
            for (i in 0..400) {
                val f = 20.0 * (top / 20.0).pow(i.toDouble() / 400.0)
                var sum = 0.0
                for (b in filters) {
                    sum += b.responseDb(fs, f)
                }
                if (sum > peak) peak = sum
            }
        }
        return (-peak).toFloat()
    }

    val builtInPresets: List<PeqPreset> = listOf(
        PeqPreset(
            name = "Reference Flat (Bit-Safe)",
            preampDb = 0.0f,
            bands = listOf(
                PeqBand(true, FilterKind.LOW_SHELF, 105f, 0.0f, 0.71f),
                PeqBand(true, FilterKind.PEAKING, 1000f, 0.0f, 1.0f),
                PeqBand(true, FilterKind.HIGH_SHELF, 10000f, 0.0f, 0.71f),
            ),
        ),
        parseText(
            name = "Harman IEM Target",
            text = """
                Preamp: -4.2 dB
                Filter 1: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.70
                Filter 2: ON PK Fc 220 Hz Gain -1.8 dB Q 1.20
                Filter 3: ON PK Fc 1600 Hz Gain 2.4 dB Q 1.40
                Filter 4: ON PK Fc 3200 Hz Gain 3.0 dB Q 1.80
                Filter 5: ON HSC Fc 10000 Hz Gain -1.5 dB Q 0.70
            """.trimIndent(),
        ),
        parseText(
            name = "Warm Analog Tilt",
            text = """
                Preamp: -2.5 dB
                Filter 1: ON LSC Fc 140 Hz Gain 2.5 dB Q 0.71
                Filter 2: ON PK Fc 3500 Hz Gain -1.5 dB Q 1.10
                Filter 3: ON HSC Fc 9500 Hz Gain -2.0 dB Q 0.71
            """.trimIndent(),
        ),
    )
}

/**
 * Real-time interleaved float PCM processor.
 */
class PeqProcessor(
    preset: PeqPreset,
    sampleRate: Int,
    channels: Int,
) {
    private val channelCount: Int = channels.coerceAtLeast(1)
    private val channelFilters: Array<List<Biquad>> = Array(channelCount) { ch ->
        preset.bands
            .filter { b ->
                b.enabled && (
                    b.side == "ALL" ||
                        (ch == 0 && b.side == "L") ||
                        (ch == 1 && b.side == "R")
                    )
            }
            .mapNotNull { b ->
                Biquad.design(
                    kind = b.kind,
                    fs = sampleRate.toDouble(),
                    f0 = b.freqHz.toDouble(),
                    gainDb = b.gainDb.toDouble(),
                    q = b.q.toDouble(),
                )
            }
    }
    private val states: Array<Array<BiquadState>> =
        Array(channelCount) { ch -> Array(channelFilters[ch].size) { BiquadState() } }
    private val preamp: Float = 10.0f.pow(preset.preampDb / 20.0f)

    fun processInterleaved(samples: FloatArray, sampleCount: Int = samples.size) {
        val usable = sampleCount - (sampleCount % channelCount)
        var i = 0
        while (i < usable) {
            for (ch in 0 until channelCount) {
                var x = samples[i + ch] * preamp
                val chFilters = channelFilters[ch]
                val chStates = states[ch]
                for (fIdx in chFilters.indices) {
                    x = chStates[fIdx].process(chFilters[fIdx], x)
                }
                samples[i + ch] = softLimitSample(x)
            }
            i += channelCount
        }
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
