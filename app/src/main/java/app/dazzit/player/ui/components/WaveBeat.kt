package app.dazzit.player.ui.components

import androidx.compose.runtime.compositionLocalOf
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.ui.screens.RhythmGrid
import kotlin.math.exp
import kotlin.math.pow

/** True while a song plays and the listener wants the background waves to follow it. */
internal val LocalWavesFollowMusic = compositionLocalOf { false }

/**
 * Lets the music breathe through the silk. It follows the bass of the app's own output, so every swell starts on a
 * hit that can be heard, streams work too and no song needs preparing first. Music without hits keeps the calm drift.
 */
internal class WaveBeat {
    private val display = LiveAudioTelemetryBus.Display(8, 20_000f)
    private val grid = RhythmGrid()
    private var clockMs = 0.0
    private var usual = 0f
    private var sinceHit = 1f
    private val lives = FloatArray(4) { 1f }
    private val sizes = FloatArray(4)

    /** Light on the crests: up on a hit, gone soon after. */
    var glow = 0f
        private set

    /** How full the music is, 0 to 1. Changes over a second or two. */
    var fullness = 0f
        private set

    /** The sea itself: 0 is a still night, 1 a full swell. It is slow to build and slower to lie down. */
    var storm = 0f
        private set

    /** The wind on it: short ripples that come first when a song starts and go first when it stops. */
    var wind = 0f
        private set

    /** Flow speed, where 1 is the calm drift. */
    var flow = 1f
        private set

    fun step(seconds: Float, following: Boolean) {
        if (!following) return step(seconds, 0f, 0f, false)
        val frame = LiveAudioTelemetryBus.readFrame(display)
        // The two lowest bands end near 110 Hz, where kicks and bass notes live.
        val bass = if (frame.isActive) amplitude(display.bins[0]) + amplitude(display.bins[1]) else 0f
        step(seconds, LiveAudioTelemetryBus.currentRmsLevel(), bass, true)
    }

    internal fun step(seconds: Float, level: Float, bass: Float, following: Boolean) {
        val dt = seconds.coerceIn(0f, 0.1f)
        if (dt == 0f) return
        for (i in lives.indices) lives[i] = (lives[i] + dt / SWELL_SECONDS).coerceAtMost(1f)
        sinceHit += dt
        glow *= exp(-dt / 0.19f)
        val punch = if (bass > 0.004f) ((bass / usual.coerceAtLeast(0.002f) - 1.2f) / 0.8f).coerceIn(0f, 1f) else 0f
        if (punch > 0.12f && sinceHit > 0.24f) {
            sinceHit = 0f
            var oldest = 0
            for (i in lives.indices) if (lives[i] > lives[oldest]) oldest = i
            lives[oldest] = 0f
            sizes[oldest] = 0.45f + 0.55f * punch
        }
        if (sinceHit < 0.12f) glow = maxOf(glow, 0.45f + 0.55f * punch)
        usual = usual.toward(bass, dt, 0.35f)
        if (following) {
            clockMs += dt * 1000.0
            grid.advance(clockMs.toLong(), bass.coerceIn(0f, 1f))
        }
        val sure = if (following && level > 0f) ((grid.onsetConfidence - 0.3f) / 0.3f).coerceIn(0f, 1f) else 0f
        fullness = fullness.toward(if (following) (level / 0.28f).coerceIn(0f, 1f) else 0f, dt, 1.4f)
        val tempo = (grid.currentBpm / 105f).coerceIn(0.7f, 1.6f)
        val weather = if (following) 0.4f + 0.6f * fullness else 0f
        wind = wind.toward(weather, dt, 1.5f)
        storm = storm.toward(weather, dt, if (weather > storm) 2.6f else 4.5f)
        flow = flow.toward(1f + (tempo - 1f) * sure, dt, 2f)
    }

    /** Speed between [calm] and [full]. It changes as gradually as the sea, never at the press of a button. */
    fun pace(seconds: Float, playing: Boolean, calm: Float, full: Float): Float {
        val target = if (playing) 1f else 0f
        pace = if (pace < 0f) target else pace.toward(target, seconds.coerceIn(0f, 0.1f), if (playing) 2f else 3.2f)
        return (calm + (full - calm) * pace) * (1f + 0.45f * storm) * flow
    }

    private var pace = -1f

    /** Height of the swells crossing the screen at [x] (0 to 1). One sets off on every hit. */
    fun swell(x: Float): Float {
        var height = 0f
        for (i in lives.indices) if (lives[i] < 1f) height += sizes[i] * swellAt(x, lives[i])
        return height
    }

    private fun amplitude(db: Float) = if (db <= -71f) 0f else 10f.pow(db / 20f)

    private fun Float.toward(target: Float, dt: Float, seconds: Float) = this + (target - this) * (1f - exp(-dt / seconds))

    private companion object {
        const val SWELL_SECONDS = 1.1f
    }
}

/** A soft bump whose centre moves from edge to edge as [life] goes from 0 to 1, quick to rise and slow to sink. */
internal fun swellAt(x: Float, life: Float): Float {
    val away = (x - (life * 1.15f - 0.05f)) / 0.16f
    return exp(-away * away) * (life / 0.12f).coerceIn(0f, 1f) * (1f - life)
}
