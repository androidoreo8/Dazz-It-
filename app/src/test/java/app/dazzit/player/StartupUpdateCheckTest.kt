package app.dazzit.player

import app.dazzit.player.ui.components.updateCheckDue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupUpdateCheckTest {
    @Test fun checksOnOpeningThenAgainAfterThreeHoursOrANewChannel() {
        val hour = 60 * 60 * 1000L
        assertTrue(updateCheckDue(null, sameChannelAndRepo = false))
        assertFalse(updateCheckDue(hour, sameChannelAndRepo = true))
        assertTrue(updateCheckDue(hour, sameChannelAndRepo = false))
        assertTrue(updateCheckDue(3 * hour, sameChannelAndRepo = true))
    }
}
