package app.dazzit.player.dap

internal enum class Button(val title: String) {
    UP("Wheel up"), DOWN("Wheel down"), CENTER("Center"), PLAY("Play button"),
    PREVIOUS("Reverse"), NEXT("Forward")
}

internal enum class Action(val label: String) {
    MODE("By mode"), SYSTEM("Android"), EARLIER("Previous item"), LATER("Next item"),
    UP("Up"), DOWN("Down"),
    LEFT("Left"), RIGHT("Right"),
    SELECT("Select"), BACK("Back"), PLAY("Play / pause"),
    PREVIOUS("Previous track"), NEXT("Next track"), REWIND("Back 10 s"), FORWARD("Ahead 10 s"),
    LIKE("Like / unlike"), APPS("Apps"), SWITCH_MODE("Switch Nav / Media"), RADIAL_MENU("Radial menu")
}

internal fun legacyPreset(mapping: Map<Button, Action>) = mapping == mapOf(
    Button.UP to Action.UP, Button.DOWN to Action.DOWN, Button.CENTER to Action.SELECT,
    Button.PREVIOUS to Action.BACK, Button.NEXT to Action.APPS, Button.PLAY to Action.PLAY,
)

internal fun resolveAction(key: Button, mapping: Action, enabled: Boolean, nav: Boolean): Action {
    if (mapping != Action.MODE) return mapping
    if (!enabled) return Action.SYSTEM
    return when (key) {
        Button.UP -> if (nav) Action.EARLIER else Action.SYSTEM
        Button.DOWN -> if (nav) Action.LATER else Action.SYSTEM
        Button.CENTER -> if (nav) Action.SELECT else Action.RADIAL_MENU
        Button.PLAY -> Action.PLAY
        Button.PREVIOUS -> if (nav) Action.BACK else Action.PREVIOUS
        Button.NEXT -> if (nav) Action.APPS else Action.NEXT
    }
}

internal fun holdAction(key: Button, mapping: Action, enabled: Boolean, nav: Boolean): Action? {
    if (!enabled || mapping == Action.SYSTEM) return null
    return when (key) {
        Button.CENTER -> Action.RADIAL_MENU
        Button.PLAY -> Action.SWITCH_MODE
        Button.PREVIOUS -> if (!nav && mapping == Action.MODE) Action.REWIND else null
        Button.NEXT -> if (!nav && mapping == Action.MODE) Action.FORWARD else null
        else -> null
    }
}

internal fun nextTarget(current: Int, delta: Int, count: Int): Int? =
    (current + delta).takeIf { it in 0 until count }

internal class SliderAdjustment {
    var active = false
        private set

    fun handle(action: Action, step: (Int) -> Unit, finish: () -> Unit): Boolean {
        if (!active && action != Action.SELECT) return false
        when (action) {
            Action.SELECT, Action.BACK -> {
                active = !active
                if (!active) finish()
            }
            Action.EARLIER -> step(1)
            Action.LATER -> step(-1)
            else -> return false
        }
        return true
    }
}

/** [before] and [after] are covered by bars. They are ignored when the row would not fit between them. */
internal fun revealDelta(start: Float, end: Float, viewport: Float, before: Float = 0f, after: Float = 0f): Float {
    val fits = end - start <= viewport - before - after
    val top = if (fits) before else 0f
    val bottom = if (fits) viewport - after else viewport
    return when {
        viewport <= 0f || (start <= top && end >= bottom) -> 0f
        start < top -> start - top
        end > bottom -> end - bottom
        else -> 0f
    }
}
