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

    @Test fun oldPresetMigratesOnceAndPersonalMappingsStay() {
        val ctx = RuntimeEnvironment.getApplication()
        val preset = mapOf(Button.UP to Action.UP, Button.DOWN to Action.DOWN, Button.CENTER to Action.SELECT,
            Button.PREVIOUS to Action.BACK, Button.NEXT to Action.APPS, Button.PLAY to Action.PLAY)
        fun store(values: Map<Button, Action>) = ctx.dapPrefs().edit().apply {
            values.forEach { (key, action) -> putString(key.name, action.name) }
        }.commit()

        ctx.dapPrefs().edit().clear().commit()
        store(preset)
        assertTrue(DapControls(ctx).isNavMode())
        assertTrue(Button.entries.all { ctx.mapping(it) == Action.MODE })

        // The same choices made later, or with navigation switched off, are left alone.
        store(preset)
        ctx.dapPrefs().edit().putBoolean(F20, false).commit()
        assertFalse(DapControls(ctx).enabled())
        assertEquals(preset, Button.entries.associateWith { ctx.mapping(it) })

        ctx.dapPrefs().edit().clear().commit()
        val own = preset + (Button.NEXT to Action.LIKE)
        store(own)
        assertFalse(DapControls(ctx).enabled())
        assertEquals(own, Button.entries.associateWith { ctx.mapping(it) })

        // A first run in this build must not claim a preset chosen by hand afterwards.
        ctx.dapPrefs().edit().clear().commit()
        DapControls(ctx)
        store(preset)
        assertFalse(DapControls(ctx).enabled())
        assertEquals(preset, Button.entries.associateWith { ctx.mapping(it) })
    }

    @Test fun canceledPressNeverActs() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().clear().commit()
        ctx.enableF20()
        val controls = DapControls(ctx)
        fun send(kind: Int, flags: Int = 0) = controls.dispatch(
            KeyEvent(100L, 150L, kind, KeyEvent.KEYCODE_CAMERA, 0, 0, 0, 0, flags),
            { error("unexpected") }, { error("unexpected") })
        assertTrue(send(KeyEvent.ACTION_DOWN))
        assertTrue(send(KeyEvent.ACTION_UP, KeyEvent.FLAG_CANCELED))
    }

    @Test fun remapStaysPairedAndDoesNotRepeatTransport() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().clear().putString(Button.UP.name, Action.DOWN.name).commit()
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

    @Test fun wheelDoesNotDebounceOrCountRepeats() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().clear().commit()
        ctx.enableF20()
        val controls = DapControls(ctx)
        val actions = mutableListOf<Action>()
        repeat(24) { i ->
            val time = 100L + i / 2
            val code = if (i % 2 == 0) KeyEvent.KEYCODE_VOLUME_DOWN else KeyEvent.KEYCODE_VOLUME_UP
            fun send(kind: Int, repeat: Int) = controls.dispatch(KeyEvent(time, time, kind, code, repeat),
                { error("unexpected") }, { actions.add(it) })
            assertTrue(send(KeyEvent.ACTION_DOWN, 0))
            assertTrue(send(KeyEvent.ACTION_DOWN, 1))
            assertTrue(send(KeyEvent.ACTION_UP, 0))
        }
        assertEquals(List(24) { if (it % 2 == 0) Action.LATER else Action.EARLIER }, actions)
    }

    @Test fun holdsNeverAlsoClickAndMediaMenuHasItsOwnNavigation() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().clear().commit()
        ctx.enableF20()
        val controls = DapControls(ctx)
        val actions = mutableListOf<Action>()
        fun send(code: Int, kind: Int, ms: Long = 0, repeat: Int = 0, menu: Boolean = false) =
            controls.dispatch(KeyEvent(100L, 100L + ms, kind, code, repeat), menu,
                { error("unexpected") }) { actions.add(it) }
        val play = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        val center = KeyEvent.KEYCODE_CAMERA
        assertTrue(send(center, KeyEvent.ACTION_DOWN))
        assertTrue(send(center, KeyEvent.ACTION_UP, 50))
        assertTrue(send(center, KeyEvent.ACTION_DOWN))
        assertTrue(send(center, KeyEvent.ACTION_UP, 550))
        assertTrue(send(play, KeyEvent.ACTION_DOWN))
        assertTrue(send(play, KeyEvent.ACTION_DOWN, 510, 1))
        assertTrue(send(play, KeyEvent.ACTION_DOWN, 600, 2))
        assertTrue(send(play, KeyEvent.ACTION_UP, 700))
        assertFalse(controls.isNavMode())
        assertFalse(send(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN))
        assertTrue(send(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, menu = true))
        assertTrue(send(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, menu = true))
        assertTrue(send(center, KeyEvent.ACTION_DOWN))
        assertTrue(send(center, KeyEvent.ACTION_UP, 40))
        assertEquals(listOf(Action.SELECT, Action.RADIAL_MENU, Action.SWITCH_MODE, Action.LATER,
            Action.RADIAL_MENU), actions)
    }

    @Test fun navTransportTapsAndHoldsAreExclusive() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().clear().commit()
        ctx.enableF20()
        val controls = DapControls(ctx)
        val actions = mutableListOf<Action>()
        for (key in listOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS)) {
            for (duration in listOf(60L, 600L)) {
                fun send(kind: Int, time: Long) = controls.dispatch(KeyEvent(20L, time, kind, key, 0),
                    { error("unexpected") }, { actions.add(it) })
                assertTrue(send(KeyEvent.ACTION_DOWN, 20L))
                assertTrue(send(KeyEvent.ACTION_UP, 20L + duration))
            }
        }
        assertEquals(listOf(Action.NEXT_REGION, Action.APPS, Action.BACK, Action.PLAYER_HOME), actions)
    }

    @Test fun losingFocusCancelsAHoldAndSwallowsTheReleaseInTheNextWindow() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().clear().commit()
        ctx.enableF20()
        val controls = DapControls(ctx)
        fun send(kind: Int) = controls.dispatch(KeyEvent(kind, KeyEvent.KEYCODE_CAMERA),
            { error("unexpected") }, { error("unexpected") })
        assertTrue(send(KeyEvent.ACTION_DOWN))
        controls.clear()
        assertTrue(send(KeyEvent.ACTION_UP))
    }

    @Test fun dedicatedPauseAndPlayKeysAreOneWayAndNotButtonPlay() {
        assertNull(buttonFor(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertNull(buttonFor(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertEquals(Button.PLAY, buttonFor(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(DedicatedMediaKey.PAUSE_ONLY, dedicatedMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertEquals(DedicatedMediaKey.PLAY_ONLY, dedicatedMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertNull(dedicatedMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))

        var plays = 0
        var pauses = 0
        fun send(code: Int, action: Int, repeat: Int = 0, meta: Int = 0, flags: Int = 0) =
            routeDedicatedMediaKey(
                KeyEvent(100L, 100L, action, code, repeat, meta, 0, 0, flags),
                onPlayOnly = { plays++ },
                onPauseOnly = { pauses++ },
            )
        // Pause key pauses once on DOWN, swallows UP/repeats/canceled/modifiers, never plays.
        assertTrue(send(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_DOWN))
        assertTrue(send(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_DOWN, repeat = 1))
        assertTrue(send(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_UP))
        assertTrue(send(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_DOWN, flags = KeyEvent.FLAG_CANCELED))
        assertTrue(send(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_DOWN, meta = KeyEvent.META_SHIFT_ON))
        assertEquals(1, pauses)
        assertEquals(0, plays)

        // Play key plays once on DOWN, swallows UP/repeats, never pauses.
        assertTrue(send(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_DOWN))
        assertTrue(send(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_UP))
        assertEquals(1, plays)
        assertEquals(1, pauses)

        // Play/pause toggle key is untouched.
        assertFalse(send(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN))
    }

    @Test fun wheelLayoutHandlesBackAndDpadWheel() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.dapPrefs().edit().clear().commit()
        ctx.enableF20()
        val controls = DapControls(ctx)
        val actions = mutableListOf<Action>()
        fun send(code: Int, kind: Int, ms: Long = 0) = controls.dispatch(
            KeyEvent(100L, 100L + ms, kind, code, 0), { error("unexpected") }) { actions.add(it) }
        val back = KeyEvent.KEYCODE_BACK
        assertFalse(send(back, KeyEvent.ACTION_DOWN))
        controls.wheelLayout = { true }
        assertTrue(send(back, KeyEvent.ACTION_DOWN))
        assertTrue(send(back, KeyEvent.ACTION_UP, 60))
        assertTrue(send(back, KeyEvent.ACTION_DOWN))
        assertTrue(send(back, KeyEvent.ACTION_UP, 600))
        assertTrue(send(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN))
        assertTrue(send(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_UP))
        // Once the wheel is known to send D-pad keys, volume stays volume.
        assertFalse(send(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN))
        assertEquals(listOf(Action.BACK, Action.PLAYER_HOME, Action.LATER), actions)
    }
}
