package app.dazzit.player.share

import app.dazzit.player.ui.screens.DrawTint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrawCardTest {
    @Test
    fun aCardCarriesOnlyItsTally() {
        val picks = listOf(DrawTint.Accent, DrawTint.Gold, DrawTint.Accent, DrawTint.Blue)
        val card = DrawCard.from(picks, DrawTint.Gold)
        val opened = checkNotNull(DrawCard.parse(card.link))
        assertEquals(listOf(1, 0, 1, 2), opened.counts)
        assertEquals(DrawTint.Gold, opened.highlight)
        assertEquals("1 Gold, 1 Blue, 2 Classic", opened.summary)
    }

    @Test
    fun impossibleTalliesAreRefused() {
        val prefix = "dazzit-music://share/v1/draw/"
        listOf("Gold/0-1-0-0", "Gold/11-0-0-0", "Gold/5-5-5-0", "Gold/1-0-0", "Pink/1-0-0-0", "Gold/01-0-0-0", "Gold/1-0-0-0/x")
            .forEach { assertNull(DrawCard.parse(prefix + it)) }
    }
}
