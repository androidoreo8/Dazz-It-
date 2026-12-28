package app.dazzit.player.ui.components

import app.dazzit.player.data.LibraryScrollMode
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** Slot a released Discs swipe should settle on. Mirrors the Covers carousel's scroll modes. */
internal fun flowFlingTarget(
    mode: LibraryScrollMode,
    from: Float,
    velocityPx: Float,
    dragPx: Float,
    stepPx: Float,
    active: Int,
    last: Int,
): Int {
    if (last <= 0) return 0
    val speed = if (stepPx > 0f) abs(velocityPx) / stepPx else 0f
    val target = when (mode) {
        LibraryScrollMode.ONE_STEP -> active + when {
            dragPx < -32f || velocityPx < -320f -> 1
            dragPx > 32f || velocityPx > 320f -> -1
            else -> 0
        }
        LibraryScrollMode.FIXED -> from.roundToInt()
        LibraryScrollMode.LINEAR -> (from - sign(velocityPx) * speed * 0.22f).roundToInt()
        LibraryScrollMode.EXPONENTIAL ->
            (from - sign(velocityPx) * (speed * 0.26f + speed.pow(1.42f) * 0.055f)).roundToInt()
    }
    return target.coerceIn(0, last)
}

/** Horizontal placement of a disc [rel] slots from the centre. */
internal fun flowSlotOffset(rel: Float, centerGap: Float, outerStep: Float): Float =
    if (abs(rel) <= 1f) rel * centerGap else sign(rel) * (centerGap + (abs(rel) - 1f) * outerStep)

internal fun flowSlotScale(distance: Float): Float =
    if (distance < 1f) 1f - distance * 0.24f else (0.76f - (distance - 1f) * 0.045f).coerceIn(0.56f, 0.76f)
