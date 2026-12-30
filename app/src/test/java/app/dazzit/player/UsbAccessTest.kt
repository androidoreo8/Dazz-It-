package app.dazzit.player

import app.dazzit.player.data.UsbRelease
import app.dazzit.player.data.directUsbAllowed
import app.dazzit.player.data.UsbPolicy
import app.dazzit.player.data.UsbPrompt
import app.dazzit.player.hardware.UsbPermissionSlot
import org.junit.Test

class UsbAccessTest {
    @Test fun openAndAttachAreDistinct() {
        for (timing in UsbPrompt.entries) for (exclusive in listOf(false, true)) {
            val policy = UsbPolicy(autoOpen = true, prompt = timing)
            check(policy.promptBeforePlayback(exclusive, true) == (exclusive && timing == UsbPrompt.CONNECT))
            check(policy.promptBeforePlayback(exclusive, false) == (exclusive && timing == UsbPrompt.OPEN))
            check(policy.promptAtPlayback(exclusive, true) == (exclusive && timing == UsbPrompt.PLAYBACK))
            check(!policy.promptAtPlayback(exclusive, false))
            check(policy.launchOnAttach(exclusive) == (exclusive && timing != UsbPrompt.PLAYBACK))
            check(!policy.copy(autoOpen = false).launchOnAttach(exclusive))
        }
    }

    @Test fun savedDevicesCannotOverrideOff() {
        for (saved in listOf(true, false, null)) {
            check(!directUsbAllowed(false, saved))
            check(directUsbAllowed(true, saved) == (saved != false))
        }
    }

    @Test fun releaseOnlyWhenPolicyIsDue() {
        for (release in UsbRelease.entries) {
            val policy = UsbPolicy(release = release, delaySeconds = 2)
            check(!policy.releasePaused(1999, null, false))
            check(policy.releasePaused(2000, 500, false) == (release == UsbRelease.PAUSE))
            check(policy.releasePaused(3000, 2000, false) == (release in listOf(UsbRelease.PAUSE, UsbRelease.BACKGROUND)))
            check(policy.releasePaused(1, null, true) == (release == UsbRelease.FOCUS))
        }
    }

    @Test fun requestsCannotReplaceEachOther() {
        val slot = UsbPermissionSlot<String>()
        val first = slot.begin(7, "play")
        check(runCatching { slot.begin(7, "tone") }.isFailure)
        check(slot.finish(first, 8) == null && slot.busy)
        slot.detach(8)
        check(slot.busy)
        slot.detach(7)
        val second = slot.begin(7, "probe")
        check(slot.finish(first, 7) == null)
        check(slot.finish(second, 7) == "probe")
        check(slot.finish(second, 7) == null && !slot.busy)
        check(slot.finish(slot.begin(7, "deny"), null) == "deny" && !slot.busy)
    }
}
