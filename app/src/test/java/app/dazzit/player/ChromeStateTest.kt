package app.dazzit.player

import app.dazzit.player.core.AutomixStatus
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.showTransition
import org.junit.Assert.*
import org.junit.Test

class ChromeStateTest {
    @Test fun transitionOnly() {
        val armed = AutomixStatus(enabled = true, ready = true, startsInSec = 1)
        assertFalse(armed.showTransition)
        assertFalse(armed.copy(nextAnalyzing = true).showTransition)
        val mixing = armed.copy(inMix = true)
        assertTrue(mixing.showTransition)
        assertFalse(mixing.copy(enabled = false).showTransition)
        assertFalse(mixing.copy(handedOver = true).showTransition)
    }

    @Test fun restoreShellAndFinish() {
        assertEquals(AppUiShell.PIXEL, AppUiShell.fromStoredName("PIXEL"))
        assertEquals(SurfaceFinish.LIQUID, SurfaceFinish.fromName(null))
        assertEquals(SurfaceFinish.LIQUID, SurfaceFinish.fromName("unknown"))
        SurfaceFinish.entries.forEach { assertEquals(it, SurfaceFinish.fromName(it.name)) }
    }
}
