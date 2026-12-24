package app.dazzit.player.ui.screens

import app.dazzit.player.hardware.TrackLyrics
import kotlin.math.roundToLong

internal enum class DazuSection { INTRO, VERSE, HOOK, CHORUS, BRIDGE, CLIMAX, OUTRO }

internal fun lyricHooks(lyrics: TrackLyrics?, offset: Int): List<Long> {
    if (lyrics?.isSynced != true) return emptyList()
    val punctuation = Regex("[^\\p{L}\\p{N}]+")
    val lines = lyrics.lines.mapNotNull { line ->
        val ms = line.timeMs ?: return@mapNotNull null
        val key = line.text.lowercase().replace(punctuation, "")
        if (key.length < 4) null else key to (ms - offset)
    }
    // An echo on the next line alone is weak evidence for a returning hook.
    val groups = lines.groupBy({ it.first }, { it.second })
    return groups.values.filter { it.size > 1 && it.max() - it.min() >= 12000 }
        .flatten().distinct().sorted()
}

internal class DazuSections(profile: OsuAnalysisProfile) {
    private val barMs = 240000.0 / profile.bpm.coerceIn(45f, 360f)
    private val origin = profile.beatOffsetMs
    fun bar(time: Long) = ((time - origin) / barMs).toInt().coerceAtLeast(0)
    private val count = bar(profile.durationMs.coerceIn(0, 86_400_000)) + 1
    private val sections = Array(count) { DazuSection.VERSE }
    private val energy = FloatArray(count)
    private val hits = IntArray(count)
    private val repeated = IntArray(count)
    private val strength = FloatArray(count)
    private val fluid = BooleanArray(count)
    private val peaks = BooleanArray(count)
    private val fast = IntArray(count)
    private val punch = FloatArray(count)

    init {
        var previous = -10000L
        for (o in profile.onsets) {
            val i = bar(o.timeMs)
            if (i >= count) continue
            energy[i] += o.energyNorm
            hits[i]++
            if (o.timeMs - previous <= barMs * .083) fast[i]++
            previous = o.timeMs
            punch[i] += o.subBassStrength * .55f + o.highStrength * .45f
        }
        for (t in profile.hooks) {
            val i = bar(t)
            if (i < count) repeated[i]++
        }
        for (i in energy.indices) if (hits[i] > 0) energy[i] /= hits[i].toFloat()
        val mean = energy.sum() / hits.count { it > 0 }.coerceAtLeast(1)
        val densest = hits.maxOrNull()?.coerceAtLeast(1) ?: 1
        val fluidSong = fast.sum() > profile.onsets.size * .45f
        val quietStyle = profile.vibe == SongVibeCategory.SLOW_BURN ||
            profile.vibe == SongVibeCategory.AMBIENT_DRIFT
        for (i in sections.indices) {
            val e = energy[i]
            val density = hits[i].toFloat() / densest
            val attack = punch[i] / hits[i].coerceAtLeast(1)
            val lift = (e - (energy.getOrNull(i-1) ?: e)).coerceIn(0f, .4f)
            fluid[i] = fast[i] > hits[i] * .48f || fluidSong && attack < .72f ||
                (quietStyle && e < .7f)
            strength[i] = .66f * e + .17f * density + .12f * attack + .05f * lift
        }
        // Smooth across adjacent bars but never rank a silence as a peak.
        val scores = FloatArray(count) { i ->
            .60f * strength[i] + .20f * (strength.getOrNull(i-1) ?: strength[i]) +
                .20f * (strength.getOrNull(i+1) ?: strength[i])
        }
        val best = scores.maxOrNull() ?: 0f
        var chorusSeen = false
        for (i in sections.indices) {
            val e = energy[i]
            val hook = repeated[i] > 0 || (i > 0 && repeated[i-1] > 0)
            val strong = e >= .70f || (e > mean + .065f && e >= .52f)
            val sustained = maxOf(energy.getOrNull(i-1) ?: 0f, energy.getOrNull(i+1) ?: 0f) >= mean - .04f
            val peak = scores[i] >= best - .035f && strong && hits[i] >= 3
            peaks[i] = peak
            sections[i] = when {
                peak -> DazuSection.CLIMAX
                (strong && sustained) || (hook && e >= maxOf(.48f, mean - .06f)) -> DazuSection.CHORUS
                hook -> DazuSection.HOOK
                i < 2 -> DazuSection.INTRO
                i >= count - 3 -> DazuSection.OUTRO
                chorusSeen && e < mean - .12f -> DazuSection.BRIDGE
                else -> DazuSection.VERSE
            }
            if (strong) chorusSeen = true
        }
    }

    fun at(ms: Long) = sections.getOrNull(bar(ms)) ?: DazuSection.VERSE

    fun flick(ms: Long, expertPlus: Boolean): Boolean {
        val i = bar(ms)
        if (i >= count || !peaks[i]) return false
        val beat = (((ms - origin) / barMs - i) * 4).toInt()
        // Dense rolling percussion gets a shorter break than accent-led music.
        val length = (if (fluid[i]) 2 else 4) - (if (expertPlus) 0 else 1)
        val returningHook = repeated[i] > 0
        if (i % 4 == 2 && !returningHook && peaks.getOrNull(i-1) == true) return false
        return beat < length || returningHook && beat == 3
    }

    fun calmBeforePeak(ms: Long): Boolean {
        val i = bar(ms)
        return energy.getOrNull(i)?.let { it < .54f } == true &&
            sections.getOrNull(i + 1) in listOf(DazuSection.CHORUS, DazuSection.CLIMAX) &&
            energy[i + 1] - energy[i] > .20f
    }

    // Pick a real onset around each half beat. Leave the last beat of selected
    // bars free for a short stream, then snap back into a different shape.
    fun arrange(source: List<OsuOnset>, beatMs: Float, expertPlus: Boolean): List<OsuOnset> {
        val result = ArrayList<OsuOnset>(source.size)
        val spacing = (beatMs * .5f).roundToLong().coerceIn(110L, 310L)
        var last = -10000L
        for (o in source) {
            val dt = o.timeMs - last
            val jump = flick(o.timeMs, expertPlus)
            if (jump) {
                if (dt < spacing * .8f) continue
                result.add(o.copy(flick = true, subdivision = 2, sustainMs = 0))
            } else {
                result.add(o)
            }
            last = o.timeMs
        }
        return result
    }
}
