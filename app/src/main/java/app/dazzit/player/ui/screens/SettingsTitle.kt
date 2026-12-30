package app.dazzit.player.ui.screens

import app.dazzit.player.data.SettingsCategory

/** Item zero is the large category header except in short windows, which omit it. */
internal fun settingsTitle(
    category: SettingsCategory,
    searching: Boolean,
    shortWindow: Boolean,
    scrolled: Boolean,
    firstIndex: Int?,
    firstBottom: Int,
    viewportStart: Int,
): String {
    if (searching || !scrolled || firstIndex == null) return "Settings"
    return if (shortWindow || firstIndex > 0 || firstBottom <= viewportStart) category.label else "Settings"
}
