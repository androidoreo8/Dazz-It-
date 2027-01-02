package app.dazzit.player.ui.screens

import app.dazzit.player.ui.ExploreSearchSessionState
import app.dazzit.player.ui.exploreEntryQuery
import org.junit.Assert.*
import org.junit.Test

class HomeReturnTest {
    @Test fun detailBackPreservesCurrentPagesAndDoesNotReplayEffects() {
        val entry = HomeReturn { HomeRequests() }
        val account = Any()
        fun home() = entry.current("mixed", account)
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

    @Test fun backNeverReloadsAnExploreSearch() {
        val empty = ExploreSearchSessionState()
        val live = ExploreSearchSessionState(draft = "soul", activeQuery = "soul")
        assertEquals("jazz", exploreEntryQuery(false, "jazz", "", live)) // a newly opened page
        assertNull(exploreEntryQuery(true, "jazz", "soul", live)) // Back from an artist
        assertNull(exploreEntryQuery(true, "jazz", "soul", empty.copy(lastConsumedInitialQuery = ""))) // cleared
        assertEquals("soul", exploreEntryQuery(true, "jazz", "soul", empty)) // process was recreated
        assertNull(exploreEntryQuery(true, "jazz", "", empty))
    }

    @Test fun searchStartsAtTopAndClearingRestoresTheHomeSpot() {
        val feed = HomeRequests()
        assertNull(feed.searchScroll("", 0, 3, 40))
        assertEquals(0 to 0, feed.searchScroll("jazz", 1, 3, 40))
        assertNull(feed.searchScroll("jazz", 1, 5, 12)) // results arrived or Home remounted
        assertEquals(0 to 0, feed.searchScroll("soul", 2, 5, 12))
        assertEquals(3 to 40, feed.searchScroll("", 2, 0, 0))
        assertNull(feed.searchScroll("", 2, 0, 0))
    }

    @Test fun clearingASearchReusesTheLoadedHomeRows() {
        val feed = MusicHomeFeedState()
        feed.message = "home"
        feed.requests.complete("" to 0)
        feed.input = "jazz"
        feed.triggerSearch()
        feed.message = "searched"
        feed.clearSearch()
        assertEquals("", feed.query)
        assertEquals("home", feed.message)
        assertFalse(feed.requests.needsLoad(feed.query to feed.reload))
    }

    @Test fun onlyTheSourceOrAccountReplacesTheFeed() {
        val entry = HomeReturn { HomeRequests() }
        fun state(mode: String = "mixed", account: String? = "a") = entry.current(mode, account)
        val first = state()
        assertTrue(first.needsLoad("" to 0))
        assertSame(first, state()) // cancelled before completion, retried on the same rows
        assertNotSame(first, state(account = "b"))
        assertNotSame(first, state())
        assertNotSame(state(), state(account = null))
        assertNotSame(state(), state(mode = "local"))
    }

    @Test fun aSearchRestoredAfterProcessDeathKeepsItsText() {
        val feed = MusicHomeFeedState("jazz")
        assertEquals("jazz", feed.query)
        assertEquals("jazz", feed.input)
        assertTrue(feed.requests.needsLoad(feed.query to feed.reload))
    }
}
