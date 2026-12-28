package app.dazzit.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.batteryFillFraction
import app.dazzit.player.ui.components.concentricArtworkRadius
import app.dazzit.player.ui.components.NavTrack
import app.dazzit.player.ui.components.navLensBounds
import app.dazzit.player.ui.components.navSelectionBounds
import app.dazzit.player.ui.components.navSelectionColor
import app.dazzit.player.ui.components.navSelectionRimColor
import app.dazzit.player.ui.components.navSelectionShadowColor
import app.dazzit.player.ui.components.resolveTransportPlayTint
import app.dazzit.player.ui.components.shouldShowNavBattery
import app.dazzit.player.ui.components.transportPlayButtonColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun liftedPillGrowsAroundItsTabAndLandsAtItsOwnSize() {
        val track = NavTrack(stride = 90f, width = 74f, height = 42f, inset = 8f)
        fun lens(lift: Float, velocity: Float = 0f) =
            navLensBounds(track, Size(360f, 50f), 2f, velocity, lift, LayoutDirection.Ltr)
        val rest = lens(0f)
        assertEquals(Rect(188f, 4f, 262f, 46f), rest)
        assertEquals(rest.center, lens(1f).center)
        assertEquals(74f * 1.15f, lens(1f).width, 0.01f)
        // Slightly taller than the 50 px bar, then a touch under size as it lands.
        assertTrue(lens(1f).height > 50f)
        assertTrue(lens(-0.12f).width < rest.width)
        // Even a very fast change of tab only stretches it a little.
        assertEquals(74f * 1.10f, lens(0f, velocity = 500f).width, 0.01f)
    }

    @Test
    fun activeDropletIsWhiteWashWithRimAndSoftShadow() {
        assertEquals(Color.White.copy(alpha = 0.14f), navSelectionColor())
        assertEquals(Color.White.copy(alpha = 0.07f), navSelectionColor(0.5f))
        assertEquals(Color.White.copy(alpha = 0f), navSelectionColor(0f))
        assertEquals(Color.White.copy(alpha = 0.14f), navSelectionColor(2f))
        assertEquals(Color.White.copy(alpha = 0.42f), navSelectionRimColor())
        assertEquals(Color.Black.copy(alpha = 0.22f), navSelectionShadowColor())
        assertEquals(Color.Black.copy(alpha = 0f), navSelectionShadowColor(0f))
    }

    @Test
    fun artworkRadiusStaysConcentricWithPillAndPadding() {
        // Regular miniplayer pill: 64dp tall with 8dp padding fits a 48dp circular thumbnail.
        assertEquals(24.dp, concentricArtworkRadius(64.dp, 8.dp, 48.dp))
        // Taller pill keeps a concentric radius capped at a full circle around the artwork.
        assertEquals(25.dp, concentricArtworkRadius(68.dp, 8.dp, 50.dp))
        // Tight compact morphed pill: 42dp tall, 4dp padding, 34dp artwork -> full circle.
        assertEquals(17.dp, concentricArtworkRadius(42.dp, 4.dp, 34.dp))
        // Padding larger than the pill radius clamps cleanly to zero.
        assertEquals(0.dp, concentricArtworkRadius(12.dp, 8.dp, 24.dp))
    }

    @Test
    fun batteryLightClipsExactlyAtBatteryFraction() {
        assertEquals(0f, batteryFillFraction(-1), 0.0001f)
        assertEquals(0f, batteryFillFraction(0), 0.0001f)
        assertEquals(0.42f, batteryFillFraction(42), 0.0001f)
        assertEquals(1f, batteryFillFraction(100), 0.0001f)
        assertEquals(1f, batteryFillFraction(150), 0.0001f)
    }

    @Test
    fun batteryLightRespectsToggleAndStatusBarVisibility() {
        assertTrue(shouldShowNavBattery(true, hideStatusBar = true, isScreenPinned = false, statusBarHiddenByInsets = false))
        assertTrue(shouldShowNavBattery(true, hideStatusBar = false, isScreenPinned = true, statusBarHiddenByInsets = false))
        assertTrue(shouldShowNavBattery(true, hideStatusBar = false, isScreenPinned = false, statusBarHiddenByInsets = true))
        assertFalse(shouldShowNavBattery(false, hideStatusBar = true, isScreenPinned = true, statusBarHiddenByInsets = true))
        assertFalse(shouldShowNavBattery(true, hideStatusBar = false, isScreenPinned = false, statusBarHiddenByInsets = false))
    }

    @Test
    fun transportButtonIsTintedTranslucentCircleFill() {
        val primary = Color(0xFF2A7FFF)
        assertEquals(primary.copy(alpha = 0.24f), transportPlayButtonColor(primary, isDark = true))
        assertEquals(primary.copy(alpha = 0.18f), transportPlayButtonColor(primary, isDark = false))
    }

    @Test
    fun transportGlyphAdaptsToTintedButtonContrast() {
        assertEquals(Color.White, resolveTransportPlayTint(Color.White, Color.Black))
        // Dark primary on a near-black button needs a legible fallback.
        assertEquals(Color.White, resolveTransportPlayTint(Color(0xFF101010), Color.Black))
        // Yellow on a white button cannot stay primary; black reads better than white.
        assertEquals(Color.Black, resolveTransportPlayTint(Color.Yellow, Color.White))
    }
}
