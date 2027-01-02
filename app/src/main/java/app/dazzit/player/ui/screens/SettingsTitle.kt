package app.dazzit.player.ui.screens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

/**
 * Sizes item 0 so item 1 (the first settings card on every category page) begins at 50% of the
 * full window height, clamping safely only on genuinely short, tiny, or compact landscape panes.
 */
internal fun settingsCategoryHeaderHeight(
    windowHeight: Dp,
    paneHeight: Dp,
    paneTop: Dp,
    headerChromeHeight: Dp,
    listTopPadding: Dp,
    listItemSpacing: Dp,
    isLandscape: Boolean,
    isTinyScreen: Boolean,
): Dp {
    if (paneHeight < 280.dp) {
        return (paneHeight * 0.24f).coerceAtLeast(48.dp)
    }
    if (isLandscape && paneHeight < 420.dp) {
        return (paneHeight * 0.2f).coerceIn(56.dp, 120.dp)
    }
    val minHeader = if (isTinyScreen) 56.dp else 80.dp
    val offsetAboveHeader = paneTop + headerChromeHeight + listTopPadding + listItemSpacing
    return (windowHeight * 0.5f - offsetAboveHeader).coerceAtLeast(minHeader)
}
