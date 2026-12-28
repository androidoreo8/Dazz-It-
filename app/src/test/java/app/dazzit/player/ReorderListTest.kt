package app.dazzit.player

import app.dazzit.player.ui.hig.moved
import app.dazzit.player.ui.hig.reorderSlot
import app.dazzit.player.ui.hig.reorderTravel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ReorderListTest {
    private val rows = listOf(100, 100, 200, 100)

    @Test
    fun movingARowKeepsTheRestInOrder() {
        val list = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), list.moved(0, 2))
        assertEquals(listOf("d", "a", "b", "c"), list.moved(3, 0))
        assertSame(list, list.moved(1, 1))
        assertSame(list, list.moved(1, 9))
    }

    @Test
    fun aRowTakesTheNextSlotOnlyAfterPassingHalfOfIt() {
        assertEquals(0, reorderSlot(rows, 10f, from = 0, drag = 50f))
        assertEquals(1, reorderSlot(rows, 10f, from = 0, drag = 60f))
        assertEquals(1, reorderSlot(rows, 10f, from = 0, drag = 200f))
        assertEquals(2, reorderSlot(rows, 10f, from = 0, drag = 220f))
        assertEquals(3, reorderSlot(rows, 10f, from = 0, drag = 5_000f))
        assertEquals(2, reorderSlot(rows, 10f, from = 3, drag = -110f))
        assertEquals(0, reorderSlot(rows, 10f, from = 3, drag = -5_000f))
    }

    @Test
    fun aDroppedRowTravelsExactlyToItsSlot() {
        assertEquals(0f, reorderTravel(rows, 10f, 1, 1), 0f)
        assertEquals(320f, reorderTravel(rows, 10f, 0, 2), 0.01f)
        assertEquals(-320f, reorderTravel(rows, 10f, 3, 1), 0.01f)
    }
}
