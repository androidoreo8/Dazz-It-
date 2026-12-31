package app.dazzit.player.share

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dazzit.player.ui.screens.IZ_ROUNDS_PER_GAME
import app.dazzit.player.ui.screens.IZ_SNIPPET_STEPS_MS

/** Reusable public rules only. A link grants no rights and carries no score, identity or track. */
internal enum class MatchChallenge(val hook: Boolean, val label: String, private val wire: String) {
    INTRO(false, "From the start", "intro"),
    HOOK(true, "Hook at 30%", "hook");

    val link: String
        get() = "dazzit-music://share/v1/iz/local/$IZ_ROUNDS_PER_GAME/${IZ_SNIPPET_STEPS_MS.joinToString("-")}/$wire"

    companion object {
        // Exact comparison rejects extra fields, alternate encodings and incompatible timing rules.
        fun parse(raw: String): MatchChallenge? =
            if (raw.length in 1..96) entries.firstOrNull { it.link == raw } else null
    }
}

/** Accepting a preset only stages a choice in the local quiz lobby until process exit. */
internal class MatchInbox {
    var pending by mutableStateOf<MatchChallenge?>(null)
        private set

    fun accept(challenge: MatchChallenge) {
        pending = challenge
    }

    fun take(expected: MatchChallenge): Boolean {
        if (pending != expected) return false
        pending = null
        return true
    }
}

internal val matchInbox = MatchInbox()
