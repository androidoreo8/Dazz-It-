package app.dazzit.player

import app.dazzit.player.ui.components.CanvasPhase
import app.dazzit.player.ui.components.hardwareVolumeFraction
import app.dazzit.player.ui.hig.popupTint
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
}
