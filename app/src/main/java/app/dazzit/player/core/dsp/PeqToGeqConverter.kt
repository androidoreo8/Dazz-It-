package app.dazzit.player.core.dsp

import java.util.Locale
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

data class PeqToGeqResult(
    val freqsHz: List<Float>,
    val gainsDb: List<Float>,
    val preampDb: Float,
    val qValue: Float,
    val exportText: String,
)

/**
 * Clean-room parametric EQ -> graphic EQ converter & compatibility-rounded exporter.
 * Samples the summed biquad magnitude response at standard ISO octave (10-band) or
 * third-octave (31-band) centers, rounds gains cleanly for third-party EQ apps, and
 * preserves safe negative preamp headroom.
 */
object PeqToGeqConverter {
    val ISO_10_BAND_HZ = listOf(31.5f, 63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val ISO_31_BAND_HZ = listOf(
        20f, 25f, 31.5f, 40f, 50f, 63f, 80f, 100f, 125f, 160f,
        200f, 250f, 315f, 400f, 500f, 630f, 800f, 1000f, 1250f, 1600f,
        2000f, 2500f, 3150f, 4000f, 5000f, 6300f, 8000f, 10000f, 12500f, 16000f, 20000f,
    )

    private fun roundToDecimals(value: Float, decimals: Int): Float {
        val factor = 10.0.pow(decimals.coerceIn(0, 3)).toFloat()
        return (value * factor).roundToInt() / factor
    }

    /**
     * Converts [bands] into a standard 10-band or 31-band graphic EQ curve by summing
     * each biquad's magnitude response (in dB) at every ISO center frequency.
     */
    fun convert(
        bands: List<ConvertedPeqBand>,
        use31Bands: Boolean = false,
        sampleRateHz: Double = 48_000.0,
        decimals: Int = 1,
    ): PeqToGeqResult {
        val freqs = if (use31Bands) ISO_31_BAND_HZ else ISO_10_BAND_HZ
        val bandsPerOct = if (use31Bands) 3.0 else 1.0
        val qVal = GeqToPeqConverter.constantQForBandsPerOctave(bandsPerOct)

        val biquads = bands.mapNotNull { b ->
            val kind = when (b.type.uppercase(Locale.US)) {
                "LSC", "LS", "LOW_SHELF" -> app.dazzit.player.core.FilterKind.LOW_SHELF
                "HSC", "HS", "HIGH_SHELF" -> app.dazzit.player.core.FilterKind.HIGH_SHELF
                else -> app.dazzit.player.core.FilterKind.PEAKING
            }
            Biquad.design(
                kind = kind,
                fs = sampleRateHz,
                f0 = b.freqHz.toDouble(),
                gainDb = b.gainDb.toDouble(),
                q = b.q.toDouble(),
            )
        }

        val gains = freqs.map { f ->
            val rawDb = biquads.sumOf { it.responseDb(sampleRateHz, f.toDouble()) }.toFloat()
            roundToDecimals(rawDb.coerceIn(-15f, 15f), decimals)
        }

        val maxBoost = gains.maxOfOrNull { max(0f, it) } ?: 0f
        val preamp = if (maxBoost > 0.05f) roundToDecimals(-(maxBoost + 0.5f), decimals) else 0f
        val fmt = "%.${decimals.coerceIn(0, 3)}f"
        val sb = StringBuilder()
        sb.append(String.format(Locale.US, "Preamp: $fmt dB\n", preamp))
        sb.append("GraphicEQ: ")
        sb.append(
            freqs.zip(gains).joinToString("; ") { (f, g) ->
                val fStr = if (f % 1f == 0f) f.toInt().toString() else String.format(Locale.US, "%.1f", f)
                String.format(Locale.US, "%s $fmt", fStr, g)
            },
        )
        sb.append('\n')
        return PeqToGeqResult(
            freqsHz = freqs,
            gainsDb = gains,
            preampDb = preamp,
            qValue = roundToDecimals(qVal, 2),
            exportText = sb.toString(),
        )
    }

    /** Formats any parametric EQ bands with compatibility-safe rounding (default 1 decimal). */
    fun formatRoundedApo(
        bands: List<ConvertedPeqBand>,
        preampDb: Float,
        decimals: Int = 1,
    ): String {
        val d = decimals.coerceIn(0, 3)
        val fmt = "%.${d}f"
        val sb = StringBuilder()
        sb.append(String.format(Locale.US, "Preamp: $fmt dB\n", roundToDecimals(preampDb, d)))
        bands.forEachIndexed { idx, b ->
            sb.append(
                String.format(
                    Locale.US,
                    "Filter %d: ON %s Fc %.0f Hz Gain $fmt dB Q %.2f\n",
                    idx + 1,
                    b.type.uppercase(Locale.US),
                    b.freqHz,
                    roundToDecimals(b.gainDb, d),
                    roundToDecimals(b.q, 2),
                ),
            )
        }
        return sb.toString()
    }
}
