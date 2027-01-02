package app.dazzit.player.core.dsp

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ReplayGain & EBU R128 / ITU-R BS.1770 LUFS loudness normalization engine.
 *
 * Bit-Perfect Bypass invariant:
 * Whenever [ReplayGainMode] != [ReplayGainMode.OFF], volume normalization alters PCM
 * samples, so `DspChainComposer.changesAudio` and `rust-core/src/fidelity.rs` automatically
 * disable the "Bit-Perfect" badge (degrading truthfully to `OutputStatus.PROCESSING`).
 */
@Serializable
enum class ReplayGainMode(
    val title: String,
    val subtitle: String,
) {
    OFF("Off", "Bit-Perfect bypass"),
    TRACK("Track Gain", "Normalize each track to -18 LUFS"),
    ALBUM("Album Gain", "Preserve relative album dynamics"),
    AUTO("Smart Auto", "Album gain in album order, Track gain in shuffle");

    companion object {
        fun fromStoredName(raw: String?): ReplayGainMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OFF
    }
}

@Serializable
data class ReplayGainSettings(
    val mode: ReplayGainMode = ReplayGainMode.OFF,
    val preampDb: Float = 0.0f,
    val fallbackGainDb: Float = 0.0f,
    val preventClipping: Boolean = true,
) {
    fun isActive(): Boolean = mode != ReplayGainMode.OFF

    fun clamped(): ReplayGainSettings = copy(
        preampDb = preampDb.coerceIn(-12.0f, 12.0f),
        fallbackGainDb = fallbackGainDb.coerceIn(-12.0f, 12.0f),
    )
}

data class ReplayGainTags(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null,
)

data class LufsScanResult(
    val integratedLufs: Float,
    val samplePeak: Float,
    val recommendedTrackGainDb: Float,
)

object ReplayGainEngine {
    /** ReplayGain 2.0 / EBU R128 reference loudness target (-18.0 LUFS). */
    const val TARGET_LUFS = -18.0f

    private val GAIN_REGEX = Regex("""([+-]?\d+(?:\.\d+)?)""")

    /**
     * Parses ReplayGain / R128 metadata tag maps (case-insensitive keys from FLAC/Vorbis,
     * ID3v2 TXXX, MP4 freeform atoms, or CUE `REM` lines).
     */
    fun parseTags(rawTags: Map<String, String>): ReplayGainTags {
        val norm = rawTags.entries.associate { (k, v) -> k.trim().uppercase() to v.trim() }
        fun parseDb(vararg keys: String): Float? {
            for (key in keys) {
                val raw = norm[key] ?: continue
                if (key.startsWith("R128_")) {
                    // RFC 7845 Opus R128 gain is Q7.8 fixed-point dB relative to -23 LUFS -> +5 dB for -18 LUFS
                    val q78 = raw.toIntOrNull() ?: continue
                    return (q78 / 256.0f) + 5.0f
                }
                val match = GAIN_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                if (match != null) return match.coerceIn(-24.0f, 24.0f)
            }
            return null
        }
        fun parsePeak(vararg keys: String): Float? {
            for (key in keys) {
                val raw = norm[key] ?: continue
                val peak = raw.toFloatOrNull()
                if (peak != null && peak > 0f && peak.isFinite()) return peak.coerceIn(0.0001f, 4.0f)
            }
            return null
        }

        return ReplayGainTags(
            trackGainDb = parseDb("REPLAYGAIN_TRACK_GAIN", "TXXX:REPLAYGAIN_TRACK_GAIN", "R128_TRACK_GAIN"),
            trackPeak = parsePeak("REPLAYGAIN_TRACK_PEAK", "TXXX:REPLAYGAIN_TRACK_PEAK"),
            albumGainDb = parseDb("REPLAYGAIN_ALBUM_GAIN", "TXXX:REPLAYGAIN_ALBUM_GAIN", "R128_ALBUM_GAIN"),
            albumPeak = parsePeak("REPLAYGAIN_ALBUM_PEAK", "TXXX:REPLAYGAIN_ALBUM_PEAK"),
        )
    }

    /**
     * Resolves effective dB gain given active settings, track/album tags, and clip-protection.
     */
    fun resolveGainDb(
        settings: ReplayGainSettings,
        trackGainDb: Float? = null,
        trackPeak: Float? = null,
        albumGainDb: Float? = null,
        albumPeak: Float? = null,
        isShuffled: Boolean = false,
    ): Float {
        val safe = settings.clamped()
        if (!safe.isActive()) return 0.0f

        val preferAlbum = when (safe.mode) {
            ReplayGainMode.ALBUM -> true
            ReplayGainMode.AUTO -> !isShuffled
            ReplayGainMode.TRACK, ReplayGainMode.OFF -> false
        }

        val baseGain = if (preferAlbum) {
            albumGainDb ?: trackGainDb ?: safe.fallbackGainDb
        } else {
            trackGainDb ?: albumGainDb ?: safe.fallbackGainDb
        }
        val peak = if (preferAlbum) {
            albumPeak ?: trackPeak
        } else {
            trackPeak ?: albumPeak
        }

        var totalDb = (baseGain + safe.preampDb).coerceIn(-24.0f, 18.0f)
        if (safe.preventClipping && peak != null && peak > 0f) {
            val linear = dbToLinear(totalDb)
            if (peak * linear > 0.995f) {
                val safeLinear = (0.995f / peak).coerceIn(0.05f, 10.0f)
                totalDb = (20.0 * log10(safeLinear.toDouble())).toFloat()
            }
        }
        return totalDb
    }

    fun dbToLinear(db: Float): Float = 10.0.pow(db.toDouble() / 20.0).toFloat()

    /**
     * Computes ITU-R BS.1770-4 / EBU R128 K-weighted integrated loudness (LUFS) and sample peak
     * over interleaved float PCM samples (`-1.0..1.0`), returning recommended ReplayGain dB.
     */
    fun scanLufsInterleaved(
        samples: FloatArray,
        sampleRate: Int,
        channels: Int,
    ): LufsScanResult {
        if (samples.isEmpty() || channels <= 0 || sampleRate <= 0) {
            return LufsScanResult(integratedLufs = TARGET_LUFS, samplePeak = 0f, recommendedTrackGainDb = 0f)
        }
        val ch = channels.coerceIn(1, 8)
        val frames = samples.size / ch
        if (frames <= 0) {
            return LufsScanResult(integratedLufs = TARGET_LUFS, samplePeak = 0f, recommendedTrackGainDb = 0f)
        }

        // Stage 1: ITU-R BS.1770 high-shelf pre-filter (+4 dB @ ~1681 Hz)
        val shelf = designHighShelf(sampleRate.toDouble(), 1681.974450955533, 3.999843853973347, 0.7071752369554196)
        // Stage 2: RLB high-pass weighting filter (~38.1 Hz)
        val hp = designHighPass(sampleRate.toDouble(), 38.13547087602444, 0.5003270373238773)

        val s1x1 = DoubleArray(ch); val s1x2 = DoubleArray(ch); val s1y1 = DoubleArray(ch); val s1y2 = DoubleArray(ch)
        val s2x1 = DoubleArray(ch); val s2x2 = DoubleArray(ch); val s2y1 = DoubleArray(ch); val s2y2 = DoubleArray(ch)

        val blockFrames = (sampleRate * 0.400).toInt().coerceAtLeast(1)
        val hopFrames = (blockFrames / 4).coerceAtLeast(1)
        val weightedSq = DoubleArray(frames)
        var maxPeak = 0f

        for (f in 0 until frames) {
            var sumChSq = 0.0
            val base = f * ch
            for (c in 0 until ch) {
                val raw = samples[base + c]
                val absRaw = if (raw < 0f) -raw else raw
                if (absRaw > maxPeak) maxPeak = absRaw
                val x = raw.toDouble()
                val y1 = shelf.b0 * x + shelf.b1 * s1x1[c] + shelf.b2 * s1x2[c] - shelf.a1 * s1y1[c] - shelf.a2 * s1y2[c]
                s1x2[c] = s1x1[c]; s1x1[c] = x; s1y2[c] = s1y1[c]; s1y1[c] = y1
                val y2 = hp.b0 * y1 + hp.b1 * s2x1[c] + hp.b2 * s2x2[c] - hp.a1 * s2y1[c] - hp.a2 * s2y2[c]
                s2x2[c] = s2x1[c]; s2x1[c] = y1; s2y2[c] = s2y1[c]; s2y1[c] = y2
                val weight = if (c >= 3) 1.41 else 1.0
                sumChSq += weight * y2 * y2
            }
            weightedSq[f] = sumChSq
        }

        // 400ms gating blocks with 75% overlap
        val blockEnergies = ArrayList<Double>()
        if (frames < blockFrames) {
            var acc = 0.0
            for (v in weightedSq) acc += v
            val mean = acc / frames.coerceAtLeast(1)
            if (mean > 1e-12) blockEnergies += mean
        } else {
            var start = 0
            while (start + blockFrames <= frames) {
                var acc = 0.0
                for (i in start until start + blockFrames) acc += weightedSq[i]
                val mean = acc / blockFrames
                // Absolute gate: -70 LUFS
                if (mean > 1e-7) blockEnergies += mean
                start += hopFrames
            }
        }

        if (blockEnergies.isEmpty()) {
            return LufsScanResult(integratedLufs = -70.0f, samplePeak = maxPeak, recommendedTrackGainDb = 0f)
        }

        val ungatedMean = blockEnergies.average()
        // Relative gate: -10 LU below ungated loudness
        val relGateThreshold = ungatedMean * 0.1
        val gated = blockEnergies.filter { it >= relGateThreshold }
        val finalMean = if (gated.isNotEmpty()) gated.average() else ungatedMean
        val lufs = (-0.691 + 10.0 * log10(max(finalMean, 1e-12))).toFloat().coerceIn(-70.0f, 0.0f)
        val gainDb = (TARGET_LUFS - lufs).coerceIn(-24.0f, 18.0f)
        return LufsScanResult(
            integratedLufs = lufs,
            samplePeak = maxPeak,
            recommendedTrackGainDb = gainDb,
        )
    }

    private data class BiquadCoefs(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    private fun designHighShelf(fs: Double, f0: Double, gainDb: Double, q: Double): BiquadCoefs {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
        return BiquadCoefs(
            b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
            b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
            b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
            a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
            a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0,
        )
    }

    private fun designHighPass(fs: Double, f0: Double, q: Double): BiquadCoefs {
        val w0 = 2.0 * PI * f0 / fs
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        return BiquadCoefs(
            b0 = ((1.0 + cosW0) * 0.5) / a0,
            b1 = (-(1.0 + cosW0)) / a0,
            b2 = ((1.0 + cosW0) * 0.5) / a0,
            a1 = (-2.0 * cosW0) / a0,
            a2 = (1.0 - alpha) / a0,
        )
    }
}

/**
 * Zero-allocation real-time ReplayGain gain stage for float PCM buffers.
 */
class ReplayGainProcessor {
    internal data class Target(val enabled: Boolean, val db: Float, val glide: Boolean) {
        companion object {
            val OFF = Target(false, 0f, false)
        }
    }
    @Volatile private var rawTarget = Target.OFF
    internal val target: Target
        get() = PureModeGate.gate(rawTarget, Target.OFF)
    @Volatile private var linearGain: Float = 1.0f
    @Volatile private var jump = true
    private var current = 1.0f

    /** With [glide], a playing song moves to the new level over about half a second. */
    fun configure(enabled: Boolean, gainDb: Float, glide: Boolean = false) {
        val next = if (enabled) ReplayGainEngine.dbToLinear(gainDb) else 1.0f
        // Being told the same level again must not cut a glide short.
        if (!glide && next != linearGain) jump = true
        this.linearGain = next
        if (enabled != rawTarget.enabled || gainDb != rawTarget.db) {
            rawTarget = Target(enabled, gainDb, glide)
        }
    }

    fun isActive(): Boolean = PureModeGate.allowsProcessing && rawTarget.enabled

    fun processInPlace(samples: FloatArray, count: Int = samples.size) {
        if (!PureModeGate.allowsProcessing) return
        val target = linearGain
        if (jump) {
            jump = false
            current = target
        }
        var g = current
        if (g == target && g == 1.0f) return
        val limit = count.coerceAtMost(samples.size)
        for (i in 0 until limit) {
            if (g != target) {
                g += (target - g) * 0.00005f
                // Below this a float step rounds to nothing and the glide would never arrive.
                if (kotlin.math.abs(target - g) < 1.5e-3f * maxOf(1f, g)) g = target
            }
            samples[i] = (samples[i] * g).coerceIn(-1.0f, 1.0f)
        }
        current = g
    }
}
