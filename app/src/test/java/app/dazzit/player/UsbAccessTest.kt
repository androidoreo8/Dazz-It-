package app.dazzit.player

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
            check(policy.launchOnAttach(exclusive) == (exclusive && timing != UsbPrompt.PLAYBACK))
            check(!policy.copy(autoOpen = false).launchOnAttach(exclusive))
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
