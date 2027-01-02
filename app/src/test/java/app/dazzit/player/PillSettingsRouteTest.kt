package app.dazzit.player

import app.dazzit.player.data.SettingsCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PillSettingsRouteTest {
    @Test
    fun eachActionOpensItsOwnPage() {
        assertEquals(SettingsCategory.AUDIO_DAC, pillAction("USB DAC disconnected", true)?.category)
        assertEquals(SettingsCategory.STREAMING, pillAction("Spotify sign in failed", true)?.category)
        assertEquals(PillAction.SETTINGS, pillAction("Import failed", true))
        assertNull(pillAction("Import failed", true)?.category)
        assertNull(pillAction("Added to queue", false))
    }

    @Test
    fun onlyAVisibleSettingsScreenIsReused() {
        assertFalse(settingsJumpNeedsEntry(onSettings = true, playerOpen = false))
        assertTrue(settingsJumpNeedsEntry(onSettings = true, playerOpen = true))
        assertTrue(settingsJumpNeedsEntry(onSettings = false, playerOpen = false))
    }
}
