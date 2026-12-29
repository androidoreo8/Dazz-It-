package app.dazzit.player.core.dsp

import app.dazzit.player.core.FilterKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Biquad filters using the public-domain "RBJ Audio EQ Cookbook" formulas.
 * Math is done in Double (f64) for accuracy; audio samples stay Float (f32).
 */
data class Biquad(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
) {
    /** Magnitude response in dB at [freq] for sample rate [fs]. */
    fun responseDb(fs: Double, freq: Double): Double {
        val w = 2.0 * PI * freq / fs
        val s1 = sin(w)
        val c1 = cos(w)
        val s2 = sin(2.0 * w)
        val c2 = cos(2.0 * w)

        val nr = b0 + b1 * c1 + b2 * c2
        val ni = -(b1 * s1 + b2 * s2)
        val dr = 1.0 + a1 * c1 + a2 * c2
        val di = -(a1 * s1 + a2 * s2)

        val num = nr * nr + ni * ni
        val den = dr * dr + di * di
        return 10.0 * log10(max(num / den, 1e-300))
    }

    companion object {
        fun design(
            kind: FilterKind,
            fs: Double,
            f0: Double,
            gainDb: Double,
            q: Double,
        ): Biquad? {
            if (!(fs.isFinite() && f0.isFinite() && gainDb.isFinite() && q.isFinite())) {
                return null
            }
            if (f0 <= 0.0 || f0 >= fs * 0.5 || q <= 0.0) {
                return null
            }
            val w0 = 2.0 * PI * f0 / fs
            val sinW = sin(w0)
            val cosW = cos(w0)
            val alpha = sinW / (2.0 * q)
            val a = 10.0.pow(gainDb / 40.0)
            val sqA2Alpha = 2.0 * sqrt(a) * alpha

            val b0: Double
            val b1: Double
            val b2: Double
            val a0: Double
            val a1: Double
            val a2: Double

            when (kind) {
                FilterKind.PEAKING -> {
                    b0 = 1.0 + alpha * a
                    b1 = -2.0 * cosW
                    b2 = 1.0 - alpha * a
                    a0 = 1.0 + alpha / a
                    a1 = -2.0 * cosW
                    a2 = 1.0 - alpha / a
                }
                FilterKind.LOW_SHELF -> {
                    b0 = a * ((a + 1.0) - (a - 1.0) * cosW + sqA2Alpha)
                    b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)
                    b2 = a * ((a + 1.0) - (a - 1.0) * cosW - sqA2Alpha)
                    a0 = (a + 1.0) + (a - 1.0) * cosW + sqA2Alpha
                    a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW)
                    a2 = (a + 1.0) + (a - 1.0) * cosW - sqA2Alpha
                }
                FilterKind.HIGH_SHELF -> {
                    b0 = a * ((a + 1.0) + (a - 1.0) * cosW + sqA2Alpha)
                    b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)
                    b2 = a * ((a + 1.0) + (a - 1.0) * cosW - sqA2Alpha)
                    a0 = (a + 1.0) - (a - 1.0) * cosW + sqA2Alpha
                    a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW)
                    a2 = (a + 1.0) - (a - 1.0) * cosW - sqA2Alpha
                }
                FilterKind.LOW_PASS -> {
                    b0 = (1.0 - cosW) / 2.0
                    b1 = 1.0 - cosW
                    b2 = (1.0 - cosW) / 2.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW
                    a2 = 1.0 - alpha
                }
                FilterKind.HIGH_PASS -> {
                    b0 = (1.0 + cosW) / 2.0
                    b1 = -(1.0 + cosW)
                    b2 = (1.0 + cosW) / 2.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW
                    a2 = 1.0 - alpha
                }
                FilterKind.NOTCH -> {
                    b0 = 1.0
                    b1 = -2.0 * cosW
                    b2 = 1.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW
                    a2 = 1.0 - alpha
                }
                FilterKind.BAND_PASS -> {
                    b0 = alpha
                    b1 = 0.0
                    b2 = -alpha
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW
                    a2 = 1.0 - alpha
                }
            }

            return Biquad(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0,
            )
        }
    }
}

/** Per-channel filter memory (transposed direct form II). */
class BiquadState {
    private var z1: Double = 0.0
    private var z2: Double = 0.0

    fun process(f: Biquad, x: Float): Float {
        val xd = x.toDouble()
        val y = f.b0 * xd + z1
        z1 = f.b1 * xd - f.a1 * y + z2
        z2 = f.b2 * xd - f.a2 * y
        return y.toFloat()
    }

    /** The same as [process] for every [step]th sample, with the filter kept in local variables. */
    fun processRun(f: Biquad, samples: FloatArray, from: Int, until: Int, step: Int) {
        val b0 = f.b0
        val b1 = f.b1
        val b2 = f.b2
        val a1 = f.a1
        val a2 = f.a2
        var s1 = z1
        var s2 = z2
        var i = from
        while (i < until) {
            val xd = samples[i].toDouble()
            val y = b0 * xd + s1
            s1 = b1 * xd - a1 * y + s2
            s2 = b2 * xd - a2 * y
            samples[i] = y.toFloat()
            i += step
        }
        z1 = s1
        z2 = s2
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }
}
