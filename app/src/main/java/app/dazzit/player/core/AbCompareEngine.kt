package app.dazzit.player.core

import app.dazzit.player.ui.LibraryTrack
import kotlin.random.Random

enum class AbSlot { A, B }

enum class AbRouteTarget(val label: String) {
    WIRED("Wired"),
    USB_DAC("USB DAC"),
    BLUETOOTH("Bluetooth"),
    WIFI_CAST("Wi-Fi / Cast"),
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
    val slotA: AbCompareCandidate? = null,
    val slotB: AbCompareCandidate? = null,
    val swappedForBlind: Boolean = false,
    val loudnessMatchEnabled: Boolean = true,
    val autoSwitchInterval: AbAutoSwitchInterval = AbAutoSwitchInterval.OFF,
    val dualDacMode: DualDacMode = DualDacMode.OFF,
    val activeDacIndex: Int = 0,
    val routeA: AbRouteTarget = AbRouteTarget.WIRED,
    val routeB: AbRouteTarget = AbRouteTarget.BLUETOOTH,
    val activeRouteSlot: AbSlot = AbSlot.A,
    val blindWins: Int = 0,
    val blindTrials: Int = 0,
) {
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
        state.copy(blindWins = 0, blindTrials = 0)
}
