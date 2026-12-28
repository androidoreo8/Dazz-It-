package app.dazzit.player

import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.WoodFinishConfig
import app.dazzit.player.data.WoodGrain
import app.dazzit.player.data.WoodSpecies
import app.dazzit.player.data.WoodTint
import app.dazzit.player.data.blendOpaqueArgb
import app.dazzit.player.data.resolveWoodPalette
import app.dazzit.player.ui.hig.LIQUID_MAX_STRETCH
import app.dazzit.player.ui.hig.LIQUID_MIN_COMPRESS
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.DEFAULT_CARD_TRANSPARENCY
import app.dazzit.player.ui.hig.adaptiveLiquidTintAlpha
import app.dazzit.player.ui.hig.cardOpacity
import app.dazzit.player.ui.hig.blurRadiusForFinish
import app.dazzit.player.ui.hig.carbonWeavePixel
import app.dazzit.player.ui.hig.liquidDeformation
import app.dazzit.player.ui.hig.noiseFactorForFinish
import app.dazzit.player.ui.hig.resolveMaterialTintAlpha
import app.dazzit.player.ui.hig.velocityToLightTilt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceMaterialTest {
    @Test
    fun dropletWaitsForImpactAndRevealsContinuously() {
        val samples = (0..100).map { app.dazzit.player.ui.components.dropletSpread(it / 100f) }
        assertTrue(samples.take(61).all { it == 0f })
        assertTrue(samples.zipWithNext().all { (a, b) -> a <= b })
        assertTrue(samples[80] in 0.4f..0.6f)
        assertEquals(1f, samples.last(), 0f)
    }

    @Test
    fun glassFinishesKeepDifferentLevelsOfClarity() {
        val finishes = listOf(SurfaceFinish.LIQUID, SurfaceFinish.PRISM, SurfaceFinish.ACRYLIC, SurfaceFinish.FROST)
        val opacity = finishes.map { resolveMaterialTintAlpha(it, 0.56f, 0.7f, true, false) }
        assertTrue(opacity.zipWithNext().all { (a, b) -> a < b })
        val blur = finishes.map { blurRadiusForFinish(it, LiquidGlassStyle.NavPill, false).value }
        assertTrue(blur.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun surfaceFinishRoundTripsAndIncludesNewMaterials() {
        assertEquals(SurfaceFinish.LIQUID, SurfaceFinish.fromName(null))
        assertEquals(SurfaceFinish.LIQUID, SurfaceFinish.fromName("NO_SUCH_FINISH"))
        SurfaceFinish.entries.forEach { assertEquals(it, SurfaceFinish.fromName(it.name)) }
        assertTrue(SurfaceFinish.TRANSLUCENT in SurfaceFinish.entries)
        assertTrue(SurfaceFinish.WOOD in SurfaceFinish.entries)
        assertTrue(SurfaceFinish.ANODIZED in SurfaceFinish.entries)
        assertTrue(SurfaceFinish.CARBON in SurfaceFinish.entries)
    }

    @Test
    fun translucentHasNoBlurOrGlossAndTracksSliderWithoutHighFloor() {
        val t = SurfaceFinish.TRANSLUCENT
        assertFalse(t.usesBlur)
        assertFalse(t.isGlossy)
        assertFalse(t.isSolid)
        assertTrue(t.usesTransparencySlider)
        assertEquals(0f, blurRadiusForFinish(t, LiquidGlassStyle.NavPill, isOverlay = false).value, 0.001f)
        assertEquals(0f, noiseFactorForFinish(t), 0.001f)

        val low = resolveMaterialTintAlpha(t, 0.6f, 0.2f, hasBackdrop = false, isSolidFallback = false)
        val mid = resolveMaterialTintAlpha(t, 0.6f, 0.7f, hasBackdrop = false, isSolidFallback = false)
        val high = resolveMaterialTintAlpha(t, 0.6f, 1.0f, hasBackdrop = false, isSolidFallback = false)
        assertTrue("Expected low translucent alpha < 0.25, got $low", low < 0.25f)
        assertTrue("Expected monotonic alpha: $low < $mid < $high", low < mid && mid < high)
    }

    @Test
    fun cardTransparencyRunsFromSolidToClearAndDefaultsToReadable() {
        assertEquals(1f, cardOpacity(0.6f, 0f), 0.001f)
        assertEquals(0.6f, cardOpacity(0.6f, 0.5f), 0.001f)
        assertTrue(cardOpacity(0.6f, 0.8f) < 0.6f)
        // Even the clearest glass face hides most of the text behind it by default.
        assertTrue(cardOpacity(0.15f, DEFAULT_CARD_TRANSPARENCY) >= 0.65f)
        assertTrue(cardOpacity(0f, 5f) >= 0.12f)
    }

    @Test
    fun liquidGlassUsesRealBackdropAndCapsOverlayBlur() {
        val navBlur = blurRadiusForFinish(SurfaceFinish.LIQUID, LiquidGlassStyle.NavPill, isOverlay = false)
        val overlayBlur = blurRadiusForFinish(SurfaceFinish.FROST, LiquidGlassStyle.Overlay, isOverlay = true)
        assertEquals(8f, navBlur.value, 0f)
        assertEquals(10f, blurRadiusForFinish(SurfaceFinish.LIQUID, LiquidGlassStyle.MiniPlayer, false).value, 0f)
        assertEquals(12f, blurRadiusForFinish(SurfaceFinish.LIQUID, LiquidGlassStyle.Overlay, true).value, 0f)
        assertTrue(overlayBlur.value <= 18f)

        val withBackdrop = resolveMaterialTintAlpha(
            SurfaceFinish.LIQUID,
            baseTintAlpha = 0.56f,
            transparency = 0.7f,
            hasBackdrop = true,
            isSolidFallback = false,
        )
        val withoutBackdrop = resolveMaterialTintAlpha(
            SurfaceFinish.LIQUID,
            baseTintAlpha = 0.56f,
            transparency = 0.7f,
            hasBackdrop = false,
            isSolidFallback = false,
        )
        assertEquals(0.06f, withBackdrop, 0.0001f)
        val lightTheme = resolveMaterialTintAlpha(SurfaceFinish.LIQUID, 0.84f, 0.7f, true, false)
        assertEquals(withBackdrop, lightTheme, 0f)
        assertTrue(resolveMaterialTintAlpha(SurfaceFinish.LIQUID, 0.56f, 0.2f, true, false) < withBackdrop)
        assertTrue(resolveMaterialTintAlpha(SurfaceFinish.LIQUID, 0.56f, 1f, true, false) > withBackdrop)
        assertTrue("Live backdrop should be clearer than fallback", withBackdrop < withoutBackdrop)
    }

    @Test
    fun opaqueMaterialsAndSolidFallbackStayFullyOpaque() {
        val opaques = listOf(
            SurfaceFinish.TONAL,
            SurfaceFinish.MATTE,
            SurfaceFinish.WOOD,
            SurfaceFinish.ANODIZED,
            SurfaceFinish.CARBON,
        )
        opaques.forEach { finish ->
            assertFalse("${finish.name} should not blur", finish.usesBlur)
            assertFalse("${finish.name} should not show transparency slider", finish.usesTransparencySlider)
            assertEquals(1f, resolveMaterialTintAlpha(finish, 0.5f, 0.2f, hasBackdrop = true, isSolidFallback = false), 0.001f)
        }
        assertEquals(
            1f,
            resolveMaterialTintAlpha(SurfaceFinish.LIQUID, 0.5f, 0.2f, hasBackdrop = true, isSolidFallback = true),
            0.001f,
        )
    }

    @Test
    fun woodEnumsAndPaletteBlendCleanly() {
        assertEquals(WoodSpecies.WALNUT, WoodSpecies.fromName(null))
        assertEquals(WoodGrain.MEDIUM, WoodGrain.fromName("invalid"))
        assertEquals(WoodTint.NATURAL, WoodTint.fromName("missing"))
        WoodSpecies.entries.forEach { assertEquals(it, WoodSpecies.fromName(it.name)) }
        WoodGrain.entries.forEach { assertEquals(it, WoodGrain.fromName(it.name)) }
        WoodTint.entries.forEach { assertEquals(it, WoodTint.fromName(it.name)) }

        val natural = resolveWoodPalette(WoodFinishConfig(WoodSpecies.OAK, WoodGrain.MEDIUM, WoodTint.NATURAL), 0xFF00AAFFL)
        assertEquals(WoodSpecies.OAK.baseArgb, natural.base)

        val accent = 0xFF00AAFFL
        val themed = resolveWoodPalette(WoodFinishConfig(WoodSpecies.WALNUT, WoodGrain.BOLD, WoodTint.ACCENT), accent)
        assertNotEquals(WoodSpecies.WALNUT.baseArgb, themed.base)
        assertEquals(0xFF000000L, themed.base and 0xFF000000L)
        assertEquals(blendOpaqueArgb(WoodSpecies.WALNUT.baseArgb, accent, WoodTint.ACCENT.blend), themed.base)

        val smoked = resolveWoodPalette(WoodFinishConfig(WoodSpecies.MAPLE, WoodGrain.VERTICAL, WoodTint.SMOKED), accent)
        assertNotEquals(WoodSpecies.MAPLE.baseArgb, smoked.base)
        assertEquals(0xFF000000L, smoked.grain and 0xFF000000L)
    }

    @Test
    fun carbonWeaveIsOpaqueAndHasTwillVariation() {
        val sample = (0 until 16).flatMap { y -> (0 until 16).map { x -> carbonWeavePixel(x, y, isDark = true) } }
        assertTrue(sample.all { (it ushr 24) == 0xFF })
        assertTrue("Carbon weave must vary across twill cells", sample.toSet().size >= 4)
        // Tile period repeats every 16 px.
        assertEquals(carbonWeavePixel(3, 5, isDark = true), carbonWeavePixel(19, 21, isDark = true))
        assertNotEquals(carbonWeavePixel(1, 1, isDark = true), carbonWeavePixel(1, 1, isDark = false))
    }

    @Test
    fun adaptiveLiquidTintStaysWithinWcagBandAndRespondsToArtLuminance() {
        val darkOnDark = adaptiveLiquidTintAlpha(luminance = 0.1f, isDark = true, transparency = 0.7f)
        val darkOnBright = adaptiveLiquidTintAlpha(luminance = 0.95f, isDark = true, transparency = 0.7f)
        assertEquals(0.12f, darkOnDark, 0.001f)
        assertEquals(0.18f, darkOnBright, 0.001f)
        assertTrue(darkOnBright > darkOnDark)

        val lightOnBright = adaptiveLiquidTintAlpha(luminance = 0.9f, isDark = false, transparency = 0.7f)
        val lightOnDark = adaptiveLiquidTintAlpha(luminance = 0.05f, isDark = false, transparency = 0.7f)
        assertEquals(0.12f, lightOnBright, 0.001f)
        assertEquals(0.18f, lightOnDark, 0.001f)
        assertTrue(lightOnDark > lightOnBright)
    }

    @Test
    fun velocityTiltAndSquashStretchClampWithinExpressiveBounds() {
        val rest = liquidDeformation(0f, 0f, 200f)
        assertEquals(1f, rest.scaleX, 0f)
        assertEquals(1f, rest.scaleY, 0f)

        val horizontal = liquidDeformation(800f, 0f, 200f)
        assertEquals(LIQUID_MAX_STRETCH, horizontal.scaleX, 0.001f)
        assertEquals(LIQUID_MIN_COMPRESS, horizontal.scaleY, 0.001f)

        val vertical = liquidDeformation(0f, -800f, 200f)
        assertEquals(LIQUID_MIN_COMPRESS, vertical.scaleX, 0.001f)
        assertEquals(LIQUID_MAX_STRETCH, vertical.scaleY, 0.001f)

        val zeroTilt = velocityToLightTilt(0f, 0f)
        assertEquals(0f, zeroTilt.x, 0f)
        assertEquals(0f, zeroTilt.y, 0f)

        val fastTilt = velocityToLightTilt(5000f, -5000f)
        assertTrue(kotlin.math.hypot(fastTilt.x, fastTilt.y) <= 1.001f)
        assertTrue(fastTilt.x > 0f && fastTilt.y < 0f)
    }
}
