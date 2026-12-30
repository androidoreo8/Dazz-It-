package app.dazzit.player

import app.dazzit.player.hardware.canResumeRequest
import org.junit.Test

class PlaybackResumeTest {
    @Test fun missingOrRetiredRequestMustReopen() {
        check(!canResumeRequest("A", null, false, null))
        check(!canResumeRequest("A", "B", false, null))
        check(!canResumeRequest("A", "A", true, null))
        check(!canResumeRequest("A", "A", false) { null })
    }

    @Test fun managedAndLiveNativeRequestsMayResume() {
        check(canResumeRequest("A", "A", false, null))
        check(canResumeRequest("A", "A", false) { 0 })
        check(canResumeRequest("A", "A", false) { 17 })
    }
}
