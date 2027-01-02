package app.dazzit.player.ui.screens

import app.dazzit.player.ui.theme.rubberBandPx
import kotlin.math.abs
import kotlin.math.sign

internal enum class SwipeDirection { LEFT, RIGHT, UP, DOWN }

/**
 * Pure presentation math for every button that carries swipe actions.
 *
 * Distances are in dp and speeds in dp/s, measured from the finger's grab point.
 * The button tracks the finger 1:1 inside the free range and then meets
 * progressive rubber-band resistance. A direction the live [mapped] check
 * rejects never moves the button at all, on that axis.
 */
internal class SwipeButtonGesture(
    private val motionEnabled: Boolean,
    private val mapped: (SwipeDirection) -> Boolean,
) {
    private var originX = 0f
    private var originY = 0f
    private var lastDx = 0f
    private var lastDy = 0f
    private var released = false

    var locked = false
        private set
    var offsetX = 0f
        private set
    var offsetY = 0f
        private set

    fun grab(liveOffsetX: Float, liveOffsetY: Float) {
        originX = if (motionEnabled) liveOffsetX else 0f
        originY = if (motionEnabled) liveOffsetY else 0f
        offsetX = originX
        offsetY = originY
        lastDx = 0f
        lastDy = 0f
        locked = false
        released = false
    }

    fun move(dx: Float, dy: Float) {
        lastDx = dx
        lastDy = dy
        if (maxOf(abs(dx), abs(dy)) > SLOP) locked = true
        offsetX = axis(originX + dx, originX, SwipeDirection.LEFT, SwipeDirection.RIGHT)
        offsetY = axis(originY + dy, originY, SwipeDirection.UP, SwipeDirection.DOWN)
    }

    private fun axis(total: Float, origin: Float, negative: SwipeDirection, positive: SwipeDirection): Float {
        if (!motionEnabled || total == 0f) return 0f
        if (!mapped(if (total > 0f) positive else negative)) return 0f
        val edge = maxOf(FREE_RANGE, origin * total.sign)
        if (abs(total) <= edge) return total
        val band = (MAX_TRAVEL - edge).coerceIn(1f, FREE_RANGE)
        return total.sign * (edge + rubberBandPx(abs(total) - edge, band))
    }

    /** True exactly once per grab, and only after the direction threshold. */
    fun claimRelease(): Boolean {
        if (released || !locked) return false
        released = true
        return true
    }

    /** Release speed handed to the return spring, violent throws softened at the edge. */
    fun returnVelocity(vx: Float, vy: Float): Pair<Float, Float> {
        if (!motionEnabled || !locked) return 0f to 0f
        return axisVelocity(vx, originX + lastDx, SwipeDirection.LEFT, SwipeDirection.RIGHT) to
            axisVelocity(vy, originY + lastDy, SwipeDirection.UP, SwipeDirection.DOWN)
    }

    private fun axisVelocity(v: Float, total: Float, negative: SwipeDirection, positive: SwipeDirection): Float {
        if (v == 0f || total == 0f) return 0f
        if (!mapped(if (total > 0f) positive else negative)) return 0f
        if (abs(v) <= SOFT_LIMIT) return v
        return v.sign * (SOFT_LIMIT + rubberBandPx(abs(v) - SOFT_LIMIT, 340f))
    }

    companion object {
        const val SLOP = 10f
        const val FREE_RANGE = 18f
        const val MAX_TRAVEL = 32f
        const val FLICK = 420f
        private const val SOFT_LIMIT = 600f
    }
}
