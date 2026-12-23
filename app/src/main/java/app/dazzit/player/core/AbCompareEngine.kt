package app.dazzit.player.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.dazzit.player.ui.LibraryTrack
import kotlin.random.Random

enum class AbSlot { A, B }

/**
 * Process-wide live flag read by Lyrics, Audio Info, and Pipeline sheets
 * to hide specs behind a cheeky [BlindSpoilerMessages] quip during Blind A/B testing.
 */
object AbCompareSessionBus {
    var maskSpoilers: Boolean by androidx.compose.runtime.mutableStateOf(false)
    var spoilerSeed: Int by androidx.compose.runtime.mutableIntStateOf(0)
    var bypassAllEqActive: Boolean by androidx.compose.runtime.mutableStateOf(false)
    var onSwapTrackAtPosition: ((LibraryTrack, Long) -> Unit)? = null
    var onApplyBypassAllEq: ((Boolean) -> Unit)? = null
    var onSelectRoute: ((AbRouteTarget) -> Unit)? = null
}

enum class AbxChoice { A, B, X }

data class AbTrialRecord(
    val trialNumber: Int,
    val testKind: String,
    val expectedLabel: String,
    val guessedLabel: String,
    val correct: Boolean,
)

object BlindSpoilerMessages {
    private val quips = listOf(
        "Come on — are you an audiophile or an audiofile?",
        "Close your eyes, stop reading the spec sheet.",
        "Your ears don't have a FLAC badge. Trust them.",
        "Nice try. Even the oscilloscope is blindfolded.",
        "Peeking at the pipeline voids your golden-ears license.",
        "No spoilers. If you can't hear it, does it matter?",
        "Specs hidden. Let the music testify.",
        "Put down the spectrum analyzer and actually listen.",
        "Shhh — even the lyrics signed an NDA.",
        "Bitrate peeking detected. Confidence -10%.",
        "Graphs won't help you now.",
        "The scientific method just sighed loudly.",
        "Nice click. Still not showing you the sample rate.",
        "Your wallet wants you to cheat. We won't let you.",
        "Trust the transducer, not the metadata.",
        "Zero-peeking policy enforced by sheer judgment.",
        "If you need the codec badge to hear it, we have news for you.",
        "Blindfold stays on until you commit.",
        "Stop trying to inspect element on your own ears.",
        "No cheating. The Nyquist theorem is watching you.",
        "Metadata is a crutch. Walk it off.",
        "Even your headphones are judging that click.",
    )

    fun pick(seed: Int): String = quips[((seed % quips.size) + quips.size) % quips.size]
}

/**
 * Passive-aggressive end-of-trial & end-of-session taunts tailored to score tier.
 * Even perfect scores get playfully accused of cheating.
 */
object BlindResultTaunts {
    private val perfectTaunts = listOf(
        "100%? Sure. Totally didn't peek at the cable, right?",
        "Statistically suspicious. Should we check for a hidden spectrum analyzer?",
        "Okay golden ears, calm down. We're keeping an eye on you.",
        "Flawless score. Either you're a legend or you guessed the seed.",
        "Calling the Audio Engineering Society to verify you're not a bot.",
        "Suspiciously clean run. Did you bribe the DAC?",
        "Perfect score? Cool. Now try it with your eyes actually closed.",
        "Not a single miss. Honestly rude to the rest of us.",
        "Did you just flex on an algorithm? Bold.",
        "100%. Someone check if they hid a reference DAC in their pocket.",
        "Yeah yeah, we get it, you hear the air around the snare.",
        "Perfect score unlocked. Still not letting you skip the next trial.",
    )
    private val highTaunts = listOf(
        "Not terrible. Your expensive gear finally feels slightly justified.",
        "Congrats, you actually listened instead of reading spec sheets.",
        "Impressive. Only mildly embarrassing that you missed one.",
        "Okay, we'll let you keep the audiophile card... for now.",
        "Strong ears. Too bad you still can't beat the algorithm every time.",
        "Solid science right there. Your forums will be mildly proud.",
        "Nice work — your wallet can exhale slightly today.",
        "Wait, you actually heard that? Respect, reluctantly.",
        "Almost flawless. One slip keeps you humble.",
        "You passed the vibe check and the p-value check.",
    )
    private val midTaunts = listOf(
        "Respectable coin flipping. Maybe try opening your other ear.",
        "Half right! Honestly, that's better than expected.",
        "Statistically indistinguishable from vibing with your eyes closed.",
        "A coin would like its credit back.",
        "Truly balanced: equal parts genius and wild guessing.",
        "p-value says 'try again after coffee'.",
        "Mid score for mid listening. Fair trade.",
        "Right down the middle — literally zero bragging rights.",
        "Could be golden ears, could be pure chaos. Hard to say.",
        "Congrats on achieving peak 'I think I heard something maybe'.",
    )
    private val lowTaunts = listOf(
        "Yikes. At least the placebo effect is free.",
        "Maybe stick to Bluetooth. Your wallet will thank you.",
        "Graphs won't help you now, and apparently neither did your ears.",
        "We literally played it twice and you still picked the other one.",
        "Those cables cost more than my rent and this is what we got?",
        "Your frequency response chart is crying in the corner.",
        "Bold strategy: trusting vibes over physics.",
        "Try taking the foam tips out of the box before listening.",
        "Have you considered that the difference might be in your head?",
        "That score just saved you $400 on your next upgrade.",
    )

    private val zeroTaunts = listOf(
        "0%? Uninstall the app lmaoo.",
        "Stick to streaming. We won't tell anyone.",
        "A literal potato with headphones would have guessed one by accident.",
        "Zero out of all of them? That actually takes talent.",
        "Please return your DAC and buy yourself a nice lunch instead.",
        "Congrats, you unlocked the 'Earplugs Installed' achievement.",
        "Honestly, mute mode sounds the same to you anyway.",
        "We're downgrading your library to 64kbps mono out of mercy.",
        "Scientists are studying how you dodged every single right answer.",
        "Even the placebo gave up on you.",
        "Congratulations, you are officially immune to bit-perfect audio.",
        "Your ears just filed a motion to settle out of court.",
    )

    fun pickForScore(accuracyPercent: Int, trials: Int, seed: Int): String {
        when (accuracyPercent) {
            67 -> return "Six🫴 Seven🫳"
            6 -> return "7️⃣"
            68 -> return "68±"
            69 -> return "nice"
            42 -> return "🅾️"
        }
        val pool = when {
            trials >= 4 && accuracyPercent == 0 -> zeroTaunts
            trials >= 4 && accuracyPercent == 100 -> perfectTaunts
            accuracyPercent >= 75 -> highTaunts
            accuracyPercent >= 50 -> midTaunts
            else -> lowTaunts
        }
        return pool[((seed % pool.size) + pool.size) % pool.size]
    }

    private val routeModeSuffixes = listOf(
        " [Route A/B — cables and antennas exposed.]",
        " [Wired vs wireless truth serum.]",
        " [Bluetooth compression sends its regards.]",
        " [Copper vs airwave showdown complete.]",
        " [Wi-Fi cast vs wire — no favorites played.]",
        " [Packet loss didn't even need to show up.]",
        " [Bluetooth codec ego officially humbled.]",
    )
    private val dualDacSuffixes = listOf(
        " [Dual-DAC flexing detected.]",
        " [Two crystal oscillators, one verdict.]",
        " [Master clock privilege tested.]",
        " [Both dongles sweating right now.]",
        " [Two DAC chips entered, one ear left standing.]",
        " [Hardware brag rights pending review.]",
        " [ASRC slave kept up nicely though.]",
    )
    private val abxSuffixes = listOf(
        " [ABX verified — science approved.]",
        " [X didn't lie, only guesses did.]",
        " [Blindfold + math = zero mercy.]",
        " [Mystery X laughs at your confidence.]",
        " [Peer-reviewed by pure spite.]",
        " [Binomial math never forgets.]",
        " [Scientific double-blind seal applied.]",
    )
    private val easySuffixes = listOf(
        " (Easy mode though — take a deep breath.)",
        " (Unlimited time and still sweating?)",
        " (Training wheels still attached.)",
        " (No timer pressure, pure lounge vibes.)",
        " (Relax, nobody's clocking you.)",
        " (Full controls unlocked — zero excuses.)",
        " (Warm-up round officially recorded.)",
    )
    private val normalSuffixes = listOf(
        " (25s timer kept it spicy.)",
        " (Random song roulette approved.)",
        " (Just enough pressure to make it interesting.)",
        " (No warm-ups, random track dropped.)",
        " (Balanced chaos achieved.)",
        " (Standard science, slightly sweaty.)",
    )
    private val hardSuffixes = listOf(
        " [HARD mode, locked controls — no excuses.]",
        " [12s blitz — pure instinct.]",
        " [Auto-clip only — zero rewind mercy.]",
        " [Your pause button is on vacation.]",
        " [Blink once and the clip is gone.]",
        " [True ear reflex test passed? Maybe.]",
    )
    private val proSuffixes = listOf(
        " [PRO 7s blitz — respect the adrenaline.]",
        " [7 seconds to glory or shame.]",
        " [Speed-run audiophile energy.]",
        " [No scrubbing, no mercy, pure chaos.]",
        " [Heartbeat faster than the sample rate.]",
        " [Only studio legends survive 7 seconds.]",
    )

    private fun pickFrom(list: List<String>, seed: Int): String =
        list[((seed % list.size) + list.size) % list.size]

    /** Context-aware taunt factoring in difficulty, AB vs ABX, Dual-DAC/Route, and settings choices. */
    fun pickContextual(state: AbCompareState, seed: Int): String {
        val base = pickForScore(state.accuracyPercent, state.blindTrials, seed)
        // Exact number Easter eggs stand alone with zero extra suffix.
        if (state.accuracyPercent in setOf(6, 42, 67, 68, 69)) return base
        val settingSuffix = when {
            !state.bypassAllEq -> " (EQ was still ON — bold cheating strategy.)"
            !state.loudnessMatchEnabled -> " (Loudness Match OFF — louder always wins, huh?)"
            else -> ""
        }
        val modeSuffix = when {
            state.dualDacMode != DualDacMode.OFF -> pickFrom(dualDacSuffixes, seed)
            state.abxEnabled -> pickFrom(abxSuffixes, seed)
            state.routeA != state.routeB -> pickFrom(routeModeSuffixes, seed)
            else -> ""
        }
        val diffSuffix = when (state.difficulty) {
            AbDifficulty.PRO -> pickFrom(proSuffixes, seed + 1)
            AbDifficulty.HARD -> pickFrom(hardSuffixes, seed + 1)
            AbDifficulty.NORMAL -> pickFrom(normalSuffixes, seed + 1)
            AbDifficulty.EASY -> if (state.accuracyPercent == 100 || state.blindTrials >= 4) pickFrom(easySuffixes, seed + 1) else ""
        }
        return base + settingSuffix + modeSuffix + diffSuffix
    }
}

enum class AbRouteTarget(val label: String) {
    WIRED("Wired"),
    USB_DAC("USB DAC"),
    BLUETOOTH("Bluetooth"),
    WIFI_CAST("Wi-Fi / Cast"),
}

enum class AbTestLength(val label: String, val trials: Int) {
    SHORT("Short · 6", 6),
    MEDIUM("Medium · 12", 12),
    LONG("Long · 20", 20),
}

enum class AbDifficulty(
    val label: String,
    val timeLimitSec: Int,
    val autoClipOnly: Boolean,
    val randomSongEnabled: Boolean,
    val description: String,
) {
    EASY("Easy", 0, false, false, "No timer · full playback control"),
    NORMAL("Normal", 25, false, true, "25s timer · random song"),
    HARD("Hard", 12, true, true, "12s timer · auto random clip, controls locked"),
    PRO("Pro", 7, true, true, "7s blitz · auto random clip, random song"),
}

enum class AbAutoSwitchInterval(val label: String, val intervalMs: Long) {
    OFF("Manual", 0L),
    SEC_4("4s", 4_000L),
    SEC_8("8s", 8_000L),
    SEC_16("16s", 16_000L),
}

enum class DualDacMode(val label: String, val subtitle: String) {
    OFF("Single DAC", "Standard single output"),
    AB_SWITCH("Dual-DAC A/B", "Bit-perfect switch between 2 USB DACs"),
    SIMULTANEOUS("Dual-DAC Mirror", "DAC 1 bit-perfect · DAC 2 clock-locked"),
}

/**
 * Clean-room coordinator for seamless Dual-DAC master-clock handoff during playback.
 * Tracks which attached DAC holds the master clock and schedules glitch-free swaps
 * without altering [rust-core/src/fidelity.rs] honesty rules.
 */
data class DualDacHandoffPlan(
    val fromDacIndex: Int,
    val toDacIndex: Int,
    val crossfadeSamples: Int,
    val clockLocked: Boolean,
)

object DualDacMasterClockCoordinator {
    /** Computes a phase-aligned handoff plan between DAC 0 and DAC 1. */
    fun planHandoff(
        currentMasterIndex: Int,
        sampleRateHz: Int,
        mode: DualDacMode,
    ): DualDacHandoffPlan {
        val target = if (currentMasterIndex == 0) 1 else 0
        val fadeSamples = if (mode == DualDacMode.SIMULTANEOUS) {
            (sampleRateHz * 0.008f).toInt().coerceIn(128, 4096)
        } else {
            (sampleRateHz * 0.015f).toInt().coerceIn(256, 8192)
        }
        return DualDacHandoffPlan(
            fromDacIndex = currentMasterIndex.coerceIn(0, 1),
            toDacIndex = target,
            crossfadeSamples = fadeSamples,
            clockLocked = mode == DualDacMode.SIMULTANEOUS,
        )
    }
}

data class AbCompareCandidate(
    val track: LibraryTrack,
    val specLabel: String,
    val isLossless: Boolean,
)

data class AbCompareState(
    val active: Boolean = false,
    val activeSlot: AbSlot = AbSlot.A,
    val blindMode: Boolean = false,
    val revealed: Boolean = false,
    val testLength: AbTestLength = AbTestLength.MEDIUM,
    val difficulty: AbDifficulty = AbDifficulty.EASY,
    val randomSongPerTrial: Boolean = false,
    val randomClipStartMs: Long = 0L,
    val remainingSeconds: Int = 0,
    val slotA: AbCompareCandidate? = null,
    val slotB: AbCompareCandidate? = null,
    val swappedForBlind: Boolean = false,
    val loudnessMatchEnabled: Boolean = true,
    val bypassAllEq: Boolean = true,
    val autoSwitchInterval: AbAutoSwitchInterval = AbAutoSwitchInterval.OFF,
    val dualDacMode: DualDacMode = DualDacMode.OFF,
    val activeDacIndex: Int = 0,
    val routeA: AbRouteTarget = AbRouteTarget.WIRED,
    val routeB: AbRouteTarget = AbRouteTarget.BLUETOOTH,
    val activeRouteSlot: AbSlot = AbSlot.A,
    val abxEnabled: Boolean = false,
    val abxTarget: AbSlot = AbSlot.A,
    val activeAbxSlot: AbxChoice = AbxChoice.A,
    val blindWins: Int = 0,
    val blindTrials: Int = 0,
    val blindStreak: Int = 0,
    val xp: Int = 0,
    val livesRemaining: Int = 3,
    val history: List<AbTrialRecord> = emptyList(),
) {
    val streakMultiplier: Int
        get() = when {
            blindStreak >= 6 -> 3
            blindStreak >= 3 -> 2
            else -> 1
        }

    val rankTitle: String
        get() = when {
            xp >= 1000 -> "Studio Master"
            xp >= 500 -> "Golden Ear"
            xp >= 220 -> "Reference Ear"
            xp >= 80 -> "Audiophile"
            else -> "Listener"
        }
    /**
     * When true, all audio badges, visualizers, lyrics, Audio Info, and Pipeline views
     * should hide specs behind a random [BlindSpoilerMessages] quip so the user cannot peek.
     */
    val shouldMaskAudioSpoilers: Boolean
        get() = active && blindMode && !revealed

    val accuracyPercent: Int
        get() = if (blindTrials == 0) 0 else ((blindWins * 100f) / blindTrials).toInt()

    /** True when Hard/Pro mode locks manual scrubbing/play-pause so only the system clip plays. */
    val playbackLockedForChallenge: Boolean
        get() = active && blindMode && !revealed && difficulty.autoClipOnly

    /** Exact one-tailed binomial p-value for H0: p = 0.5 (pure guessing). */
    val guessingPValue: Double
        get() = AbCompareEngine.binomialTailPValue(blindWins, blindTrials)

    val confidenceLabel: String
        get() = if (blindTrials < 4) {
            "Need ${4 - blindTrials} more trial(s)"
        } else {
            val pct = ((1.0 - guessingPValue) * 100.0).coerceIn(0.0, 99.99)
            String.format(java.util.Locale.US, "%.1f%% vs chance (p=%.4f)", pct, guessingPValue)
        }

    val scoreVerdict: String
        get() = when {
            blindTrials < 4 -> "Keep going (4+ trials for verdict)"
            guessingPValue < 0.01 -> "Statistically Proven · Golden Ears"
            guessingPValue < 0.05 -> "Significant (p<0.05) · Real difference heard"
            accuracyPercent >= 65 -> "Leaning real · Try a longer test"
            else -> "Coin-flip territory · Hard to tell apart"
        }
    /** Honest display label — hides codec/sample-rate specs while Blind Mode is active and unrevealed. */
    fun displayLabelFor(slot: AbSlot): String {
        val candidate = effectiveCandidate(slot) ?: return if (slot == AbSlot.A) "Slot A" else "Slot B"
        return if (blindMode && !revealed) {
            if (slot == AbSlot.A) "Mystery A" else "Mystery B"
        } else {
            candidate.specLabel
        }
    }

    /** Hides the active output route (`Wired` / `USB DAC` / `Bluetooth` / `Wi-Fi`) during Blind A/B testing. */
    fun displayRouteLabelFor(slot: AbSlot): String {
        val effective = when {
            slot == AbSlot.A && !swappedForBlind -> routeA
            slot == AbSlot.A && swappedForBlind -> routeB
            slot == AbSlot.B && !swappedForBlind -> routeB
            else -> routeA
        }
        return if (blindMode && !revealed) {
            "Mystery Route ${slot.name}"
        } else {
            effective.label
        }
    }

    /** Hides which USB DAC is active during Blind Dual-DAC A/B testing. */
    fun displayDacLabel(): String =
        if (blindMode && !revealed) {
            "Mystery DAC ${activeSlot.name}"
        } else {
            "DAC ${activeDacIndex + 1}"
        }

    fun effectiveCandidate(slot: AbSlot): AbCompareCandidate? = when {
        slot == AbSlot.A && !swappedForBlind -> slotA
        slot == AbSlot.A && swappedForBlind -> slotB
        slot == AbSlot.B && !swappedForBlind -> slotB
        else -> slotA
    }

    fun currentCandidate(): AbCompareCandidate? = effectiveCandidate(activeSlot)
}

/**
 * Clean-room A/B format, bitrate, sample-rate, and Dual-DAC comparison controller.
 * Matches duplicate copies using [CanonicalSongMatcher], supports true blind testing
 * (random A/B assignment, hidden specs, reveal & accuracy counter), and models
 * Dual-DAC A/B switching vs clock-locked simultaneous mirroring honestly.
 */
object AbCompareEngine {
    fun buildSpecLabel(track: LibraryTrack): String {
        val fmt = track.codec.name
        val sr = track.format.sampleRate
        val rateKhz = if (sr > 0) {
            val khz = sr / 1000.0
            if (khz % 1.0 == 0.0) "${khz.toInt()}kHz" else String.format(java.util.Locale.US, "%.1fkHz", khz)
        } else ""
        val bits = if (track.format.bitDepth > 0) "${track.format.bitDepth}-bit" else ""
        val bitrate = if (track.bitrateKbps > 0 && !track.codec.isLossless()) "${track.bitrateKbps}kbps" else ""
        return listOf(fmt, bits, rateKhz, bitrate)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { fmt }
    }

    fun findMatches(
        current: LibraryTrack,
        library: List<LibraryTrack>,
    ): List<AbCompareCandidate> {
        val targetKey = CanonicalSongMatcher.canonicalKey(current.title, current.artist)
        val seen = LinkedHashSet<String>()
        return buildList {
            // Always put the current track first as Slot A candidate.
            seen.add(current.id)
            add(AbCompareCandidate(current, buildSpecLabel(current), current.codec.isLossless()))
            library.forEach { other ->
                if (other.id in seen) return@forEach
                val key = CanonicalSongMatcher.canonicalKey(other.title, other.artist)
                if (key == targetKey) {
                    seen.add(other.id)
                    add(AbCompareCandidate(other, buildSpecLabel(other), other.codec.isLossless()))
                }
            }
        }
    }

    fun startSession(
        slotA: AbCompareCandidate,
        slotB: AbCompareCandidate,
        blindMode: Boolean,
        rng: Random = Random.Default,
    ): AbCompareState = AbCompareState(
        active = true,
        activeSlot = AbSlot.A,
        blindMode = blindMode,
        revealed = !blindMode,
        slotA = slotA,
        slotB = slotB,
        swappedForBlind = if (blindMode) rng.nextBoolean() else false,
    )

    fun toggleSlot(state: AbCompareState): AbCompareState =
        state.copy(activeSlot = if (state.activeSlot == AbSlot.A) AbSlot.B else AbSlot.A)

    fun submitBlindGuess(state: AbCompareState, guessedHigherQuality: AbSlot): AbCompareState {
        if (!state.blindMode || state.revealed) return state
        val candA = state.effectiveCandidate(AbSlot.A)
        val candB = state.effectiveCandidate(AbSlot.B)
        val correct = when {
            candA == null || candB == null -> false
            candA.isLossless && !candB.isLossless -> guessedHigherQuality == AbSlot.A
            candB.isLossless && !candA.isLossless -> guessedHigherQuality == AbSlot.B
            candA.track.format.sampleRate != candB.track.format.sampleRate ->
                (guessedHigherQuality == AbSlot.A) == (candA.track.format.sampleRate > candB.track.format.sampleRate)
            else ->
                (guessedHigherQuality == AbSlot.A) == (candA.track.bitrateKbps >= candB.track.bitrateKbps)
        }
        return state.copy(
            revealed = true,
            blindTrials = state.blindTrials + 1,
            blindWins = state.blindWins + if (correct) 1 else 0,
        )
    }

    fun cycleDualDacMode(state: AbCompareState): AbCompareState {
        val entries = DualDacMode.entries
        val next = entries[(state.dualDacMode.ordinal + 1) % entries.size]
        return state.copy(dualDacMode = next)
    }

    fun toggleRouteSlot(state: AbCompareState): AbCompareState =
        state.copy(activeRouteSlot = if (state.activeRouteSlot == AbSlot.A) AbSlot.B else AbSlot.A)

    fun activeRoute(state: AbCompareState): AbRouteTarget =
        if (state.activeRouteSlot == AbSlot.A) state.routeA else state.routeB

    fun resetBlindScore(state: AbCompareState): AbCompareState =
        state.copy(blindWins = 0, blindTrials = 0, blindStreak = 0, history = emptyList())

    fun startAbxTrial(state: AbCompareState, rng: Random = Random.Default): AbCompareState =
        state.copy(
            active = true,
            blindMode = true,
            revealed = false,
            abxEnabled = true,
            abxTarget = if (rng.nextBoolean()) AbSlot.A else AbSlot.B,
            activeAbxSlot = AbxChoice.X,
        )

    fun submitAbxGuess(state: AbCompareState, guessedMatch: AbSlot): AbCompareState {
        if (!state.abxEnabled || state.revealed) return state
        val correct = guessedMatch == state.abxTarget
        val record = AbTrialRecord(
            trialNumber = state.blindTrials + 1,
            testKind = "ABX",
            expectedLabel = "X = ${state.abxTarget.name}",
            guessedLabel = "X = ${guessedMatch.name}",
            correct = correct,
        )
        val earnedXp = if (correct) (25 * state.streakMultiplier + state.difficulty.ordinal * 15) else 0
        return state.copy(
            revealed = true,
            blindTrials = state.blindTrials + 1,
            blindWins = state.blindWins + if (correct) 1 else 0,
            blindStreak = if (correct) state.blindStreak + 1 else 0,
            xp = state.xp + earnedXp,
            livesRemaining = if (!correct && state.difficulty.autoClipOnly) (state.livesRemaining - 1).coerceAtLeast(0) else state.livesRemaining,
            history = (state.history + record).takeLast(20),
        )
    }

    /** Picks a random chorus/mid-song clip offset (avoids dead intro/outro silence). */
    fun pickRandomClipStartMs(durationMs: Long, clipLengthMs: Long = 10_000L, rng: Random = Random.Default): Long {
        if (durationMs <= clipLengthMs + 8_000L) return 0L
        val minStart = (durationMs * 0.12).toLong().coerceAtLeast(4_000L)
        val maxStart = (durationMs * 0.85).toLong() - clipLengthMs
        if (maxStart <= minStart) return minStart
        return rng.nextLong(minStart, maxStart)
    }

    /** Exact one-tailed binomial probability P(X >= k | n, p=0.5). */
    fun binomialTailPValue(wins: Int, trials: Int): Double {
        if (trials <= 0 || wins <= 0) return 1.0
        if (wins > trials) return 0.0
        val n = trials.coerceAtMost(60)
        val k = wins.coerceAtMost(n)
        var sum = 0.0
        for (i in k..n) {
            var coeff = 1.0
            for (j in 1..i) {
                coeff = coeff * (n - i + j) / j
            }
            sum += coeff
        }
        return (sum * Math.pow(0.5, n.toDouble())).coerceIn(0.0, 1.0)
    }
}
