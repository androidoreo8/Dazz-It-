package app.dazzit.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import app.dazzit.player.ui.hig.HigCheckmarkPoints
import app.dazzit.player.ui.hig.HigMaterial
import app.dazzit.player.ui.hig.HigMenuPositionProvider
import app.dazzit.player.ui.hig.HigSheetDetent
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigSwitchMetrics
import app.dazzit.player.ui.hig.computeHigSheetDetents
import app.dazzit.player.ui.hig.continuousCornerGeometry
import app.dazzit.player.ui.hig.higSwitchThumbOffsetDp
import app.dazzit.player.ui.hig.higTitleAlphas
import app.dazzit.player.ui.hig.resolveHigSheetTargetDetent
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

    @Test
    fun menuPositionProviderMirrorsRtlStartAndEndEdges() {
        var pivot = -1f
        val startAligned = HigMenuPositionProvider(8, 6, onPivot = { pivot = it }, alignEnd = false)
        val endAligned = HigMenuPositionProvider(8, 6, onPivot = { pivot = it }, alignEnd = true)
        val window = IntSize(480, 640)
        val popup = IntSize(220, 180)
        val anchor = IntRect(left = 300, top = 40, right = 420, bottom = 84)

        // RTL start-aligned anchors popup right edge to anchor right edge.
        assertEquals(IntOffset(200, 90), startAligned.calculatePosition(anchor, window, LayoutDirection.Rtl, popup))
        assertEquals(1f, pivot, 0f)

        // RTL end-aligned anchors popup left edge to anchor left edge, clamped within right margin if needed.
        val leftAnchor = IntRect(left = 60, top = 40, right = 140, bottom = 84)
        assertEquals(IntOffset(60, 90), endAligned.calculatePosition(leftAnchor, window, LayoutDirection.Rtl, popup))
        assertEquals(0f, pivot, 0f)

        // LTR start-aligned anchors popup left edge to anchor left edge with pivot 0f.
        assertEquals(IntOffset(60, 90), startAligned.calculatePosition(leftAnchor, window, LayoutDirection.Ltr, popup))
        assertEquals(0f, pivot, 0f)
    }

    @Test
    fun sheetDetentsOpenTallSheetsAtThirtyPercentAndFitShortContentTightly() {
        val tall = computeHigSheetDetents(
            windowHeightPx = 2400f,
            statusTopPx = 96f,
            topMarginPx = 48f,
            grabberHeightPx = 144f,
            bottomInsetPx = 72f,
            measuredContentHeightPx = 2000f,
            peekFraction = 0.30f,
            minPeekContentPx = 360f,
            distinctPeekThresholdPx = 144f,
            allowPeek = true,
        )
        assertEquals(2256f, tall.maxSafeHeightPx, 0.01f)
        assertEquals(2216f, tall.expandedPx, 0.01f)
        assertEquals(720f, tall.peekPx, 0.01f)
        assertTrue(tall.hasDistinctPeek)

        val veryTall = computeHigSheetDetents(
            windowHeightPx = 2400f,
            statusTopPx = 96f,
            topMarginPx = 48f,
            grabberHeightPx = 144f,
            bottomInsetPx = 72f,
            measuredContentHeightPx = 4000f,
            peekFraction = 0.30f,
            minPeekContentPx = 360f,
            distinctPeekThresholdPx = 144f,
            allowPeek = true,
        )
        assertEquals(2256f, veryTall.expandedPx, 0.01f)
        assertEquals(720f, veryTall.peekPx, 0.01f)
        assertTrue(veryTall.hasDistinctPeek)

        val short = computeHigSheetDetents(
            windowHeightPx = 2400f,
            statusTopPx = 96f,
            topMarginPx = 48f,
            grabberHeightPx = 144f,
            bottomInsetPx = 72f,
            measuredContentHeightPx = 300f,
            peekFraction = 0.30f,
            minPeekContentPx = 360f,
            distinctPeekThresholdPx = 144f,
            allowPeek = true,
        )
        assertEquals(516f, short.expandedPx, 0.01f)
        assertEquals(516f, short.peekPx, 0.01f)
        assertTrue(!short.hasDistinctPeek)

        val justAbovePeek = computeHigSheetDetents(
            windowHeightPx = 2400f,
            statusTopPx = 96f,
            topMarginPx = 48f,
            grabberHeightPx = 144f,
            bottomInsetPx = 72f,
            measuredContentHeightPx = 580f,
            peekFraction = 0.30f,
            minPeekContentPx = 360f,
            distinctPeekThresholdPx = 144f,
            allowPeek = true,
        )
        assertEquals(796f, justAbovePeek.expandedPx, 0.01f)
        assertEquals(720f, justAbovePeek.peekPx, 0.01f)
        assertTrue(!justAbovePeek.hasDistinctPeek)

        val noPeek = computeHigSheetDetents(
            windowHeightPx = 640f,
            statusTopPx = 24f,
            topMarginPx = 16f,
            grabberHeightPx = 48f,
            bottomInsetPx = 0f,
            measuredContentHeightPx = 550f,
            peekFraction = 0.30f,
            minPeekContentPx = 120f,
            distinctPeekThresholdPx = 48f,
            allowPeek = false,
        )
        assertTrue(!noPeek.hasDistinctPeek)
    }

    @Test
    fun sheetReleaseTargetDetentProjectsVelocityAndRespectsCancel() {
        val tall = computeHigSheetDetents(
            windowHeightPx = 2400f,
            statusTopPx = 96f,
            topMarginPx = 48f,
            grabberHeightPx = 144f,
            bottomInsetPx = 72f,
            measuredContentHeightPx = 2000f,
            peekFraction = 0.30f,
            minPeekContentPx = 360f,
            distinctPeekThresholdPx = 144f,
            allowPeek = true,
        )
        // Fast flick down from peek dismisses.
        assertEquals(HigSheetDetent.Hidden, resolveHigSheetTargetDetent(720f, 2000f, tall))
        // Fast flick up from peek expands.
        assertEquals(HigSheetDetent.Expanded, resolveHigSheetTargetDetent(720f, -2000f, tall))
        // Slow drag just above midpoint expands; just below stays peek.
        assertEquals(HigSheetDetent.Expanded, resolveHigSheetTargetDetent(1500f, 0f, tall))
        assertEquals(HigSheetDetent.Peek, resolveHigSheetTargetDetent(1400f, 0f, tall))
        // Flick back up after pulling below dismiss threshold cancels dismiss.
        assertEquals(HigSheetDetent.Peek, resolveHigSheetTargetDetent(300f, -800f, tall))
        // Short sheet without distinct peek snaps back to Expanded unless pulled below half.
        val short = computeHigSheetDetents(2400f, 96f, 48f, 144f, 72f, 300f, 0.30f, 360f, 144f, true)
        assertEquals(HigSheetDetent.Expanded, resolveHigSheetTargetDetent(400f, 0f, short))
        assertEquals(HigSheetDetent.Hidden, resolveHigSheetTargetDetent(200f, 0f, short))
    }
}
