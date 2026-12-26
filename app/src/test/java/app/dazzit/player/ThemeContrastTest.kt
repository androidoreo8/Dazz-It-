package app.dazzit.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.ui.theme.XmbBackdropResolver
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.XmbGradientVariant
import app.dazzit.player.ui.theme.appColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeContrastTest {
    @Test
    fun everyPaletteSupportsBothSurfaceModes() {
        for (dark in listOf(false, true)) {
            for (theme in XmbColorTheme.entries) {
                val colors = appColorScheme(dark, theme)
                fun checkContrast(foreground: Color, background: Color) {
                    val fg = foreground.luminance()
                    val bg = background.luminance()
                    val ratio = (maxOf(fg, bg) + 0.05f) / (minOf(fg, bg) + 0.05f)
                    assertTrue("$theme dark=$dark $foreground over $background ($ratio)", ratio >= 4.5f)
                }
                checkContrast(colors.primary, colors.surfaceContainerHigh)
                checkContrast(colors.onPrimary, colors.primary)
                checkContrast(colors.onPrimaryContainer, colors.primaryContainer)
                checkContrast(colors.onSecondary, colors.secondary)
                for (variant in XmbGradientVariant.entries) {
                    val backdrop = XmbBackdropResolver.resolve(theme, variant, dark, 3, 13)
                    checkContrast(colors.onSurface, backdrop.cornerTopLeft)
                    checkContrast(colors.onSurface, backdrop.midSweep)
                    checkContrast(colors.onSurface, backdrop.cornerBottomRight)
                }
            }
        }
    }

    @Test
    fun explicitColorsSurviveCalendarChanges() {
        val theme = XmbColorTheme.PINK
        val variant = XmbGradientVariant.PS3_ORIGINAL_DYNAMIC
        assertEquals(
            XmbBackdropResolver.resolve(theme, variant, true, 0, 12),
            XmbBackdropResolver.resolve(theme, variant, true, 11, 12),
        )
    }
}
