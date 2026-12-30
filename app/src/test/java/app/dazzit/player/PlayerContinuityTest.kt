package app.dazzit.player

import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.ui.dockHandoff
import app.dazzit.player.ui.pipelinePulseY
import app.dazzit.player.ui.waitForDeck
import org.junit.Assert.*
import org.junit.Test

class PlayerContinuityTest {
    @Test fun everyPlayerCanAdvanceWithoutFrames() {
        for (style in PlayerUiStyle.entries) {
            fun waits(screen: Boolean, app: Boolean, lock: Boolean) =
                waitForDeck(style, false, false, screen, app, lock)
            assertFalse(style.name, waits(true, false, false))
            assertFalse(style.name, waits(false, true, true))
            assertFalse(style.name, waits(false, false, true))
            assertEquals(style.name, style.isMechanicalGateStyle, waits(true, true, false))
            assertEquals(style.name, style.isMechanicalGateStyle, waits(true, false, true))
            assertFalse(waitForDeck(style, true, false, true, false, false))
            assertFalse(waitForDeck(style, false, true, true, true, false))
        }
    }

    @Test fun pulseTraversesUnequalRowsAtConstantSpeedAndResetsOutsideRail() {
        val samples = (0..120).map { pipelinePulseY(it / 120f, 328f, 16f) }
        assertEquals(-16f, samples.first(), 0.001f)
        assertEquals(344f, samples.last(), 0.001f)
        samples.zipWithNext().forEach { (a, b) -> assertEquals(3f, b - a, 0.001f) }
    }

    @Test fun handoffIsReversibleAndBoundedEvenDuringOvershoot() {
        val samples = (-5..105).map { dockHandoff(it / 100f) }
        assertEquals(0f, samples.first(), 0f)
        assertEquals(1f, samples.last(), 0f)
        samples.zipWithNext().forEach { (a, b) -> assertTrue(b - a in 0f..0.032f) }
        assertEquals(0.5f, dockHandoff(0.56f), 0.001f)
    }
}
