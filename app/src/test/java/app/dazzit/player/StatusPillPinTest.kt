package app.dazzit.player

import app.dazzit.player.stream.StreamFailureAction
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.StatusEvent
import app.dazzit.player.ui.statusMessage
import app.dazzit.player.ui.components.StatusPillPin
import app.dazzit.player.ui.components.statusPillAutoDismissAllowed
import app.dazzit.player.ui.components.statusPillText
import app.dazzit.player.ui.components.statusPillVisible
import app.dazzit.player.ui.withStreamFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusPillPinTest {

    private fun refusal(videoId: String): DazzitUiState =
        DazzitUiState().withStreamFailure(StreamFailureAction.NO_PLAYABLE_STREAM, videoId)

    @Test
    fun expandingPinsTheVisibleMessageAndItsExactOffer() {
        val state = refusal("aqz-KE-bpKQ")
        val offer = state.currentYouTubeOffer!!
        val pin = StatusPillPin.expand(state.statusEvent)

        assertEquals(state.transientStatus, pin?.text)
        assertSame(offer, pin?.offer)
        assertTrue(pin!!.offerEnabled(state.statusEvent))
    }

    @Test
    fun blankOrMissingTextCannotBePinned() {
        assertNull(StatusPillPin.expand(null))
        assertNull(StatusPillPin.expand(StatusEvent("")))
        assertNull(StatusPillPin.expand(StatusEvent("   ")))
    }

    @Test
    fun anOfferForAnotherMessageIsNotCaptured() {
        val other = refusal("aqz-KE-bpKQ").currentYouTubeOffer!!
        val pin = StatusPillPin.expand(StatusEvent("Some other status", other))

        assertEquals("Some other status", pin?.text)
        assertNull(pin?.offer)
        assertFalse(pin!!.offerEnabled(StatusEvent("Some other status", other)))
    }

    @Test
    fun pinnedPillNeverAutoDismissesHoweverLongItStays() {
        val state = refusal("aqz-KE-bpKQ")
        val pin = StatusPillPin.expand(state.statusEvent)

        // No timeout, not even a longer one: the timer path stays disallowed while pinned.
        assertFalse(statusPillAutoDismissAllowed(state.transientStatus, 2, pin))
        assertFalse(statusPillAutoDismissAllowed(state.transientStatus, 3600, pin))
        assertFalse(statusPillAutoDismissAllowed("A newer status", 2, pin))
        assertFalse(statusPillAutoDismissAllowed(null, 2, pin))
        // Compact behaviour is unchanged: unpinned, a status fades after the HUD delay.
        assertTrue(statusPillAutoDismissAllowed(state.transientStatus, 2, null))
        assertFalse(statusPillAutoDismissAllowed(state.transientStatus, 0, null))
        assertFalse(statusPillAutoDismissAllowed(null, 2, null))
    }

    @Test
    fun newerStatusWaitsUnderneathWithoutReplacingThePinnedMessage() {
        val pin = StatusPillPin.expand(StatusEvent("Pinned message"))

        assertTrue(statusPillVisible("A newer status", pin))
        assertEquals("Pinned message", statusPillText("A newer status", pin, "Pinned message"))
        assertTrue(statusPillVisible(null, pin))
        assertEquals("Pinned message", statusPillText(null, pin, "older"))
    }

    @Test
    fun collapseReturnsToCompactStatusAndDismissOnlyClearsItsOwnMessage() {
        val pin = StatusPillPin.expand(StatusEvent("Pinned message"))

        // Collapsed (pin null): the newest status shows and its normal timer applies.
        assertEquals("A newer status", statusPillText("A newer status", null, "Pinned message"))
        assertFalse(statusPillVisible(null, null))
        val current = DazzitUiState(statusEvent = pin!!.event)
        assertNull(current.copy(positionMs = 25L).clearStatusIfCurrent(pin.event).statusEvent)
        val newer = current.copy(statusEvent = StatusEvent("A newer status"))
        assertSame(newer, newer.clearStatusIfCurrent(pin.event))
    }

    @Test
    fun repeatedLiteralSurvivesDismissAndOldTimerEvenWithoutAnOffer() {
        val first = DazzitUiState(statusEvent = statusMessage("Saved"))
        val pin = StatusPillPin.expand(first.statusEvent)!!
        val replacement = first.copy(statusEvent = statusMessage("Saved"))
        assertFalse(first == replacement)
        assertSame(replacement, replacement.clearStatusIfCurrent(pin.event))
        assertSame(replacement, replacement.clearStatusIfCurrent(first.statusEvent!!))
        assertNull(replacement.clearStatusIfCurrent(replacement.statusEvent!!).statusEvent)
    }

    @Test
    fun replacementOfferSurvivesEvenForTheSameVideoAndMessage() {
        val first = refusal("aqz-KE-bpKQ")
        val pin = StatusPillPin.expand(first.statusEvent)!!
        assertTrue(pin.offerEnabled(first.statusEvent))
        for (id in listOf("aqz-KE-bpKQ", "dQw4w9WgXcQ")) {
            val replacement = refusal(id)
            assertEquals(pin.text, replacement.transientStatus)
            assertFalse(pin.offerEnabled(replacement.statusEvent))
            val after = replacement.clearStatusIfCurrent(pin.event)
            assertSame(replacement.currentYouTubeOffer, after.currentYouTubeOffer)
            assertSame(replacement, after)
        }
        val plain = first.copy(statusEvent = statusMessage(pin.text))
        assertFalse(pin.offerEnabled(plain.statusEvent))
        assertNull(plain.currentYouTubeOffer)
        assertSame(plain, plain.clearStatusIfCurrent(pin.event))
        assertSame(first, first.clearStatusIfCurrent(plain.statusEvent!!))
        assertNull(first.clearStatusIfCurrent(pin.event).currentYouTubeOffer)
    }
}
