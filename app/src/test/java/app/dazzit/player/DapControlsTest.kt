package app.dazzit.player

import android.view.KeyEvent
import app.dazzit.player.dap.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DapControlsTest {
    @Test fun defaultsAndReservedKeysPassThrough() {
        val context = RuntimeEnvironment.getApplication()
        context.dapPrefs().edit().clear().commit()
        val controls = DapControls(context)
        for (code in listOf(KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_POWER)) {
            assertFalse(controls.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, code), { error("unexpected") }) { error("unexpected") })
        }
    }

    @Test fun remapStaysPairedAndDoesNotRepeatTransport() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().putString(Button.UP.name, Action.DOWN.name).commit()
        val controls = DapControls(ctx)
        val events = mutableListOf<Int>()
        val actions = mutableListOf<Action>()
        fun send(kind: Int, repeat: Int = 0) = controls.dispatch(
            KeyEvent(10L, 20L, kind, KeyEvent.KEYCODE_VOLUME_UP, repeat),
            { events.add(it.keyCode) }, { actions.add(it) })
        assertTrue(send(KeyEvent.ACTION_DOWN))
        ctx.dapPrefs().edit().putString(Button.UP.name, Action.NEXT.name).commit()
        assertTrue(send(KeyEvent.ACTION_UP))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN), events)
        assertTrue(send(KeyEvent.ACTION_DOWN))
        assertTrue(send(KeyEvent.ACTION_DOWN, 1))
        assertTrue(send(KeyEvent.ACTION_UP))
        assertEquals(listOf(Action.NEXT), actions)
        assertEquals(Button.CENTER, buttonFor(KeyEvent.KEYCODE_CAMERA))
        assertEquals(Button.PREVIOUS, buttonFor(KeyEvent.KEYCODE_MEDIA_REWIND))
        assertEquals(Button.NEXT, buttonFor(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
    }
}
