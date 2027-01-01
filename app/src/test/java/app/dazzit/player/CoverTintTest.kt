package app.dazzit.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import app.dazzit.player.ui.hig.coverTint
import app.dazzit.player.ui.hig.textContrast
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverTintTest {
    private val covers = listOf(Color.White, Color.Black, Color.Yellow, Color.Red, Color(0xFF808080))
    private val themes = listOf(
        Color(0xFF101014) to Color(0xFFE6E1E5),
        Color(0xFFFEF7FF) to Color(0xFF1D1B20),
    )

    @Test
    fun barAndPillKeepTextReadableForAnyCover() {
        for ((surface, text) in themes) {
            for (cover in covers) {
                val tint = coverTint(cover, surface, text)
                val bar = tint.wash.compositeOver(surface)
                val pill = tint.pill.compositeOver(Color.White.copy(alpha = 0.14f).compositeOver(bar))
                assertTrue("no tint for $cover on $surface", tint.wash.alpha > 0f)
                assertTrue("bar $cover on $surface", textContrast(text, bar) >= 4.5f)
                assertTrue("pill $cover on $surface", textContrast(text, pill) >= 4.5f)
            }
        }
    }
}
