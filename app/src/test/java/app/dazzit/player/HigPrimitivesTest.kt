package app.dazzit.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import app.dazzit.player.ui.hig.HigCheckmarkPoints
import app.dazzit.player.ui.hig.HigMaterial
import app.dazzit.player.ui.hig.HigMenuPositionProvider
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigSwitchMetrics
import app.dazzit.player.ui.hig.continuousCornerGeometry
import app.dazzit.player.ui.hig.higSwitchThumbOffsetDp
import app.dazzit.player.ui.hig.higTitleAlphas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HigPrimitivesTest {

    @Test
    fun spacingFollowsEightPointGrid() {
        val all = listOf(
            HigSpacing.half,
            HigSpacing.x1,
            HigSpacing.x2,
            HigSpacing.x3,
            HigSpacing.x4,
            HigSpacing.x5,
            HigSpacing.x6,
        )
        all.forEach { dp ->
            assertEquals("$dp should be a multiple of 4dp", 0f, dp.value % 4f, 0.001f)
        }
        all.drop(1).forEach { dp ->
            assertEquals("$dp should be a multiple of 8dp", 0f, dp.value % 8f, 0.001f)
        }
    }

    @Test
    fun switchMetricsMatchIosRatio() {
        assertEquals(51f, HigSwitchMetrics.TrackWidthDp, 0.001f)
        assertEquals(31f, HigSwitchMetrics.TrackHeightDp, 0.001f)
        assertEquals(27f, HigSwitchMetrics.ThumbDiameterDp, 0.001f)
        assertEquals(2f, higSwitchThumbOffsetDp(0f), 0.001f)
        assertEquals(22f, higSwitchThumbOffsetDp(1f), 0.001f)
    }

    @Test
    fun checkmarkPointsAreNormalized() {
        assertTrue(HigCheckmarkPoints.isNotEmpty())
        HigCheckmarkPoints.forEach { (x, y) ->
            assertTrue("x=$x out of [0,1]", x in 0f..1f)
            assertTrue("y=$y out of [0,1]", y in 0f..1f)
        }
    }

    @Test
    fun continuousCornerGeometryAndClamping() {
        val normal = continuousCornerGeometry(10f, 200f, 100f)
        assertEquals(12.8f, normal.p, 0.001f)
        assertEquals(3.54f, normal.c, 0.01f)

        val clamped = continuousCornerGeometry(40f, 50f, 50f)
        assertTrue("Expected clamped p <= 25, got ${clamped.p}", clamped.p <= 25f)
        assertEquals(25f, clamped.p, 0.001f)
    }

    @Test
    fun menuPositionProviderPlacesBelowFlipsAboveAndClampsX() {
        var flipped = false
        val provider = HigMenuPositionProvider(
            marginPx = 8,
            gapPx = 6,
            onFlipped = { flipped = it },
        )
        val window = IntSize(width = 400, height = 800)
        val popup = IntSize(width = 200, height = 150)

        val below = provider.calculatePosition(
            anchorBounds = IntRect(left = 40, top = 100, right = 140, bottom = 140),
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        assertEquals(IntOffset(40, 146), below)
        assertTrue(!flipped)

        val above = provider.calculatePosition(
            anchorBounds = IntRect(left = 40, top = 700, right = 140, bottom = 740),
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        assertEquals(IntOffset(40, 544), above)
        assertTrue(flipped)

        val clampedRight = provider.calculatePosition(
            anchorBounds = IntRect(left = 350, top = 100, right = 390, bottom = 140),
            windowSize = window,
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = popup,
        )
        assertEquals(IntOffset(192, 146), clampedRight)
    }

    @Test
    fun accountPopoverKeepsItsTrailingEdgeFixedDuringScale() {
        var pivot = -1f
        val menu = HigMenuPositionProvider(8, 6, onPivot = { pivot = it }, alignEnd = true)
        val window = IntSize(800, 400)
        val popup = IntSize(256, 240)
        for (width in listOf(42, 142)) {
            val right = IntRect(760 - width, 20, 760, 62)
            assertEquals(IntOffset(504, 68), menu.calculatePosition(right, window, LayoutDirection.Ltr, popup))
            assertEquals(1f, pivot, 0f)
            val left = IntRect(40, 20, 40 + width, 62)
            assertEquals(IntOffset(40, 68), menu.calculatePosition(left, window, LayoutDirection.Rtl, popup))
            assertEquals(0f, pivot, 0f)
        }
    }

    @Test
    fun titleAlphasCrossfadeProperly() {
        assertEquals(1f to 0f, higTitleAlphas(0f))
        assertEquals(0f to 1f, higTitleAlphas(1f))
    }

    @Test
    fun materialBlurRadiiIncreaseMonotonically() {
        val radii = listOf(
            HigMaterial.UltraThin.blurRadius.value,
            HigMaterial.Thin.blurRadius.value,
            HigMaterial.Regular.blurRadius.value,
            HigMaterial.Thick.blurRadius.value,
        )
        assertTrue("Expected UltraThin blur > 0", radii.first() > 0f)
        for (i in 0 until radii.lastIndex) {
            assertTrue("Expected ${radii[i]} < ${radii[i + 1]}", radii[i] < radii[i + 1])
        }
    }

    @Test
    fun glassTransparencyScalesAndClampsSafely() {
        assertEquals(0.49f, app.dazzit.player.ui.hig.scaleGlassAlpha(0.7f, 0.7f), 0.001f)
        assertEquals(0.14f, app.dazzit.player.ui.hig.scaleGlassAlpha(0.7f, 0.0f), 0.001f)
        assertEquals(0.7f, app.dazzit.player.ui.hig.scaleGlassAlpha(0.7f, 2.0f), 0.001f)
        assertEquals(0.08f, app.dazzit.player.ui.hig.scaleGlassAlpha(0.1f, 0.2f), 0.001f)
    }

    @Test
    fun defaultPlayerArtworkBleedDefaultsOn() {
        assertTrue(app.dazzit.player.data.DefaultPlayerConfig().showArtworkBleed)
    }
}
