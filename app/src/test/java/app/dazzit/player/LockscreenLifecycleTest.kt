package app.dazzit.player

import android.app.Application
import android.app.KeyguardManager
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.hardware.PlaybackOwner
import app.dazzit.player.ui.LockscreenPlayerActivity
import app.dazzit.player.ui.components.CustomVolumeHudBus
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LockscreenLifecycleTest {
    @Test fun repeatedLocksReleaseKeysAndReturnAfterUnlock() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val keyguard = shadowOf(requireNotNull(app.getSystemService(KeyguardManager::class.java)))
        val original = AppPowerPolicy.state.value
        PlaybackOwner.attach()
        try {
            val player = PlaybackOwner.player(app)
            repeat(2) {
                keyguard.setKeyguardLocked(true)
                val controller = Robolectric.buildActivity(LockscreenPlayerActivity::class.java)
                    .create().start().resume()
                assertTrue(AppPowerPolicy.state.value.lockscreenVisible)
                assertFalse(controller.get().isFinishing)
                CustomVolumeHudBus.pressKey(1)
                controller.pause().stop()
                assertEquals(0, CustomVolumeHudBus.pressedKey.value)
                assertFalse(AppPowerPolicy.state.value.lockscreenVisible)
                controller.restart().resume()
                assertSame(player, PlaybackOwner.player(app))
                assertTrue(AppPowerPolicy.state.value.lockscreenVisible)
                // Simulate a missed USER_PRESENT broadcast while paused.
                controller.pause()
                keyguard.setKeyguardLocked(false)
                controller.resume()
                assertTrue(controller.get().isFinishing)
                controller.pause().stop().destroy()
                assertFalse(AppPowerPolicy.state.value.lockscreenVisible)
            }
        } finally {
            PlaybackOwner.detach(false)
            AppPowerPolicy.update { original }
        }
    }
}
