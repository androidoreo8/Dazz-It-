package app.dazzit.player.ui.screens

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin mirror of `rust-core/src/beatmap.rs` so Android fallback builds (without
 * `libdazzit_core.so`) run the identical authentic `512 × 384` deterministic osu! mapping,
 * slider polyline pre-computation, AR/CS timing, diagonal stacks, Catmull-Rom auto-cursor
 * trajectory, hit ripples, and visual latency offset (`-150..+150 ms`).
 *
 * Strictly read-only: never modifies playback audio or `fidelity.rs`.
 */
object OsuBeatmapConstants {
    const val PLAYFIELD_WIDTH = 512f
    const val PLAYFIELD_HEIGHT = 384f
    const val SAFE_MIN_X = 48f
    const val SAFE_MAX_X = 464f
    const val SAFE_MIN_Y = 48f
    const val SAFE_MAX_Y = 336f
    const val STACK_OFFSET_PX = -3f

    /** 4 harmonious combo colors cycling strictly on musical phrase boundaries. */
    val COMBO_COLORS = listOf(
        Color(0xFFFF66AB), // Rose pink
        Color(0xFF38BDF8), // Sky cyan
        Color(0xFFA78BFA), // Soft violet
        Color(0xFF34D399), // Mint emerald
    )
}

enum class OsuObjectKind { CIRCLE, SLIDER, SPINNER }
enum class OsuSliderKind { LINEAR, PERFECT_CIRCLE, BEZIER }
enum class OsuPatternKind { FLOW, JUMP, BURST, STREAM, KICKSLIDER, SUSTAIN_SLIDER, STACK, SPINNER }
private enum class OsuPhraseMode { MELODIC_CALM, BALANCED, PERCUSSIVE_FLOW, CLIMAX }

private data class PhraseSignature(
    val avgEnergy: Float,
    val avgSub: Float,
    val avgMid: Float,
    val avgHigh: Float,
    val fastRatio: Float,
    val sustainRatio: Float,
) {
    fun distanceTo(other: PhraseSignature): Float {
        val de = (avgEnergy - other.avgEnergy) * 0.65f
        val ds = avgSub - other.avgSub
        val dm = avgMid - other.avgMid
        val dh = avgHigh - other.avgHigh
        val df = (fastRatio - other.fastRatio) * 1.25f
        val dsu = (sustainRatio - other.sustainRatio) * 0.9f
        return kotlin.math.sqrt(de * de + ds * ds + dm * dm + dh * dh + df * df + dsu * dsu)
    }
}

private data class StoredMotif(
    val signature: PhraseSignature,
    val steps: List<Pair<Float, Float>>,
)

private enum class JumpMotifShape {
    BACK_AND_FORTH_12,
    TRIANGLE,
    SQUARE,
    STAR_5,
}

private data class PhraseStats(
    var count: Int = 0,
    var sumEnergy: Float = 0f,
    var sumSub: Float = 0f,
    var sumMid: Float = 0f,
    var sumHigh: Float = 0f,
    var sumSustainRatio: Float = 0f,
    var fastCount: Int = 0,
)

data class OsuPoint(val x: Float, val y: Float)

data class OsuOnset(
    val timeMs: Long,
    val subdivision: Int, // 1, 2, 3, 4, 6
    val subBassStrength: Float,
    val midStrength: Float,
    val highStrength: Float,
    val sustainMs: Int,
    val energyNorm: Float,
    val flick: Boolean = false,
)

data class OsuAnalysisProfile(
    val bpm: Float,
    val beatOffsetMs: Long,
    val durationMs: Long,
    val energyWindows: List<Float>,
    val onsets: List<OsuOnset>,
    val hooks: List<Long> = emptyList(),
    val vibe: SongVibeCategory? = null,
)

data class OsuCompiledObject(
    val id: Int,
    val kind: OsuObjectKind,
    val sliderKind: OsuSliderKind,
    val patternKind: OsuPatternKind,
    val timeMs: Long,
    val endTimeMs: Long,
    val x: Float,
    val y: Float,
    val endX: Float,
    val endY: Float,
    val repeats: Int,
    val stackDepth: Int,
    val comboNumber: Int,
    val comboColorIndex: Int,
    val newCombo: Boolean,
    val sliderPoints: List<OsuPoint>,
    val pixelLength: Float,
    val flick: Boolean = false,
)

data class OsuCursorKeyframe(
    val timeMs: Long,
    val x: Float,
    val y: Float,
    val flick: Boolean = false,
)

data class OsuCompiledBeatmap(
    val seedHash: Long,
    val bpm: Float,
    val approachRate: Float,
    val circleSize: Float,
    val circleRadiusPx: Float,
    val preemptMs: Long,
    val fadeInMs: Long,
    val durationMs: Long,
    val objects: List<OsuCompiledObject>,
    val cursorKeyframes: List<OsuCursorKeyframe>,
)

data class OsuVisibleObjectState(
    val id: Int,
    val kind: OsuObjectKind,
    val patternKind: OsuPatternKind,
    val x: Float,
    val y: Float,
    val endX: Float,
    val endY: Float,
    val repeats: Int,
    val comboNumber: Int,
    val comboColorIndex: Int,
    val approachProgress: Float,
    val opacity: Float,
    val hitProgress: Float,
    val sliderBall: OsuPoint?,
    val sliderActive: Boolean,
    val showReverseEnd: Boolean,
    val sliderPoints: List<OsuPoint>,
    val timeMs: Long = 0L,
)

data class OsuHitRippleState(
    val x: Float,
    val y: Float,
    val comboColorIndex: Int,
    val age: Float,
)

data class OsuBeatmapFrameState(
    val effectiveTimeMs: Long,
    val circleRadiusPx: Float,
    val cursorX: Float,
    val cursorY: Float,
    val cursorTrail: List<OsuPoint>,
    val visibleObjects: List<OsuVisibleObjectState>,
    val ripples: List<OsuHitRippleState>,
    val comboCount: Int,
)

/** Minimal deterministic SplitMix64 PRNG matching deterministic seeding semantics. */
private class DeterministicRng(seed: Long) {
    private var state = seed

    fun nextLong(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    fun nextFloat(): Float {
        val u = (nextLong() ushr 40).toDouble()
        return (u / (1L shl 24).toDouble()).toFloat()
    }

    fun nextInt(bound: Int): Int {
        if (bound <= 1) return 0
        return ((nextLong() ushr 33) % bound.toLong()).toInt()
    }
}

object OsuBeatmapEngine {
    fun circleRadiusForCs(cs: Float): Float =
        (54.4f - 4.48f * cs.coerceIn(0f, 10f)).coerceIn(12f, 44f)

    fun preemptMsForAr(ar: Float): Long {
        val c = ar.coerceIn(0f, 11f)
        val ms = when {
            c < 5f -> 1200f + 600f * (5f - c) / 5f
            c > 5f -> 1200f - 750f * (c - 5f) / 5f
            else -> 1200f
        }
        return ms.roundToLong().coerceAtLeast(300L)
    }

    fun fadeInMsForAr(ar: Float): Long {
        val c = ar.coerceIn(0f, 11f)
        val ms = when {
            c < 5f -> 800f + 400f * (5f - c) / 5f
            c > 5f -> 800f - 500f * (c - 5f) / 5f
            else -> 800f
        }
        return ms.roundToLong().coerceIn(180L, preemptMsForAr(ar))
    }

    fun computeSeedHash(trackKey: String, durationMs: Long, audioFingerprint: Long): Long {
        var h = -0x340d631b7bdddcdbL // FNV-1a 64-bit offset basis
        for (b in trackKey.toByteArray(Charsets.UTF_8)) {
            h = (h xor (b.toLong() and 0xFFL)) * 0x100000001b3L
        }
        h = (h xor durationMs) * 0x100000001b3L
        h = (h xor audioFingerprint) * 0x100000001b3L
        return h
    }

    /**
     * Prevents half-time BPM octave collapse (e.g. 64 BPM detected on a 128 BPM track)
     * while preserving genuinely calm ambient/ballad tempos.
     */
    fun resolveEffectiveBpm(rawBpm: Float, energyLevel: Float, onsetDensityHz: Float = 0f): Float {
        val clamped = rawBpm.coerceIn(45f, 360f)
        val shouldDouble = clamped < 92f && (energyLevel >= 0.45f || onsetDensityHz >= 1.50f)
        val promoted = if (shouldDouble) clamped * 2f else clamped
        return promoted.coerceIn(45f, 360f)
    }

    /** Synthesizes an energy-segmented, beat-locked analysis profile from vibe metadata when PCM isn't pre-scanned. */
    fun buildAnalysisFromVibe(
        vibe: SongVibeProfile,
        durationMs: Long,
    ): OsuAnalysisProfile {
        val bpm = resolveEffectiveBpm(vibe.bpmEstimate, vibe.energyLevel)
        val safeDur = durationMs.coerceIn(15_000L, 3_600_000L)
        val beatMs = 60_000f / bpm
        val totalBeats = (safeDur / beatMs).toInt()
        val bars = (totalBeats / 4).coerceAtLeast(1)
        val energyBase = vibe.energyLevel.coerceIn(0.22f, 0.92f)
        val energyWindows = List(bars) { b ->
            val phase = (b.toFloat() / bars.toFloat()) * PI.toFloat() * 2f
            val wave = sin(phase) * 0.5f + 0.5f
            val chorusLift = if (b % 16 in 8..15) 0.14f else -0.06f
            (energyBase * 0.72f + wave * 0.28f + chorusLift).coerceIn(0.18f, 0.98f)
        }

        val maxIntro = if (vibe.isSlowSong) 10 else 4
        val introBeats = ((vibe.introHoldMs / beatMs).roundToInt()).coerceIn(2, maxIntro)
        val isMelodicSlow = vibe.isSlowSong || bpm < 96f
        val onsets = ArrayList<OsuOnset>(totalBeats * 2)
        for (beat in introBeats until (totalBeats - 2).coerceAtLeast(introBeats)) {
            val bar = (beat / 4).coerceAtMost(energyWindows.lastIndex)
            val energy = energyWindows[bar]
            val tMs = (beat * beatMs).roundToLong()
            val downbeat = beat % 4 == 0
            val calmPhraseHold = isMelodicSlow && downbeat && bar % 8 == 6
            val wantsSustain = calmPhraseHold ||
                (isMelodicSlow && (downbeat || beat % 2 == 0)) ||
                (energy < 0.65f && !downbeat && beat % 2 == 1)
            val sustainMs = when {
                calmPhraseHold -> (beatMs * 2.25f).roundToInt()
                isMelodicSlow && wantsSustain -> (beatMs * 1.12f).roundToInt()
                wantsSustain -> (beatMs * 0.92f).roundToInt()
                else -> 120
            }
            onsets.add(
                OsuOnset(
                    timeMs = tMs,
                    subdivision = 1,
                    subBassStrength = when {
                        isMelodicSlow && downbeat -> 0.42f
                        isMelodicSlow -> 0.24f
                        downbeat -> 0.9f
                        else -> 0.56f
                    },
                    midStrength = when {
                        isMelodicSlow -> 0.78f
                        energy > 0.62f -> 0.72f
                        else -> 0.48f
                    },
                    highStrength = when {
                        isMelodicSlow -> 0.16f
                        energy > 0.72f -> 0.80f
                        else -> 0.30f
                    },
                    sustainMs = sustainMs,
                    energyNorm = if (isMelodicSlow) (energy * 0.76f).coerceIn(0.18f, 0.72f) else energy,
                ),
            )
            // 1/2 beat hits scale up on energetic phrases; melodic slow songs stay sparse and flowing
            if (energy > 0.46f && (!isMelodicSlow || (energy > 0.66f && beat % 2 == 1))) {
                onsets.add(
                    OsuOnset(
                        timeMs = ((beat + 0.5f) * beatMs).roundToLong(),
                        subdivision = 2,
                        subBassStrength = if (isMelodicSlow) 0.18f else if (energy > 0.74f) 0.55f else 0.34f,
                        midStrength = if (isMelodicSlow) 0.72f else 0.66f,
                        highStrength = if (isMelodicSlow) 0.18f else 0.60f,
                        sustainMs = if (isMelodicSlow) (beatMs * 0.78f).roundToInt() else 90,
                        energyNorm = if (isMelodicSlow) (energy * 0.74f).coerceIn(0.18f, 0.70f) else energy,
                    ),
                )
            }
            // High-energy bursts (3–5 notes) and streams (6+ notes) on 1/4 subdivisions
            if (energy > 0.76f && !isMelodicSlow && beat % 4 == 3) {
                val count = if (energy > 0.86f) 6 else 4
                for (s in 1 until count) {
                    val subT = tMs + ((beatMs * 0.25f) * s).roundToLong()
                    if (subT < safeDur - 1200L) {
                        onsets.add(
                            OsuOnset(
                                timeMs = subT,
                                subdivision = 4,
                                subBassStrength = 0.25f,
                                midStrength = 0.52f,
                                highStrength = 0.92f,
                                sustainMs = 55,
                                energyNorm = energy,
                            ),
                        )
                    }
                }
            }
        }
        onsets.sortBy { it.timeMs }
        return OsuAnalysisProfile(
            bpm = bpm,
            beatOffsetMs = 0L,
            durationMs = safeDur,
            energyWindows = energyWindows,
            onsets = onsets,
        )
    }

    /**
     * Converts real scanned `VisualNote` timestamps from local audio into an [OsuAnalysisProfile]
     * so `Easy..Expert+` difficulty tiers work identically on scanned local files and streams.
     */
    fun buildAnalysisFromScan(
        notes: List<uniffi.dazzit_core.VisualNote>,
        durationMs: Long,
    ): OsuAnalysisProfile {
        val safeDur = durationMs.coerceIn(10_000L, 3_600_000L)
        if (notes.isEmpty()) {
            return OsuAnalysisProfile(
                bpm = 120f,
                beatOffsetMs = 0L,
                durationMs = safeDur,
                energyWindows = listOf(0.5f),
                onsets = emptyList(),
            )
        }
        val periods = notes.map { it.periodMs }.filter { it > 0L }.sorted()
        val firstPeriod = periods.getOrNull(periods.size / 2)?.toFloat() ?: 500f
        val bpm = (60_000f / firstPeriod).coerceIn(45f, 360f)
        val beatMs = 60_000f / bpm
        val bars = ((safeDur / (beatMs * 4f)).toInt()).coerceAtLeast(1)
        val energyWindows = MutableList(bars) { 0.45f }
        val barCounts = IntArray(bars)
        val onsets = ArrayList<OsuOnset>(notes.size)
        for (i in notes.indices) {
            val n = notes[i]
            val prevT = if (i > 0) notes[i - 1].timeMs else (n.timeMs - beatMs.toLong()).coerceAtLeast(0L)
            val dt = (n.timeMs - prevT).coerceAtLeast(1L).toFloat()
            val sub = when {
                dt <= beatMs * 0.30f -> 4
                dt <= beatMs * 0.42f -> 3
                dt <= beatMs * 0.65f -> 2
                else -> 1
            }
            val barIdx = ((n.timeMs / (beatMs * 4f)).toInt()).coerceIn(0, bars - 1)
            barCounts[barIdx]++
            val sustainMs = (n.endMs - n.timeMs).coerceAtLeast(60L).toInt()
            val peak = n.accents.maxOrNull() ?: 0f
            fun accent(band: Int, fallback: Float): Float =
                if (peak > .0001f && n.accents.size == 3) (n.accents[band] / peak).coerceIn(0f, 1f)
                else fallback
            val kind = OsuObjectKind.entries.getOrNull(n.kind.toInt()) ?: OsuObjectKind.CIRCLE
            onsets.add(
                OsuOnset(
                    timeMs = n.timeMs,
                    subdivision = sub,
                    subBassStrength = accent(0, if (sub == 1) 0.72f else 0.42f),
                    midStrength = accent(1, if (kind == OsuObjectKind.SLIDER) 0.80f else 0.56f),
                    highStrength = accent(2, if (sub >= 4) 0.88f else 0.44f),
                    sustainMs = sustainMs,
                    energyNorm = n.energy.coerceIn(0f, 1f),
                ),
            )
        }
        val maxCount = barCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
        for (b in 0 until bars) {
            energyWindows[b] = (0.28f + 0.68f * (barCounts[b].toFloat() / maxCount.toFloat())).coerceIn(0.22f, 0.98f)
        }
        val enriched = onsets.map { o ->
            val barIdx = ((o.timeMs / (beatMs * 4f)).toInt()).coerceIn(0, bars - 1)
            o.copy(energyNorm = (o.energyNorm * .78f + energyWindows[barIdx] * .22f).coerceIn(0f, 1f))
        }
        return OsuAnalysisProfile(
            bpm = bpm,
            beatOffsetMs = notes.first().timeMs % firstPeriod.toLong(),
            durationMs = safeDur,
            energyWindows = energyWindows,
            onsets = enriched,
        )
    }

    /** Generates an authentic deterministic `512 × 384` beatmap with pre-computed sliders & Catmull-Rom cursor. */
    fun generateBeatmap(
        trackKey: String,
        analysis: OsuAnalysisProfile,
        audioFingerprint: Long = 0L,
        approachRate: Float = 9.0f,
        circleSize: Float = 4.0f,
        densityScale: Float = 1.0f,
    ): OsuCompiledBeatmap {
        val seed = computeSeedHash(trackKey, analysis.durationMs, audioFingerprint)
        val rng = DeterministicRng(seed)
        val ar = approachRate.coerceIn(4f, 11f)
        val cs = circleSize.coerceIn(2f, 7f)
        val radius = circleRadiusForCs(cs)
        val preemptMs = preemptMsForAr(ar)
        val fadeInMs = fadeInMsForAr(ar)
        val beatMs = (60_000f / analysis.bpm.coerceIn(45f, 360f)).coerceAtLeast(166.7f)
        val svPxPerMs = (0.34f + 0.18f * densityScale.coerceIn(0.4f, 2.2f)).coerceIn(0.24f, 0.96f)
        val phraseModes = classifyPhraseModes(analysis.onsets, beatMs, analysis.bpm)
        val phraseSignatures = computePhraseSignatures(analysis.onsets, beatMs)

        val objects = ArrayList<OsuCompiledObject>(analysis.onsets.size)
        val anchors = arrayOf(
            OsuPoint(OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.382f, OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.382f),
            OsuPoint(OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.618f, OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.382f),
            OsuPoint(OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.618f, OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.618f),
            OsuPoint(OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.382f, OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.618f),
        )
        val startAnchor = anchors[rng.nextInt(anchors.size)]
        var curX = startAnchor.x
        var curY = startAnchor.y
        var flowAngle = rng.nextFloat() * 2f * PI.toFloat()
        var spinSign = if (rng.nextFloat() < 0.5f) 1f else -1f
        var comboNum = 1
        var comboColor = 0
        var lastEndMs = 0L
        var lastSpinnerEnd = -1L
        var spinnerCount = 0
        val sections = DazuSections(analysis)
        var flickNumber = 0
        var lastBeatBucket = -1L
        var stackDepth = 0
        var consecutiveFast = 0
        var idCounter = 0
        var phraseRng = DeterministicRng(seed)
        val similarityMotifBank = ArrayList<StoredMotif>(16)
        var currentMotif = ArrayList<Pair<Float, Float>>(12)
        var currentPhraseSig: PhraseSignature? = null
        var currentMotifIdx = 0
        var activeReplayMotif: List<Pair<Float, Float>>? = null
        var activeReplaySign = 1f
        var activeIntensityScale = 1f
        var activeJumpShape = JumpMotifShape.BACK_AND_FORTH_12
        var jumpShapeStep = 0

        for ((idx, onset) in analysis.onsets.withIndex()) {
            val minGap = when {
                onset.flick && objects.lastOrNull()?.let { it.flick && it.kind == OsuObjectKind.SLIDER } == true -> 32L
                onset.subdivision >= 4 && densityScale >= 1.6f -> 25L
                onset.subdivision >= 4 -> 38L
                else -> 50L
            }
            if (objects.isNotEmpty() && onset.timeMs < lastEndMs + minGap) continue
            val dtMs = objects.lastOrNull()?.let { (onset.timeMs - it.endTimeMs).coerceAtLeast(25L) } ?: beatMs.roundToLong()
            val beatBucket = (onset.timeMs / (beatMs * 4f)).toLong()
            val isNewPhrase = idx == 0 || beatBucket != lastBeatBucket
            if (isNewPhrase) {
                val prevSig = currentPhraseSig
                if (prevSig != null && currentMotif.size in 3..12 && similarityMotifBank.size < 24) {
                    similarityMotifBank.add(StoredMotif(prevSig, currentMotif.toList()))
                }
                currentMotif = ArrayList(12)
                currentMotifIdx = 0
                lastBeatBucket = beatBucket
                // Phrase-anchored PRNG so Easy..Expert+ share identical macro anchors & spin flips.
                phraseRng = DeterministicRng(seed xor (beatBucket * -0x61c8864680b583ebL))
                val newSig = phraseSignatures[beatBucket]
                currentPhraseSig = newSig
                // Rhythm & Melody Similarity Engine: recall similar earlier phrase & scale by intensity!
                val bestMatch = if (newSig != null) {
                    similarityMotifBank.minByOrNull { it.signature.distanceTo(newSig) }
                        ?.takeIf { it.signature.distanceTo(newSig) < 0.34f }
                } else {
                    null
                }
                if (bestMatch != null && newSig != null) {
                    activeReplayMotif = bestMatch.steps
                    activeReplaySign = if (beatBucket % 2L == 0L) -1f else 1f
                    activeIntensityScale = (newSig.avgEnergy / bestMatch.signature.avgEnergy.coerceAtLeast(0.20f))
                        .coerceIn(0.85f, 1.45f)
                } else {
                    activeReplayMotif = null
                    activeReplaySign = 1f
                    activeIntensityScale = 1f
                }
                activeJumpShape = when {
                    (newSig?.avgEnergy ?: onset.energyNorm) >= 0.82f && densityScale >= 1.4f -> JumpMotifShape.STAR_5
                    (newSig?.fastRatio ?: 0f) >= 0.35f -> JumpMotifShape.BACK_AND_FORTH_12
                    phraseRng.nextFloat() < 0.45f -> JumpMotifShape.TRIANGLE
                    else -> JumpMotifShape.SQUARE
                }
                jumpShapeStep = 0
                if (idx > 0) {
                    comboNum = 1
                    comboColor = (comboColor + 1) % OsuBeatmapConstants.COMBO_COLORS.size
                    if (beatBucket % 2L == 0L) spinSign = -spinSign
                }
            }

            // Look ahead so bursts and streams start tight from note 1 instead of lagging.
            val nextDtMs = if (idx + 1 < analysis.onsets.size) {
                (analysis.onsets[idx + 1].timeMs - onset.timeMs).coerceAtLeast(1L)
            } else {
                beatMs.roundToLong()
            }
            // Lower tiers follow the existing pulse at their own spacing. No extra taps.
            val gentleRun = densityScale <= 1.20f && onset.energyNorm >= .53f &&
                dtMs <= beatMs * (if (densityScale < .7f) 1.12f else .64f) &&
                nextDtMs <= beatMs * 1.12f && beatBucket % 3L != 2L
            val isFast = gentleRun || dtMs <= beatMs * 0.34f || onset.subdivision >= 4
            val enteringFast = !isFast && nextDtMs <= beatMs * 0.30f && idx + 2 < analysis.onsets.size
            consecutiveFast = when {
                isFast -> consecutiveFast + 1
                enteringFast -> 3
                else -> 0
            }

            val phraseMode = phraseModes[beatBucket] ?: OsuPhraseMode.BALANCED
            val intro = onset.timeMs <= minOf(12000L, analysis.durationMs / 8)
            val outro = analysis.durationMs - onset.timeMs <= minOf(12000L, analysis.durationMs / 8)
            val roomForSpin = minOf(onset.sustainMs.toLong(), analysis.durationMs - onset.timeMs - 100L)
            val spinDuration = minOf(roomForSpin, (beatMs * 2.25f).toLong().coerceIn(900L, 2000L))
            if (!onset.flick && spinnerCount < 2 && (lastSpinnerEnd < 0 || onset.timeMs - lastSpinnerEnd > 60000L) &&
                onset.energyNorm < .58f && !isFast && roomForSpin >= 900L &&
                (intro || outro || sections.calmBeforePeak(onset.timeMs)) &&
                analysis.onsets.asSequence().drop(idx + 1).takeWhile { it.timeMs < onset.timeMs + spinDuration + 50L }
                    .none { it.energyNorm >= .7f || it.flick }) {
                val dur = spinDuration
                spinnerCount++
                objects.add(
                    OsuCompiledObject(
                        id = idCounter++,
                        kind = OsuObjectKind.SPINNER,
                        sliderKind = OsuSliderKind.LINEAR,
                        patternKind = OsuPatternKind.SPINNER,
                        timeMs = onset.timeMs,
                        endTimeMs = onset.timeMs + dur,
                        x = OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f,
                        y = OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f,
                        endX = OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f,
                        endY = OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f,
                        repeats = 1,
                        stackDepth = 0,
                        comboNumber = 1,
                        comboColorIndex = comboColor,
                        newCombo = true,
                        sliderPoints = emptyList(),
                        pixelLength = 0f,
                    ),
                )
                lastEndMs = onset.timeMs + dur
                lastSpinnerEnd = lastEndMs
                curX = OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f
                curY = OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f
                comboNum = 1
                comboColor = (comboColor + 1) % OsuBeatmapConstants.COMBO_COLORS.size
                continue
            }

            val prevPattern = objects.lastOrNull()?.patternKind
            val isStack = !gentleRun && phraseMode != OsuPhraseMode.MELODIC_CALM &&
                onset.subdivision <= 2 &&
                onset.energyNorm < 0.58f &&
                dtMs >= beatMs * 0.45f &&
                dtMs <= beatMs * 0.65f &&
                rng.nextFloat() < 0.22f &&
                stackDepth < 4 &&
                prevPattern == OsuPatternKind.FLOW

            val modeSpacing = when (phraseMode) {
                OsuPhraseMode.MELODIC_CALM -> 0.80f
                OsuPhraseMode.BALANCED -> 1.0f
                OsuPhraseMode.PERCUSSIVE_FLOW -> 1.15f
                OsuPhraseMode.CLIMAX -> if (densityScale >= 1.6f) 1.55f else 1.28f
            }
            val spacingMult = (0.16f + onset.energyNorm * 0.28f) * densityScale.coerceIn(0.5f, 2.0f) * modeSpacing
            var nextX: Float
            var nextY: Float
            val patternKind: OsuPatternKind

            if (onset.flick) {
                stackDepth = 0
                consecutiveFast = 0
                val turn = when ((flickNumber++ + beatBucket.toInt()) % 6) {
                    0, 2 -> 2.82f
                    1 -> -2.26f
                    3 -> 1.73f
                    4 -> -2.85f
                    else -> 2.14f
                }
                val reach = minOf(dtMs * (if (densityScale >= 1.6f) 4.4f else 3.5f),
                    155f + onset.energyNorm * 210f)
                val aim = flowAngle + turn * spinSign
                // Prefer the intended angle, rotate inward instead of clamping at a wall.
                var best = Float.NEGATIVE_INFINITY
                var target = OsuPoint(curX, curY)
                for (n in 0..12) {
                    val angle = aim + ((n + 1) / 2) * (if (n % 2 == 0) .50f else -.50f)
                    val pt = clampPlayfield(curX + cos(angle) * reach, curY + sin(angle) * reach, radius)
                    val travel = hypot(pt.x - curX, pt.y - curY)
                    val prev = objects.getOrNull(objects.size - 2)
                    val crowded = prev != null && hypot(pt.x - prev.x, pt.y - prev.y) < radius * 2.1f
                    val score = travel - n * 7f - (if (crowded) 100f else 0f)
                    if (score > best) { best = score; target = pt }
                }
                nextX = target.x
                nextY = target.y
                flowAngle = atan2(nextY - curY, nextX - curX)
                patternKind = OsuPatternKind.JUMP
            } else if (isStack) {
                stackDepth++
                nextX = curX + OsuBeatmapConstants.STACK_OFFSET_PX
                nextY = curY + OsuBeatmapConstants.STACK_OFFSET_PX
                patternKind = OsuPatternKind.STACK
            } else {
                stackDepth = 0
                var dist: Float
                val angleDelta: Float
                val allowJump = phraseMode != OsuPhraseMode.MELODIC_CALM &&
                    ((phraseMode == OsuPhraseMode.CLIMAX && onset.energyNorm > 0.66f && dtMs >= beatMs * 0.38f) ||
                        (phraseMode == OsuPhraseMode.PERCUSSIVE_FLOW && onset.energyNorm > 0.60f && onset.subBassStrength > 0.42f && dtMs >= beatMs * 0.40f) ||
                        (onset.energyNorm > 0.70f && dtMs >= beatMs * 0.42f && onset.subBassStrength > 0.48f))
                when {
                    (gentleRun && consecutiveFast >= 2) || consecutiveFast >= (if (densityScale >= 1.45f && onset.subdivision >= 4) 3 else 6) && (phraseMode != OsuPhraseMode.MELODIC_CALM || densityScale >= 1.6f) -> {
                        val maxStreamD = (dtMs * 0.92f).coerceIn(22f, 68f)
                        dist = (20f + onset.energyNorm * 24f * densityScale.coerceIn(0.8f, 1.9f)).coerceIn(16f, maxStreamD)
                        // Bend successive groups back across the stage instead of orbiting one point.
                        val turn = if ((consecutiveFast / 8) % 2 == 0) spinSign else -spinSign
                        angleDelta = turn * (.17f + onset.highStrength * .17f)
                        patternKind = OsuPatternKind.STREAM
                    }
                    consecutiveFast >= 3 && (phraseMode != OsuPhraseMode.MELODIC_CALM || densityScale >= 1.6f) -> {
                        val maxBurstD = (dtMs * 0.88f).coerceIn(20f, 56f)
                        dist = (18f + onset.energyNorm * 18f * densityScale.coerceIn(0.8f, 1.8f)).coerceIn(15f, maxBurstD)
                        angleDelta = spinSign * 0.16f
                        patternKind = OsuPatternKind.BURST
                    }
                    allowJump -> {
                        val jumpBoost = when {
                            phraseMode == OsuPhraseMode.CLIMAX && densityScale >= 1.6f -> 1.85f
                            densityScale >= 1.6f -> 1.55f
                            phraseMode == OsuPhraseMode.CLIMAX -> 1.35f
                            else -> 1.18f
                        }
                        val maxJump = (dtMs * 2.35f).coerceIn(140f, 340f)
                        dist = (dtMs * spacingMult * jumpBoost * activeIntensityScale).coerceIn(95f, maxJump)
                        val deg = when (activeJumpShape) {
                            JumpMotifShape.BACK_AND_FORTH_12 -> if (jumpShapeStep % 2 == 0) 162f else -162f
                            JumpMotifShape.TRIANGLE -> 120f * spinSign
                            JumpMotifShape.SQUARE -> 90f * spinSign
                            JumpMotifShape.STAR_5 -> 144f * spinSign
                        }
                        jumpShapeStep++
                        angleDelta = deg * PI.toFloat() / 180f
                        patternKind = OsuPatternKind.JUMP
                    }
                    phraseMode == OsuPhraseMode.MELODIC_CALM -> {
                        val motifStep = activeReplayMotif?.getOrNull(currentMotifIdx)
                        if (motifStep != null) {
                            dist = (motifStep.first * activeIntensityScale).coerceIn(28f, 138f)
                            angleDelta = motifStep.second * activeReplaySign
                        } else {
                            dist = (dtMs * spacingMult).coerceIn(28f, 128f)
                            angleDelta = spinSign * (0.28f + phraseRng.nextFloat() * 0.34f)
                        }
                        patternKind = OsuPatternKind.FLOW
                    }
                    else -> {
                        val motifStep = activeReplayMotif?.getOrNull(currentMotifIdx)
                        if (motifStep != null) {
                            dist = (motifStep.first * densityScale.coerceIn(0.75f, 1.65f) * activeIntensityScale).coerceIn(32f, 210f)
                            angleDelta = motifStep.second * activeReplaySign
                        } else {
                            dist = (dtMs * spacingMult).coerceIn(32f, 185f)
                            angleDelta = spinSign * (0.35f + phraseRng.nextFloat() * 0.48f)
                        }
                        patternKind = OsuPatternKind.FLOW
                    }
                }
                if (currentMotif.size < 12) currentMotif.add(dist to angleDelta)
                currentMotifIdx++
                // Soft center-seeking steering so patterns breathe across the playfield instead of hugging walls.
                flowAngle += angleDelta
                val distFromCenter = hypot(curX - OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f, curY - OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f)
                if (distFromCenter > 155f) {
                    val toCenter = atan2(OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f - curY, OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f - curX)
                    val diff = atan2(sin(toCenter - flowAngle), cos(toCenter - flowAngle))
                    flowAngle += diff * 0.34f
                }
                val cap = if (onset.subdivision >= 4) .92f else 2.35f
                dist = minOf(dist, dtMs * cap)
                nextX = curX + cos(flowAngle) * dist
                nextY = curY + sin(flowAngle) * dist
                if (nextX < OsuBeatmapConstants.SAFE_MIN_X || nextX > OsuBeatmapConstants.SAFE_MAX_X) {
                    flowAngle = PI.toFloat() - flowAngle
                    nextX = curX + cos(flowAngle) * dist
                }
                if (nextY < OsuBeatmapConstants.SAFE_MIN_Y || nextY > OsuBeatmapConstants.SAFE_MAX_Y) {
                    flowAngle = -flowAngle
                    nextY = curY + sin(flowAngle) * dist
                }
                val clamped = clampPlayfield(nextX, nextY, radius)
                nextX = clamped.x
                nextY = clamped.y
            }

            // Active vs. passive mapping contrast driven by PhraseMode — real osu! mixes
            // flicky jumps, rhythmic kicksliders, back-and-forth repeat sliders, bursts, and streams.
            val prevWasSlider = objects.lastOrNull()?.kind == OsuObjectKind.SLIDER
            val wantsKickslider = when (phraseMode) {
                OsuPhraseMode.MELODIC_CALM -> false
                OsuPhraseMode.BALANCED -> onset.subdivision <= 2 &&
                    onset.energyNorm > 0.45f &&
                    !prevWasSlider &&
                    phraseRng.nextFloat() < 0.30f &&
                    consecutiveFast < 3
                OsuPhraseMode.PERCUSSIVE_FLOW, OsuPhraseMode.CLIMAX -> onset.subdivision <= 2 &&
                    onset.energyNorm > 0.52f &&
                    !prevWasSlider &&
                    phraseRng.nextFloat() < 0.28f &&
                    consecutiveFast < 3
            }
            val wantsSustainSlider = when (phraseMode) {
                OsuPhraseMode.MELODIC_CALM -> consecutiveFast < 3 && (
                    (onset.sustainMs >= beatMs * 0.38f && onset.midStrength > 0.22f) ||
                        (onset.subdivision == 1 && phraseRng.nextFloat() < 0.72f)
                    )
                OsuPhraseMode.BALANCED -> onset.subdivision <= 2 &&
                    consecutiveFast < 3 &&
                    (!prevWasSlider || onset.sustainMs >= beatMs * 0.85f) &&
                    (onset.sustainMs >= beatMs * 0.48f || phraseRng.nextFloat() < 0.22f)
                OsuPhraseMode.PERCUSSIVE_FLOW -> onset.subdivision <= 2 &&
                    consecutiveFast < 2 &&
                    !prevWasSlider &&
                    (onset.sustainMs >= beatMs * 0.65f || phraseRng.nextFloat() < 0.18f)
                OsuPhraseMode.CLIMAX -> onset.subdivision <= 2 &&
                    consecutiveFast < 2 &&
                    !prevWasSlider &&
                    (onset.sustainMs >= beatMs * 0.72f || phraseRng.nextFloat() < 0.16f)
            }

            val exitGap = if (onset.flick && analysis.onsets.getOrNull(idx + 1)?.flick == true) 32L else 50L
            val room = minOf(nextDtMs - exitGap, analysis.durationMs - onset.timeMs)
            val shortPair = prevWasSlider && onset.midStrength > .58f &&
                onset.sustainMs >= beatMs * .45f && !isFast && comboNum % 4 == 2
            // A single short slide occupies part of one jump interval. Reserve
            // at least 32 ms for the exit so no next attack is lost.
            val snapSlider = onset.flick && !prevWasSlider && when (flickNumber % 17) {
                3, 7, 12, 15 -> true
                else -> false
            } &&
                nextDtMs in 60L..240L && room >= 28L &&
                (onset.timeMs - analysis.beatOffsetMs) % (beatMs * 4f) >= beatMs
            if (snapSlider || (!onset.flick && !gentleRun && (wantsKickslider || wantsSustainSlider || shortPair) && room >= 95L)) {
                val sliderDur = minOf(room, if (snapSlider) 42L + (flickNumber * 13L % 31L) else if (wantsKickslider || shortPair) {
                    (beatMs * 0.42f).coerceIn(135f, 240f).toLong()
                } else {
                    val maxBeatMult = if (phraseMode == OsuPhraseMode.MELODIC_CALM) 2.2f else 1.75f
                    onset.sustainMs.toFloat().coerceIn(beatMs * 0.5f, beatMs * maxBeatMult).toLong()
                })
                // Authentic repeat sliders: 1 (single), 2 (back-and-forth), 3 (triple), or 4 (quick buzz).
                val repRoll = phraseRng.nextFloat()
                val repeats = when {
                    sliderDur < 190L || shortPair -> 1
                    wantsKickslider && repRoll < 0.24f -> 2
                    wantsKickslider -> 1
                    repRoll < 0.12f && onset.energyNorm > 0.65f -> 4
                    repRoll < 0.28f -> 3
                    repRoll < 0.55f -> 2
                    else -> 1
                }
                val targetLen = if (snapSlider) {
                    (sliderDur * (1.1f + .24f * (flickNumber % 4))).coerceIn(36f, 126f)
                } else ((sliderDur / repeats) * svPxPerMs).coerceIn(36f, 185f)
                val sliderKind = if (snapSlider) {
                    when (flickNumber % 3) {
                        0 -> OsuSliderKind.LINEAR
                        1 -> OsuSliderKind.BEZIER
                        else -> OsuSliderKind.PERFECT_CIRCLE
                    }
                } else if (shortPair) OsuSliderKind.LINEAR else if (phraseMode == OsuPhraseMode.MELODIC_CALM) {
                    val r = rng.nextFloat()
                    when {
                        r < 0.42f -> OsuSliderKind.PERFECT_CIRCLE
                        r < 0.78f -> OsuSliderKind.BEZIER
                        else -> OsuSliderKind.LINEAR
                    }
                } else if (wantsKickslider) {
                    OsuSliderKind.LINEAR
                } else {
                    when (rng.nextInt(3)) {
                        0 -> OsuSliderKind.LINEAR
                        1 -> OsuSliderKind.PERFECT_CIRCLE
                        else -> OsuSliderKind.BEZIER
                    }
                }
                val (pts, exitAngle) = buildSliderPolyline(nextX, nextY, flowAngle, spinSign, targetLen, sliderKind, radius)
                val tail = pts.lastOrNull() ?: OsuPoint(nextX, nextY)
                objects.add(
                    OsuCompiledObject(
                        id = idCounter++,
                        flick = onset.flick,
                        kind = OsuObjectKind.SLIDER,
                        sliderKind = sliderKind,
                        patternKind = if (snapSlider || wantsKickslider) OsuPatternKind.KICKSLIDER else OsuPatternKind.SUSTAIN_SLIDER,
                        timeMs = onset.timeMs,
                        endTimeMs = onset.timeMs + sliderDur,
                        x = nextX,
                        y = nextY,
                        endX = tail.x,
                        endY = tail.y,
                        repeats = repeats,
                        stackDepth = 0,
                        comboNumber = comboNum++,
                        comboColorIndex = comboColor,
                        newCombo = isNewPhrase,
                        sliderPoints = pts,
                        pixelLength = polylineLength(pts),
                    ),
                )
                if (repeats % 2 == 0) {
                    curX = nextX
                    curY = nextY
                    flowAngle = exitAngle + PI.toFloat()
                } else {
                    curX = tail.x
                    curY = tail.y
                    flowAngle = exitAngle
                }
                lastEndMs = onset.timeMs + sliderDur
            } else {
                objects.add(
                    OsuCompiledObject(
                        id = idCounter++,
                        flick = onset.flick,
                        kind = OsuObjectKind.CIRCLE,
                        sliderKind = OsuSliderKind.LINEAR,
                        patternKind = patternKind,
                        timeMs = onset.timeMs,
                        endTimeMs = onset.timeMs,
                        x = nextX,
                        y = nextY,
                        endX = nextX,
                        endY = nextY,
                        repeats = 1,
                        stackDepth = stackDepth,
                        comboNumber = comboNum++,
                        comboColorIndex = comboColor,
                        newCombo = isNewPhrase,
                        sliderPoints = emptyList(),
                        pixelLength = 0f,
                    ),
                )
                curX = nextX
                curY = nextY
                lastEndMs = onset.timeMs
            }
        }

        applyStackLeniency(objects, preemptMs)
        val keyframes = buildCursorKeyframes(objects)
        return OsuCompiledBeatmap(
            seedHash = seed,
            bpm = analysis.bpm,
            approachRate = ar,
            circleSize = cs,
            circleRadiusPx = radius,
            preemptMs = preemptMs,
            fadeInMs = fadeInMs,
            durationMs = analysis.durationMs,
            objects = objects,
            cursorKeyframes = keyframes,
        )
    }

    private val beatmapCache = object : LinkedHashMap<String, OsuCompiledBeatmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, OsuCompiledBeatmap>?): Boolean =
            size > 6
    }

    /**
     * Generates (or retrieves from the per-song cache) a deterministic beatmap tailored to the
     * selected [tier], thinning onsets and capping bursts cleanly for lower difficulties while
     * preserving the song's macro phrase choreography.
     */
    fun generateBeatmapForTier(
        trackKey: String,
        analysis: OsuAnalysisProfile,
        audioFingerprint: Long,
        tier: app.dazzit.player.data.DazuDifficultyTier,
        approachSpeedMult: Float = 1.0f,
        circleScaleMult: Float = 1.0f,
    ): OsuCompiledBeatmap {
        val cacheKey = "${analysis.hashCode()}|$trackKey|${analysis.durationMs}|$audioFingerprint|${tier.name}|$approachSpeedMult|$circleScaleMult"
        synchronized(beatmapCache) {
            beatmapCache[cacheKey]?.let { return it }
        }
        val beatMs = (60_000f / analysis.bpm.coerceIn(45f, 360f)).coerceAtLeast(166.7f)
        val isExpertPlus = tier == app.dazzit.player.data.DazuDifficultyTier.EXPERT_PLUS
        // Option B ("Go Wild" DT/overmap intensity): rotate authentic osu! bar archetypes
        // instead of flooding the whole song with nonstop streams:
        //   bar % 4 == 0 -> Flicky 1/2 jump chain (wide acute snaps)
        //   bar % 4 == 1 -> Rhythmic slider + circle combo (repeat sliders & kicksliders)
        //   bar % 4 == 2 -> High-speed 1/2 jumps + short 3-5 note bursts
        //   bar % 4 == 3 -> Climax 1/4 stream (only when energy is high!)
        // Calm sections (< 0.46 energy) stay calm so spinners & slow sliders breathe naturally.
        val sourceOnsets = if (isExpertPlus && analysis.onsets.isNotEmpty()) {
            val effectiveBpm = if (analysis.bpm < 120f) analysis.bpm * 2f else analysis.bpm
            val effBeatMs = (60_000f / effectiveBpm.coerceIn(120f, 340f)).coerceAtLeast(176f)
            val expanded = ArrayList<OsuOnset>(analysis.onsets.size * 3)
            for (i in analysis.onsets.indices) {
                val cur = analysis.onsets[i]
                val bar = ((cur.timeMs - analysis.beatOffsetMs).coerceAtLeast(0L) / (effBeatMs * 4f)).toLong()
                val nextMs = analysis.onsets.getOrNull(i + 1)?.timeMs ?: (cur.timeMs + effBeatMs.toLong())
                val gap = nextMs - cur.timeMs

                if (cur.energyNorm < 0.46f || gap > effBeatMs * 1.6f || i == analysis.onsets.lastIndex) {
                    // Preserve calm moments for serene spinners & slow expressive sliders.
                    expanded.add(cur)
                    continue
                }

                val impact = cur.energyNorm >= .84f && cur.subBassStrength > .72f &&
                    cur.energyNorm - (analysis.onsets.getOrNull(i - 1)?.energyNorm ?: cur.energyNorm) > .18f
                val pattern = when {
                    impact -> 0
                    cur.energyNorm >= .78f && cur.highStrength > .72f -> 3
                    cur.midStrength > .8f && cur.sustainMs > effBeatMs -> 1
                    else -> (bar % 4L).toInt()
                }
                when (pattern) {
                    0 -> {
                        // Flicky 1/2 jump chain — crisp, snappy, NO stream flood.
                        expanded.add(cur.copy(subdivision = 1, sustainMs = 60))
                        if (gap >= 160L) {
                            val midT = cur.timeMs + (gap / 2L)
                            expanded.add(cur.copy(timeMs = midT, subdivision = 2, sustainMs = 55))
                        }
                    }
                    1 -> {
                        // Rhythmic slider + circle combo — longer sustain triggers single & repeat sliders.
                        expanded.add(cur.copy(subdivision = 1, sustainMs = (effBeatMs * 1.15f).toInt()))
                    }
                    2 -> {
                        // Fast 1/2 jumps + occasional 3-note burst at end of bar.
                        expanded.add(cur.copy(subdivision = 2, sustainMs = 60))
                        if (gap >= 180L) {
                            val isEndFill = ((cur.timeMs / effBeatMs).toInt() % 4) == 3
                            if (isEndFill) {
                                val stepMs = (effBeatMs * 0.25f).coerceAtLeast(50f)
                                var t = cur.timeMs + stepMs.roundToLong()
                                var count = 0
                                while (t < nextMs - (stepMs * 0.45f).toLong() && count < 3) {
                                    expanded.add(cur.copy(timeMs = t, subdivision = 4, sustainMs = 50))
                                    t += stepMs.roundToLong()
                                    count++
                                }
                            } else {
                                expanded.add(cur.copy(timeMs = cur.timeMs + gap / 2L, subdivision = 2, sustainMs = 55))
                            }
                        }
                    }
                    else -> {
                        val subdivision = if (cur.energyNorm >= .86f && cur.highStrength >= .75f) 6 else 4
                        expanded.add(cur.copy(subdivision = subdivision, sustainMs = 0))
                        if (cur.energyNorm >= .65f) {
                            val step = effBeatMs / subdivision
                            for (j in 1 until subdivision) {
                                val at = cur.timeMs + (step * j).roundToLong()
                                if (at > nextMs - 25L) break
                                expanded.add(cur.copy(timeMs = at, subdivision = subdivision, sustainMs = 0))
                            }
                        }
                    }
                }
            }
            expanded.sortBy { it.timeMs }
            expanded
        } else {
            analysis.onsets
        }
        val filtered = ArrayList<OsuOnset>(sourceOnsets.size)
        var fastRun = 0
        var lastKeptMs = -10_000L
        val minIoi = when (tier) {
            app.dazzit.player.data.DazuDifficultyTier.EASY -> (beatMs * 0.88f).coerceAtLeast(340f)
            app.dazzit.player.data.DazuDifficultyTier.NORMAL -> (beatMs * 0.46f).coerceAtLeast(200f)
            app.dazzit.player.data.DazuDifficultyTier.HARD -> (beatMs * 0.23f).coerceAtLeast(115f)
            app.dazzit.player.data.DazuDifficultyTier.INSANE -> (beatMs * 0.22f).coerceAtLeast(80f)
            app.dazzit.player.data.DazuDifficultyTier.EXPERT -> (beatMs * 0.16f).coerceAtLeast(55f)
            app.dazzit.player.data.DazuDifficultyTier.EXPERT_PLUS -> 25f
        }
        val arranged = if (tier == app.dazzit.player.data.DazuDifficultyTier.EXPERT || isExpertPlus) {
            DazuSections(analysis).arrange(sourceOnsets, if (isExpertPlus && analysis.bpm < 120f) beatMs / 2 else beatMs, isExpertPlus)
        } else sourceOnsets
        for (onset in arranged) {
            if (onset.subdivision > tier.maxSubdivision) continue
            val dt = onset.timeMs - lastKeptMs
            if (dt < minIoi) continue
            if (onset.subdivision >= 4) {
                if (dt >= beatMs * .4f) fastRun = 0
                if (tier.burstCap <= 0) continue
                if (fastRun >= tier.burstCap) {
                    if (tier.densityScale < 1.45f) continue
                    fastRun = 0
                    continue
                }
                fastRun++
            } else {
                fastRun = 0
            }
            filtered.add(onset)
            lastKeptMs = onset.timeMs
        }
        val tieredProfile = analysis.copy(
            bpm = if (isExpertPlus && analysis.bpm < 120f) (analysis.bpm * 2f).coerceAtMost(340f) else analysis.bpm,
            onsets = if (filtered.isNotEmpty()) filtered else analysis.onsets.take(1),
        )
        val baseAr = if (isExpertPlus) maxOf(tier.ar,
            10.3f + .7f * ((tieredProfile.bpm - 220f) / 50f).coerceIn(0f, 1f)) else tier.ar
        val ar = (baseAr + (approachSpeedMult - 1.0f) * 2.5f).coerceIn(2.5f, 11.0f)
        val cs = (tier.cs - (circleScaleMult - 1.0f) * 2.0f).coerceIn(2.0f, 6.5f)
        val compiled = generateBeatmap(
            trackKey = trackKey,
            analysis = tieredProfile,
            audioFingerprint = audioFingerprint,
            approachRate = ar,
            circleSize = cs,
            densityScale = tier.densityScale,
        )
        synchronized(beatmapCache) {
            beatmapCache[cacheKey] = compiled
        }
        return compiled
    }

    fun evaluateFrameState(
        map: OsuCompiledBeatmap,
        playbackPositionMs: Long,
        visualOffsetMs: Int,
        proficiency: app.dazzit.player.data.DazuProficiencyPreset =
            app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_HUMAN,
    ): OsuBeatmapFrameState {
        val effectiveTimeMs = playbackPositionMs + visualOffsetMs.coerceIn(-150, 150).toLong()
        val tClamped = effectiveTimeMs.coerceAtLeast(0L)
        val preempt = map.preemptMs.coerceAtLeast(1L)
        val fadeIn = map.fadeInMs.coerceAtLeast(1L).toFloat()

        val first = map.objects.firstIndexWhere { it.endTimeMs >= effectiveTimeMs - 260L }
        val end = map.objects.firstIndexWhere { it.timeMs > effectiveTimeMs + preempt }

        val visible = ArrayList<OsuVisibleObjectState>((end - first).coerceAtLeast(0))
        val ripples = ArrayList<OsuHitRippleState>()
        for (i in first until end) {
            val obj = map.objects[i]
            val timeToHit = obj.timeMs - effectiveTimeMs
            val approachProgress = (timeToHit.toFloat() / preempt.toFloat()).coerceIn(0f, 1f)
            val preOpacity = ((preempt - timeToHit).toFloat() / fadeIn).coerceIn(0f, 1f)
            val postOpacity = if (effectiveTimeMs > obj.endTimeMs) {
                (1f - (effectiveTimeMs - obj.endTimeMs).toFloat() / 240f).coerceIn(0f, 1f)
            } else {
                1f
            }
            val opacity = (preOpacity * postOpacity).coerceIn(0f, 1f)
            if (opacity <= 0.01f) continue

            val dur = (obj.endTimeMs - obj.timeMs).coerceAtLeast(1L).toFloat()
            val hitProgress = ((effectiveTimeMs - obj.timeMs).toFloat() / dur).coerceIn(0f, 1f)
            val sliderActive = obj.kind == OsuObjectKind.SLIDER && effectiveTimeMs in obj.timeMs..obj.endTimeMs
            val sliderBall = if (sliderActive) {
                samplePolyline(obj.sliderPoints, sliderU(hitProgress, obj.repeats))
            } else {
                null
            }
            val currentLeg = (hitProgress * obj.repeats).toInt()
            visible.add(
                OsuVisibleObjectState(
                    id = obj.id,
                    kind = obj.kind,
                    patternKind = obj.patternKind,
                    x = obj.x,
                    y = obj.y,
                    endX = obj.endX,
                    endY = obj.endY,
                    repeats = obj.repeats,
                    comboNumber = obj.comboNumber,
                    comboColorIndex = obj.comboColorIndex,
                    approachProgress = approachProgress,
                    opacity = opacity,
                    hitProgress = hitProgress,
                    sliderBall = sliderBall,
                    sliderActive = sliderActive,
                    showReverseEnd = obj.repeats > 1 && currentLeg < obj.repeats - 1,
                    sliderPoints = obj.sliderPoints,
                    timeMs = obj.timeMs,
                ),
            )
            val sinceHit = effectiveTimeMs - obj.timeMs
            if (sinceHit in 0L..420L && obj.kind != OsuObjectKind.SPINNER) {
                ripples.add(
                    OsuHitRippleState(
                        x = obj.x,
                        y = obj.y,
                        comboColorIndex = obj.comboColorIndex,
                        age = sinceHit.toFloat() / 420f,
                    ),
                )
            }
        }

        val cursor = sampleCursorPos(map, effectiveTimeMs, proficiency)
        val trail = ArrayList<OsuPoint>(16)
        for (step in 16 downTo 1) {
            trail.add(sampleCursorPos(map, effectiveTimeMs - step * 13L, proficiency))
        }
        val comboCount = map.objects.firstIndexWhere { it.timeMs > tClamped }

        return OsuBeatmapFrameState(
            effectiveTimeMs = effectiveTimeMs,
            circleRadiusPx = map.circleRadiusPx,
            cursorX = cursor.x,
            cursorY = cursor.y,
            cursorTrail = trail,
            visibleObjects = visible,
            ripples = ripples,
            comboCount = comboCount,
        )
    }

    private fun computePhraseSignatures(
        onsets: List<OsuOnset>,
        beatMs: Float,
    ): Map<Long, PhraseSignature> {
        if (onsets.isEmpty()) return emptyMap()
        val buckets = HashMap<Long, PhraseStats>()
        val safeBeat = beatMs.coerceAtLeast(1f)
        for (o in onsets) {
            val key = (o.timeMs / (safeBeat * 4f)).toLong()
            val stats = buckets.getOrPut(key) { PhraseStats() }
            stats.count++
            stats.sumEnergy += o.energyNorm
            stats.sumSub += o.subBassStrength
            stats.sumMid += o.midStrength
            stats.sumHigh += o.highStrength
            stats.sumSustainRatio += (o.sustainMs.toFloat() / safeBeat).coerceIn(0f, 2f)
            if (o.subdivision >= 4) stats.fastCount++
        }
        return buckets.mapValues { (_, s) ->
            val n = s.count.coerceAtLeast(1).toFloat()
            PhraseSignature(
                avgEnergy = s.sumEnergy / n,
                avgSub = s.sumSub / n,
                avgMid = s.sumMid / n,
                avgHigh = s.sumHigh / n,
                fastRatio = s.fastCount / n,
                sustainRatio = (s.sumSustainRatio / n).coerceIn(0f, 1.5f),
            )
        }
    }

    private fun classifyPhraseModes(
        onsets: List<OsuOnset>,
        beatMs: Float,
        bpm: Float,
    ): Map<Long, OsuPhraseMode> {
        if (onsets.isEmpty()) return emptyMap()
        val buckets = HashMap<Long, PhraseStats>()
        val safeBeat = beatMs.coerceAtLeast(1f)
        for (o in onsets) {
            val key = (o.timeMs / (safeBeat * 4f)).toLong()
            val stats = buckets.getOrPut(key) { PhraseStats() }
            stats.count++
            stats.sumEnergy += o.energyNorm
            stats.sumSub += o.subBassStrength
            stats.sumMid += o.midStrength
            stats.sumHigh += o.highStrength
            stats.sumSustainRatio += o.sustainMs.toFloat() / safeBeat
            if (o.subdivision >= 4) stats.fastCount++
        }
        return buckets.mapValues { (_, s) ->
            val n = s.count.coerceAtLeast(1).toFloat()
            val avgEnergy = s.sumEnergy / n
            val avgSub = s.sumSub / n
            val avgMid = s.sumMid / n
            val avgHigh = s.sumHigh / n
            val avgSustainRatio = s.sumSustainRatio / n
            val percussiveRatio = (avgSub * 0.55f + avgHigh * 0.45f) / (avgMid + 0.08f)
            when {
                avgEnergy >= 0.78f && (percussiveRatio >= 0.92f || s.fastCount >= 2 || avgSub >= 0.62f) ->
                    OsuPhraseMode.CLIMAX
                (bpm < 96f && avgEnergy < 0.68f) ||
                    (percussiveRatio < 0.88f && avgSustainRatio >= 0.45f && s.fastCount == 0) ||
                    (avgEnergy < 0.50f && s.fastCount == 0) ->
                    OsuPhraseMode.MELODIC_CALM
                percussiveRatio >= 1.15f || s.fastCount >= 2 || (bpm >= 126f && avgEnergy >= 0.64f) ->
                    OsuPhraseMode.PERCUSSIVE_FLOW
                else -> OsuPhraseMode.BALANCED
            }
        }
    }

    private fun clampPlayfield(x: Float, y: Float, radius: Float): OsuPoint {
        val pad = (radius * 0.55f).coerceIn(8f, 30f)
        return OsuPoint(
            x = x.coerceIn(OsuBeatmapConstants.SAFE_MIN_X + pad * 0.25f, OsuBeatmapConstants.SAFE_MAX_X - pad * 0.25f),
            y = y.coerceIn(OsuBeatmapConstants.SAFE_MIN_Y + pad * 0.25f, OsuBeatmapConstants.SAFE_MAX_Y - pad * 0.25f),
        )
    }

    internal fun samplePerfectCircleArc(
        p0: OsuPoint,
        p1: OsuPoint,
        p2: OsuPoint,
        samples: Int = 65,
    ): List<OsuPoint> {
        val n = samples.coerceAtLeast(2)
        val det = 2f * (p0.x * (p1.y - p2.y) + p1.x * (p2.y - p0.y) + p2.x * (p0.y - p1.y))
        if (kotlin.math.abs(det) < 1e-3f) {
            return List(n) { i ->
                val t = i.toFloat() / (n - 1)
                OsuPoint(p0.x + (p2.x - p0.x) * t, p0.y + (p2.y - p0.y) * t)
            }
        }
        val p0Sq = p0.x * p0.x + p0.y * p0.y
        val p1Sq = p1.x * p1.x + p1.y * p1.y
        val p2Sq = p2.x * p2.x + p2.y * p2.y
        val cx = (p0Sq * (p1.y - p2.y) + p1Sq * (p2.y - p0.y) + p2Sq * (p0.y - p1.y)) / det
        val cy = (p0Sq * (p2.x - p1.x) + p1Sq * (p0.x - p2.x) + p2Sq * (p1.x - p0.x)) / det
        val r = hypot(p0.x - cx, p0.y - cy)
        if (!r.isFinite() || r > 4000f) {
            return List(n) { i ->
                val t = i.toFloat() / (n - 1)
                OsuPoint(p0.x + (p2.x - p0.x) * t, p0.y + (p2.y - p0.y) * t)
            }
        }
        val twoPi = (2.0 * PI).toFloat()
        fun norm(a: Float): Float {
            val m = a % twoPi
            return if (m < 0f) m + twoPi else m
        }
        val a0 = atan2(p0.y - cy, p0.x - cx)
        val a1 = atan2(p1.y - cy, p1.x - cx)
        val a2 = atan2(p2.y - cy, p2.x - cx)
        var sweep = norm(a2 - a0)
        if (norm(a1 - a0) > sweep) sweep -= twoPi
        return List(n) { i ->
            val t = i.toFloat() / (n - 1)
            val ang = a0 + sweep * t
            OsuPoint(cx + cos(ang) * r, cy + sin(ang) * r)
        }
    }

    private fun deCasteljau(ctrl: List<OsuPoint>, t: Float): OsuPoint {
        val buf = ctrl.toMutableList()
        var len = buf.size
        while (len > 1) {
            for (i in 0 until len - 1) {
                buf[i] = OsuPoint(
                    buf[i].x + (buf[i + 1].x - buf[i].x) * t,
                    buf[i].y + (buf[i + 1].y - buf[i].y) * t,
                )
            }
            len--
        }
        return buf[0]
    }

    private fun resampleArcLength(rawPts: List<OsuPoint>, steps: Int = 64): List<OsuPoint> {
        if (rawPts.size < 2 || steps <= 0) return rawPts
        val cum = FloatArray(rawPts.size)
        for (i in 1 until rawPts.size) {
            cum[i] = cum[i - 1] + hypot(rawPts[i].x - rawPts[i - 1].x, rawPts[i].y - rawPts[i - 1].y)
        }
        val total = cum.last()
        if (total < 1e-4f) return List(steps + 1) { rawPts[0] }
        val out = ArrayList<OsuPoint>(steps + 1)
        var j = 0
        for (i in 0..steps) {
            val target = total * (i.toFloat() / steps.toFloat())
            while (j + 1 < cum.lastIndex && cum[j + 1] < target) j++
            val segLen = (cum[j + 1] - cum[j]).coerceAtLeast(1e-5f)
            val frac = ((target - cum[j]) / segLen).coerceIn(0f, 1f)
            out.add(
                OsuPoint(
                    rawPts[j].x + (rawPts[j + 1].x - rawPts[j].x) * frac,
                    rawPts[j].y + (rawPts[j + 1].y - rawPts[j].y) * frac,
                ),
            )
        }
        return out
    }

    internal fun applyStackLeniency(objects: MutableList<OsuCompiledObject>, preemptMs: Long) {
        val thresholdMs = (preemptMs * 0.7f).toLong()
        for (i in objects.lastIndex downTo 0) {
            if (objects[i].kind != OsuObjectKind.CIRCLE) continue
            var depth = objects[i].stackDepth
            val baseX = objects[i].x
            val baseY = objects[i].y
            var refTime = objects[i].timeMs
            for (j in i - 1 downTo 0) {
                if (objects[j].kind != OsuObjectKind.CIRCLE) continue
                if (refTime - objects[j].endTimeMs > thresholdMs) break
                val dist = hypot(objects[j].x - baseX, objects[j].y - baseY)
                if (dist <= 3.0f && depth < 6) {
                    depth++
                    objects[j] = objects[j].copy(stackDepth = depth)
                    refTime = objects[j].timeMs
                }
            }
        }
        for (i in objects.indices) {
            val obj = objects[i]
            if (obj.kind == OsuObjectKind.CIRCLE && obj.stackDepth > 0) {
                val off = OsuBeatmapConstants.STACK_OFFSET_PX * obj.stackDepth
                val c = clampPlayfield(obj.x + off, obj.y + off, 20f)
                objects[i] = obj.copy(x = c.x, y = c.y, endX = c.x, endY = c.y)
            }
        }
    }

    internal fun buildSliderPolyline(
        sx: Float,
        sy: Float,
        angle: Float,
        spinSign: Float,
        length: Float,
        kind: OsuSliderKind,
        radius: Float,
    ): Pair<List<OsuPoint>, Float> {
        var dir = angle
        var ex = sx + cos(dir) * length
        var ey = sy + sin(dir) * length
        if (ex < OsuBeatmapConstants.SAFE_MIN_X || ex > OsuBeatmapConstants.SAFE_MAX_X) {
            dir = PI.toFloat() - dir
            ex = sx + cos(dir) * length
        }
        if (ey < OsuBeatmapConstants.SAFE_MIN_Y || ey > OsuBeatmapConstants.SAFE_MAX_Y) {
            dir = -dir
            ey = sy + sin(dir) * length
        }
        val cEnd = clampPlayfield(ex, ey, radius)
        val perpX = -sin(dir) * spinSign
        val perpY = cos(dir) * spinSign
        val p0 = OsuPoint(sx, sy)
        val rawPts = when (kind) {
            OsuSliderKind.LINEAR -> listOf(p0, cEnd)
            OsuSliderKind.PERFECT_CIRCLE -> {
                val mid = clampPlayfield(
                    (sx + cEnd.x) * 0.5f + perpX * (length * 0.28f),
                    (sy + cEnd.y) * 0.5f + perpY * (length * 0.28f),
                    radius,
                )
                samplePerfectCircleArc(p0, mid, cEnd, 65)
            }
            OsuSliderKind.BEZIER -> {
                val c1 = clampPlayfield(
                    sx + (cEnd.x - sx) * 0.33f + perpX * (length * 0.36f),
                    sy + (cEnd.y - sy) * 0.33f + perpY * (length * 0.36f),
                    radius,
                )
                val c2 = clampPlayfield(
                    sx + (cEnd.x - sx) * 0.66f - perpX * (length * 0.18f),
                    sy + (cEnd.y - sy) * 0.66f - perpY * (length * 0.18f),
                    radius,
                )
                val ctrl = listOf(p0, c1, c2, cEnd)
                List(65) { i -> deCasteljau(ctrl, i / 64f) }
            }
        }
        val clamped = rawPts.map { clampPlayfield(it.x, it.y, radius) }
        val pts = resampleArcLength(clamped, 64)
        val exitAngle = if (pts.size >= 2) {
            val a = pts[pts.lastIndex - 1]
            val b = pts.last()
            atan2(b.y - a.y, b.x - a.x)
        } else dir
        return pts to exitAngle
    }

    private fun polylineLength(pts: List<OsuPoint>): Float {
        var total = 0f
        for (i in 1 until pts.size) {
            total += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        return total
    }

    private fun samplePolyline(pts: List<OsuPoint>, u: Float): OsuPoint {
        if (pts.isEmpty()) return OsuPoint(OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f, OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f)
        if (pts.size == 1) return pts[0]
        val f = u.coerceIn(0f, 1f) * (pts.size - 1)
        val i = floor(f).toInt().coerceIn(0, pts.lastIndex - 1)
        val frac = f - i
        return OsuPoint(
            pts[i].x + (pts[i + 1].x - pts[i].x) * frac,
            pts[i].y + (pts[i + 1].y - pts[i].y) * frac,
        )
    }

    private fun sliderU(raw: Float, repeats: Int): Float {
        val reps = repeats.coerceAtLeast(1)
        val scaled = raw.coerceIn(0f, 1f) * reps
        val leg = floor(scaled).toInt()
        val frac = scaled - leg
        return if (leg % 2 == 1) 1f - frac else frac
    }

    internal fun fromScan(notes: List<uniffi.dazzit_core.VisualNote>, duration: Long, ar: Float, cs: Float): OsuCompiledBeatmap {
        if (notes.isEmpty()) {
            return OsuCompiledBeatmap(
                seedHash = 0L,
                bpm = 120f,
                approachRate = ar,
                circleSize = cs,
                circleRadiusPx = circleRadiusForCs(cs),
                preemptMs = preemptMsForAr(ar),
                fadeInMs = fadeInMsForAr(ar),
                durationMs = duration,
                objects = emptyList(),
                cursorKeyframes = emptyList(),
            )
        }
        val objects = notes.mapIndexedNotNull { id, note ->
            val kind = OsuObjectKind.entries.getOrNull(note.kind.toInt()) ?: OsuObjectKind.CIRCLE
            val points = note.points.chunked(2) { OsuPoint(it[0], it[1]) }
            if (points.isEmpty()) return@mapIndexedNotNull null
            val start = points.first()
            val end = points.last()
            val pattern = when (kind) {
                OsuObjectKind.SLIDER -> OsuPatternKind.SUSTAIN_SLIDER
                OsuObjectKind.SPINNER -> OsuPatternKind.SPINNER
                else -> OsuPatternKind.FLOW
            }
            var length = 0f
            for (i in 1 until points.size) {
                length += kotlin.math.hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
            }
            OsuCompiledObject(
                id, kind, OsuSliderKind.BEZIER, pattern, note.timeMs,
                note.endMs, start.x, start.y, end.x, end.y, note.repeats.toInt() + 1,
                0, note.combo.toInt(), note.color.toInt(), note.combo.toInt() == 1,
                if (kind == OsuObjectKind.SLIDER) points else emptyList(), length,
            )
        }
        val periods = notes.map { it.periodMs }.filter { it > 0L }.sorted()
        val firstPeriod = periods.getOrNull(periods.size / 2)?.toFloat() ?: 500f
        return OsuCompiledBeatmap(
            0L, 60000f / firstPeriod, ar, cs,
            circleRadiusForCs(cs), preemptMsForAr(ar), fadeInMsForAr(ar), duration,
            objects, buildCursorKeyframes(objects),
        )
    }

    internal fun buildCursorKeyframes(objects: List<OsuCompiledObject>): List<OsuCursorKeyframe> {
        val kfs = ArrayList<OsuCursorKeyframe>(objects.size * 3 + 2)
        kfs.add(OsuCursorKeyframe(0L, OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f, OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f))
        for (obj in objects) {
            kfs.add(OsuCursorKeyframe(obj.timeMs, obj.x, obj.y, obj.flick))
            if (obj.kind == OsuObjectKind.SPINNER && obj.endTimeMs > obj.timeMs) {
                // Always emit an exit keyframe at spinner end so cursor never teleports afterward.
                kfs.add(
                    OsuCursorKeyframe(
                        obj.endTimeMs,
                        OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f,
                        OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f,
                    ),
                )
            } else if (obj.kind == OsuObjectKind.SLIDER && obj.endTimeMs > obj.timeMs) {
                val mid = obj.timeMs + (obj.endTimeMs - obj.timeMs) / 2L
                val pMid = samplePolyline(obj.sliderPoints, if (obj.repeats % 2 == 0) 1f else 0.5f)
                kfs.add(OsuCursorKeyframe(mid, pMid.x, pMid.y))
                val ex = if (obj.repeats % 2 == 0) obj.x else obj.endX
                val ey = if (obj.repeats % 2 == 0) obj.y else obj.endY
                kfs.add(OsuCursorKeyframe(obj.endTimeMs, ex, ey))
            }
        }
        kfs.sortBy { it.timeMs }
        val deduped = ArrayList<OsuCursorKeyframe>(kfs.size)
        for (kf in kfs) {
            if (deduped.isEmpty() || deduped.last().timeMs != kf.timeMs) {
                deduped.add(kf)
            }
        }
        return deduped
    }

    private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5f * ((2f * p1) +
            (-p0 + p2) * t +
            (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
            (-p0 + 3f * p1 - 3f * p2 + p3) * t3)
    }

    private fun sampleCursorPos(
        map: OsuCompiledBeatmap,
        nowMs: Long,
        proficiency: app.dazzit.player.data.DazuProficiencyPreset =
            app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_HUMAN,
    ): OsuPoint {
        if (nowMs <= 0L || map.cursorKeyframes.isEmpty()) {
            return OsuPoint(OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f, OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f)
        }
        val activeIdx = map.objects.firstIndexWhere { it.endTimeMs >= nowMs }
        val active = map.objects.getOrNull(activeIdx)
        if (active != null && nowMs in active.timeMs..active.endTimeMs) {
            if (active.kind == OsuObjectKind.SLIDER) {
                val raw = (nowMs - active.timeMs).toFloat() / (active.endTimeMs - active.timeMs).coerceAtLeast(1L)
                val basePt = samplePolyline(active.sliderPoints, sliderU(raw, active.repeats))
                if (proficiency.driftAmpPx <= 0f) return basePt
                val tSec = nowMs * 0.001f
                return OsuPoint(
                    (basePt.x + sin(tSec * 5.2f) * proficiency.tremorAmpPx * 0.5f).coerceIn(8f, OsuBeatmapConstants.PLAYFIELD_WIDTH - 8f),
                    (basePt.y + cos(tSec * 4.7f) * proficiency.tremorAmpPx * 0.5f).coerceIn(8f, OsuBeatmapConstants.PLAYFIELD_HEIGHT - 8f),
                )
            } else if (active.kind == OsuObjectKind.SPINNER) {
                val durSec = (active.endTimeMs - active.timeMs).coerceAtLeast(1L) * 0.001f
                val raw = (nowMs - active.timeMs).toFloat() / (active.endTimeMs - active.timeMs).coerceAtLeast(1L)
                val omega = (proficiency.spinnerRpm / 60f) * 2f * PI.toFloat()
                val ramp = (1f - kotlin.math.exp(-raw * 6f))
                val ang = raw * durSec * omega * (0.65f + 0.35f * ramp)
                val rx = proficiency.spinnerRadiusPx
                val ry = rx * (1f - proficiency.spinnerEccentricity)
                val drift = proficiency.driftAmpPx * 0.6f
                return OsuPoint(
                    OsuBeatmapConstants.PLAYFIELD_WIDTH * 0.5f + cos(ang) * rx + sin(raw * 9f) * drift,
                    OsuBeatmapConstants.PLAYFIELD_HEIGHT * 0.5f + sin(ang) * ry + cos(raw * 7f) * drift,
                )
            }
        }
        val kfs = map.cursorKeyframes
        val hi = kfs.firstIndexWhere { it.timeMs >= nowMs }
        if (hi == 0) return OsuPoint(kfs[0].x, kfs[0].y)
        if (hi >= kfs.size) return OsuPoint(kfs.last().x, kfs.last().y)
        val k1 = kfs[hi - 1]
        val k2 = kfs[hi]
        val k0 = if (hi >= 2) kfs[hi - 2] else k1
        val k3 = if (hi + 1 < kfs.size) kfs[hi + 1] else k2
        val span = (k2.timeMs - k1.timeMs).coerceAtLeast(1L).toFloat()
        val rawU = ((nowMs - k1.timeMs).toFloat() / span).coerceIn(0f, 1f)
        // Continuous flow on tight streams (<= 145ms); Flash & Hogan minimum-jerk on jumps.
        val snap = k2.flick && span <= 500f
        val u = if (snap) {
            val travel = minOf(span * .8f, 78f)
            val v = (1f + (nowMs - k2.timeMs) / travel).coerceIn(0f, 1f)
            v * v * (3f - 2f * v)
        } else if (span <= 145f ||
            proficiency == app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_DANSER ||
            proficiency == app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_DACKER
        ) {
            rawU
        } else {
            rawU * rawU * rawU * (10f - 15f * rawU + 6f * rawU * rawU)
        }
        var x = catmullRom(k0.x, k1.x, k2.x, k3.x, u)
        var y = catmullRom(k0.y, k1.y, k2.y, k3.y, u)
        // Pro+ players move from A to B with minimal effort & minimal curve (straighter line).
        // Dacker is 100% pure robotic straight-line point-to-point aim.
        val straightBlend = if (snap) .95f else when (proficiency) {
            app.dazzit.player.data.DazuProficiencyPreset.BEGINNER -> 0f
            app.dazzit.player.data.DazuProficiencyPreset.AVERAGE -> 0.40f
            app.dazzit.player.data.DazuProficiencyPreset.PRO -> 0.82f
            app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_HUMAN -> 0.92f
            app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_DANSER -> 0f
            app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_DACKER -> 1.0f
        }
        if (straightBlend > 0f) {
            val lx = k1.x + (k2.x - k1.x) * u
            val ly = k1.y + (k2.y - k1.y) * u
            x += (lx - x) * straightBlend
            y += (ly - y) * straightBlend
        }
        if (proficiency == app.dazzit.player.data.DazuProficiencyPreset.PERFECT_SS_DANSER) {
            val dx = k2.x - k1.x
            val dy = k2.y - k1.y
            val dist = hypot(dx, dy).coerceAtLeast(1f)
            if (dist > 24f) {
                // Artistic Half-Circle / Flower dance sweep alternating sides per jump.
                val sign = if (hi % 2 == 0) 1f else -1f
                val amp = (dist * 0.42f).coerceAtMost(88f)
                val arc = sin(rawU * PI.toFloat()) * amp * sign
                x = k1.x + dx * rawU + (-dy / dist) * arc
                y = k1.y + dy * rawU + (dx / dist) * arc
            }
        } else {
            val dx = k2.x - k1.x
            val dy = k2.y - k1.y
            val dist = hypot(dx, dy).coerceAtLeast(1f)
            val ux = dx / dist
            val uy = dy / dist
            // Fitts's-Law deterministic aim mistakes: overshoot, undershoot, lateral drift, and lower-tier misses.
            val h1 = (((k2.timeMs * 2654435761L) ushr 16) and 0xFFL).toFloat() / 255f
            val h2 = (((k2.timeMs * 2246822519L + 1013904223L) ushr 16) and 0xFFL).toFloat() / 255f
            if (dist > 60f && (proficiency.overshootMagR > 0f || proficiency.undershootProb > 0f)) {
                when {
                    h1 < proficiency.overshootProb -> {
                        val bump = sin(rawU * PI.toFloat()) * rawU * proficiency.overshootMagR * map.circleRadiusPx
                        x += ux * bump
                        y += uy * bump
                    }
                    h1 < proficiency.overshootProb + proficiency.undershootProb -> {
                        val shortStop = sin(rawU * PI.toFloat()) * rawU * proficiency.overshootMagR * 0.85f * map.circleRadiusPx
                        x -= ux * shortStop
                        y -= uy * shortStop
                    }
                }
                // Subtle perpendicular arc deviation on fast flicks
                val lateralSign = if (h2 > 0.5f) 1f else -1f
                val lateral = sin(rawU * PI.toFloat()) * lateralSign * proficiency.driftAmpPx * 0.65f
                x += -uy * lateral
                y += ux * lateral
            }
            if (proficiency.missProb > 0f && h2 < proficiency.missProb) {
                val missPull = rawU * rawU * map.circleRadiusPx * 1.28f
                val missSide = if (h1 > 0.5f) 1f else -1f
                x += (ux * 0.6f - uy * 0.8f * missSide) * missPull
                y += (uy * 0.6f + ux * 0.8f * missSide) * missPull
            }
            // Low-frequency posture drift + physiological tremor
            val tSec = nowMs * 0.001f
            x += sin(tSec * 2.1f) * proficiency.driftAmpPx + sin(tSec * 52f) * proficiency.tremorAmpPx * 0.35f
            y += cos(tSec * 1.7f) * proficiency.driftAmpPx + cos(tSec * 47f) * proficiency.tremorAmpPx * 0.35f
        }
        return OsuPoint(
            x = x.coerceIn(8f, OsuBeatmapConstants.PLAYFIELD_WIDTH - 8f),
            y = y.coerceIn(8f, OsuBeatmapConstants.PLAYFIELD_HEIGHT - 8f),
        )
    }

    /**
     * Deterministic click-timing error in ms for auto-cursor scoring.
     * Danser & Dacker return 0ms (100% SS); Pro stays 95–100% accurate with subtle late-click bias;
     * Beginner & Average exhibit wider late/early timing spread producing 300 / 100 / 50 / MISS.
     */
    fun autoCursorHitTimingDeltaMs(
        objectTimeMs: Long,
        proficiency: app.dazzit.player.data.DazuProficiencyPreset,
    ): Float {
        if (proficiency.lateTimingBiasMs <= 0f) return 0f
        val h = (((objectTimeMs * 3266489917L + 668265263L) ushr 16) and 0xFFL).toFloat() / 255f
        val spread = (h - 0.25f) * 2.0f
        return (proficiency.lateTimingBiasMs + spread * proficiency.lateTimingBiasMs * 0.9f)
            .coerceIn(-proficiency.lateTimingBiasMs * 0.8f, proficiency.lateTimingBiasMs * 2.6f)
    }

    private inline fun <T> List<T>.firstIndexWhere(predicate: (T) -> Boolean): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (predicate(this[mid])) hi = mid else lo = mid + 1
        }
        return lo
    }
}
