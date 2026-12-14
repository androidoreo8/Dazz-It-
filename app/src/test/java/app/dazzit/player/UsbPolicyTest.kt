package app.dazzit.player

import app.dazzit.player.data.UsbPolicy
import app.dazzit.player.data.UsbRelease
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbPolicyTest {
    @Test fun defaults() {
        val policy = UsbPolicy()
        assertFalse(policy.autoOpen)
        assertTrue(policy.askOnOpen)
        assertTrue(policy.releasePaused(0, null, false))
    }

    @Test fun pauseAndBackgroundTimers() {
        val pause = UsbPolicy(delaySeconds = 5)
        assertFalse(pause.releasePaused(4999, null, false))
        assertTrue(pause.releasePaused(5000, null, false))
        val outside = pause.copy(release = UsbRelease.BACKGROUND)
        assertFalse(outside.releasePaused(6000, null, false))
        assertFalse(outside.releasePaused(6000, 4999, false))
        assertFalse(outside.releasePaused(4999, 6000, false))
        assertTrue(outside.releasePaused(5000, 6000, false))
    }

    @Test fun focusAndHoldAreExclusive() {
        val policy = UsbPolicy(release = UsbRelease.FOCUS)
        assertFalse(policy.releasePaused(60000, 60000, false))
        assertTrue(policy.releasePaused(0, null, true))
        for (rule in listOf(UsbRelease.STOP, UsbRelease.NEVER)) {
            assertFalse(policy.copy(release = rule).releasePaused(60000, 60000, true))
        }
    }
}
