package app.dazzit.player.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayCountLabelTest {
    @Test
    fun onePlayIsSingular() {
        assertEquals("0 plays", playCountLabel(0))
        assertEquals("1 play", playCountLabel(1))
        assertEquals("2 plays", playCountLabel(2))
    }
}
