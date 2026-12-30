package app.dazzit.player.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsFooterTest {
    @Test fun landscapeDismissalNeverDropsBelowTheMeasuredMiniplayer() {
        val heights = listOf(320, 160, 128, 80, 24, 0).map { ime ->
            settingsFooterHeightPx(resting = 88, ime = ime, bars = 24, margin = 16)
        }
        assertEquals(listOf(280, 120, 88, 88, 88, 88), heights)
    }

    @Test fun emptyLandscapeAndPortraitDocksConsumeInsetsOnlyOnce() {
        assertEquals(0, settingsFooterHeightPx(0, 0, 24, 16))
        assertEquals(280, settingsFooterHeightPx(0, 320, 24, 16))
        assertEquals(296, settingsFooterHeightPx(144, 320, 24, 0))
        assertEquals(144, settingsFooterHeightPx(144, 24, 24, 0))
    }
}
