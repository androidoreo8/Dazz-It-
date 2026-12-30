package app.dazzit.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import app.dazzit.player.core.VolumeHudPlacement
import app.dazzit.player.ui.components.volumeAlignment
import app.dazzit.player.core.AudioUiEnhancementSettings
import app.dazzit.player.core.GLASS_VOLUME_HUD_FINISHES
import app.dazzit.player.core.parseVolumeHudFinish
import app.dazzit.player.core.resolveVolumeHudFinish
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.ui.components.CustomVolumeHudBus
import app.dazzit.player.ui.components.volumeHudRubberBand
import app.dazzit.player.ui.components.volumeHudTouchFraction
import app.dazzit.player.ui.components.volumeHudWidthPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

class VolumeHudFinishTest {
    @Test
    fun fastTapsSurviveReleaseAndHoldRepeatsDoNotRetrigger() = runBlocking {
        val taps = mutableListOf<Int>()
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            CustomVolumeHudBus.taps.collect { taps.add(it) }
        }
        with(CustomVolumeHudBus) {
            try {
                releaseKey()
                pressKey(1)
                pressKey(1)
                releaseKey()
                pressKey(1)
                releaseKey()
                pressKey(-1)
                releaseKey()
                yield()
                assertEquals(listOf(1, 1, -1), taps)
            } finally {
                listener.cancel()
                releaseKey()
            }
        }
    }


    @Test
    fun volumePositionsStayOnTheChosenSideAndInsideTheScreen() {
        val placement = VolumeHudPlacement(barLeft = true, barPosition = 0.25f, upPosition = 0f, downPosition = 1f)
        for (direction in LayoutDirection.entries) {
            for (screen in listOf(IntSize(360, 800), IntSize(800, 360))) {
                val bar = volumeAlignment(placement.barLeft, placement.barPosition)
                val up = volumeAlignment(placement.keysLeft, placement.upPosition)
                val down = volumeAlignment(placement.keysLeft, placement.downPosition)
                assertEquals(IntOffset(0, (screen.height - 176) / 4), bar.align(IntSize(56, 176), screen, direction))
                assertEquals(IntOffset(screen.width - 6, 0), up.align(IntSize(6, 88), screen, direction))
                assertEquals(IntOffset(screen.width - 6, screen.height - 88), down.align(IntSize(6, 88), screen, direction))
            }
        }
    }

    @Test
    fun volumePlacementRecoversFromInvalidPreferences() {
        val fixed = VolumeHudPlacement(barPosition = Float.NaN, upPosition = -1f, downPosition = 2f).sanitized()
        assertEquals(0.5f, fixed.barPosition, 0f)
        assertEquals(0f, fixed.upPosition, 0f)
        assertEquals(1f, fixed.downPosition, 0f)
    }

    @Test
    fun volumeCapsuleStartsThinAndExpandsWithinItsTouchArea() {
        assertEquals(8, volumeHudWidthPx(56, 8, 0f))
        assertEquals(25, volumeHudWidthPx(56, 8, 0.35f))
        assertEquals(32, volumeHudWidthPx(56, 8, 0.5f))
        assertEquals(42, volumeHudWidthPx(56, 8, 0.7f))
        assertEquals(56, volumeHudWidthPx(56, 8, 1f))
        assertEquals(56, volumeHudWidthPx(56, 8, 1.05f))
        assertEquals(6, volumeHudWidthPx(6, 8, 0f))
    }

    @Test
    fun touchPositionSetsVolumeDirectlyAcrossTheWholeCapsule() {
        for (height in listOf(64f, 240f, 768f)) {
            for (level in listOf(0.25f, 1f, 0.5f, 0f, 0.75f)) {
                assertEquals(level, volumeHudTouchFraction((1f - level) * height, height), 0.0001f)
            }
            assertEquals(1f, volumeHudTouchFraction(-10f, height).coerceIn(0f, 1f), 0f)
            assertEquals(0f, volumeHudTouchFraction(height + 10f, height).coerceIn(0f, 1f), 0f)
        }
    }

    @Test
    fun customVolumeHudDefaultsOnWithMatchAppFinish() {
        val defaults = AudioUiEnhancementSettings()
        assertTrue(defaults.customVolumeHudEnabled)
        assertNull(defaults.volumeHudFinish)
    }

    @Test
    fun glassVolumeHudFinishesContainsExactlyTheFiveGlassFinishes() {
        assertEquals(
            listOf(
                SurfaceFinish.LIQUID,
                SurfaceFinish.TRANSLUCENT,
                SurfaceFinish.ACRYLIC,
                SurfaceFinish.FROST,
                SurfaceFinish.PRISM,
            ),
            GLASS_VOLUME_HUD_FINISHES,
        )
    }

    @Test
    fun matchAppPreservesEveryGlassAppFinish() {
        for (glass in GLASS_VOLUME_HUD_FINISHES) {
            assertEquals(glass, resolveVolumeHudFinish(overrideFinish = null, appFinish = glass))
        }
    }

    @Test
    fun matchAppFallsBackToTranslucentForAllOpaqueAndPhysicalFinishes() {
        val nonGlassFinishes = listOf(
            SurfaceFinish.TONAL,
            SurfaceFinish.MATTE,
            SurfaceFinish.BRUSHED,
            SurfaceFinish.Y2K,
            SurfaceFinish.WOOD,
            SurfaceFinish.ANODIZED,
            SurfaceFinish.CARBON,
        )
        assertEquals(
            SurfaceFinish.entries.toSet(),
            (GLASS_VOLUME_HUD_FINISHES + nonGlassFinishes).toSet(),
        )
        for (opaque in nonGlassFinishes) {
            assertEquals(
                "Expected TRANSLUCENT fallback for $opaque",
                SurfaceFinish.TRANSLUCENT,
                resolveVolumeHudFinish(overrideFinish = null, appFinish = opaque),
            )
        }
    }

    @Test
    fun explicitGlassOverrideWinsOverAnyAppFinish() {
        for (override in GLASS_VOLUME_HUD_FINISHES) {
            for (appFinish in SurfaceFinish.entries) {
                assertEquals(override, resolveVolumeHudFinish(overrideFinish = override, appFinish = appFinish))
            }
        }
    }

    @Test
    fun invalidOrOpaqueOverrideFallsBackSafelyToAppGlassOrTranslucent() {
        val opaqueOverrides = listOf(
            SurfaceFinish.TONAL,
            SurfaceFinish.MATTE,
            SurfaceFinish.BRUSHED,
            SurfaceFinish.Y2K,
            SurfaceFinish.WOOD,
            SurfaceFinish.ANODIZED,
            SurfaceFinish.CARBON,
        )
        for (badOverride in opaqueOverrides) {
            for (glassApp in GLASS_VOLUME_HUD_FINISHES) {
                assertEquals(glassApp, resolveVolumeHudFinish(overrideFinish = badOverride, appFinish = glassApp))
            }
            for (opaqueApp in opaqueOverrides) {
                assertEquals(
                    SurfaceFinish.TRANSLUCENT,
                    resolveVolumeHudFinish(overrideFinish = badOverride, appFinish = opaqueApp),
                )
            }
        }
    }

    @Test
    fun persistedFinishParserAcceptsOnlyGlassFinishes() {
        for (glass in GLASS_VOLUME_HUD_FINISHES) {
            assertEquals(glass, parseVolumeHudFinish(glass.name))
        }
        assertNull(parseVolumeHudFinish(null))
        assertNull(parseVolumeHudFinish(""))
        assertNull(parseVolumeHudFinish("STALE_UNKNOWN"))
        assertNull(parseVolumeHudFinish(SurfaceFinish.WOOD.name))
        assertNull(parseVolumeHudFinish(SurfaceFinish.CARBON.name))
        assertNull(parseVolumeHudFinish(SurfaceFinish.MATTE.name))
        assertNull(parseVolumeHudFinish(SurfaceFinish.TONAL.name))
        assertNull(parseVolumeHudFinish(SurfaceFinish.BRUSHED.name))
        assertNull(parseVolumeHudFinish(SurfaceFinish.Y2K.name))
        assertNull(parseVolumeHudFinish(SurfaceFinish.ANODIZED.name))
    }

    @Test
    fun volumeHudRubberBandResistsProgressivelyAndIsSymmetric() {
        val dim = 400f
        assertEquals(0f, volumeHudRubberBand(0f, dim), 0f)
        val small = volumeHudRubberBand(40f, dim)
        val large = volumeHudRubberBand(400f, dim)
        assertTrue(small > 0f && small < 40f)
        assertTrue(large > small && large < dim)
        assertEquals(-small, volumeHudRubberBand(-40f, dim), 1e-4f)
        assertEquals(-large, volumeHudRubberBand(-400f, dim), 1e-4f)
    }

    @Test
    fun onlyHardwareKeysIndentTheEdgeAndReleaseIsDirectional() {
        with(CustomVolumeHudBus) {
            suppressedBySeekbar = false
            releaseKey()
            try {
                show(0.25f)
                assertEquals(0, pressedKey.value)
                pressKey(1)
                pressKey(1)
                assertEquals(1, pressedKey.value)
                pressKey(-1)
                releaseKey(1)
                assertEquals(-1, pressedKey.value)
                releaseKey(-1)
                assertEquals(0, pressedKey.value)
                pressKey(1)
                releaseKey()
                assertEquals(0, pressedKey.value)
                suppressedBySeekbar = true
                pressKey(-1)
                assertEquals(0, pressedKey.value)
            } finally {
                suppressedBySeekbar = false
                releaseKey()
            }
        }
    }

    @Test
    fun recreatedOverlayIgnoresOldLimitPressButReceivesNextPress() = runBlocking {
        CustomVolumeHudBus.suppressedBySeekbar = false
        CustomVolumeHudBus.show(1f, direction = 1)
        val next = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(2_000L) { CustomVolumeHudBus.events.first() }
        }
        assertTrue(next.isActive)
        CustomVolumeHudBus.show(0.75f, direction = -1)
        assertEquals(-1, next.await().direction)
    }

    @Test
    fun volumeHudBusSupportsDefaultAndExplicitDirection() = runBlocking {
        CustomVolumeHudBus.suppressedBySeekbar = false
        fun listen() = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(2_000L) { CustomVolumeHudBus.events.first() }
        }
        val firstPress = listen()
        CustomVolumeHudBus.show(0.5f)
        val first = firstPress.await()
        assertEquals(0.5f, first.volume01, 1e-5f)
        assertEquals(0, first.direction)

        val secondPress = listen()
        CustomVolumeHudBus.show(1.2f, direction = 1)
        val second = secondPress.await()
        assertEquals(1.0f, second.volume01, 1e-5f)
        assertEquals(1, second.direction)

        val thirdPress = listen()
        CustomVolumeHudBus.show(-0.4f, direction = -1)
        val third = thirdPress.await()
        assertEquals(0.0f, third.volume01, 1e-5f)
        assertEquals(-1, third.direction)
    }
}
