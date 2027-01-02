package app.dazzit.player.dap

import android.content.Context
import android.view.KeyEvent
import android.view.KeyEvent.*
import app.dazzit.player.ui.DazzitViewModel

// F20 Pro+ key families documented by androidoreo8/SurFi-a-Surfans-F20-Pro-Plus-navigation-upgrade-app.
// Only handle events received by the focused player. No service or system event injection.
private fun Action.directionCode(): Int? = when (this) {
    Action.UP -> KEYCODE_DPAD_UP
    Action.DOWN -> KEYCODE_DPAD_DOWN
    Action.LEFT -> KEYCODE_DPAD_LEFT
    Action.RIGHT -> KEYCODE_DPAD_RIGHT
    else -> null
}

internal enum class DedicatedMediaKey { PLAY_ONLY, PAUSE_ONLY }

internal fun dedicatedMediaKey(code: Int): DedicatedMediaKey? = when (code) {
    KEYCODE_MEDIA_PLAY -> DedicatedMediaKey.PLAY_ONLY
    KEYCODE_MEDIA_PAUSE -> DedicatedMediaKey.PAUSE_ONLY
    else -> null
}

/** Handles dedicated Play/Pause keys strictly one-way (Play never pauses, Pause never resumes). */
internal fun routeDedicatedMediaKey(
    event: KeyEvent,
    onPlayOnly: () -> Unit,
    onPauseOnly: () -> Unit,
): Boolean {
    val key = dedicatedMediaKey(event.keyCode) ?: return false
    if (event.action == ACTION_DOWN && event.repeatCount == 0 && event.hasNoModifiers() && !event.isCanceled) {
        when (key) {
            DedicatedMediaKey.PLAY_ONLY -> onPlayOnly()
            DedicatedMediaKey.PAUSE_ONLY -> onPauseOnly()
        }
    }
    return true
}

internal fun buttonFor(code: Int): Button? = when (code) {
    KEYCODE_VOLUME_UP, KEYCODE_DPAD_UP -> Button.UP
    KEYCODE_VOLUME_DOWN, KEYCODE_DPAD_DOWN -> Button.DOWN
    KEYCODE_CAMERA, KEYCODE_DPAD_CENTER, KEYCODE_BUTTON_SELECT, KEYCODE_BUTTON_A,
    KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER -> Button.CENTER
    KEYCODE_MEDIA_PLAY_PAUSE, KEYCODE_HEADSETHOOK -> Button.PLAY
    KEYCODE_MEDIA_PREVIOUS, KEYCODE_MEDIA_REWIND, KEYCODE_MEDIA_SKIP_BACKWARD,
    KEYCODE_MEDIA_STEP_BACKWARD, KEYCODE_BUTTON_L1, KEYCODE_DPAD_LEFT -> Button.PREVIOUS
    KEYCODE_MEDIA_NEXT, KEYCODE_MEDIA_FAST_FORWARD, KEYCODE_MEDIA_SKIP_FORWARD,
    KEYCODE_MEDIA_STEP_FORWARD, KEYCODE_BUTTON_R1, KEYCODE_DPAD_RIGHT -> Button.NEXT
    else -> null
}

internal fun Context.dapPrefs() = getSharedPreferences("dap_keys", Context.MODE_PRIVATE)

internal const val REVERSE_WHEEL = "reverse_nav_wheel"
internal const val F20 = "f20"
internal const val NAV = "surfi_nav_mode"
internal const val MIGRATED = "mapping_v2"

internal fun Context.mapping(button: Button): Action {
    val stored = dapPrefs().getString(button.name, null)
    return Action.entries.firstOrNull { it.name == stored } ?: Action.MODE
}

internal fun Context.enableF20() {
    dapPrefs().edit().putBoolean(F20, true).putBoolean(NAV, true).apply()
}

internal class DapControls(private val context: Context) {
    private val prefs = context.dapPrefs()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private class Press(val action: Action, val hold: Action?, var timer: Runnable? = null)
    private val held = mutableMapOf<Long, Press>()
    /** True while the wheel layout is shown. */
    var wheelLayout: () -> Boolean = { false }

    init {
        // Older builds wrote six literal overrides when the user chose the preset. Look once:
        // the same six choices made in this build are the person's own.
        if (!prefs.getBoolean(MIGRATED, false)) {
            val old = Button.entries.associateWith { context.mapping(it) }
            val preset = legacyPreset(old)
            // Reset buttons used to write SYSTEM for every button.
            prefs.edit().apply {
                if (!prefs.contains(F20) && (preset || old.values.all { it == Action.SYSTEM })) {
                    Button.entries.forEach { remove(it.name) }
                    if (preset) {
                        putBoolean(F20, true)
                        putBoolean(NAV, true)
                    }
                }
                putBoolean(MIGRATED, true)
            }.apply()
        }
    }

    fun clear() {
        handler.removeCallbacksAndMessages(null)
        held.clear()
    }

    fun enabled() = prefs.getBoolean(F20, false)
    fun isNavMode() = enabled() && prefs.getBoolean(NAV, true)

    fun toggleNavMode() {
        val next = !isNavMode()
        prefs.edit().putBoolean(F20, true).putBoolean(NAV, next).apply()
        android.widget.Toast.makeText(context, if (next) "Navigation" else "Media",
            android.widget.Toast.LENGTH_SHORT).show()
    }

    fun dispatch(event: KeyEvent, forward: (KeyEvent) -> Boolean, perform: (Action) -> Unit): Boolean =
        dispatch(event, false, forward, perform)

    fun dispatch(event: KeyEvent, menu: Boolean, forward: (KeyEvent) -> Boolean, perform: (Action) -> Unit): Boolean {
        val wheel = enabled() && wheelLayout()
        val key = buttonFor(event.keyCode)
        // The Back key is handled here only in the wheel layout, for its hold.
        if (key == null && event.keyCode != KEYCODE_BACK) return false
        if (wheel && (event.keyCode == KEYCODE_DPAD_UP || event.keyCode == KEYCODE_DPAD_DOWN) &&
            !prefs.getBoolean(WHEEL_IS_DPAD, false)
        ) prefs.edit().putBoolean(WHEEL_IS_DPAD, true).apply()
        val id = (event.deviceId.toLong() shl 32) or event.keyCode.toLong()
        fun send(code: Int, kind: Int) {
            // Deliver only to the originating view, never the system input queue.
            forward(KeyEvent(event.downTime, event.eventTime, kind, code, 0,
                event.metaState, event.deviceId, event.scanCode, event.flags, android.view.InputDevice.SOURCE_DPAD))
        }
        fun invoke(action: Action) {
            if (action == Action.SWITCH_MODE) toggleNavMode()
            val code = action.directionCode()
            if (code != null) {
                send(code, ACTION_DOWN)
                send(code, ACTION_UP)
            } else perform(action)
        }
        fun hold(press: Press) {
            val timer = press.timer ?: return
            handler.removeCallbacks(timer)
            press.timer = null
            press.hold?.let(::invoke)
        }

        // A hold can open another window before release. Don't let the tail of
        // that press activate its first button or reach the Android media session.
        fun mappedTail() = if (key == null) wheel else enabled() && event.hasNoModifiers() &&
            resolveAction(key, context.mapping(key), true, menu || isNavMode()) != Action.SYSTEM
        if (event.action == ACTION_UP) {
            val press = held.remove(id) ?: return mappedTail()
            press.timer?.let { handler.removeCallbacks(it) }
            if (press.hold != null) {
                if (press.timer != null && !event.isCanceled) {
                    if (event.eventTime - event.downTime >= HOLD_MS) hold(press) else invoke(press.action)
                }
            } else press.action.directionCode()?.let { send(it, ACTION_UP) }
            return true
        }
        if (event.action != ACTION_DOWN) return false
        if (event.repeatCount > 0) {
            val press = held[id] ?: return mappedTail()
            if (event.isCanceled) {
                press.timer?.let { handler.removeCallbacks(it) }
                press.timer = null
            } else if (event.isLongPress || event.eventTime - event.downTime >= HOLD_MS) hold(press)
            return true
        }
        held.remove(id)?.timer?.let { handler.removeCallbacks(it) }
        if (!event.hasNoModifiers() || event.isCanceled) return false
        val press = if (key == null) {
            if (!wheel) return false
            Press(Action.BACK, Action.PLAYER_HOME)
        } else {
            val mapping = context.mapping(key)
            // A wheel that sends D-pad keys leaves the volume keys to volume.
            if (wheel && mapping == Action.MODE && prefs.getBoolean(WHEEL_IS_DPAD, false) &&
                (event.keyCode == KEYCODE_VOLUME_UP || event.keyCode == KEYCODE_VOLUME_DOWN)
            ) return false
            val nav = menu || isNavMode()
            val action = resolveAction(key, mapping, enabled(), nav, prefs.getBoolean(REVERSE_WHEEL, false), wheel)
            if (action == Action.SYSTEM) return false
            Press(action, holdAction(key, mapping, enabled(), nav, wheel))
        }
        val action = press.action
        held[id] = press
        // Defer only keys with a hold action. A wheel detent is one fresh DOWN, even
        // when several presses have the same timestamp.
        val direction = action.directionCode()
        if (press.hold != null) {
            val timer = Runnable { if (held[id] === press) hold(press) }
            press.timer = timer
            handler.postDelayed(timer, HOLD_MS)
        } else if (direction != null) send(direction, ACTION_DOWN)
        else invoke(action)
        return true
    }

    private companion object {
        const val HOLD_MS = 500L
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
