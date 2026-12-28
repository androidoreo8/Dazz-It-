package app.dazzit.player

import app.dazzit.player.ui.components.CanvasPhase
import app.dazzit.player.ui.hig.LayerDepth
import app.dazzit.player.ui.screens.PlayerInteraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupAndPlayerPerformanceTest {
    @Test
    fun liveGlassReplacesWindowBlurUntilLastReaderCloses() {
        val host = LayerDepth()
        val dialog = Any()
        val sheet = Any()
        val menu = Any()
        host.attach(dialog)
        assertEquals(1f, host.amount(), 0f)
        assertFalse(host.needsBackdrop())

        host.addReader(sheet)
        host.addReader(menu)
        assertTrue(host.needsBackdrop())
        assertEquals(0f, host.amount(), 0f)
        host.removeReader(sheet)
        assertTrue(host.needsBackdrop())
        assertEquals(0f, host.amount(), 0f)

        host.removeReader(menu)
        assertFalse(host.needsBackdrop())
        assertEquals(1f, host.amount(), 0f)
        host.detach(dialog)
        assertEquals(0f, host.amount(), 0f)
    }

    @Test
    fun nestedGlassOnlySamplesItsOwnHost() {
        val root = LayerDepth()
        val child = LayerDepth()
        val menu = Any()
        child.addReader(menu)
        assertFalse(root.needsBackdrop())
        assertTrue(child.needsBackdrop())
        child.removeReader(menu)
        assertFalse(child.needsBackdrop())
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
}
