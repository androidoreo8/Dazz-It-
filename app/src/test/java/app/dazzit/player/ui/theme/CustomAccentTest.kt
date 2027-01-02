package app.dazzit.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomAccentTest {
    private fun contrast(a: Color, b: Color): Float =
        (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test
    fun anyAccentStaysReadable() {
        val hard = listOf(0xFF000000L, 0xFFFFFFFFL, 0xFF0000FFL, 0xFF200000L, 0xFF777777L, 0xFFFFFF00L)
        for (dark in listOf(true, false)) for (argb in hard) {
            val scheme = appColorScheme(dark, XmbColorTheme.DEFAULT, argb)
            assertTrue(contrast(scheme.primary, scheme.onPrimary) >= 4.5f)
            assertTrue(contrast(scheme.primary, scheme.surfaceContainerHigh) >= 4.5f)
        }
    }

    @Test
    fun noCustomAccentLeavesThePreset() {
        assertEquals(
            appColorScheme(true, XmbColorTheme.RED).primary,
            appColorScheme(true, XmbColorTheme.RED, 0L).primary,
        )
    }

    @Test
    fun hexRoundTrips() {
        assertEquals(0xFF00AAFFL, parseHexColor("#00aaff"))
        assertEquals("00AAFF", formatHexColor(0xFF00AAFFL))
        assertNull(parseHexColor("00AAF"))
        assertNull(parseHexColor("00AAFG"))
        assertNull(parseHexColor("+0AAFF"))
    }
}
