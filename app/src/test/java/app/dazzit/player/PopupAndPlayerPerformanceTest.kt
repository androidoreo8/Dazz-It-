package app.dazzit.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.WoodPaletteArgb
import app.dazzit.player.ui.components.CanvasPhase
import app.dazzit.player.ui.components.hardwareVolumeFraction
import app.dazzit.player.ui.hig.DEFAULT_CARD_TRANSPARENCY
import app.dazzit.player.ui.hig.FinishColors
import app.dazzit.player.ui.hig.popupBlurRadiusDp
import app.dazzit.player.ui.hig.popupCaptureShrink
import app.dazzit.player.ui.hig.popupInnerCardBorderColor
import app.dazzit.player.ui.hig.popupInnerCardColor
import app.dazzit.player.ui.hig.popupTint
import app.dazzit.player.ui.hig.popupTintForFinish
import app.dazzit.player.ui.hig.softenPixels
import app.dazzit.player.ui.screens.PlayerInteraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupAndPlayerPerformanceTest {
    @Test
    fun popupBackdropBlurSpreadsDetailAndKeepsFlatColour() {
        val flat = IntArray(20 * 10) { 0xFF336699.toInt() }
        softenPixels(flat, 20, 10, 4)
        assertTrue(flat.all { it == 0xFF336699.toInt() })

        val dot = IntArray(21 * 21) { 0xFF000000.toInt() }.also { it[10 * 21 + 10] = 0xFFFFFFFF.toInt() }
        softenPixels(dot, 21, 21, 1)
        val center = dot[10 * 21 + 10] and 0xFF
        assertTrue(center in 1..60)
        assertTrue((dot[10 * 21 + 12] and 0xFF) in 1..center)
        assertEquals(dot[10 * 21 + 8], dot[10 * 21 + 12])
        assertEquals(0xFF000000.toInt(), dot[0])
    }

    @Test
    fun popupTintStaysReadableAtEveryTransparency() {
        listOf(0f, 0.2f, 0.5f, 0.8f).forEach { transparency ->
            assertTrue(popupTint(dark = true, transparency).alpha >= 0.45f)
            assertTrue(popupTint(dark = false, transparency).alpha >= 0.5f)
        }
        assertTrue(popupTint(true, 0.2f).alpha > popupTint(true, 0.8f).alpha)
        assertTrue(popupTint(true, 0f).alpha > 0.99f)
    }

    @Test
    fun canvasRemainsTransparentUntilFirstPreparedFrame() {
        assertEquals(CanvasPhase.PREPARING, CanvasPhase.PREPARING.onFrame())
        assertEquals(0f, CanvasPhase.PREPARING.targetAlpha(1f), 0f)
        assertEquals(0f, CanvasPhase.PREPARED.targetAlpha(1f), 0f)
        val visible = CanvasPhase.PREPARED.onFrame()
        assertEquals(0.75f, visible.targetAlpha(0.75f), 0f)
        assertEquals(visible, visible.onFrame())
        assertEquals(1f, visible.targetAlpha(1.5f), 0f)
        assertEquals(0f, visible.targetAlpha(-1f), 0f)
    }

    @Test
    fun lyricDragDoesNotRestartFadeTimersOnEveryMove() {
        val interaction = PlayerInteraction()
        interaction.update(true)
        repeat(240) { interaction.update(true) }
        assertTrue(interaction.touching)
        assertEquals(1, interaction.revision)
        interaction.update(false)
        interaction.update(false)
        assertFalse(interaction.touching)
        assertEquals(2, interaction.revision)
        interaction.update(false, scroll = true)
        assertEquals(3, interaction.revision)
    }

    @Test
    fun pipelinePulseFollowsTheDacsOwnVolumeRange() {
        val range = app.dazzit.player.core.Uac2VolumeRange(-15360, 0, 256, -60f, 0f, 1f)
        assertEquals(1f, hardwareVolumeFraction(0f, range, 0.3f), 0.001f)
        assertEquals(0.5f, hardwareVolumeFraction(-30f, range, 0.3f), 0.001f)
        assertEquals(0f, hardwareVolumeFraction(-90f, range, 0.3f), 0.001f)
        assertEquals(0.3f, hardwareVolumeFraction(-30f, null, 0.3f), 0.001f)
    }

    @Test
    fun popupInnerCardColorsScaleWithSelectionAndTheme() {
        val darkFill = popupInnerCardColor(isDark = true, selected = false)
        val darkFillSelected = popupInnerCardColor(isDark = true, selected = true)
        val lightFill = popupInnerCardColor(isDark = false, selected = false)
        val lightFillSelected = popupInnerCardColor(isDark = false, selected = true)

        assertTrue(darkFillSelected.alpha > darkFill.alpha)
        assertTrue(lightFillSelected.alpha > lightFill.alpha)
        listOf(darkFill, darkFillSelected, lightFill, lightFillSelected).forEach {
            assertTrue(it.alpha in 0.01f..0.5f)
        }
        assertEquals(1f, darkFill.red, 0.001f)
        assertEquals(0f, lightFill.red, 0.001f)

        val darkBorder = popupInnerCardBorderColor(isDark = true, selected = false)
        val darkBorderSelected = popupInnerCardBorderColor(isDark = true, selected = true)
        val lightBorder = popupInnerCardBorderColor(isDark = false, selected = false)
        val lightBorderSelected = popupInnerCardBorderColor(isDark = false, selected = true)

        assertTrue(darkBorderSelected.alpha > darkBorder.alpha)
        assertTrue(lightBorderSelected.alpha > lightBorder.alpha)
        assertTrue(darkBorder.alpha > darkFill.alpha)
        assertTrue(lightBorder.alpha > lightFill.alpha)
        listOf(darkBorder, darkBorderSelected, lightBorder, lightBorderSelected).forEach {
            assertTrue(it.alpha in 0.01f..0.5f)
        }
    }

    @Test
    fun popupCaptureShrinkMatchesChipClass() {
        assertEquals(8, popupCaptureShrink(weakChip = true))
        assertEquals(4, popupCaptureShrink(weakChip = false))
    }

    @Test
    fun popupBlurRadiusDpSeparatesBlurredAndUnblurredFinishes() {
        val blurred = listOf(
            SurfaceFinish.LIQUID,
            SurfaceFinish.ACRYLIC,
            SurfaceFinish.FROST,
            SurfaceFinish.PRISM,
        )
        val radii = blurred.map(::popupBlurRadiusDp)
        radii.forEach { assertTrue(it > 0.dp) }
        assertEquals(blurred.size, radii.toSet().size)

        listOf(SurfaceFinish.TRANSLUCENT, SurfaceFinish.WOOD, SurfaceFinish.MATTE).forEach { finish ->
            assertEquals(0.dp, popupBlurRadiusDp(finish))
        }
    }

    @Test
    fun popupTintForFinishEnforcesReadableAlphaBounds() {
        val wood = WoodPaletteArgb(
            base = 0xFF4A3122L,
            grain = 0xFF28170EL,
            sheen = 0xFF7D583EL,
        )
        val darkColors = FinishColors(
            isDark = true,
            surface = Color(0xFF121216),
            onSurface = Color.White,
            surfaceContainer = Color(0xFF1A1A20),
            surfaceContainerHigh = Color(0xFF24242C),
            accent = Color(0xFF64B5F6),
            tertiary = Color(0xFFBA68C8),
            wood = wood,
        )
        val lightColors = FinishColors(
            isDark = false,
            surface = Color(0xFFF7F7FC),
            onSurface = Color.Black,
            surfaceContainer = Color(0xFFECECF4),
            surfaceContainerHigh = Color(0xFFE2E2EC),
            accent = Color(0xFF1976D2),
            tertiary = Color(0xFF7B1FA2),
            wood = wood,
        )
        val levels = listOf(0f, 0.2f, 0.5f, 0.8f)

        levels.forEach { transparency ->
            assertTrue(popupTintForFinish(SurfaceFinish.LIQUID, true, transparency, darkColors, agslLensActive = true).alpha >= 0.34f)
            assertTrue(popupTintForFinish(SurfaceFinish.LIQUID, false, transparency, lightColors, agslLensActive = true).alpha >= 0.40f)
            assertTrue(popupTintForFinish(SurfaceFinish.LIQUID, true, transparency, darkColors, agslLensActive = false).alpha >= 0.45f)
            assertTrue(popupTintForFinish(SurfaceFinish.LIQUID, false, transparency, lightColors, agslLensActive = false).alpha >= 0.50f)

            listOf(SurfaceFinish.ACRYLIC, SurfaceFinish.FROST, SurfaceFinish.PRISM).forEach { finish ->
                assertTrue(popupTintForFinish(finish, true, transparency, darkColors, agslLensActive = false).alpha >= 0.42f)
                assertTrue(popupTintForFinish(finish, false, transparency, lightColors, agslLensActive = false).alpha >= 0.48f)
            }

            listOf(SurfaceFinish.WOOD, SurfaceFinish.ANODIZED, SurfaceFinish.CARBON).forEach { finish ->
                assertEquals(1f, popupTintForFinish(finish, true, transparency, darkColors, agslLensActive = false).alpha, 0.001f)
                assertEquals(1f, popupTintForFinish(finish, false, transparency, lightColors, agslLensActive = false).alpha, 0.001f)
            }
        }

        assertTrue(popupTintForFinish(SurfaceFinish.TRANSLUCENT, true, DEFAULT_CARD_TRANSPARENCY, darkColors, agslLensActive = false).alpha < 1f)
        assertTrue(popupTintForFinish(SurfaceFinish.TRANSLUCENT, false, DEFAULT_CARD_TRANSPARENCY, lightColors, agslLensActive = false).alpha < 1f)
    }
}
