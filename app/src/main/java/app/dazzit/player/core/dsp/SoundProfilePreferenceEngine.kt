package app.dazzit.player.core.dsp

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

enum class PreferenceTestDepth(val label: String, val passes: Int, val checks: Int, val axes: List<PreferenceAxis>) {
    QUICK("Quick", 2, 2, listOf(PreferenceAxis.SUB_BASS, PreferenceAxis.BASS_PUNCH, PreferenceAxis.VOCAL_PRESENCE, PreferenceAxis.AIR)),
    STANDARD("Standard", 2, 3, PreferenceAxis.entries - PreferenceAxis.CLARITY),
    DEEP("Deep", 3, 4, PreferenceAxis.entries),
    ;

    val totalRounds: Int get() = passes * axes.size + checks
}

enum class PreferenceAxis(
    val title: String,
    val description: String,
    val kind: FilterKind,
    val freqHz: Float,
    val q: Float,
) {
    SUB_BASS("Sub-Bass Weight", "Deep rumble & sub impact", FilterKind.LOW_SHELF, 48f, 0.71f),
    BASS_PUNCH("Bass Punch", "Kick & bassline tightness", FilterKind.PEAKING, 105f, 1.15f),
    LOW_MID_WARMTH("Warmth", "Body & fullness on vocals/guitars", FilterKind.PEAKING, 260f, 1.25f),
    CLARITY("Mud / Clarity", "Cleanliness in lower mids", FilterKind.PEAKING, 550f, 1.35f),
    VOCAL_PRESENCE("Vocal Presence", "Forwardness & intelligibility", FilterKind.PEAKING, 2400f, 1.40f),
    TREBLE_BITE("Detail & Bite", "Crispness & snare snap", FilterKind.PEAKING, 5800f, 1.60f),
    AIR("Air & Brilliance", "Sparkle & sense of space", FilterKind.HIGH_SHELF, 11000f, 0.71f),
}

enum class PreferenceChoice { A, SAME, B }

/**
 * A starting sound for DazzU when the headphone itself is not known.
 */
data class TargetGraphReference(
    val id: String,
    val name: String,
    val description: String,
    val baselineOffsetsDb: Map<PreferenceAxis, Float>,
) {
    companion object {
        val BUILT_IN: List<TargetGraphReference> = listOf(
            TargetGraphReference(
                id = "neutral_diffuse",
                name = "Neutral Reference",
                description = "Flat diffuse-field baseline",
                baselineOffsetsDb = emptyMap(),
            ),
            TargetGraphReference(
                id = "studio_harman_style",
                name = "Studio Consumer",
                description = "Sub-bass lift & upper-mid pinna gain",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to 3.5f,
                    PreferenceAxis.BASS_PUNCH to 1.5f,
                    PreferenceAxis.VOCAL_PRESENCE to 1.8f,
                    PreferenceAxis.AIR to 0.5f,
                ),
            ),
            TargetGraphReference(
                id = "warm_relaxed",
                name = "Warm & Relaxed",
                description = "Fuller low-mids with gentle treble",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to 2.5f,
                    PreferenceAxis.LOW_MID_WARMTH to 1.8f,
                    PreferenceAxis.TREBLE_BITE to -1.5f,
                    PreferenceAxis.AIR to -1.0f,
                ),
            ),
            TargetGraphReference(
                id = "bright_analytic",
                name = "Bright Analytical",
                description = "Lean bass with crisp detail & air",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to -1.0f,
                    PreferenceAxis.CLARITY to 1.0f,
                    PreferenceAxis.TREBLE_BITE to 2.0f,
                    PreferenceAxis.AIR to 2.5f,
                ),
            ),
            TargetGraphReference(
                id = "v_shape_fun",
                name = "Dynamic V-Curve",
                description = "Energetic bass & airy top end",
                baselineOffsetsDb = mapOf(
                    PreferenceAxis.SUB_BASS to 4.0f,
                    PreferenceAxis.BASS_PUNCH to 2.0f,
                    PreferenceAxis.LOW_MID_WARMTH to -1.0f,
                    PreferenceAxis.TREBLE_BITE to 1.8f,
                    PreferenceAxis.AIR to 2.5f,
                ),
            ),
        )
    }
}

/** One comparison. Which side is the boost changes from round to round, so it can't be guessed. */
data class PreferenceRound(
    val number: Int,
    val totalRounds: Int,
    val axis: PreferenceAxis,
    val candidateAGainDb: Float,
    val candidateBGainDb: Float,
    /** An earlier comparison played again with the sides swapped, to see if the answer holds. */
    val isRepeat: Boolean = false,
)

/**
 * A blind A/B test, one answer at a time. Every step is as far up as it is down, and each pass
 * takes smaller steps. The whole test is decided by [seed], so it can be replayed.
 */
data class PreferenceTest(
    val depth: PreferenceTestDepth,
    val seed: Long,
    val gains: Map<PreferenceAxis, Float> = emptyMap(),
    private val slot: Int = 0,
    private val asked: List<Asked> = emptyList(),
    private val repeats: List<Repeat> = emptyList(),
) {
    data class Asked(val axis: PreferenceAxis, val low: Float, val high: Float, val lowIsA: Boolean, val pickedLow: Boolean?)
    data class Repeat(val of: Int, val score: Float)

    /** Null marks a repeat. They sit in the second half, once there is something to repeat. */
    private val plan: List<PreferenceAxis?> = buildList {
        val random = Random(seed)
        val main = (0 until depth.passes).flatMap { depth.axes.shuffled(random) }
        val start = main.size / 2
        val gap = (main.size - start).toFloat() / depth.checks
        val after = (1..depth.checks).map { start + (gap * it).toInt() }
        main.forEachIndexed { index, axis ->
            add(axis)
            repeat(after.count { it == index + 1 }) { add(null) }
        }
    }

    private val repeatable: Int?
        get() = asked.indices.filter { index -> asked[index].pickedLow != null && repeats.none { it.of == index } }
            .maxByOrNull { asked[it].high - asked[it].low }

    val finished: Boolean get() = slot >= plan.size

    val round: PreferenceRound?
        get() {
            if (finished) return null
            val axis = plan[slot]
            val earlier = if (axis == null) asked[repeatable ?: return null] else null
            val target = axis ?: earlier!!.axis
            val low: Float
            val high: Float
            val lowIsA: Boolean
            if (earlier != null) {
                low = earlier.low
                high = earlier.high
                lowIsA = !earlier.lowIsA
            } else {
                val now = gains[target] ?: 0f
                val step = STEPS[asked.count { it.axis == target }.coerceAtMost(STEPS.lastIndex)]
                low = (now - step).coerceAtLeast(-MAX_GAIN_DB)
                high = (now + step).coerceAtMost(MAX_GAIN_DB)
                lowIsA = Random(seed * 31 + slot).nextBoolean()
            }
            return PreferenceRound(
                number = slot + 1, totalRounds = plan.size, axis = target,
                candidateAGainDb = if (lowIsA) low else high,
                candidateBGainDb = if (lowIsA) high else low,
                isRepeat = earlier != null,
            )
        }

    fun answer(choice: PreferenceChoice): PreferenceTest {
        val now = round ?: return this
        val aIsLow = now.candidateAGainDb < now.candidateBGainDb
        val pickedLow = when (choice) {
            PreferenceChoice.A -> aIsLow
            PreferenceChoice.B -> !aIsLow
            PreferenceChoice.SAME -> null
        }
        val next = if (now.isRepeat) {
            val index = repeatable!!
            val score = when (pickedLow) {
                asked[index].pickedLow -> 1f
                null -> 0.5f
                else -> 0f
            }
            copy(slot = slot + 1, repeats = repeats + Repeat(index, score))
        } else {
            val low = minOf(now.candidateAGainDb, now.candidateBGainDb)
            val high = maxOf(now.candidateAGainDb, now.candidateBGainDb)
            val picked = when (pickedLow) {
                true -> low
                false -> high
                null -> gains[now.axis] ?: 0f
            }
            copy(
                slot = slot + 1,
                gains = gains + (now.axis to picked),
                asked = asked + Asked(now.axis, low, high, aIsLow, pickedLow),
            )
        }
        return next.skipEmptyRepeats()
    }

    /** With nothing but "Same" answers there is nothing to repeat. */
    private fun skipEmptyRepeats(): PreferenceTest {
        var next = this
        while (!next.finished && next.plan[next.slot] == null && next.repeatable == null) next = next.copy(slot = next.slot + 1)
        return next
    }

    /** 0..1, or null when nothing could be repeated. Guessing lands near one half. */
    val consistency: Float? get() = if (repeats.isEmpty()) null else repeats.map { it.score }.average().toFloat()

    /** Answers that didn't hold up change the sound less. */
    val trust: Float
        get() = when {
            asked.none { it.pickedLow != null } -> 1f
            else -> consistency.let { if (it == null || it >= 0.75f) 1f else if (it >= 0.5f) 0.6f else 0.3f }
        }

    val settled: Map<PreferenceAxis, Float> get() = gains.mapValues { it.value * trust }

    private companion object {
        val STEPS = listOf(3.0f, 1.6f, 0.9f)
        const val MAX_GAIN_DB = 6.5f
    }
}

@Serializable
data class SavedTargetGraph(
    val id: String,
    val name: String,
    val referenceName: String,
    val apoText: String,
    val headphone: String = "",
    val createdAtMs: Long = 0L,
    /** Made before the A and B buttons changed the sound, so it doesn't say what the listener likes. */
    val oldTest: Boolean = false,
)

/** Turns answers into an EQ and keeps both sides of every comparison equally loud. */
object SoundProfilePreferenceEngine {
    private const val RATE = 48_000
    private val json = Json { ignoreUnknownKeys = true }

    /** [base] is the headphone correction, if there is one. Taste goes on top of it. */
    fun preset(
        name: String,
        gains: Map<PreferenceAxis, Float>,
        reference: TargetGraphReference? = null,
        base: PeqPreset? = null,
    ): PeqPreset {
        val taste = PreferenceAxis.entries.mapNotNull { axis ->
            val gain = ((reference?.baselineOffsetsDb?.get(axis) ?: 0f) + (gains[axis] ?: 0f)).coerceIn(-9f, 9f)
            if (abs(gain) < 0.25f) null else PeqBand(true, axis.kind, axis.freqHz, (gain * 10f).roundToInt() / 10f, axis.q)
        }
        val draft = PeqPreset(name, 0f, base?.bands.orEmpty().filter { it.enabled } + taste)
        val room = PeqEngine.recommendedPreampDb(draft, RATE)
        // Rounding down keeps the peak below full scale.
        return draft.copy(preampDb = floor(room * 10f) / 10f)
    }

    /** Lowers the louder one so both play equally loud. They stay at one level for the whole test. */
    fun matched(a: PeqPreset, b: PeqPreset, base: PeqPreset): Pair<PeqPreset, PeqPreset> {
        fun ceiling(preset: PeqPreset) = loudnessDb(preset) + PeqEngine.recommendedPreampDb(preset.copy(preampDb = 0f), RATE)
        val level = minOf(ceiling(base) - TEST_ROOM_DB, ceiling(a), ceiling(b))
        fun at(preset: PeqPreset) = preset.copy(preampDb = level - loudnessDb(preset))
        return at(a) to at(b)
    }

    /**
     * How much louder an EQ makes typical music, without its preamp. Uses the ITU-R BS.1770 ear
     * weighting over an average music spectrum. A single song can differ a little.
     */
    fun loudnessDb(preset: PeqPreset): Float {
        val filters = preset.bands.filter { it.enabled }.mapNotNull {
            Biquad.design(it.kind, RATE.toDouble(), it.freqHz.toDouble(), it.gainDb.toDouble(), it.q.toDouble())
        }
        var before = 0.0
        var after = 0.0
        for ((hz, power) in musicPower) {
            before += power
            after += power * 10.0.pow(filters.sumOf { it.responseDb(RATE.toDouble(), hz) } / 10.0)
        }
        return (10.0 * log10(after / before)).toFloat()
    }

    private val musicPower: List<Pair<Double, Double>> = List(96) { i ->
        val hz = 30.0 * (16_000.0 / 30.0).pow(i / 95.0)
        // Relative to pink noise: falls gently above 150 Hz and quickly below 50 Hz.
        val spectrum = (if (hz > 150.0) -1.5 * log2(hz / 150.0) else 0.0) + (if (hz < 50.0) -6.0 * log2(50.0 / hz) else 0.0)
        hz to 10.0.pow(spectrum / 10.0) *
            weight(hz, 1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585) *
            weight(hz, 1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621)
    }

    /** Power response of one filter stage at 48 kHz. */
    private fun weight(hz: Double, b0: Double, b1: Double, b2: Double, a1: Double, a2: Double): Double {
        val w = 2.0 * PI * hz / RATE
        fun power(x0: Double, x1: Double, x2: Double): Double {
            val re = x0 + x1 * cos(w) + x2 * cos(2 * w)
            val im = x1 * sin(w) + x2 * sin(2 * w)
            return re * re + im * im
        }
        return power(b0, b1, b2) / power(1.0, a1, a2)
    }

    private const val TEST_ROOM_DB = 5f

    fun encodeSavedGraphs(graphs: List<SavedTargetGraph>): String = json.encodeToString(graphs)

    fun decodeSavedGraphs(raw: String?): List<SavedTargetGraph> =
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { json.decodeFromString<List<SavedTargetGraph>>(raw) }.getOrDefault(emptyList())

    /** Reads profiles saved by the first DazzU, which kept only the band gains. */
    fun decodeOldGraphs(raw: String?): List<SavedTargetGraph> = raw.orEmpty().split("\n---\n").mapNotNull { chunk ->
        val parts = chunk.split("|")
        if (parts.size < 6) return@mapNotNull null
        val gains = parts[3].split(",").mapNotNull { pair ->
            val axis = PreferenceAxis.entries.firstOrNull { it.name == pair.substringBefore('=') }
            val gain = pair.substringAfter('=', "").toFloatOrNull()
            if (axis != null && gain != null) axis to gain else null
        }.toMap()
        val name = parts[1].ifBlank { "My Target Graph" }
        SavedTargetGraph(
            id = parts[0], name = name, referenceName = parts[2],
            apoText = PeqEngine.toText(preset(name, gains)),
            createdAtMs = parts[5].toLongOrNull() ?: 0L, oldTest = true,
        )
    }
}
