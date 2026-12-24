package app.dazzit.player.ui.screens

import app.dazzit.player.hardware.TrackLyrics
import kotlin.math.roundToLong

internal enum class DazuSection { INTRO, VERSE, PRE_CHORUS, HOOK, CHORUS, BRIDGE, CLIMAX, OUTRO }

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
    private val original = profile.onsets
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
    private val buildup = BooleanArray(count)
    private val followAttacks = BooleanArray(count)
    private val held = IntArray(count)
    private val fast = IntArray(count)
    private val punch = FloatArray(count)

    init {
        var previous = -10000L
        for (o in profile.onsets) {
            val i = bar(o.timeMs)
            if (i >= count) continue
            energy[i] += o.energyNorm
            hits[i]++
            if (o.sustainMs >= barMs * .15) held[i]++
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
        var chorusRuns = 0
        var inChorus = false
        for (i in sections.indices) {
            val e = energy[i]
            val hook = repeated[i] > 0 || (i > 0 && repeated[i-1] > 0)
            val strong = e >= .70f || (e > mean + .065f && e >= .52f)
            val sustained = maxOf(energy.getOrNull(i-1) ?: 0f, energy.getOrNull(i+1) ?: 0f) >= mean - .04f
            val peak = scores[i] >= best - .035f && strong && hits[i] >= 3
            // Sparse melody is not a half-time drum grid. Use measured attacks
            // and sustains here, keeping the fast chorus arranger intact.
            val sparse = hits[i] <= 6 || hits[i] <= 9 && fast[i] * 3 < hits[i]
            val sustainedMelody = held[i] * 2 >= hits[i] && hits[i] > 0
            followAttacks[i] = sparse && (hits[i] < 3 || sustainedMelody || e < .70f ||
                e < .80f && (quietStyle || barMs >= 2400 || !peak && !hook)) ||
                e < .46f && fast[i] * 2 < hits[i]
            peaks[i] = peak
            sections[i] = when {
                peak -> DazuSection.CLIMAX
                (strong && sustained) || (hook && e >= maxOf(.48f, mean - .06f)) -> DazuSection.CHORUS
                hook -> DazuSection.HOOK
                i < 2 -> DazuSection.INTRO
                i >= count - 3 -> DazuSection.OUTRO
                chorusRuns >= 2 && e < mean - .12f -> DazuSection.BRIDGE
                else -> DazuSection.VERSE
            }
            val chorus = sections[i] == DazuSection.CHORUS || peak
            if (chorus && !inChorus) chorusRuns++
            inChorus = chorus
        }
        // Read backward from a refrain or peak. Only extend a pre-chorus
        // through a continuous lift in energy or rhythmic density.
        for (start in 2 until count) {
            if (!peaks[start] && sections[start] != DazuSection.CHORUS) continue
            if (peaks[start - 1] || sections[start - 1] == DazuSection.CHORUS &&
                !peaks[start]) continue
            for (i in start - 1 downTo maxOf(1, start - 4)) {
                if (hits[i] !in 2..8 || hits[i - 1] == 0 || hits[i + 1] == 0 ||
                    peaks[i] || energy[i] > .8f || fast[i] * 3 >= hits[i] ||
                    repeated[i] > 0 || held[i] * 2 >= hits[i]) break
                fun rising(j: Int): Boolean {
                    val lift = energy[j] - energy[j - 1]
                    return lift >= .045f || lift >= 0f && hits[j] >= hits[j - 1] + 2
                }
                if (!rising(i) || !rising(i + 1)) break
                sections[i] = DazuSection.PRE_CHORUS
                followAttacks[i] = true
                buildup[i] = i == start - 1
            }
        }
        for (i in sections.indices) {
            if (sections[i] == DazuSection.BRIDGE && hits[i] <= 9 && fast[i] * 2 < hits[i]) {
                followAttacks[i] = true
            }
        }
    }

    fun at(ms: Long) = sections.getOrNull(bar(ms)) ?: DazuSection.VERSE

    fun flick(ms: Long, expertPlus: Boolean): Boolean {
        val i = bar(ms)
        if (i >= count || !peaks[i]) return false
        return expertPlus || (ms - origin) / barMs - i < .875
    }

    private fun jumpChain(ms: Long, plus: Boolean): Boolean {
        val i = bar(ms)
        if (i >= count || hits[i] == 0) return false
        // A rolling pickup at the end of selected peak bars.
        if (flick(ms, plus)) return !(plus && i % 4 == 3 && (ms - origin) / barMs - i >= .75)
        if (energy[i] < .43f && !fluid[i]) return false
        // Leave short rolling answers between jump phrases, especially on
        // percussion-led tracks. Strong hooks get the longer jump phrase.
        val phase = (ms - origin) / barMs - i
        val rolling = fluid[i] && repeated[i] == 0
        val breakLength = if (plus) .375 else .4375
        return when (i % 4) {
            1 -> phase >= breakLength
            3 -> !rolling || phase < 1 - breakLength
            2 -> true
            else -> true
        }
    }

    fun calmBeforePeak(ms: Long): Boolean {
        val i = bar(ms)
        return energy.getOrNull(i)?.let { it < .54f } == true &&
            sections.getOrNull(i + 1) in listOf(DazuSection.CHORUS, DazuSection.CLIMAX) &&
            energy[i + 1] - energy[i] > .20f
    }

    // Keep the original attacks in jump phrases. Only subdivide musical gaps,
    // never a break, and retain the existing stream fills in response phrases.
    fun arrange(source: List<OsuOnset>, beatMs: Float, expertPlus: Boolean): List<OsuOnset> {
        val result = ArrayList<OsuOnset>(source.size)
        source.filterTo(result) { !jumpChain(it.timeMs, expertPlus) }
        val floorMs = if (expertPlus) 58L else 80L
        var last = -10000L
        for ((index, o) in original.withIndex()) {
            if (!jumpChain(o.timeMs, expertPlus) || o.timeMs - last < floorMs) continue
            result.add(o.copy(flick = true, subdivision = 2, sustainMs = 0))
            last = o.timeMs
            val next = original.getOrNull(index + 1) ?: break
            val gap = next.timeMs - last
            if (gap > beatMs * 1.5f || o.energyNorm < .46f) continue
            val divisor = if (expertPlus || flick(last, false)) 4 else 2
            var steps = (gap * divisor / beatMs).roundToLong().coerceIn(1, 6)
            while (steps > 1 && gap / steps < floorMs) steps--
            for (j in 1L until steps) {
                val time = o.timeMs + gap * j / steps
                if (!jumpChain(time, expertPlus)) break
                result.add(o.copy(timeMs = time, flick = true, subdivision = 2, sustainMs = 0))
                last = time
            }
        }
        result.sortBy { it.timeMs }
        // Response phrases may have lost their subdivisions in the earlier
        // expansion. Carry the pulse across the join, including across a
        // single missing attack only when both sides confirm the same pulse.
        val paced = ArrayList<OsuOnset>(result.size)
        for ((i, a) in result.withIndex()) {
            paced.add(a)
            val b = result.getOrNull(i + 1) ?: break
            val gap = b.timeMs - a.timeMs
            if (gap < floorMs * 2 || gap > beatMs * 2.05f ||
                minOf(a.energyNorm, b.energyNorm) < .35f) continue
            val left = a.timeMs - (result.getOrNull(i - 1)?.timeMs ?: a.timeMs)
            val right = (result.getOrNull(i + 2)?.timeMs ?: b.timeMs) - b.timeMs
            val pulse = (left + right) / 2f
            val missed = pulse >= floorMs && kotlin.math.abs(left - right) <= pulse * .15f &&
                kotlin.math.abs(gap - 2 * pulse) <= pulse * .15f
            val step = beatMs / (if (expertPlus || flick(a.timeMs, false)) 4 else 2)
            val steps = when {
                missed && gap > step * 1.6f -> 2
                gap > beatMs * 1.05f || gap < step * 1.8f -> continue
                else -> (gap / step).roundToLong().coerceIn(2, 4)
            }
            if (gap / steps < floorMs) continue
            for (j in 1L until steps) {
                val ms = a.timeMs + gap * j / steps
                val jump = jumpChain(ms, expertPlus)
                paced.add(a.copy(timeMs = ms, subdivision = if (jump) 2 else 4,
                    sustainMs = 0, flick = jump))
            }
        }
        if (followAttacks.none { it } && buildup.none { it }) return paced
        fun melodic(o: OsuOnset): Boolean {
            val i = bar(o.timeMs)
            return i < count && (followAttacks[i] || buildup[i])
        }
        val arranged = paced.filterNotTo(ArrayList(paced.size), ::melodic)
        original.filterTo(arranged, ::melodic)
        // A single pickup between two established pulses, never over a rest.
        for (index in 1 until original.lastIndex) {
            val a = original[index]
            val i = bar(a.timeMs)
            if (buildup.getOrNull(i) != true || (a.timeMs - origin) / barMs - i < .5) continue
            val gap = original[index + 1].timeMs - a.timeMs
            val previous = a.timeMs - original[index - 1].timeMs
            if (gap !in (beatMs * .8f).toLong()..(beatMs * 1.1f).toLong() ||
                kotlin.math.abs(gap - previous) > gap * .12f || a.sustainMs > gap / 2) continue
            arranged.add(a.copy(timeMs = a.timeMs + gap / 2, subdivision = 2, sustainMs = 0))
        }
        arranged.sortBy { it.timeMs }
        return arranged
    }
}
