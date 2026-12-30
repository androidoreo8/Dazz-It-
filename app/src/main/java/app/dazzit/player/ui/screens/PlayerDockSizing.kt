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

internal fun dockSlotWidth(width: Dp) = (width / 5).coerceAtLeast(44.dp)

internal fun dockStepPx(widthPx: Int, density: Float) =
    dockSlotWidth((widthPx / density).dp).value * density
