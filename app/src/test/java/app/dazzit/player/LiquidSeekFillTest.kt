package app.dazzit.player

import app.dazzit.player.ui.components.liquidFlows
import app.dazzit.player.ui.components.liquidTip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidSeekFillTest {
    @Test fun liquidNeverReachesShuffle() {
        assertEquals(0f, liquidTip(-0.1f, 400f), 0f)
        assertEquals(200f, liquidTip(0.5f, 400f), 0f)
        assertEquals(400f, liquidTip(1.08f, 400f), 0f)
    }

    @Test fun onlyJumpsFlow() {
        assertFalse(liquidFlows(0.5f, 0.501f))
        assertTrue(liquidFlows(0.5f, 0.7f))
        assertTrue(liquidFlows(0.9f, 0f))
    }
}
