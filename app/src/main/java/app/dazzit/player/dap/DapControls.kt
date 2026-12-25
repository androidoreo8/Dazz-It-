package app.dazzit.player.dap

import android.content.Context
import android.view.KeyEvent
import android.view.KeyEvent.*
import app.dazzit.player.ui.DazzitViewModel

// F20 Pro+ key families documented by androidoreo8/SurFi-a-Surfans-F20-Pro-Plus-navigation-upgrade-app.
// Only handle events received by the focused player. No service or system event injection.
internal enum class Button(val title: String) {
    UP("Wheel up"), DOWN("Wheel down"), CENTER("Center"), PLAY("Play button"),
    PREVIOUS("Reverse"), NEXT("Forward")
}

internal enum class Action(val label: String, val code: Int? = null) {
    SYSTEM("Default"), UP("Up", KEYCODE_DPAD_UP), DOWN("Down", KEYCODE_DPAD_DOWN),
    LEFT("Left", KEYCODE_DPAD_LEFT), RIGHT("Right", KEYCODE_DPAD_RIGHT),
    SELECT("Select", KEYCODE_DPAD_CENTER), BACK("Back"), PLAY("Play / pause"),
    PREVIOUS("Previous track"), NEXT("Next track"), REWIND("Back 10 s"), FORWARD("Ahead 10 s"),
    LIKE("Like / unlike"), APPS("Apps"), SWITCH_MODE("Switch Nav / Media"), RADIAL_MENU("Radial menu")
}

internal fun buttonFor(code: Int): Button? = when (code) {
    KEYCODE_VOLUME_UP -> Button.UP
    KEYCODE_VOLUME_DOWN -> Button.DOWN
    KEYCODE_CAMERA, KEYCODE_DPAD_CENTER, KEYCODE_BUTTON_SELECT, KEYCODE_BUTTON_A,
    KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER -> Button.CENTER
    KEYCODE_MEDIA_PLAY_PAUSE, KEYCODE_MEDIA_PLAY, KEYCODE_MEDIA_PAUSE, KEYCODE_HEADSETHOOK -> Button.PLAY
    KEYCODE_MEDIA_PREVIOUS, KEYCODE_MEDIA_REWIND, KEYCODE_MEDIA_SKIP_BACKWARD,
    KEYCODE_MEDIA_STEP_BACKWARD, KEYCODE_BUTTON_L1, KEYCODE_DPAD_LEFT -> Button.PREVIOUS
    KEYCODE_MEDIA_NEXT, KEYCODE_MEDIA_FAST_FORWARD, KEYCODE_MEDIA_SKIP_FORWARD,
    KEYCODE_MEDIA_STEP_FORWARD, KEYCODE_BUTTON_R1, KEYCODE_DPAD_RIGHT -> Button.NEXT
    else -> null
}

internal fun Context.dapPrefs() = getSharedPreferences("dap_keys", Context.MODE_PRIVATE)

internal fun Context.mapping(button: Button): Action {
    val stored = dapPrefs().getString(button.name, null)
    return Action.entries.firstOrNull { it.name == stored } ?: Action.SYSTEM
}

internal class DapControls(private val context: Context) {
    private val held = mutableMapOf<Long, Action>()
    private var lastWheelTickMs = 0L
    fun clear() = held.clear()

    fun isNavMode(): Boolean = context.dapPrefs().getBoolean("surfi_nav_mode", false)

    fun toggleNavMode(): Boolean {
        val next = !isNavMode()
        context.dapPrefs().edit().putBoolean("surfi_nav_mode", next).apply()
        return next
    }

    fun dispatch(event: KeyEvent, forward: (KeyEvent) -> Boolean, perform: (Action) -> Unit): Boolean {
        val key = buttonFor(event.keyCode) ?: return false
        val id = (event.deviceId.toLong() shl 32) or event.keyCode.toLong()

        // Non-conflicting rapid-wheel safety debounce for Surfans F20 Pro+ (Android 12)
        if ((key == Button.UP || key == Button.DOWN) && event.action == ACTION_DOWN &&
            event.repeatCount == 0 && event.eventTime > 0L && context.mapping(key) != Action.SYSTEM
        ) {
            val now = event.eventTime
            if (lastWheelTickMs > 0L && now > lastWheelTickMs && now - lastWheelTickMs < 15L) return true
            lastWheelTickMs = now
        }

        // Non-conflicting hold actions from SurFi:
        // - Play/Pause (hold): switch Nav <-> Media mode
        // - Reverse (hold): seek back 10s
        // - Forward (hold): seek ahead 10s
        if (event.action == ACTION_DOWN && event.repeatCount == 1 && !event.isCanceled) {
            val holdAction = when (key) {
                Button.CENTER -> Action.RADIAL_MENU
                Button.PLAY -> Action.SWITCH_MODE
                Button.PREVIOUS -> if (!isNavMode()) Action.REWIND else null
                Button.NEXT -> if (!isNavMode()) Action.FORWARD else null
                else -> null
            }
            if (holdAction != null) {
                if (holdAction == Action.SWITCH_MODE) toggleNavMode()
                perform(holdAction)
                return true
            }
        }

        val action = when (event.action) {
            ACTION_DOWN -> if (event.repeatCount == 0) {
                held.remove(id)
                if (!event.hasNoModifiers()) return false
                val selected = context.mapping(key)
                if (selected == Action.SYSTEM) return false
                held[id] = selected
                selected
            } else held[id] ?: return false
            ACTION_UP -> held.remove(id) ?: return false
            else -> return false
        }
        val code = action.code
        if (code != null) {
            forward(KeyEvent(event.downTime, event.eventTime, event.action, code, event.repeatCount,
                event.metaState, event.deviceId, event.scanCode, event.flags, android.view.InputDevice.SOURCE_DPAD))
        } else if (!event.isCanceled && event.action == ACTION_DOWN && event.repeatCount == 0) {
            perform(action)
        }
        return true
    }
}

internal fun DazzitViewModel.dapPlayback(action: Action) {
    when (action) {
        Action.PLAY -> togglePlayPause()
        Action.NEXT -> skipNext()
        Action.PREVIOUS -> skipPrevious()
        Action.LIKE -> toggleLikeTrack()
        Action.REWIND, Action.FORWARD -> {
            val state = uiState.value
            if (state.durationMs > 0) {
                val step = if (action == Action.REWIND) -10000L else 10000L
                seekTo((state.positionMs + step).coerceIn(0L, state.durationMs))
            }
        }
        else -> Unit
    }
}
