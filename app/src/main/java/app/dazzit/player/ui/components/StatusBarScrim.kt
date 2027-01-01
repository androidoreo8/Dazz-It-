package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The opposite of the icon colour the app asks Android for: light icons in the dark theme, dark in the light one. */
internal fun statusBarScrimColor(darkTheme: Boolean): Color = if (darkTheme) Color.Black else Color.White

/** Strength at the screen edge and at the foot of the status bar. It is gone a little below that. */
internal const val STATUS_SCRIM_TOP = 0.58f
internal const val STATUS_SCRIM_FOOT = 0.46f

/** A soft shade so the status bar stays readable over album covers. It only draws, so touches pass through. */
@Composable
internal fun StatusBarScrim(darkTheme: Boolean, modifier: Modifier = Modifier) {
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    if (bar <= 0.dp) return // Hidden status bar: nothing to read.
    val total = bar + 16.dp
    val shade = statusBarScrimColor(darkTheme)
    Spacer(
        modifier.fillMaxWidth().height(total).background(
            Brush.verticalGradient(
                0f to shade.copy(alpha = STATUS_SCRIM_TOP),
                bar / total to shade.copy(alpha = STATUS_SCRIM_FOOT),
                1f to shade.copy(alpha = 0f),
            ),
        ),
    )
}
