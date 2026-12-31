package app.dazzit.player

import app.dazzit.player.stream.StreamFailureAction
import app.dazzit.player.ui.DazzitUiState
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
        val pin = StatusPillPin.expand(state.transientStatus, offer)

        assertEquals(state.transientStatus, pin?.text)
        assertSame(offer, pin?.offer)
        assertTrue(pin!!.offerEnabled(offer))
    }

    @Test
    fun blankOrMissingTextCannotBePinned() {
        assertNull(StatusPillPin.expand(null, null))
        assertNull(StatusPillPin.expand("", null))
        assertNull(StatusPillPin.expand("   ", null))
    }

    @Test
    fun anOfferForAnotherMessageIsNotCaptured() {
        val other = refusal("aqz-KE-bpKQ").currentYouTubeOffer!!
        val pin = StatusPillPin.expand("Some other status", other)

        assertEquals("Some other status", pin?.text)
        assertNull(pin?.offer)
        assertFalse(pin!!.offerEnabled(other))
    }

    @Test
    fun pinnedPillNeverAutoDismissesHoweverLongItStays() {
        val state = refusal("aqz-KE-bpKQ")
        val pin = StatusPillPin.expand(state.transientStatus, state.currentYouTubeOffer)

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
        val pin = StatusPillPin.expand("Pinned message", null)

        assertTrue(statusPillVisible("A newer status", pin))
        assertEquals("Pinned message", statusPillText("A newer status", pin, "Pinned message"))
        assertTrue(statusPillVisible(null, pin))
        assertEquals("Pinned message", statusPillText(null, pin, "older"))
    }

    @Test
    fun collapseReturnsToCompactStatusAndDismissOnlyClearsItsOwnMessage() {
        val pin = StatusPillPin.expand("Pinned message", null)

        // Collapsed (pin null): the newest status shows and its normal timer applies.
        assertEquals("A newer status", statusPillText("A newer status", null, "Pinned message"))
        assertFalse(statusPillVisible(null, null))
        // Explicit dismiss clears the shared status only when it is still the pinned text,
        // so a newer queued status survives the pinned pill being dismissed.
        assertTrue(pin!!.dismissClearsStatus("Pinned message"))
        assertFalse(pin.dismissClearsStatus("A newer status"))
        assertFalse(pin.dismissClearsStatus(null))
    }

    @Test
    fun aStaleOfferStaysDisabledOnceTheStatusMovesOn() {
        val first = refusal("aqz-KE-bpKQ")
        val pin = StatusPillPin.expand(first.transientStatus, first.currentYouTubeOffer)!!

        // Same message, still current: enabled. Any replacement offer, or none, disables it.
        assertTrue(pin.offerEnabled(first.currentYouTubeOffer))
        assertFalse(pin.offerEnabled(refusal("aqz-KE-bpKQ").currentYouTubeOffer))
        assertFalse(pin.offerEnabled(null))
        assertFalse(StatusPillPin("No action message", null).offerEnabled(first.currentYouTubeOffer))
    }
}
