package app.dazzit.player.ui.screens

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val LocalPlayerDockScale = compositionLocalOf { 1f }

// Keep the 58 dp row and the fixed 48 dp actions. Only their artwork changes.
internal class PlayerDockSizing(scale: Float) {
    private val factor = if (scale.isFinite()) scale.coerceIn(0.75f, 1.4f) else 1f
    val action = 24.dp * factor
    val swipe = 26.dp * factor
    val inset = ((58.dp - swipe - 17.dp) / 2).coerceIn(0.dp, 6.dp)
}

private val DOCK_MIN_SLOT_WIDTH = 44.dp
private const val DOCK_WIDE_SLOT_COUNT = 5
private const val DOCK_COMPACT_SLOT_COUNT = 3

/** Narrow DAP docks show three wider slots so labels like "Playlist" stay whole. */
internal fun dockVisibleSlotCount(width: Dp): Int =
    if (width >= DOCK_MIN_SLOT_WIDTH * DOCK_WIDE_SLOT_COUNT) DOCK_WIDE_SLOT_COUNT else DOCK_COMPACT_SLOT_COUNT

internal fun dockSlotWidth(width: Dp): Dp =
    (width / dockVisibleSlotCount(width)).coerceAtLeast(DOCK_MIN_SLOT_WIDTH)

internal fun dockStepPx(widthPx: Int, density: Float) =
    dockSlotWidth((widthPx / density).dp).value * density
