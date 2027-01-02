package app.dazzit.player.dap

// Pure rules of the wheel layout. No Android types, so they are unit tested directly.

internal const val WHEEL_LAYOUT = "wheel_layout"
internal const val WHEEL_HINT_SEEN = "wheel_hint_seen"
/** Set once the wheel has been seen to send D-pad keys, so volume keys can stay volume. */
internal const val WHEEL_IS_DPAD = "wheel_is_dpad"

internal enum class WheelLayout(val label: String) { AUTO("Auto"), ON("On"), OFF("Off") }

internal enum class PlayerStartFocus { PLAY, FALLBACK, NONE }

/** Only wheel/key navigation requests focus on open; Play wins before any fallback control. */
internal fun requestInitialPlayerFocus(
    usingKeys: Boolean,
    requestPlay: () -> Boolean,
    requestFallback: () -> Boolean,
): PlayerStartFocus = when {
    !usingKeys -> PlayerStartFocus.NONE
    requestPlay() -> PlayerStartFocus.PLAY
    requestFallback() -> PlayerStartFocus.FALLBACK
    else -> PlayerStartFocus.NONE
}

/** Auto is for a small portrait player with wheel keys switched on. */
internal fun wheelLayoutOn(choice: String?, keys: Boolean, widthDp: Int, heightDp: Int): Boolean =
    when (choice) {
        WheelLayout.ON.name -> true
        WheelLayout.OFF.name -> false
        else -> keys && heightDp >= widthDp && widthDp <= 420 && heightDp <= 600
    }

/** Wheel events older than this are dropped, so a busy moment never leaves keys queued. */
internal const val WHEEL_STALE_MS = 350L

/** Turns a burst of detents into longer steps and, near full speed, into letter jumps. */
internal class WheelAccel(private val maxGapMs: Long = 110L) {
    private var last = 0L
    private var direction = 0
    var streak = 0
        private set

    fun record(timeMs: Long, turn: Int): Int {
        val same = streak > 0 && turn == direction && timeMs - last in 0..maxGapMs
        streak = if (same) streak + 1 else 1
        last = timeMs
        direction = turn
        return when {
            streak <= 4 -> 1
            streak <= 9 -> 2
            else -> 4
        }
    }

    val lettering: Boolean get() = streak >= 10

    fun reset() {
        streak = 0
    }
}

/** The highlight follows its item through a reload or sort, else stays at the same position. */
internal fun restoreIndex(keys: List<String>, key: String?, index: Int): Int {
    if (keys.isEmpty()) return 0
    if (keys.getOrNull(index) == key) return index
    val found = if (key == null) -1 else keys.indexOf(key)
    return if (found >= 0) found else index.coerceIn(0, keys.lastIndex)
}

/** The first row to scroll to so [index] is fully visible, or null when it already is. */
internal fun scrollTarget(index: Int, first: Int, firstOffset: Int, visible: Int): Int? {
    val rows = visible.coerceAtLeast(1)
    return when {
        index < first || (index == first && firstOffset > 0) -> index
        index >= first + rows -> index - rows + 1
        else -> null
    }
}

/** A text field typed with the wheel. */
internal data class LetterPicker(val text: String = "", val cursor: Int = FIRST_LETTER, val upper: Boolean = false) {
    val key: String get() = shown(cursor)

    fun shown(at: Int): String {
        val raw = KEYS[at.mod(KEYS.size)]
        return if (upper && raw.length == 1) raw.uppercase() else raw
    }

    fun turn(steps: Int) = copy(cursor = (cursor + steps).mod(KEYS.size))
    fun delete() = copy(text = text.dropLast(1))
    fun space() = copy(text = "$text ")

    /** Null means the person chose Done. */
    fun press(): LetterPicker? = when (val pressed = KEYS[cursor]) {
        DONE -> null
        DELETE -> delete()
        SPACE -> space()
        SHIFT -> copy(upper = !upper)
        else -> copy(text = text + if (upper) pressed.uppercase() else pressed)
    }

    companion object {
        const val DONE = "Done"
        const val DELETE = "Delete"
        const val SPACE = "Space"
        const val SHIFT = "Shift"
        val KEYS: List<String> = listOf(DONE, DELETE, SPACE, SHIFT) +
            "abcdefghijklmnopqrstuvwxyz0123456789.-_'&@/:?=#%+!,()".map { it.toString() }
        const val FIRST_LETTER = 4
    }
}

/** The key map in words, shown once in the wheel layout and again in its settings. */
internal val WHEEL_HELP = listOf(
    "Wheel" to "Move. Turn fast to jump",
    "Play" to "Select or open",
    "Hold Play" to "Item menu",
    "Back" to "Back",
    "Hold Back" to "Now Playing or start",
    "Previous or Next" to "Change song",
    "Hold Previous or Next" to "Seek 10 s",
    "Sliders" to "Select, turn, select",
)
