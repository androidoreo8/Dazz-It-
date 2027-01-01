package app.dazzit.player

import app.dazzit.player.data.SettingsCategory

/** The action on an expanded status message, and the Settings page it opens (null is Settings itself). */
internal enum class PillAction(val label: String, val category: SettingsCategory?) {
    AUDIO("Audio Settings", SettingsCategory.AUDIO_DAC),
    SOURCES("Sources", SettingsCategory.STREAMING),
    SETTINGS("Settings", null),
}

internal fun pillAction(message: String, isIssue: Boolean): PillAction? {
    val text = message.lowercase()
    fun mentions(vararg words: String) = words.any { it in text }
    return when {
        mentions("usb", "dac", "output", "audio", "dsd") -> PillAction.AUDIO
        mentions("login", "sign in", "token", "spotify", "qobuz", "tidal") -> PillAction.SOURCES
        isIssue -> PillAction.SETTINGS
        else -> null
    }
}

/** Saved on a Settings entry opened over another screen: tab changes drop it first. */
internal const val SETTINGS_JUMP_KEY = "settingsJump"

/** Saved on that entry when Back should also reopen the player. */
internal const val SETTINGS_JUMP_PLAYER_KEY = "settingsJumpFromPlayer"

/** Already looking at Settings only changes the page; anything else needs an entry that Back can leave. */
internal fun settingsJumpNeedsEntry(onSettings: Boolean, playerOpen: Boolean): Boolean = !onSettings || playerOpen
