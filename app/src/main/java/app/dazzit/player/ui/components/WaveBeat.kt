package app.dazzit.player.ui.components

import androidx.compose.runtime.compositionLocalOf
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.ui.screens.RhythmGrid
import kotlin.math.exp

/** True while a song plays and the listener wants the background waves to follow it. */
internal val LocalWavesFollowMusic = compositionLocalOf { false }

/**
 * Lets the music breathe through the silk. It listens to the app's own output level, so streams work too and no
 * song needs preparing first. An unclear beat fades back to the calm drift instead of pulsing at the wrong time.
 */
internal class WaveBeat {
    private val grid = RhythmGrid()
    private var clockMs = 0.0
    private var beats = 0.0

    /** How sure the beat is, 0 to 1. Everything that pulses is scaled by this. */
    var trust = 0f
        private set

    /** How full the music is, 0 to 1. Changes over a second or two. */
    var fullness = 0f
        private set

    /** Flow speed, where 1 is the calm drift. */
    var flow = 1f
        private set

    /** Light on the crests: up on the beat, gone before the next one. */
    val glow: Float
        get() = trust * beatGlow((beats % 1.0).toFloat())

    fun step(seconds: Float, following: Boolean) =
        step(seconds, if (following) LiveAudioTelemetryBus.currentRmsLevel() else 0f, following)

    internal fun step(seconds: Float, level: Float, following: Boolean) {
        val dt = seconds.coerceIn(0f, 0.1f)
        if (dt == 0f) return
        if (following) {
            clockMs += dt * 1000.0
            beats = (grid.advance(clockMs.toLong(), level) / 500.0).coerceAtLeast(beats)
        } else {
            beats += dt * 1000.0 / grid.period
        }
        val sure = if (following && level > 0f) ((grid.onsetConfidence - 0.35f) / 0.25f).coerceIn(0f, 1f) else 0f
        val full = if (following) (grid.energyEnvelope / 0.28f).coerceIn(0f, 1f) else 0f
        trust = trust.toward(sure, dt, 0.7f)
        fullness = fullness.toward(full, dt, 1.4f)
        val tempo = (grid.currentBpm / 105f).coerceIn(0.7f, 1.6f)
        flow = flow.toward(1f + (tempo - 1f) * trust, dt, 2f)
    }

    /** Height of the swell crossing the screen at [x] (0 to 1). One sets off on every beat and takes two to cross. */
    fun swell(x: Float): Float {
        if (trust < 0.01f) return 0f
        val now = (beats % 1.0).toFloat()
        return trust * (swellAt(x, now / 2f) + swellAt(x, (now + 1f) / 2f))
    }

    private fun Float.toward(target: Float, dt: Float, seconds: Float) = this + (target - this) * (1f - exp(-dt / seconds))
}

/** Quick to rise, slow to fade, and dark again at both ends of the beat. */
internal fun beatGlow(phase: Float): Float = (phase / 0.1f).coerceIn(0f, 1f) * exp(-3.6f * phase) * (1f - phase)

/** A soft bump whose centre moves from edge to edge as [life] goes from 0 to 1, rising and sinking on the way. */
internal fun swellAt(x: Float, life: Float): Float {
    val away = (x - (life * 1.3f - 0.15f)) / 0.16f
    return exp(-away * away) * 4f * life * (1f - life)
}
