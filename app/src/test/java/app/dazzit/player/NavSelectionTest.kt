package app.dazzit.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.batteryFillFraction
import app.dazzit.player.ui.components.concentricArtworkRadius
import app.dazzit.player.ui.components.NavTrack
import app.dazzit.player.ui.components.navPillBounds
import app.dazzit.player.ui.components.primaryNavTrack
import app.dazzit.player.ui.components.centeredNavPillTrack
import app.dazzit.player.ui.components.primaryNavPillHeight
import app.dazzit.player.ui.components.subpageAlignsWithPrimary
import app.dazzit.player.ui.components.AppUiShell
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
    // Daxx on a 360 px wide bar: 90 px tabs with a 74 px pill in each.
    private val tabs = NavTrack(stride = 90f, width = 74f, height = 42f, inset = 8f)

    private fun pill(at: Float, velocity: Float = 0f, direction: LayoutDirection = LayoutDirection.Ltr) =
        navPillBounds(tabs, Size(360f, 50f), at, velocity, vertical = false, direction)

    @Test
    fun libraryAndPrimaryPillsShareInsetsAcrossTheScrollingStrip() {
        for (scale in listOf(1f, 2.625f)) with(Density(scale)) {
            for (height in listOf(44.dp, 48.dp, 52.dp)) {
                val stride = 120.dp.roundToPx().toFloat()
                val track = primaryNavTrack(stride, height)
                val depth = height.roundToPx().toFloat()
                for (direction in LayoutDirection.entries) {
                    for (slot in 0..2) {
                        val lower = navPillBounds(track, Size(stride * 3, depth), slot.toFloat(), 0f, false, direction)
                        val upper = navPillBounds(track, Size(stride * 7, depth), slot + 2f, 0f, false, direction)
                        assertEquals(lower.left, upper.left - 2 * stride, 0.01f)
                        assertEquals(lower.right, upper.right - 2 * stride, 0.01f)
                        assertEquals(upper.height, lower.height, 0.01f)
                        assertEquals((height - 10.dp).toPx(), upper.height, 0.01f)
                        assertEquals(stride - 16.dp.toPx(), upper.width, 0.01f)
                        assertTrue(lower.left >= 8.dp.toPx() && lower.right <= stride * 3 - 8.dp.toPx())
                    }
                }
            }
        }
    }

    @Test
    fun sharedPillHeightIsBarMinusFiveDpInsetsClamped() {
        // Phone, tiny DAP and short-window bars all keep the same 5 dp top/bottom pill inset.
        assertEquals(42.dp, primaryNavPillHeight(52.dp))
        assertEquals(38.dp, primaryNavPillHeight(48.dp))
        assertEquals(34.dp, primaryNavPillHeight(44.dp))
        assertEquals(32.dp, primaryNavPillHeight(38.dp))
        assertEquals(42.dp, primaryNavPillHeight(64.dp))
    }

    @Test
    fun centeredPillStaysCentredOnItsItemAtEverySlot() {
        // Obby-style track: items narrower than the stride (spacing or an inserted Search slot).
        for (scale in listOf(1f, 2.625f)) with(Density(scale)) {
            val item = 56.dp
            val stride = 66.dp
            val track = centeredNavPillTrack(stride, item, 52.dp)
            assertEquals((item - 16.dp).toPx(), track.width, 0.01f)
            assertEquals(8.dp.toPx(), track.inset, 0.01f)
            assertEquals(42.dp.toPx(), track.height, 0.01f)
            for (slot in 0..3) {
                val pill = navPillBounds(track, Size(stride.toPx() * 4, 44.dp.toPx()), slot.toFloat(), 0f, false, LayoutDirection.Ltr)
                val itemCentre = (slot * stride + item / 2).toPx()
                assertEquals(itemCentre.toFloat(), pill.center.x, 0.01f)
            }
        }
    }

    @Test
    fun subpageAlignsWithPrimaryInDaxxAndObbyOnlyWhenHorizontal() {
        for (shell in listOf(AppUiShell.XROSS_MEDIA_BAR, AppUiShell.OBBY)) {
            assertTrue(subpageAlignsWithPrimary(true, vertical = false, shell))
            assertFalse(subpageAlignsWithPrimary(true, vertical = true, shell))
            assertFalse(subpageAlignsWithPrimary(false, vertical = false, shell))
        }
        // The Pixel keys and the landscape rail keep their own pill treatment.
        assertFalse(subpageAlignsWithPrimary(true, vertical = false, AppUiShell.PIXEL))
    }

    @Test
    fun restingPillSitsInsideItsTab() {
        assertEquals(Rect(188f, 4f, 262f, 46f), pill(2f))
        assertEquals(Rect(98f, 4f, 172f, 46f), pill(2f, direction = LayoutDirection.Rtl))
    }

    @Test
    fun movingPillGetsLongerAndThinnerAroundTheSameCentre() {
        val moving = pill(1f, velocity = 6f)
        assertEquals(pill(1f).center.x, moving.center.x, 0.01f)
        assertTrue(moving.width > 74f && moving.height < 42f)
        assertEquals(moving, pill(1f, velocity = -6f))
        // Even a very fast change of tab only stretches it so far.
        assertEquals(74f * 1.26f, pill(1f, velocity = 500f).width, 0.01f)
    }

    @Test
    fun overshootSquashesAgainstTheEndOfTheBar() {
        val packed = NavTrack(stride = 66f, width = 56f, height = 40f)
        val end = navPillBounds(packed, Size(254f, 44f), 3.08f, 0f, vertical = false, LayoutDirection.Ltr)
        assertEquals(254f, end.right, 0.01f)
        assertTrue(end.width < 56f && end.height > 40f)
        val far = navPillBounds(packed, Size(254f, 44f), -2f, 0f, vertical = false, LayoutDirection.Ltr)
        assertEquals(0f, far.left, 0.01f)
        assertEquals(56f * 0.86f, far.width, 0.01f)
    }

    @Test
    fun railPillMovesDownAndFillsTheRail() {
        val rail = NavTrack(stride = 52f, width = 48f, height = 48f)
        assertEquals(
            Rect(0f, 52f, 48f, 100f),
            navPillBounds(rail, Size(48f, 152f), 1f, 0f, vertical = true, LayoutDirection.Rtl),
        )
        // Nothing is drawn before the tabs have been measured.
        assertTrue(navPillBounds(NavTrack(4f, 48f, 0f), Size(48f, 152f), 0f, 0f, vertical = true, LayoutDirection.Ltr).isEmpty)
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

    @Test
    fun navPillSlotMappingHandlesInsertedSearchButton() {
        val withSearch = listOf(0, 1, 3)
        assertEquals(0f, app.dazzit.player.ui.components.mapNavPillSlot(0f, withSearch), 0.001f)
        assertEquals(1f, app.dazzit.player.ui.components.mapNavPillSlot(1f, withSearch), 0.001f)
        assertEquals(2f, app.dazzit.player.ui.components.mapNavPillSlot(1.5f, withSearch), 0.001f)
        assertEquals(3f, app.dazzit.player.ui.components.mapNavPillSlot(2f, withSearch), 0.001f)
        assertEquals(3.1f, app.dazzit.player.ui.components.mapNavPillSlot(2.1f, withSearch), 0.001f)
        assertEquals(-0.1f, app.dazzit.player.ui.components.mapNavPillSlot(-0.1f, withSearch), 0.001f)
        val plain = listOf(0, 1, 2)
        assertEquals(2f, app.dazzit.player.ui.components.mapNavPillSlot(2f, plain), 0.001f)
        assertEquals(1.25f, app.dazzit.player.ui.components.mapNavPillSlot(1.25f, plain), 0.001f)
    }
}
