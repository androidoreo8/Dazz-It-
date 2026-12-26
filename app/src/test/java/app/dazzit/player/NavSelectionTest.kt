package app.dazzit.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import app.dazzit.player.ui.components.navSelectionBounds
import org.junit.Assert.assertEquals
import org.junit.Test

class NavSelectionTest {
    private fun obby(a: Float, b: Float, direction: LayoutDirection = LayoutDirection.Ltr) =
        navSelectionBounds(Size(254f, 44f), 66f, 56f, 40f, 0f, a, b, direction)

    @Test
    fun reversingAndMirroringPreserveCapsuleWidth() {
        assertEquals(Rect(33f, 2f, 122f, 42f), obby(1f, 0.5f))
        assertEquals(obby(1f, 0.5f), obby(0.5f, 1f))
        assertEquals(Rect(132f, 2f, 221f, 42f), obby(1f, 0.5f, LayoutDirection.Rtl))
    }

    @Test
    fun overshootStaysInsideRow() {
        assertEquals(Rect(0f, 2f, 254f, 42f), obby(-0.1f, 3.1f))
    }

    @Test
    fun daxxCentersHighlightWithinTab() {
        assertEquals(
            Rect(188f, 4f, 262f, 46f),
            navSelectionBounds(Size(360f, 50f), 90f, 74f, 42f, 8f, 2f, 2f, LayoutDirection.Ltr),
        )
    }
}
