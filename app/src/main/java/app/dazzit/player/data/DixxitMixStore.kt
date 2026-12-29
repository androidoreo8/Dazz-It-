package app.dazzit.player.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class DixxitPreset(
    val label: String,
    val description: String,
) {
    SMOOTH_BLEND(
        label = "Smooth blend",
        description = "Equal-power crossfade with a gentle tempo slide.",
    ),
    CLUB_BASS_SWAP(
        label = "Bass trade",
        description = "Gradually trades bass between the two songs.",
    ),
    ECHO_DROP(
        label = "Echo drop",
        description = "Song 1 holds then drops out right as Song 2 hits full energy.",
    ),
    FILTER_RIDE(
        label = "Filter wash",
        description = "Highs sweep out on Song 1 while Song 2 opens up cleanly.",
    ),
    CLEAN_HANDOFF("Clean handoff", "A short glide keeps the opening note clear."),
    TAIL_GLIDE("Tail glide", "Let the ending fade before the next song comes in."),
    HARMONIC_BLEND("Harmonic blend", "Blend compatible keys with a gentle change in tone."),
    ENERGY_LIFT("Energy lift", "Make room for a punchy opening riff."),
    VOCAL_POCKET("Vocal pocket", "Soften the outgoing voice to make room for the next."),
    CUSTOM(
        label = "Custom",
        description = "Your own curve points and band mute settings.",
    ),
}

enum class DixxitTempoMode(
    val label: String,
    val description: String,
) {
    BLEND_BOTH(
        label = "Blend both",
        description = "Smoothly slides both tempos to meet across the overlap.",
    ),
    LOCK_SONG_1(
        label = "Keep Song 1",
        description = "Matches Song 2 to Song 1's tempo during the mix.",
    ),
    LOCK_SONG_2(
        label = "Keep Song 2",
        description = "Pulls Song 1 to Song 2's tempo before it enters.",
    ),
    ORIGINAL(
        label = "Original speeds",
        description = "Leaves both tracks at their natural playback speed.",
    ),
}

data class DixxitBandMutes(
    val lows: Boolean = false,
    val mids: Boolean = false,
    val highs: Boolean = false,
) {
    fun anyMuted(): Boolean = lows || mids || highs
}

data class DixxitFadeCurve(
    /** Normalized curve control heights (0f..1f) sampled across the overlap window. */
    val song1Points: List<Float> = listOf(1.0f, 0.88f, 0.62f, 0.28f, 0.0f),
    val song2Points: List<Float> = listOf(0.0f, 0.28f, 0.62f, 0.88f, 1.0f),
)

data class DixxitMixConfig(
    val song1Id: String,
    val song2Id: String,
    val song1DurationMs: Long = 180_000L,
    val song2DurationMs: Long = 180_000L,
    /** Absolute position in Song 1 (ms) where the mix window starts. */
    val mixStartMs: Long = 168_000L,
    /** Absolute position in Song 1 (ms) where the mix window ends. */
    val mixEndMs: Long = 180_000L,
    /** Offset (ms) after [mixStartMs] when Song 2 actually starts playing (0..mixLength). */
    val song2EntryOffsetMs: Long = 0L,
    val preset: DixxitPreset = DixxitPreset.SMOOTH_BLEND,
    val tempoMode: DixxitTempoMode = DixxitTempoMode.BLEND_BOTH,
    val fadeCurve: DixxitFadeCurve = presetCurve(DixxitPreset.SMOOTH_BLEND),
    val song1Mutes: DixxitBandMutes = DixxitBandMutes(),
    val song2Mutes: DixxitBandMutes = DixxitBandMutes(),
    val song1Bpm: Float = 120f,
    val song2Bpm: Float = 124f,
    val updatedAtMs: Long = 0L,
    val gradualIntro: Boolean = false,
    val autoPicked: Boolean = false,
    val matchHalfTime: Boolean = false,
) {
    private val matchedBpm: Float
        get() = if (matchHalfTime) app.dazzit.player.core.matchingBpm(song1Bpm, song2Bpm) else song2Bpm
    val mixDurationMs: Long get() = (mixEndMs - mixStartMs).coerceAtLeast(250L)
    val clampedEntryOffsetMs: Long get() = song2EntryOffsetMs.coerceIn(0L, (mixDurationMs - 100L).coerceAtLeast(0L))
    val pairKey: String get() = pairKeyOf(song1Id, song2Id)

    /** Speed Song 2 plays at when it enters, within what the engine allows. */
    val nextStartSpeed: Float
        get() = incomingTempo(clampedEntryOffsetMs.toFloat() / mixDurationMs)

    fun incomingTempo(progress: Float): Float {
        if (tempoMode == DixxitTempoMode.ORIGINAL || tempoMode == DixxitTempoMode.LOCK_SONG_2) return 1f
        val ratio = song1Bpm / matchedBpm
        val speed = if (tempoMode == DixxitTempoMode.LOCK_SONG_1) ratio
            else ratio + (1f - ratio) * (0.5 - 0.5 * cos(progress * PI)).toFloat()
        return speed.coerceIn(0.75f, 1.35f)
    }

    val protectedIntro: Boolean get() = preset != DixxitPreset.CUSTOM && !gradualIntro
    val entryMs: Long get() = mixStartMs + clampedEntryOffsetMs

    fun progressAt(now: Long) = ((now - mixStartMs).toFloat() / mixDurationMs).coerceIn(0f, 1f)

    fun incomingGain(now: Long): Float {
        if (now < entryMs) return 0f
        val elapsed = now - entryMs
        if (protectedIntro) {
            val start = when (preset) {
                DixxitPreset.ECHO_DROP, DixxitPreset.ENERGY_LIFT -> 1f
                else -> 0.90f
            }
            return start + (1f - start) * (elapsed / 65f).coerceAtMost(1f)
        }
        val t = (elapsed.toFloat() / (mixDurationMs - clampedEntryOffsetMs)).coerceIn(0f, 1f)
        return if (preset == DixxitPreset.HARMONIC_BLEND || preset == DixxitPreset.SMOOTH_BLEND)
            sin(t * PI / 2).toFloat() else sampleCurve(fadeCurve.song2Points, t)
    }

    fun outgoingGain(now: Long): Float {
        val p = progressAt(now)
        if (protectedIntro) {
            if (now <= mixStartMs) return 1f
            val entry = clampedEntryOffsetMs.coerceAtLeast(1L)
            val release = minOf(entry, when (preset) {
                DixxitPreset.TAIL_GLIDE -> 1800L
                DixxitPreset.ENERGY_LIFT -> 280L
                DixxitPreset.ECHO_DROP -> 450L
                else -> 650L
            })
            val t = ((now - entryMs + release).toFloat() / release).coerceIn(0f, 1f)
            val tail = ((mixEndMs - now).toFloat() / (mixDurationMs - entry)).coerceIn(0f, 1f)
            return (1f - 0.83f * t * t * (3f - 2f * t)) * tail
        }
        return if (preset == DixxitPreset.HARMONIC_BLEND || preset == DixxitPreset.SMOOTH_BLEND)
            cos(p * PI / 2).toFloat() else sampleCurve(fadeCurve.song1Points, p)
    }

    fun evaluateAtSong1Ms(song1PosMs: Long): DixxitTransitionSample {
        val p = progressAt(song1PosMs)
        val (r1, _) = computeTempoRatios(song1Bpm, matchedBpm, tempoMode, p)
        return DixxitTransitionSample(
            inMix = song1PosMs >= mixStartMs,
            progress = p,
            song2Active = song1PosMs >= entryMs,
            song1Gain = outgoingGain(song1PosMs),
            song2Gain = incomingGain(song1PosMs),
            song1TempoRatio = r1,
            song2TempoRatio = incomingTempo(p),
            song1Mutes = song1Mutes,
            song2Mutes = song2Mutes,
        )
    }

    fun withPreset(nextPreset: DixxitPreset, allowGradual: Boolean = false): DixxitMixConfig {
        if (nextPreset == DixxitPreset.CUSTOM) return copy(preset = nextPreset, gradualIntro = false)
        val gradual = allowGradual && (nextPreset == DixxitPreset.SMOOTH_BLEND ||
            nextPreset == DixxitPreset.HARMONIC_BLEND || nextPreset == DixxitPreset.CLUB_BASS_SWAP ||
            nextPreset == DixxitPreset.FILTER_RIDE)
        val start = when {
            nextPreset == DixxitPreset.CLEAN_HANDOFF -> (mixEndMs - 300L).coerceAtLeast(0L)
            preset == DixxitPreset.CLEAN_HANDOFF && mixDurationMs <= 350L -> (mixEndMs - 6000L).coerceAtLeast(0L)
            else -> mixStartMs
        }
        val length = (mixEndMs - start).coerceAtLeast(250L)
        val delay = when {
            gradual -> song2EntryOffsetMs.coerceIn(0L, length.coerceAtLeast(0L) / 4)
            nextPreset == DixxitPreset.ECHO_DROP -> length * 62 / 100
            nextPreset == DixxitPreset.CLEAN_HANDOFF -> length / 2
            nextPreset == DixxitPreset.VOCAL_POCKET -> length * 7 / 10
            else -> length - minOf(550L, length / 3)
        }
        return copy(
            preset = nextPreset, fadeCurve = presetCurve(nextPreset), mixStartMs = start,
            gradualIntro = gradual, song2EntryOffsetMs = delay,
        )
    }

    fun sanitized(): DixxitMixConfig {
        val d1 = song1DurationMs.coerceAtLeast(1_000L)
        val d2 = song2DurationMs.coerceAtLeast(1_000L)
        val maxWindow = d1.coerceAtLeast(1_000L)
        val start = mixStartMs.coerceIn(0L, (d1 - 250L).coerceAtLeast(0L))
        val end = mixEndMs.coerceIn((start + 250L).coerceAtMost(maxWindow), maxWindow)
        val maxEntry = (end - start - 100L).coerceAtLeast(0L)
        val entry = song2EntryOffsetMs.coerceIn(0L, maxEntry)
        return copy(
            song1DurationMs = d1,
            song2DurationMs = d2,
            mixStartMs = start,
            mixEndMs = end,
            song2EntryOffsetMs = entry,
            song1Bpm = song1Bpm.coerceIn(40f, 240f),
            song2Bpm = song2Bpm.coerceIn(40f, 240f),
            fadeCurve = DixxitFadeCurve(
                song1Points = normalizeCurve(fadeCurve.song1Points, defaultOut = true),
                song2Points = normalizeCurve(fadeCurve.song2Points, defaultOut = false),
            ),
        )
    }

    companion object {
        fun pairKeyOf(song1Id: String, song2Id: String): String = "$song1Id|$song2Id"

        fun defaultForPair(
            song1Id: String,
            song2Id: String,
            song1DurationMs: Long,
            song2DurationMs: Long,
            song1Bpm: Float = 120f,
            song2Bpm: Float = 120f,
        ): DixxitMixConfig {
            val d1 = song1DurationMs.coerceAtLeast(1_000L)
            val d2 = song2DurationMs.coerceAtLeast(1_000L)
            val defaultOverlap = min(12_000L, (d1 * 0.25f).toLong().coerceAtLeast(2_000L))
            val start = (d1 - defaultOverlap).coerceAtLeast(0L)
            return DixxitMixConfig(
                song1Id = song1Id,
                song2Id = song2Id,
                song1DurationMs = d1,
                song2DurationMs = d2,
                mixStartMs = start,
                mixEndMs = d1,
                song2EntryOffsetMs = 0L,
                preset = DixxitPreset.SMOOTH_BLEND,
                tempoMode = DixxitTempoMode.BLEND_BOTH,
                fadeCurve = presetCurve(DixxitPreset.SMOOTH_BLEND),
                song1Bpm = song1Bpm.coerceIn(40f, 240f),
                song2Bpm = song2Bpm.coerceIn(40f, 240f),
            ).sanitized()
        }

        fun presetCurve(preset: DixxitPreset): DixxitFadeCurve = when (preset) {
            DixxitPreset.HARMONIC_BLEND, DixxitPreset.SMOOTH_BLEND -> DixxitFadeCurve(
                song1Points = listOf(1.0f, 0.92f, 0.71f, 0.38f, 0.0f),
                song2Points = listOf(0.0f, 0.38f, 0.71f, 0.92f, 1.0f),
            )
            DixxitPreset.CLUB_BASS_SWAP -> DixxitFadeCurve(
                song1Points = listOf(1.0f, 0.96f, 0.85f, 0.42f, 0.0f),
                song2Points = listOf(0.0f, 0.55f, 0.88f, 0.98f, 1.0f),
            )
            DixxitPreset.CLEAN_HANDOFF, DixxitPreset.TAIL_GLIDE, DixxitPreset.ENERGY_LIFT,
            DixxitPreset.VOCAL_POCKET, DixxitPreset.ECHO_DROP -> DixxitFadeCurve(
                song1Points = listOf(1.0f, 1.0f, 0.92f, 0.16f, 0.0f),
                song2Points = listOf(0.95f, 1f, 1f, 1f, 1f),
            )
            DixxitPreset.FILTER_RIDE -> DixxitFadeCurve(
                song1Points = listOf(1.0f, 0.80f, 0.52f, 0.24f, 0.0f),
                song2Points = listOf(0.0f, 0.24f, 0.55f, 0.86f, 1.0f),
            )
            DixxitPreset.CUSTOM -> DixxitFadeCurve(
                song1Points = listOf(1.0f, 0.75f, 0.50f, 0.25f, 0.0f),
                song2Points = listOf(0.0f, 0.25f, 0.50f, 0.75f, 1.0f),
            )
        }

        fun computeTempoRatios(
            song1Bpm: Float,
            song2Bpm: Float,
            mode: DixxitTempoMode,
            progress: Float,
        ): Pair<Float, Float> {
            val b1 = song1Bpm.coerceIn(40f, 240f)
            val b2 = song2Bpm.coerceIn(40f, 240f)
            val t = progress.coerceIn(0f, 1f)
            // Equal-speed cosine S-curve so tempo glides without any abrupt jerk.
            val smoothT = (0.5 - 0.5 * cos(t * PI)).toFloat()
            return when (mode) {
                DixxitTempoMode.ORIGINAL -> 1f to 1f
                DixxitTempoMode.LOCK_SONG_1 -> 1f to (b1 / b2).coerceIn(0.5f, 2.0f)
                DixxitTempoMode.LOCK_SONG_2 -> {
                    val target = b1 + (b2 - b1) * smoothT
                    (target / b1).coerceIn(0.5f, 2.0f) to 1f
                }
                DixxitTempoMode.BLEND_BOTH -> {
                    val target = b1 + (b2 - b1) * smoothT
                    (target / b1).coerceIn(0.5f, 2.0f) to (target / b2).coerceIn(0.5f, 2.0f)
                }
            }
        }

        fun sampleCurve(points: List<Float>, t: Float): Float {
            if (points.isEmpty()) return 0f
            if (points.size == 1) return points[0].coerceIn(0f, 1f)
            val clamped = t.coerceIn(0f, 1f) * (points.size - 1)
            val lo = clamped.toInt().coerceIn(0, points.lastIndex)
            val hi = min(lo + 1, points.lastIndex)
            val frac = clamped - lo
            val v0 = points[lo].coerceIn(0f, 1f)
            val v1 = points[hi].coerceIn(0f, 1f)
            return v0 + (v1 - v0) * frac
        }

        private fun normalizeCurve(points: List<Float>, defaultOut: Boolean): List<Float> {
            if (points.size >= 2) return points.map { it.coerceIn(0f, 1f) }
            return if (defaultOut) {
                listOf(1f, 0.75f, 0.5f, 0.25f, 0f)
            } else {
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
            }
        }
    }
}

data class DixxitTransitionSample(
    val inMix: Boolean,
    val progress: Float,
    val song2Active: Boolean,
    val song1Gain: Float,
    val song2Gain: Float,
    val song1TempoRatio: Float,
    val song2TempoRatio: Float,
    val song1Mutes: DixxitBandMutes,
    val song2Mutes: DixxitBandMutes,
)

/**
 * Generates deterministic visual waveform bars (0.12..1f) seeded by track ID when full offline PCM
 * decoding is not yet cached, so Dixxit! responds immediately for local and streaming pairs alike.
 */
fun generatePreviewWaveformBars(trackKey: String, barCount: Int = 72): FloatArray {
    val count = max(16, barCount)
    val seed = trackKey.hashCode().toLong()
    return FloatArray(count) { i ->
        val x = i.toFloat() / count.toFloat()
        val env = 0.45f + 0.55f * sin(x * PI).toFloat()
        val h1 = sin((i * 0.47 + (seed and 0xFF) * 0.11)).toFloat()
        val h2 = cos((i * 1.13 + ((seed ushr 8) and 0xFF) * 0.07)).toFloat()
        val raw = (0.38f + 0.36f * kotlin.math.abs(h1) + 0.26f * kotlin.math.abs(h2)) * env
        raw.coerceIn(0.12f, 1.0f)
    }
}

/**
 * Persistent per-pair store for Dixxit! custom automix designs.
 * Supports an in-memory mode for fast pure-JVM unit tests.
 */
class DixxitMixStore private constructor(
    private val loadRaw: () -> String?,
    private val saveRaw: (String) -> Unit,
) {
    private val cache: MutableMap<String, DixxitMixConfig> = LinkedHashMap()

    init {
        loadFromBacking()
    }

    @Synchronized
    fun getMix(song1Id: String, song2Id: String): DixxitMixConfig? =
        cache[DixxitMixConfig.pairKeyOf(song1Id, song2Id)]

    @Synchronized
    fun getAllMixes(): List<DixxitMixConfig> =
        cache.values.sortedByDescending { it.updatedAtMs }

    @Synchronized
    fun saveMix(config: DixxitMixConfig): DixxitMixConfig {
        val clean = config.sanitized().copy(updatedAtMs = System.currentTimeMillis())
        cache[clean.pairKey] = clean
        persist()
        return clean
    }

    @Synchronized
    fun deleteMix(song1Id: String, song2Id: String) {
        if (cache.remove(DixxitMixConfig.pairKeyOf(song1Id, song2Id)) != null) {
            persist()
        }
    }

    @Synchronized
    fun clearAll() {
        cache.clear()
        persist()
    }

    private fun loadFromBacking() {
        val raw = loadRaw()?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val cfg = decode(obj) ?: continue
                cache[cfg.pairKey] = cfg.sanitized()
            }
        }
    }

    private fun persist() {
        val arr = JSONArray()
        cache.values.forEach { arr.put(encode(it)) }
        saveRaw(arr.toString())
    }

    companion object {
        private const val PREFS_NAME = "dazzit_dixxit_mixes"
        private const val KEY_JSON = "mix_configs_json"
        private const val KEY_STRICT = "strict_native_relock"
        private val strict = kotlinx.coroutines.flow.MutableStateFlow(false)
        val strictNativeFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = strict

        fun setStrictNative(context: Context, enabled: Boolean) {
            ensureAutoPrefsLoaded(context)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_STRICT, enabled).apply()
            strict.value = enabled
        }

        private const val KEY_AUTO_ENABLED = "auto_enabled"
        private const val KEY_AUTO_PRESET = "auto_preset"
        private const val KEY_AUTO_PICK_STYLE = "auto_pick_style"
        private const val KEY_AUTO_MATCH_LOUDNESS = "auto_match_loudness"
        private const val KEY_AUTO_SMART_QUEUE = "auto_smart_queue"
        private const val KEY_AUTO_SKIP_SILENCE = "auto_skip_silence"

        private val _autoEnabled = kotlinx.coroutines.flow.MutableStateFlow(false)
        val autoEnabledFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _autoEnabled
        private val _autoPreset = kotlinx.coroutines.flow.MutableStateFlow(DixxitPreset.CLUB_BASS_SWAP)
        val autoPresetFlow: kotlinx.coroutines.flow.StateFlow<DixxitPreset> = _autoPreset
        private val _autoPickStyle = kotlinx.coroutines.flow.MutableStateFlow(true)
        val autoPickStyleFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _autoPickStyle
        private val _autoMatchLoudness = kotlinx.coroutines.flow.MutableStateFlow(true)
        val autoMatchLoudnessFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _autoMatchLoudness
        private val _autoSmartQueue = kotlinx.coroutines.flow.MutableStateFlow(false)
        val autoSmartQueueFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _autoSmartQueue
        private val _autoSkipSilence = kotlinx.coroutines.flow.MutableStateFlow(true)
        val autoSkipSilenceFlow: kotlinx.coroutines.flow.StateFlow<Boolean> = _autoSkipSilence
        @Volatile private var prefsLoaded = false

        fun ensureAutoPrefsLoaded(context: Context) {
            if (prefsLoaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            strict.value = prefs.getBoolean(KEY_STRICT, false)
            _autoEnabled.value = prefs.getBoolean(KEY_AUTO_ENABLED, false)
            val savedPreset = prefs.getString(KEY_AUTO_PRESET, null)
            _autoPreset.value = DixxitPreset.entries.firstOrNull { it.name == savedPreset }
                ?: DixxitPreset.CLUB_BASS_SWAP
            _autoPickStyle.value = prefs.getBoolean(KEY_AUTO_PICK_STYLE, true)
            _autoMatchLoudness.value = prefs.getBoolean(KEY_AUTO_MATCH_LOUDNESS, true)
            _autoSmartQueue.value = prefs.getBoolean(KEY_AUTO_SMART_QUEUE, false)
            _autoSkipSilence.value = prefs.getBoolean(KEY_AUTO_SKIP_SILENCE, true)
            prefsLoaded = true
        }

        fun isAutoSkipSilence(context: Context): Boolean {
            ensureAutoPrefsLoaded(context)
            return _autoSkipSilence.value
        }

        fun setAutoSkipSilence(context: Context, enabled: Boolean) {
            ensureAutoPrefsLoaded(context)
            _autoSkipSilence.value = enabled
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_SKIP_SILENCE, enabled).apply()
        }

        fun isAutoEnabled(context: Context): Boolean {
            ensureAutoPrefsLoaded(context)
            return _autoEnabled.value
        }

        fun setAutoEnabled(context: Context, enabled: Boolean) {
            ensureAutoPrefsLoaded(context)
            _autoEnabled.value = enabled
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_ENABLED, enabled).apply()
        }

        fun isAutoPickStyle(context: Context): Boolean {
            ensureAutoPrefsLoaded(context)
            return _autoPickStyle.value
        }

        fun setAutoPickStyle(context: Context, enabled: Boolean) {
            ensureAutoPrefsLoaded(context)
            _autoPickStyle.value = enabled
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_PICK_STYLE, enabled).apply()
        }

        fun isAutoMatchLoudness(context: Context): Boolean {
            ensureAutoPrefsLoaded(context)
            return _autoMatchLoudness.value
        }

        fun setAutoMatchLoudness(context: Context, enabled: Boolean) {
            ensureAutoPrefsLoaded(context)
            _autoMatchLoudness.value = enabled
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_MATCH_LOUDNESS, enabled).apply()
        }

        fun isAutoSmartQueue(context: Context): Boolean {
            ensureAutoPrefsLoaded(context)
            return _autoSmartQueue.value
        }

        fun setAutoSmartQueue(context: Context, enabled: Boolean) {
            ensureAutoPrefsLoaded(context)
            _autoSmartQueue.value = enabled
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_SMART_QUEUE, enabled).apply()
        }

        fun autoPreset(context: Context): DixxitPreset {
            ensureAutoPrefsLoaded(context)
            return _autoPreset.value
        }

        fun setAutoPreset(context: Context, preset: DixxitPreset) {
            ensureAutoPrefsLoaded(context)
            _autoPreset.value = preset
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_AUTO_PRESET, preset.name).apply()
        }

        // The editor and playback bridge must see the same saved pairs, even if the
        // bridge was initialized before a save. Only retain application preferences.
        @Volatile private var shared: DixxitMixStore? = null

        fun fromContext(context: Context): DixxitMixStore = shared ?: synchronized(this) {
            shared ?: run {
                ensureAutoPrefsLoaded(context)
                val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                DixxitMixStore(
                    loadRaw = { prefs.getString(KEY_JSON, null) },
                    saveRaw = { json -> prefs.edit().putString(KEY_JSON, json).apply() },
                ).also { shared = it }
            }
        }

        fun inMemory(initialJson: String? = null): DixxitMixStore {
            var backing: String? = initialJson
            return DixxitMixStore(
                loadRaw = { backing },
                saveRaw = { backing = it },
            )
        }

        fun encode(cfg: DixxitMixConfig): JSONObject = JSONObject().apply {
            put("song1Id", cfg.song1Id)
            put("song2Id", cfg.song2Id)
            put("song1DurationMs", cfg.song1DurationMs)
            put("song2DurationMs", cfg.song2DurationMs)
            put("mixStartMs", cfg.mixStartMs)
            put("mixEndMs", cfg.mixEndMs)
            put("song2EntryOffsetMs", cfg.song2EntryOffsetMs)
            put("preset", cfg.preset.name)
            put("gradualIntro", cfg.gradualIntro)
            put("manualBands", true)
            put("tempoMode", cfg.tempoMode.name)
            put("song1Curve", JSONArray(cfg.fadeCurve.song1Points.map { it.toDouble() }))
            put("song2Curve", JSONArray(cfg.fadeCurve.song2Points.map { it.toDouble() }))
            put("s1MuteL", cfg.song1Mutes.lows)
            put("s1MuteM", cfg.song1Mutes.mids)
            put("s1MuteH", cfg.song1Mutes.highs)
            put("s2MuteL", cfg.song2Mutes.lows)
            put("s2MuteM", cfg.song2Mutes.mids)
            put("s2MuteH", cfg.song2Mutes.highs)
            put("song1Bpm", cfg.song1Bpm.toDouble())
            put("song2Bpm", cfg.song2Bpm.toDouble())
            put("updatedAtMs", cfg.updatedAtMs)
        }

        fun decode(obj: JSONObject): DixxitMixConfig? {
            val s1 = obj.optString("song1Id").takeIf { it.isNotBlank() } ?: return null
            val s2 = obj.optString("song2Id").takeIf { it.isNotBlank() } ?: return null
            val preset = DixxitPreset.entries.firstOrNull { it.name == obj.optString("preset") }
                ?: DixxitPreset.SMOOTH_BLEND
            val tempoMode = DixxitTempoMode.entries.firstOrNull { it.name == obj.optString("tempoMode") }
                ?: DixxitTempoMode.BLEND_BOTH
            val c1 = obj.optJSONArray("song1Curve")?.let { arr ->
                List(arr.length()) { idx -> arr.optDouble(idx, 0.5).toFloat() }
            }.orEmpty()
            val c2 = obj.optJSONArray("song2Curve")?.let { arr ->
                List(arr.length()) { idx -> arr.optDouble(idx, 0.5).toFloat() }
            }.orEmpty()
            val fallbackCurve = DixxitMixConfig.presetCurve(preset)
            return DixxitMixConfig(
                song1Id = s1,
                song2Id = s2,
                song1DurationMs = obj.optLong("song1DurationMs", 180_000L),
                song2DurationMs = obj.optLong("song2DurationMs", 180_000L),
                mixStartMs = obj.optLong("mixStartMs", 168_000L),
                mixEndMs = obj.optLong("mixEndMs", 180_000L),
                song2EntryOffsetMs = obj.optLong("song2EntryOffsetMs", 0L),
                preset = preset,
                gradualIntro = obj.optBoolean("gradualIntro", false),
                tempoMode = tempoMode,
                fadeCurve = DixxitFadeCurve(
                    song1Points = if (c1.size >= 2) c1 else fallbackCurve.song1Points,
                    song2Points = if (c2.size >= 2) c2 else fallbackCurve.song2Points,
                ),
                song1Mutes = DixxitBandMutes(
                    lows = obj.optBoolean("s1MuteL", false) && (obj.optBoolean("manualBands", false) ||
                        (preset != DixxitPreset.FILTER_RIDE && preset != DixxitPreset.ECHO_DROP)),
                    mids = obj.optBoolean("s1MuteM", false),
                    highs = obj.optBoolean("s1MuteH", false),
                ),
                song2Mutes = DixxitBandMutes(
                    lows = obj.optBoolean("s2MuteL", false) &&
                        (preset != DixxitPreset.CLUB_BASS_SWAP || obj.optBoolean("manualBands", false)),
                    mids = obj.optBoolean("s2MuteM", false),
                    highs = obj.optBoolean("s2MuteH", false) &&
                        (preset != DixxitPreset.FILTER_RIDE || obj.optBoolean("manualBands", false)),
                ),
                song1Bpm = obj.optDouble("song1Bpm", 120.0).toFloat(),
                song2Bpm = obj.optDouble("song2Bpm", 120.0).toFloat(),
                updatedAtMs = obj.optLong("updatedAtMs", 0L),
            )
        }
    }
}
