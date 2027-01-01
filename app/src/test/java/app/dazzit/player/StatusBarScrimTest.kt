package app.dazzit.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.ui.components.STATUS_SCRIM_FOOT
import app.dazzit.player.ui.components.statusBarScrimColor
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarScrimTest {
    private fun contrast(a: Color, b: Color): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + 0.05f) / (low + 0.05f)
    }

    @Test fun lightIconsStayReadableOverAWhiteCover() {
        val behind = statusBarScrimColor(darkTheme = true).copy(alpha = STATUS_SCRIM_FOOT).compositeOver(Color.White)
        assertTrue(contrast(Color.White, behind) >= 3f)
    }

    @Test fun darkIconsStayReadableOverABlackCover() {
        val behind = statusBarScrimColor(darkTheme = false).copy(alpha = STATUS_SCRIM_FOOT).compositeOver(Color.Black)
        assertTrue(contrast(Color.Black, behind) >= 3f)
    }
}
