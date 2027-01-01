package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.DrumFace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrumFaceTest {
    private fun song(id: String) = LibraryTrack(id, id, "Singer", "Album", LocalCodec.MP3, AudioFormat(44_100, 16, 2), 1_000, 320)

    @Test fun nextRollsForwardAndPreviousRollsBack() {
        val a = song("a"); val b = song("b"); val c = song("c")
        val second = DrumFace(0, a).turnTo(b)
        assertEquals(1, second.middle)
        assertEquals("a", second.at(0, listOf(c))?.id)
        assertEquals("c", second.at(2, listOf(c))?.id)
        assertNull(second.at(-1, listOf(c)))
        val back = second.turnTo(a)
        assertEquals(0, back.middle)
        assertNull(back.at(-1, emptyList()))
        assertEquals(second.middle, second.turnTo(b.copy(title = "New")).middle)
    }
}
