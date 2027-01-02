package app.dazzit.player.dap

internal enum class Button(val title: String) {
    UP("Wheel up"), DOWN("Wheel down"), CENTER("Center"), PLAY("Play button"),
    PREVIOUS("Reverse"), NEXT("Forward")
}

internal enum class Action(val label: String) {
    MODE("By mode"), SYSTEM("Android"), EARLIER("Previous item"), LATER("Next item"),
    UP("Up"), DOWN("Down"),
    LEFT("Left"), RIGHT("Right"),
    SELECT("Select"), BACK("Back"), PLAY("Play or pause"),
    PREVIOUS("Previous track"), NEXT("Next track"), REWIND("Back 10 s"), FORWARD("Ahead 10 s"),
    LIKE("Like or unlike"), APPS("Apps"), SWITCH_MODE("Switch key mode"), RADIAL_MENU("Radial menu"),
    NEXT_REGION("Next focus region"), PLAYER_HOME("Player or Home"),
    PLAY_SELECT("Select (play in player)"), ITEM_MENU("Item menu")
}

internal fun legacyPreset(mapping: Map<Button, Action>) = mapping == mapOf(
    Button.UP to Action.UP, Button.DOWN to Action.DOWN, Button.CENTER to Action.SELECT,
    Button.PREVIOUS to Action.BACK, Button.NEXT to Action.APPS, Button.PLAY to Action.PLAY,
)

/** [wheelLayout] is the list presentation, where Previous and Next stay song keys. */
internal fun resolveAction(
    key: Button, mapping: Action, enabled: Boolean, nav: Boolean, reverseWheel: Boolean = false,
    wheelLayout: Boolean = false,
): Action {
    if (mapping != Action.MODE) return mapping
    if (!enabled) return Action.SYSTEM
    if (wheelLayout && nav) when (key) {
        Button.PLAY -> return Action.PLAY_SELECT
        Button.PREVIOUS -> return Action.PREVIOUS
        Button.NEXT -> return Action.NEXT
        else -> Unit
    }
    return when (key) {
        Button.UP, Button.DOWN -> when {
            !nav -> Action.SYSTEM
            (key == Button.UP) != reverseWheel -> Action.EARLIER
            else -> Action.LATER
        }
        Button.CENTER -> if (nav) Action.SELECT else Action.RADIAL_MENU
        Button.PLAY -> Action.PLAY
        Button.PREVIOUS -> if (nav) Action.BACK else Action.PREVIOUS
        Button.NEXT -> if (nav) Action.NEXT_REGION else Action.NEXT
    }
}

internal fun holdAction(
    key: Button, mapping: Action, enabled: Boolean, nav: Boolean, wheelLayout: Boolean = false,
): Action? {
    if (!enabled || mapping == Action.SYSTEM) return null
    // In the wheel layout Back is its own key, so Previous and Next seek when held.
    val browsing = nav && !wheelLayout
    return when (key) {
        Button.CENTER -> Action.RADIAL_MENU
        Button.PLAY -> if (wheelLayout && nav) Action.ITEM_MENU else Action.SWITCH_MODE
        Button.PREVIOUS -> when {
            mapping != Action.MODE -> null
            browsing -> Action.PLAYER_HOME
            else -> Action.REWIND
        }
        Button.NEXT -> when {
            mapping != Action.MODE -> null
            browsing -> Action.APPS
            else -> Action.FORWARD
        }
        else -> null
    }
}

internal fun unlockPocket(key: Button, heldMs: Long): Boolean = key == Button.CENTER && heldMs >= 800L

internal const val AUTO_PLAY_REST_MS = 450L
internal const val LETTER_JUMP_BURST_MIN_ITEMS = 40

internal fun shouldTriggerAutoPlay(
    settledTrackId: String?,
    activeTrackId: String?,
    autoPlayEnabled: Boolean,
    isSingleTrackCategory: Boolean,
): Boolean = autoPlayEnabled && isSingleTrackCategory && !settledTrackId.isNullOrBlank() && settledTrackId != activeTrackId

internal fun distinctLetters(itemLetters: List<Char>): List<Char> =
    itemLetters.distinct()

internal fun jumpToLetterIndex(itemLetters: List<Char>, letter: Char): Int? =
    itemLetters.indexOfFirst { it == letter }.takeIf { it >= 0 }

internal fun nextLetterJumpIndex(itemLetters: List<Char>, currentIndex: Int, direction: Int): Int? {
    if (itemLetters.isEmpty() || direction == 0) return null
    val idx = currentIndex.coerceIn(0, itemLetters.lastIndex)
    val currentLetter = itemLetters[idx]
    val step = if (direction > 0) 1 else -1
    if (step > 0) {
        for (i in (idx + 1) until itemLetters.size) {
            if (itemLetters[i] != currentLetter) return i
        }
        return null
    }
    var prevLetter: Char? = null
    for (i in (idx - 1) downTo 0) {
        if (itemLetters[i] != currentLetter) {
            prevLetter = itemLetters[i]
            break
        }
    }
    return prevLetter?.let { jumpToLetterIndex(itemLetters, it) }
}

internal fun shouldUseLetterJumpBurst(itemCount: Int): Boolean =
    itemCount >= LETTER_JUMP_BURST_MIN_ITEMS

internal class WheelBurstTracker(
    private val minTurns: Int = 5,
    private val maxGapMs: Long = 140L,
) {
    private var lastTimeMs = Long.MIN_VALUE
    private var lastDirection = 0
    private var streak = 0

    fun record(timeMs: Long, direction: Int): Boolean {
        if (direction == 0) {
            reset()
            return false
        }
        val sign = if (direction > 0) 1 else -1
        val consecutive = lastTimeMs != Long.MIN_VALUE && sign == lastDirection && timeMs >= lastTimeMs && timeMs - lastTimeMs <= maxGapMs
        streak = if (consecutive) streak + 1 else 1
        lastDirection = sign
        lastTimeMs = timeMs
        return streak >= minTurns
    }

    fun reset() {
        lastTimeMs = Long.MIN_VALUE
        lastDirection = 0
        streak = 0
    }
}

internal fun nextTarget(current: Int, delta: Int, count: Int): Int? =
    (current + delta).takeIf { it in 0 until count }

internal class SliderAdjustment {
    var active = false
        private set

    fun handle(action: Action, step: (Int) -> Unit, finish: () -> Unit, cancel: () -> Unit = finish): Boolean {
        if (!active && action != Action.SELECT) return false
        when (action) {
            Action.SELECT, Action.BACK -> {
                active = !active
                if (!active) { if (action == Action.BACK) cancel() else finish() }
            }
            Action.EARLIER -> step(1)
            Action.LATER -> step(-1)
            // Previous and Next take big steps while a control is grabbed.
            Action.NEXT -> step(10)
            Action.PREVIOUS -> step(-10)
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
