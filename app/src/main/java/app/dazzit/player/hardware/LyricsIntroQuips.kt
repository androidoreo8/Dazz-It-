package app.dazzit.player.hardware

import kotlin.math.abs

enum class QuipRarity(val weight: Int, val label: String) {
    COMMON(620, "Common"),
    UNCOMMON(240, "Uncommon"),
    RARE(100, "Rare"),
    EPIC(35, "Epic"),
    MYTHIC(5, "Mythic")
}

data class PreIntroQuip(
    val text: String,
    val rarity: QuipRarity
)

/**
 * Curated pre-intro quips displayed ONLY for synced lyrics while playback is
 * before the first timestamped lyric line. Uses a 5-tier weighted rarity hierarchy
 * with "Dazz It!" as the single rarest Mythic line.
 */
object LyricsIntroQuips {

    val commonQuips: List<String> = listOf(
        "Wait for it",
        "Listen for your cue",
        "Warming up the stage",
        "Feel the groove",
        "Deep breath in",
        "Let the intro breathe",
        "Catch the rhythm",
        "Headphones on, world off",
        "Finding the pocket",
        "Right on the downbeat",
        "Set the scene",
        "Hands on the fader",
        "Tap your foot",
        "Count it in",
        "Here comes the hook",
        "Hold steady",
        "Let it build",
        "Tune in close",
        "Almost there",
        "Wait for the drop",
        "Opening bars",
        "Stay in the groove",
        "Dialing in the vibe",
        "Lean into the mix",
        "Cue the spotlight",
        "First verse incoming",
        "Keep the tempo",
        "Riding the intro",
        "Savor the silence",
        "Hear the room open up",
        "Step onto the floor",
        "Nod along",
        "Follow the bassline",
        "Warm tubes, bright strings",
        "Take a beat",
        "Let the chords bloom"
    )

    val uncommonQuips: List<String> = listOf(
        "Needle just found the groove",
        "Tape reels spinning up",
        "Soundcheck complete",
        "Mic is hot in 3, 2...",
        "Catch that opening riff",
        "Dim the lights",
        "Main character entrance",
        "Closing your eyes helps",
        "Air guitar recommended",
        "Clear your throat",
        "Turn it up one notch",
        "The band is locked in",
        "Watch the VU needles climb",
        "Chills loading",
        "This intro hits different",
        "Front row seat secured",
        "Stereo field wide open",
        "Breath before the chorus",
        "Every note in place",
        "Warm analog glow",
        "Let the drums settle",
        "Pure sonic lift-off",
        "Curtain rising",
        "Don't miss line one"
    )

    val rareQuips: List<String> = listOf(
        "Crate-digging paid off",
        "Golden hour in stereo",
        "Zero skips allowed here",
        "Your speakers are smiling",
        "Studio magic unlocked",
        "Pure hi-fi daydream",
        "Late-night headphone bliss",
        "Master tape energy",
        "Acoustic goosebumps incoming",
        "Spinning straight gold",
        "Soundstage set to cinema",
        "Velvet mids, crisp highs",
        "Certified deep cut moment",
        "Rhythm section went off",
        "Vinyl crackle optional",
        "Instant repeat candidate"
    )

    val epicQuips: List<String> = listOf(
        "Audiophile nirvana achieved",
        "Rare pressing energy",
        "Secret track aura detected",
        "Transcendent intro sequence",
        "Pure liquid gold signal",
        "Phantom center locked in",
        "Midnight listening perfection",
        "Legendary first bar ahead",
        "Peak sonic alchemy",
        "Unmatched frequency magic"
    )

    val mythicQuips: List<String> = listOf(
        "Dazz It!"
    )

    val allQuips: List<PreIntroQuip> by lazy {
        buildList {
            commonQuips.forEach { add(PreIntroQuip(it, QuipRarity.COMMON)) }
            uncommonQuips.forEach { add(PreIntroQuip(it, QuipRarity.UNCOMMON)) }
            rareQuips.forEach { add(PreIntroQuip(it, QuipRarity.RARE)) }
            epicQuips.forEach { add(PreIntroQuip(it, QuipRarity.EPIC)) }
            mythicQuips.forEach { add(PreIntroQuip(it, QuipRarity.MYTHIC)) }
        }
    }

    private val totalWeight: Int = QuipRarity.entries.sumOf { it.weight }

    /** A shorter wait than this would only flash the prompt. */
    const val MIN_INTRO_MS = 2_000L

    /** When synced lyrics start after an intro long enough for a prompt, else null. */
    fun introEndMs(lyrics: TrackLyrics?): Long? {
        if (lyrics == null || !lyrics.isSynced) return null
        val firstStartMs = lyrics.lines.firstOrNull { it.text.isNotBlank() }?.timeMs ?: return null
        return firstStartMs.takeIf { it >= MIN_INTRO_MS }
    }

    /**
     * Returns true ONLY when the track has synced lyrics with a long enough intro
     * and playback is currently before the first lyric line.
     */
    fun shouldShowPreIntroQuip(lyrics: TrackLyrics?, effectivePositionMs: Long): Boolean {
        val endMs = introEndMs(lyrics) ?: return false
        return effectivePositionMs < endMs
    }

    /**
     * Deterministically picks a pre-intro quip for a given playback seed
     * (e.g. trackId hash + session counter) respecting the 5-tier rarity weights.
     */
    fun pickPreIntroQuip(seed: Long): PreIntroQuip {
        val mixed = mix64(seed)
        val roll = (abs(mixed) % totalWeight).toInt()
        var acc = 0
        var chosenTier = QuipRarity.COMMON
        for (tier in QuipRarity.entries) {
            acc += tier.weight
            if (roll < acc) {
                chosenTier = tier
                break
            }
        }
        val pool = poolFor(chosenTier)
        val idxMix = abs(mix64(seed xor 0x9E3779B97F4A7C15UL.toLong()))
        val index = (idxMix % pool.size).toInt()
        return PreIntroQuip(text = pool[index], rarity = chosenTier)
    }

    fun poolFor(rarity: QuipRarity): List<String> = when (rarity) {
        QuipRarity.COMMON -> commonQuips
        QuipRarity.UNCOMMON -> uncommonQuips
        QuipRarity.RARE -> rareQuips
        QuipRarity.EPIC -> epicQuips
        QuipRarity.MYTHIC -> mythicQuips
    }

    private fun mix64(z0: Long): Long {
        var z = z0 + 0x9E3779B97F4A7C15UL.toLong()
        z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
        return z xor (z ushr 31)
    }
}
