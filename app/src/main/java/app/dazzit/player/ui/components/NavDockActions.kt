package app.dazzit.player.ui.components

/** Only icon choices survive a tab switch. No callbacks or screen state are retained. */
internal data class NavDockActions(val playlists: Boolean, val more: Boolean) {
    val trailingCount get() = 1 + (if (playlists) 2 else 0) + (if (more) 1 else 0)
}

internal fun navDockWidthDp(short: Boolean, actions: NavDockActions?): Int {
    val diameter = if (short) 44 else 56
    val stride = if (short) 46 else 50
    return diameter + (actions?.trailingCount ?: 0) * stride
}

internal fun navDockActionAlpha(remainingWidth: Float, stride: Float): Float =
    if (stride <= 0f) 0f else (remainingWidth / stride).coerceIn(0f, 1f)
