package app.dazzit.player

import org.junit.Test
import org.junit.Assert.*

class QueuePlanTest {
    @Test fun middleSelectionAndBoundaries() {
        val songs=(0..74).toList().reversed()
        val plan=QueuePlan(songs,4)
        assertEquals((70 downTo 39).toList(),plan.window(false))
        assertEquals(36,plan.after(32,RepeatMode.OFF))
        assertEquals(5,plan.after(1,RepeatMode.OFF))
        assertNull(plan.after(0,RepeatMode.ALL))
        val end=QueuePlan(songs,74)
        assertNull(end.after(1,RepeatMode.OFF))
        assertEquals(0,end.after(1,RepeatMode.ALL))
        assertEquals(74,end.after(1,RepeatMode.ONE))
        assertNull(end.after(2,RepeatMode.OFF))
    }
    @Test fun singleWindowAndShuffle() {
        val order=listOf("a","b","c","a")
        val plan=QueuePlan(order,1)
        assertEquals(listOf("b"),plan.window(true))
        assertEquals(1,plan.after(1,RepeatMode.ONE))
        val shuffled=plan.shuffled(kotlin.random.Random(42))
        assertEquals("b",shuffled.order.first())
        assertEquals(order.sorted(),shuffled.order.sorted())
        assertEquals(0,shuffled.start)
    }
}