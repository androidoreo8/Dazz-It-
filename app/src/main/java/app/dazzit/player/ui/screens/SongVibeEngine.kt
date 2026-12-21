package app.dazzit.player.ui.screens

import kotlin.math.roundToInt

/**
 * Pure on-device vibe classification used by both `dazu!` and `dazhu` visualizers.
 * Combines lightweight track metadata cues with live DSP BPM, RMS energy, and onset confidence.
 */
enum class SongVibeCategory(
    val label: String,
    val accentHex: Long,
) {
    AMBIENT_DRIFT("Ambient Drift", 0xFF60A5FA),
    SLOW_BURN("Slow Burn", 0xFFA78BFA),
    MID_GROOVE("Mid Groove", 0xFF34D399),
    ENERGETIC_DRIVE("Energetic Drive", 0xFFFACC15),
    HYPER_RUSH("Hyper Rush", 0xFFFF66AB),
}

data class SongVibeProfile(
    val category: SongVibeCategory,
    val shortDescription: String,
    val bpmEstimate: Float,
    val energyLevel: Float,
    val onsetConfidence: Float,
    val introHoldMs: Long,
    val densityScale: Float,
    val approachSpeedScale: Float,
    val sliderBias: Float,
    val portalCooldownBeats: Int,
    val rhythmReadyThreshold: Float,
) {
    val isSlowSong: Boolean
        get() = category == SongVibeCategory.AMBIENT_DRIFT || category == SongVibeCategory.SLOW_BURN
}

object SongVibeEngine {

    private val SLOW_CUES = listOf(
        "ambient", "ballad", "lullaby", "piano", "acoustic", "slow", "nocturne",
        "rain", "chill", "lo-fi", "lofi", "dream", "sleep", "prelude", "adagio",
        "largo", "andante", "soft", "gentle", "quiet", "whisper", "interlude",
        "outro", "intro", "drone", "meditation", "calm", "breeze", "still", "solitude",
        "reverie", "cello", "strings", "unplugged", "late night", "midnight", "moon",
    )

    private val FAST_CUES = listOf(
        "techno", "dnb", "drum and bass", "rave", "rush", "hardcore", "punk", "metal",
        "turbo", "hyper", "overdrive", "sprint", "edm", "club", "dance", "phonk",
        "electronic", "fast", "speed", "frenzy", "nightcore", "breakbeat", "trance",
        "dubstep", "electro", "energetic", "power", "boost", "adrenaline", "running",
        "workout", "fire", "lit", "chaos", "storm", "fury", "rage", "riot",
    )

    private val GROOVE_CUES = listOf(
        "groove", "funk", "soul", "r&b", "rnb", "disco", "house", "pop", "bossa",
        "swing", "jazz", "hip hop", "hip-hop", "rap", "indie", "rock", "synth",
        "wave", "retro", "city pop", "velvet", "neon", "pulse", "drive",
    )

    fun analyzeTrack(
        title: String,
        artist: String = "",
        album: String = "",
        durationMs: Long = 180_000L,
        liveBpm: Float? = null,
        energyLevel: Float? = null,
        onsetConfidence: Float? = null,
    ): SongVibeProfile {
        val haystack = "$title $artist $album".lowercase()
        var score = 0f // negative = calmer/slower, positive = faster/more intense

        for (cue in SLOW_CUES) {
            if (haystack.contains(cue)) score -= 1.35f
        }
        for (cue in FAST_CUES) {
            if (haystack.contains(cue)) score += 1.45f
        }
        for (cue in GROOVE_CUES) {
            if (haystack.contains(cue)) score += 0.28f
        }

        // Long tracks (> 6 min) lean slightly gentler unless explicit fast cues are present
        if (durationMs > 360_000L && score <= 0.5f) {
            score -= 0.75f
        } else if (durationMs in 1..155_000L && score >= -0.4f) {
            score += 0.45f
        }

        val priorBpm = (114f + score * 19f).coerceIn(58f, 178f)
        val hasValidLiveBpm = liveBpm != null && liveBpm.isFinite() && liveBpm in 48f..205f
        val conf = (onsetConfidence ?: if (hasValidLiveBpm) 0.55f else 0.0f).coerceIn(0f, 1f)
        val bpm = if (hasValidLiveBpm) {
            val weight = (0.45f + conf * 0.45f).coerceIn(0.45f, 0.90f)
            (priorBpm * (1f - weight) + liveBpm!! * weight).coerceIn(50f, 200f)
        } else {
            priorBpm
        }

        val priorEnergy = ((bpm - 50f) / 145f).coerceIn(0.14f, 0.92f)
        val energy = if (energyLevel != null && energyLevel.isFinite()) {
            val clamped = energyLevel.coerceIn(0f, 1f)
            (priorEnergy * 0.42f + clamped * 0.58f).coerceIn(0f, 1f)
        } else {
            priorEnergy
        }

        val intensity = ((bpm - 50f) / 150f) * 0.68f + energy * 0.32f
        val category = when {
            intensity < 0.24f || (bpm < 72f && energy < 0.42f) -> SongVibeCategory.AMBIENT_DRIFT
            intensity < 0.42f || bpm < 94f -> SongVibeCategory.SLOW_BURN
            intensity < 0.62f || bpm < 126f -> SongVibeCategory.MID_GROOVE
            intensity < 0.80f || bpm < 154f -> SongVibeCategory.ENERGETIC_DRIVE
            else -> SongVibeCategory.HYPER_RUSH
        }

        val shortDescription = when (category) {
            SongVibeCategory.AMBIENT_DRIFT -> "Calm opening · Drifting flow"
            SongVibeCategory.SLOW_BURN -> "Intimate intro · Smooth arcs"
            SongVibeCategory.MID_GROOVE -> "Steady pocket · Balanced flow"
            SongVibeCategory.ENERGETIC_DRIVE -> "Crisp pulse · Active jumps"
            SongVibeCategory.HYPER_RUSH -> "High voltage · Rapid streams"
        }

        val introHoldMs = when (category) {
            SongVibeCategory.AMBIENT_DRIFT -> 7200L
            SongVibeCategory.SLOW_BURN -> 5000L
            SongVibeCategory.MID_GROOVE -> 2600L
            SongVibeCategory.ENERGETIC_DRIVE -> 1600L
            SongVibeCategory.HYPER_RUSH -> 1200L
        }

        val densityScale = when (category) {
            SongVibeCategory.AMBIENT_DRIFT -> 0.45f
            SongVibeCategory.SLOW_BURN -> 0.66f
            SongVibeCategory.MID_GROOVE -> 0.96f
            SongVibeCategory.ENERGETIC_DRIVE -> 1.22f
            SongVibeCategory.HYPER_RUSH -> 1.44f
        }

        val approachSpeedScale = when (category) {
            SongVibeCategory.AMBIENT_DRIFT -> 0.70f
            SongVibeCategory.SLOW_BURN -> 0.82f
            SongVibeCategory.MID_GROOVE -> 1.00f
            SongVibeCategory.ENERGETIC_DRIVE -> 1.18f
            SongVibeCategory.HYPER_RUSH -> 1.36f
        }

        val sliderBias = when (category) {
            SongVibeCategory.AMBIENT_DRIFT -> 0.70f
            SongVibeCategory.SLOW_BURN -> 0.56f
            SongVibeCategory.MID_GROOVE -> 0.36f
            SongVibeCategory.ENERGETIC_DRIVE -> 0.24f
            SongVibeCategory.HYPER_RUSH -> 0.16f
        }

        val portalCooldownBeats = when (category) {
            SongVibeCategory.AMBIENT_DRIFT -> 32
            SongVibeCategory.SLOW_BURN -> 24
            SongVibeCategory.MID_GROOVE -> 16
            SongVibeCategory.ENERGETIC_DRIVE -> 12
            SongVibeCategory.HYPER_RUSH -> 12
        }

        val rhythmReadyThreshold = when (category) {
            SongVibeCategory.AMBIENT_DRIFT -> 0.42f
            SongVibeCategory.SLOW_BURN -> 0.32f
            SongVibeCategory.MID_GROOVE -> 0.22f
            SongVibeCategory.ENERGETIC_DRIVE -> 0.16f
            SongVibeCategory.HYPER_RUSH -> 0.14f
        }

        return SongVibeProfile(
            category = category,
            shortDescription = shortDescription,
            bpmEstimate = bpm,
            energyLevel = energy,
            onsetConfidence = conf,
            introHoldMs = introHoldMs,
            densityScale = densityScale,
            approachSpeedScale = approachSpeedScale,
            sliderBias = sliderBias,
            portalCooldownBeats = portalCooldownBeats,
            rhythmReadyThreshold = rhythmReadyThreshold,
        )
    }

    fun compactLabel(profile: SongVibeProfile): String =
        "${profile.category.label} · ${profile.bpmEstimate.roundToInt()} BPM"
}
