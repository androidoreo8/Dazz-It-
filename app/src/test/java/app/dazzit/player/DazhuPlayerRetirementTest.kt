package app.dazzit.player

import app.dazzit.player.data.PlayerUiStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dazhu Player UI is retired; saved choices must fall back safely and every other style must survive. */
class DazhuPlayerRetirementTest {

    @Test
    fun savedDazhuPreferenceMigratesToDefault() {
        assertEquals(PlayerUiStyle.DEFAULT, PlayerUiStyle.fromStoredName("DAZHU_GD"))
    }

    @Test
    fun stableIdStaysParseableButIsNeverSelectable() {
        assertTrue(PlayerUiStyle.entries.any { it.name == "DAZHU_GD" })
        assertTrue(PlayerUiStyle.DAZHU_GD.isRetired)
        assertFalse(PlayerUiStyle.selectable.contains(PlayerUiStyle.DAZHU_GD))
        assertEquals(PlayerUiStyle.DEFAULT, PlayerUiStyle.DAZHU_GD.selectableOrDefault())
    }

    @Test
    fun everyOtherStyleRemainsSelectableAndRoundTrips() {
        val expected = PlayerUiStyle.entries.filter { it != PlayerUiStyle.DAZHU_GD }
        assertEquals(expected, PlayerUiStyle.selectable)
        assertTrue(PlayerUiStyle.selectable.contains(PlayerUiStyle.DAZU_OSU))
        for (style in PlayerUiStyle.selectable) {
            assertFalse(style.isRetired)
            assertEquals(style, style.selectableOrDefault())
            assertEquals(style, PlayerUiStyle.fromStoredName(style.name))
        }
    }

    @Test
    fun legacyAndUnknownValuesKeepExistingFallbacks() {
        assertEquals(PlayerUiStyle.VINYL, PlayerUiStyle.fromStoredName("VINYL_EDGE"))
        assertEquals(PlayerUiStyle.DEFAULT, PlayerUiStyle.fromStoredName(null))
        assertEquals(PlayerUiStyle.DEFAULT, PlayerUiStyle.fromStoredName("NOT_A_STYLE"))
    }
}
