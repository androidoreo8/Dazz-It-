package app.dazzit.player.ui.screens

import org.junit.Assert.*
import org.junit.Test

class HomeReturnTest {
    @Test fun detailBackPreservesCurrentPagesAndDoesNotReplayEffects() {
        val entry = HomeReturn { HomeRequests() }
        val session = Any()
        fun home() = entry.current("mixed", session, listOf("local"), emptyList<String>(), 1)
        val feed = home()
        val initial = "" to 0
        assertTrue(feed.needsLoad(initial))
        feed.complete(initial)
        assertTrue(feed.insertedSpeedDial(true))
        assertTrue(feed.pageChanged(4, 6))
        assertTrue(feed.needsMore(1))
        feed.completeMore(1)
        repeat(2) {
            feed.leave(37, 83)
            val back = home()
            assertSame(feed, back)
            assertEquals(37 to 83, back.anchor)
            assertFalse(back.needsLoad(initial))
            // The old insertion effect reset even a restored index 1 at offset zero.
            assertFalse(back.insertedSpeedDial(true))
            assertFalse(back.pageChanged(4, 6))
            assertFalse(back.needsMore(1))
        }
        assertTrue(feed.needsLoad("" to 1))
        assertTrue(feed.needsLoad("mood" to 0))
        assertTrue(feed.pageChanged(5, 6))
        assertTrue(feed.needsMore(2))
    }

    @Test fun interruptedPagingRetriesOnBackUntilRowsCommit() {
        val feed = HomeRequests()
        assertTrue(feed.pageChanged(4, 6))
        assertTrue(feed.needsMore(1))
        feed.leave(4, 88)
        assertFalse(feed.pageChanged(4, 6))
        assertTrue(feed.needsMore(1))
        feed.completeMore(1)
        assertFalse(feed.needsMore(1))
        feed.completeMore(3)
        feed.completeMore(2)
        assertFalse(feed.needsMore(3))
    }

    @Test fun changesInvalidateOnlyTheCurrentEntry() {
        val entry = HomeReturn { HomeRequests() }
        fun state(mode: String = "mixed", account: String = "a", songs: String = "x",
                  saved: String = "s", scan: Long = 1) =
            entry.current(mode, account, listOf(songs), listOf(saved), scan)
        val first = state()
        assertTrue(first.needsLoad("" to 0))
        assertTrue(state().needsLoad("" to 0)) // cancelled before completion
        assertNotSame(first, state(account = "b"))
        assertNotSame(first, state())
        assertNotSame(state(), state(songs = "y"))
        assertNotSame(state(), state(saved = "new"))
        assertNotSame(state(), state(scan = 2))
        assertNotSame(state(), state(mode = "local"))
    }
}
