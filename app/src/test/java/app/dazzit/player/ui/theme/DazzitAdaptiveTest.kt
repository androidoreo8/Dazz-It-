package app.dazzit.player.ui.theme

import androidx.compose.ui.unit.dp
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
