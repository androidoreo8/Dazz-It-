package app.dazzit.player.ui.theme

import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.shouldFadeXmbSilkBehindDock
import app.dazzit.player.ui.components.stitchDockThumbBandHeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DazzitAdaptiveTest {
    @Test fun edgeToEdgeSurfansUsesTheSpaceBetweenBars() {
        val bars = ((27 + 18) / 1.25f).dp
        val screen = DazzitAdaptiveMetrics(384.dp, 512.dp, classifyScreenSize(384.dp, 512.dp), bars)
        assertEquals(476.dp, screen.usableHeight)
        assertTrue(screen.isShortWindow)
        assertFalse(screen.isTinyScreen)
        assertFalse(shouldShowSettingsMiniplayer(screen.usableHeight))
        assertEquals(44.dp, screen.miniplayerMinHeight)
        assertEquals(44.dp, screen.navBarMinHeight)
        assertFalse(screen.copy(verticalBars = 0.dp).isShortWindow)
        assertFalse(screen.copy(widthDp = 1280.dp, heightDp = 800.dp).isShortWindow)
    }

    @Test
    fun shortPortraitAndLandscapeTriggerCompactChrome() {
        val portraitDap = DazzitAdaptiveMetrics(320.dp, 427.dp, classifyScreenSize(320.dp, 427.dp))
        assertTrue(portraitDap.isShortWindow)
        assertTrue(portraitDap.isCompactVertical)
        assertFalse(portraitDap.useNavigationRail)
        assertFalse(shouldShowSettingsMiniplayer(portraitDap.heightDp))
        assertEquals(44.dp, portraitDap.navBarMinHeight)
        assertEquals(44.dp, portraitDap.miniplayerMinHeight)
        assertEquals(4.dp, portraitDap.footerSpacing)
        assertEquals(4.dp, portraitDap.footerBottomPadding)
        assertEquals(44.dp, stitchDockThumbBandHeight(portraitDap.isCompactVertical, portraitDap.isShortWindow))

        val landscapeDap = DazzitAdaptiveMetrics(427.dp, 320.dp, classifyScreenSize(427.dp, 320.dp))
        assertTrue(landscapeDap.isShortWindow)
        assertTrue(landscapeDap.isCompactVertical)
        assertTrue(landscapeDap.isLandscape)
        assertTrue(landscapeDap.useNavigationRail)
        assertFalse(shouldShowSettingsMiniplayer(landscapeDap.heightDp))
        assertEquals(44.dp, landscapeDap.navBarMinHeight)
        assertEquals(44.dp, landscapeDap.miniplayerMinHeight)
    }

    @Test
    fun shortWindowWithPhoneWidthStillCollapses() {
        val shortWide = DazzitAdaptiveMetrics(360.dp, 479.dp, classifyScreenSize(360.dp, 479.dp))
        assertTrue(shortWide.isShortWindow)
        assertTrue(shortWide.isCompactVertical)
        assertFalse(shouldShowSettingsMiniplayer(shortWide.heightDp))
        assertEquals(44.dp, shortWide.navBarMinHeight)

        val boundary = DazzitAdaptiveMetrics(360.dp, 480.dp, classifyScreenSize(360.dp, 480.dp))
        assertFalse(boundary.isShortWindow)
        assertFalse(boundary.isCompactVertical)
        assertTrue(shouldShowSettingsMiniplayer(boundary.heightDp))
    }

    @Test
    fun normalPhonesFoldablesAndTabletsRemainUnchanged() {
        listOf(390.dp to 844.dp, 600.dp to 960.dp, 1024.dp to 768.dp).forEach { (w, h) ->
            val metrics = DazzitAdaptiveMetrics(w, h, classifyScreenSize(w, h))
            assertFalse("($w x $h) should not be short", metrics.isShortWindow)
            assertFalse("($w x $h) should not be compact vertical", metrics.isCompactVertical)
            assertTrue("($w x $h) should show Settings miniplayer", shouldShowSettingsMiniplayer(h))
            assertEquals(52.dp, metrics.navBarMinHeight)
            assertEquals(64.dp, metrics.miniplayerMinHeight)
            assertEquals(12.dp, metrics.footerSpacing)
            assertEquals(16.dp, metrics.footerBottomPadding)
            assertEquals(56.dp, stitchDockThumbBandHeight(metrics.isCompactVertical, metrics.isShortWindow))
        }
    }

    @Test
    fun uiSizeDefaultsAndScalingLimitsKeepTouchTargetsSafe() {
        // Small portrait DAP windows default to Large; phones, tablets, TV and landscape stay Normal.
        assertEquals(UiSizeMode.LARGE, defaultUiSizeMode(320, 427))
        assertEquals(UiSizeMode.LARGE, defaultUiSizeMode(384, 512))
        assertEquals(UiSizeMode.LARGE, defaultUiSizeMode(480, 640))
        assertEquals(UiSizeMode.NORMAL, defaultUiSizeMode(390, 844))
        assertEquals(UiSizeMode.NORMAL, defaultUiSizeMode(360, 800))
        assertEquals(UiSizeMode.NORMAL, defaultUiSizeMode(600, 960))
        assertEquals(UiSizeMode.NORMAL, defaultUiSizeMode(960, 540))
        assertEquals(UiSizeMode.NORMAL, defaultUiSizeMode(1280, 800))
        assertEquals(UiSizeMode.LARGER, resolveUiSizeMode(UiSizeMode.LARGER, 390, 844))
        assertEquals(UiSizeMode.NORMAL, resolveUiSizeMode(UiSizeMode.NORMAL, 384, 512))

        // Scaling respects system fontScale without doubling it and never shrinks below 1x.
        val base = androidx.compose.ui.unit.Density(density = 1.25f, fontScale = 1.3f)
        val large = scaledDensity(base, UiSizeMode.LARGE.scale)
        assertEquals(1.25f * 1.20f, large.density, 0.001f)
        assertEquals(1.3f, large.fontScale, 0.001f)
        assertEquals(base, scaledDensity(base, 1f))

        // Narrow screens cap scale so transport controls fit while staying >= 1x and >= 44dp targets.
        assertEquals(1f, effectiveUiScale(UiSizeMode.NORMAL, 240f), 0.001f)
        assertEquals(1.20f, effectiveUiScale(UiSizeMode.LARGE, 320f), 0.001f)
        assertTrue(effectiveUiScale(UiSizeMode.LARGER, 320f) < UiSizeMode.LARGER.scale)
        assertTrue(320f / effectiveUiScale(UiSizeMode.LARGER, 320f) >= MIN_UI_LOGICAL_WIDTH_DP - 0.1f)
        assertEquals(1f, effectiveUiScale(UiSizeMode.LARGER, 200f), 0.001f)

        val scaled = DazzitAdaptiveMetrics(384.dp, 512.dp, classifyScreenSize(384.dp, 512.dp)).scaledBy(1.20f)
        assertEquals(DazzitScreenClass.MICRO_COMPACT, scaled.screenClass)
        assertTrue(scaled.isShortWindow)
        assertTrue(scaled.navBarMinHeight >= 44.dp)
        assertTrue(scaled.transportButtonSize >= 44.dp)
    }

    @Test
    fun compactPortraitSilkFadesAboveThePlayerDock() {
        val surfansBase = DazzitAdaptiveMetrics(384.dp, 512.dp, classifyScreenSize(384.dp, 512.dp))
        assertTrue(shouldFadeXmbSilkBehindDock(surfansBase))
        assertTrue(shouldFadeXmbSilkBehindDock(surfansBase.scaledBy(UiSizeMode.LARGE.scale)))
        assertTrue(shouldFadeXmbSilkBehindDock(surfansBase.scaledBy(UiSizeMode.LARGER.scale)))
        listOf(360.dp to 640.dp, 390.dp to 844.dp, 427.dp to 320.dp, 600.dp to 960.dp, 1024.dp to 768.dp).forEach { (w, h) ->
            val metrics = DazzitAdaptiveMetrics(w, h, classifyScreenSize(w, h))
            assertFalse("($w x $h) should keep the full silk wave", shouldFadeXmbSilkBehindDock(metrics))
        }
    }

    @Test
    fun minimumTouchTargetsNeverDropBelow44Dp() {
        for (w in listOf(280, 320, 360, 427, 600, 840)) {
            for (h in listOf(300, 320, 427, 479, 480, 640, 960)) {
                val metrics = DazzitAdaptiveMetrics(w.dp, h.dp, classifyScreenSize(w.dp, h.dp))
                assertTrue(metrics.navBarMinHeight >= 44.dp)
                assertTrue(metrics.miniplayerMinHeight >= 44.dp)
                assertTrue(stitchDockThumbBandHeight(metrics.isCompactVertical, metrics.isShortWindow) >= 44.dp)
            }
        }
    }
}
