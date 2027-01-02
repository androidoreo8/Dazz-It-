package app.dazzit.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.WoodPaletteArgb
import app.dazzit.player.ui.components.CanvasPhase
import app.dazzit.player.ui.components.hardwareVolumeFraction
import app.dazzit.player.ui.hig.DEFAULT_CARD_TRANSPARENCY
import app.dazzit.player.ui.hig.FinishColors
import app.dazzit.player.ui.hig.MIN_MENU_TINT_ALPHA
import app.dazzit.player.ui.hig.UNTONED_POPUP_MIN_ALPHA
import app.dazzit.player.ui.hig.cardToLiquidTransparency
import app.dazzit.player.ui.hig.isPopupCustomSurfaceActive
import app.dazzit.player.ui.hig.menuTintForFinish
import app.dazzit.player.ui.hig.popupBlurRadiusDp
import app.dazzit.player.ui.hig.popupCaptureShrink
import app.dazzit.player.ui.hig.popupInnerCardBorderColor
import app.dazzit.player.ui.hig.popupInnerCardColor
import app.dazzit.player.ui.hig.popupReadable
import app.dazzit.player.ui.hig.popupTint
import app.dazzit.player.ui.hig.popupTintForFinish
import app.dazzit.player.ui.hig.softenPixels
import app.dazzit.player.ui.hig.tonePixels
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
    fun popupTextStaysReadableOverAnyCoverAtEveryTransparency() {
        val levels = listOf(0xFF000000.toInt(), 0xFF808080.toInt(), 0xFFFFFFFF.toInt())
        val channel = { color: Int, shift: Int -> color and (0xFF shl shift) }
        val scenes = levels.flatMap { r ->
            levels.flatMap { g ->
                levels.map { b -> 0xFF000000.toInt() or channel(r, 16) or channel(g, 8) or channel(b, 0) }
            }
        }
        for (dark in listOf(true, false)) for (saturation in listOf(1f, 1.25f, 1.5f)) {
            val pixels = scenes.toIntArray()
            tonePixels(pixels, dark, saturation)
            for (transparency in listOf(0f, 0.2f, 0.5f, 0.8f)) for (pixel in pixels) {
                val plate = popupTint(dark, transparency).compositeOver(Color(pixel))
                val card = popupInnerCardColor(dark).compositeOver(plate)
                for (behind in listOf(plate, card)) {
                    val label = if (dark) Color.White else Color.Black
                    val second = (if (dark) Color(0x99EBEBF5) else Color(0xCC3C3C43)).compositeOver(behind)
                    assertTrue("label on $behind", contrast(label, behind) >= 4.5f)
                    assertTrue("second label on $behind", contrast(second, behind) >= 3f)
                }
            }
        }
        // Colour has to survive at the default setting, or glass looks like a grey sheet.
        assertTrue(popupTint(true, DEFAULT_CARD_TRANSPARENCY).alpha < 0.5f)
        assertTrue(popupTint(true, 0.2f).alpha > popupTint(true, 0.8f).alpha)
        assertEquals(1f, popupTint(true, 0f).alpha, 0.001f)
    }

    @Test
    fun outputStatusTextStaysReadableOnPopupGlass() {
        val statuses = listOf(Color(0xFF5EE38A), Color(0xFFF2994A))
        for (dark in listOf(true, false)) for (transparency in listOf(0f, 0.2f, 0.5f, 0.8f)) {
            val pixels = intArrayOf(0xFF000000.toInt(), 0xFF808080.toInt(), 0xFFFFFFFF.toInt())
            tonePixels(pixels, dark, 1.25f)
            for (pixel in pixels) for (status in statuses) {
                val card = popupInnerCardColor(dark).compositeOver(popupTint(dark, transparency).compositeOver(Color(pixel)))
                val text = popupReadable(status, dark, transparency)
                assertTrue("$status on $card", contrast(text, card) >= 4.4f)
                // The large score sits on a tinted chip.
                assertTrue("$status on chip", contrast(text, status.copy(alpha = 0.16f).compositeOver(card)) >= 3f)
            }
        }
    }

    @Test
    fun popupPictureKeepsItsColourAndAlpha() {
        val pixels = intArrayOf(0x80CC3311.toInt(), 0xFF000000.toInt())
        tonePixels(pixels, dark = true, saturation = 1.5f)
        assertEquals(0x80, pixels[0] ushr 24)
        val (r, g, b) = listOf(16, 8, 0).map { (pixels[0] shr it) and 0xFF }
        assertTrue(r > g && g >= b)
        assertEquals(0xFF000000.toInt(), pixels[1])
    }

    private fun contrast(a: Color, b: Color): Float {
        val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
        return (high + 0.05f) / (low + 0.05f)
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
    fun popupTintForFinishKeepsColourAndStaysOpaqueWhereItShould() {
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
            listOf(true to darkColors, false to lightColors).forEach { (dark, colors) ->
                val clear = popupTintForFinish(SurfaceFinish.LIQUID, dark, transparency, colors).alpha
                assertEquals(clear, popupTintForFinish(SurfaceFinish.ACRYLIC, dark, transparency, colors).alpha, 0.01f)
                assertEquals(clear, popupTintForFinish(SurfaceFinish.PRISM, dark, transparency, colors).alpha, 0.01f)
                assertTrue(popupTintForFinish(SurfaceFinish.FROST, dark, transparency, colors).alpha >= clear)
            }

            listOf(SurfaceFinish.WOOD, SurfaceFinish.ANODIZED, SurfaceFinish.CARBON).forEach { finish ->
                assertEquals(1f, popupTintForFinish(finish, true, transparency, darkColors).alpha, 0.001f)
                assertEquals(1f, popupTintForFinish(finish, false, transparency, lightColors).alpha, 0.001f)
            }
        }

        assertTrue(popupTintForFinish(SurfaceFinish.TRANSLUCENT, true, DEFAULT_CARD_TRANSPARENCY, darkColors).alpha < 1f)
        assertTrue(popupTintForFinish(SurfaceFinish.TRANSLUCENT, false, DEFAULT_CARD_TRANSPARENCY, lightColors).alpha < 1f)
    }

    @Test
    fun menuTintStaysReadableOverRawBrightAndDarkArtwork() {
        val wood = WoodPaletteArgb(base = 0xFF4A3122L, grain = 0xFF28170EL, sheen = 0xFF7D583EL)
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
        for (transparency in listOf(0f, 0.2f, 0.5f, 0.8f)) {
            for (finish in SurfaceFinish.entries) {
                for ((dark, colors) in listOf(true to darkColors, false to lightColors)) {
                    val untonedTint = menuTintForFinish(finish, dark, transparency, colors, hasTonedBackdrop = false)
                    assertTrue(
                        "$finish dark=$dark t=$transparency alpha=${untonedTint.alpha}",
                        untonedTint.alpha >= MIN_MENU_TINT_ALPHA,
                    )
                    if (!finish.isOpaquePhysical) {
                        val label = if (dark) Color.White else Color.Black
                        for (rawScene in listOf(Color.White, Color.Black)) {
                            val behind = untonedTint.compositeOver(rawScene)
                            assertTrue(
                                "$finish dark=$dark t=$transparency on $rawScene",
                                contrast(label, behind) >= 4.5f,
                            )
                        }
                    }
                    if (finish.usesBlur) {
                        val tonedTint = menuTintForFinish(finish, dark, transparency, colors, hasTonedBackdrop = true)
                        assertEquals(
                            popupTintForFinish(finish, dark, transparency, colors),
                            tonedTint,
                        )
                        val label = if (dark) Color.White else Color.Black
                        // tonePixels caps worst-case brightness at POPUP_MAX_LIGHT (0.36) in dark mode
                        // and mirrors it (0.64) in light mode.
                        val tonedBright = if (dark) Color(0.36f, 0.36f, 0.36f) else Color(0.64f, 0.64f, 0.64f)
                        assertTrue(
                            "toned $finish dark=$dark t=$transparency",
                            contrast(label, tonedTint.compositeOver(tonedBright)) >= 4.5f,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun popupCustomSurfaceActivePreservesNonBlurFinishesWhenGlassIsOff() {
        for (finish in SurfaceFinish.entries) {
            assertFalse("deepPerf should disable custom popup for $finish", isPopupCustomSurfaceActive(finish, true, true))
            assertFalse("deepPerf should disable custom popup for $finish", isPopupCustomSurfaceActive(finish, false, true))
            assertTrue("glassEnabled should enable custom popup for $finish", isPopupCustomSurfaceActive(finish, true, false))
            val expectedGlassOff = !finish.usesBlur
            assertEquals(
                "glassEnabled=false mismatch for $finish",
                expectedGlassOff,
                isPopupCustomSurfaceActive(finish, false, false),
            )
        }
    }

    @Test
    fun cardToLiquidTransparencyMapsInverseRangeSafely() {
        assertEquals(1.0f, cardToLiquidTransparency(0f), 0.001f)
        assertEquals(0.8f, cardToLiquidTransparency(DEFAULT_CARD_TRANSPARENCY), 0.001f)
        assertEquals(0.5f, cardToLiquidTransparency(0.5f), 0.001f)
        assertEquals(0.2f, cardToLiquidTransparency(0.8f), 0.001f)
        assertEquals(0.2f, cardToLiquidTransparency(2.0f), 0.001f)
        assertEquals(1.0f, cardToLiquidTransparency(-1.0f), 0.001f)
    }

    @Test
    fun untonedPopupFinishesHoldContrastFloorAndFinishAwareReadableMatchesBackground() {
        val maple = WoodPaletteArgb(base = 0xFFE0C090L, grain = 0xFFB08A58L, sheen = 0xFFF2DEC0L)
        val ebony = WoodPaletteArgb(base = 0xFF241D1AL, grain = 0xFF14100EL, sheen = 0xFF4A3D36L)
        for (transparency in listOf(0f, 0.2f, 0.5f, 0.8f)) {
            for (dark in listOf(true, false)) {
                for (wood in listOf(maple, ebony)) {
                    val colors = FinishColors(
                        isDark = dark,
                        surface = if (dark) Color(0xFF121216) else Color(0xFFF7F7FC),
                        onSurface = if (dark) Color.White else Color.Black,
                        surfaceContainer = if (dark) Color(0xFF1A1A20) else Color(0xFFECECF4),
                        surfaceContainerHigh = if (dark) Color(0xFF24242C) else Color(0xFFE2E2EC),
                        accent = if (dark) Color(0xFF64B5F6) else Color(0xFF1976D2),
                        tertiary = if (dark) Color(0xFFBA68C8) else Color(0xFF7B1FA2),
                        wood = wood,
                    )
                    for (finish in listOf(SurfaceFinish.TRANSLUCENT, SurfaceFinish.BRUSHED, SurfaceFinish.Y2K)) {
                        val alpha = popupTintForFinish(finish, dark, transparency, colors).alpha
                        assertTrue("$finish dark=$dark t=$transparency alpha=$alpha", alpha >= UNTONED_POPUP_MIN_ALPHA)
                    }
                    assertTrue(popupTintForFinish(SurfaceFinish.TRANSLUCENT, dark, DEFAULT_CARD_TRANSPARENCY, colors).alpha < 1f)
                    for (finish in listOf(
                        SurfaceFinish.WOOD, SurfaceFinish.CARBON, SurfaceFinish.FROST,
                        SurfaceFinish.TRANSLUCENT, SurfaceFinish.BRUSHED, SurfaceFinish.Y2K,
                    )) {
                        val status = Color(0xFF5EE38A)
                        val readable = popupReadable(status, dark, transparency, finish, colors)
                        val tint = popupTintForFinish(finish, dark, transparency, colors)
                        val wash = when {
                            finish == SurfaceFinish.CARBON && !dark -> 0.64f
                            finish != SurfaceFinish.WOOD -> 0f
                            dark -> ((Color(wood.base).luminance() - 0.08f) * 1.25f).coerceIn(0f, 0.56f)
                            else -> (0.68f - Color(wood.base).luminance()).coerceIn(0f, 0.65f)
                        }
                        val washed = if (wash > 0f) androidx.compose.ui.graphics.lerp(tint, colors.surface, wash) else tint
                        val plate = when {
                            finish.isSolid || finish.isOpaquePhysical -> washed
                            finish.usesBlur -> washed.compositeOver(
                                if (dark) Color(0.36f, 0.36f, 0.36f) else Color(0.64f, 0.64f, 0.64f),
                            )
                            else -> washed.compositeOver(if (dark) Color.White else Color.Black)
                        }
                        val behind = popupInnerCardColor(dark).compositeOver(plate)
                        assertTrue(
                            "finish=$finish dark=$dark t=$transparency contrast=${contrast(readable, behind)}",
                            contrast(readable, behind) >= 4.5f,
                        )
                    }
                }
            }
        }
    }
}
