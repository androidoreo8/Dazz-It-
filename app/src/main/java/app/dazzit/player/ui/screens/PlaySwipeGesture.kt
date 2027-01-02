package app.dazzit.player.ui.screens

import app.dazzit.player.ui.theme.rubberBandPx
import kotlin.math.abs
import kotlin.math.sign

internal enum class PlaySwipe { NONE, NEXT, PREVIOUS, UP, DOWN }

/** Distances in dp, speeds in dp/s. Only travel since this down can earn another skip. */
internal class PlaySwipeGesture(
    private val motion: Boolean,
    private val canSkip: (Int) -> Boolean,
    private val tick: () -> Unit,
    private val stay: (Int) -> Unit,
) {
    private var origin = 0f
    private var initialIcon = 0f
    private var horizontal = false
    private var travel = 0f
    private var direction = 0
    private var available = false
    private var ticked = false
    var committed = false
        private set
    var offset = 0f
        private set
    var icon = 0f
        private set

    fun grab(liveOffset: Float, liveIcon: Float) {
        origin = if (motion) liveOffset else 0f
        initialIcon = liveIcon
        offset = origin
        icon = initialIcon
        direction = 0
        horizontal = false
        travel = 0f
        available = false
        committed = false
        ticked = false
    }

    fun move(dx: Float, dy: Float) {
        if (!committed && maxOf(abs(dx), abs(dy)) > SLOP) {
            horizontal = abs(dx) >= abs(dy)
            committed = true
        }
        travel = if (horizontal) dx else dy
        icon = initialIcon * (1f - maxOf(abs(dx), abs(dy)) / SLOP).coerceAtLeast(0f)
        if (committed && !horizontal) {
            offset = 0f
            return
        }
        if (committed && abs(dx) > SLOP) {
            val side = if (dx > 0f) 1 else -1
            if (direction != side) {
                direction = side
                available = canSkip(side)
            }
            if (available) {
                icon = side * ((abs(dx) - SLOP) / (DISTANCE - SLOP)).coerceAtMost(1f)
                if (abs(dx) > DISTANCE) tickOnce()
            }
        }
        // Keep a live grab even beyond the free range. An unavailable direction resists
        // immediately after axis lock. Both paths are continuous across the slop boundary.
        if (motion) {
            val x = origin + dx
            val free = if (available || direction == 0) 18f else SLOP
            val edge = maxOf(free, origin * x.sign)
            val band = if (available || direction == 0) (32f - edge).coerceIn(1f, 14f) else 5f
            offset = if (abs(x) <= edge) x else x.sign * (edge + rubberBandPx(abs(x) - edge, band))
        }
    }

    private fun tickOnce() {
        if (!ticked) {
            ticked = true
            tick()
        }
    }

    fun release(vx: Float, vy: Float): PlaySwipe {
        if (!committed) return PlaySwipe.NONE
        committed = false
        val speed = if (horizontal) vx else vy
        if (abs(travel) <= SLOP || (abs(travel) <= DISTANCE && speed * travel.sign <= FLICK)) {
            return PlaySwipe.NONE
        }
        if (!horizontal) return if (travel < 0f) PlaySwipe.UP else PlaySwipe.DOWN
        // A preview can go stale during a hold. The existing transport callbacks still
        // own Previous restarting this track, Repeat One and in-flight deck reversals.
        if (!canSkip(direction)) {
            stay(direction)
            return PlaySwipe.NONE
        }
        tickOnce()
        return if (travel > 0f) PlaySwipe.NEXT else PlaySwipe.PREVIOUS
    }

    /** Limit violent throws at the screen edge; retain the measured velocity for normal releases. */
    fun returnVelocity(vx: Float): Float {
        if (!motion || !horizontal || abs(travel) <= SLOP) return 0f
        if (!available) return rubberBandPx(vx, 160f)
        if (abs(vx) <= 600f) return vx
        return vx.sign * (600f + rubberBandPx(abs(vx) - 600f, 340f))
    }

    companion object {
        private const val SLOP = 10f
        private const val DISTANCE = 26f
        const val FLICK = 420f
    }
}
