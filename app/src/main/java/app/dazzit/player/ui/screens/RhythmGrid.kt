package app.dazzit.player.ui.screens

import kotlin.math.*

/**
 * Monotone display clock with widened 50–200 BPM tempo tracking, onset confidence,
 * and smoothed energy gating so slow or quiet intros do not force premature 120 BPM notes.
 * Neither the decoder's timestamps nor audio samples are changed.
 */
internal class RhythmGrid(
    start: Long = 0,
    initialBpm: Float = 120f,
) {
    private val attacks = LongArray(24)
    private var count = 0
    private var floor = 0f
    private var previous = 0f
    private var last = start
    private var position = start.toDouble()
    private var pull = 0.0
    private var initialPeriod = (60_000.0 / initialBpm.coerceIn(50f, 200f).toDouble()).coerceIn(300.0, 1200.0)
    private var activeEnergyMs = 0L

    var period = initialPeriod
        private set

    var onsetConfidence: Float = 0f
        private set

    var energyEnvelope: Float = 0f
        private set

    val currentBpm: Float
        get() = (60_000.0 / period.coerceIn(300.0, 1200.0)).toFloat().coerceIn(50f, 200f)

    fun seek(ms: Long): Long {
        count = 0
        previous = 0f
        floor = 0f
        pull = 0.0
        onsetConfidence = 0f
        energyEnvelope = 0f
        activeEnergyMs = 0L
        last = ms
        position = ms * 500.0 / period
        return position.roundToLong()
    }

    fun setPriorBpm(bpm: Float) {
        val nextPeriod = (60_000.0 / bpm.coerceIn(50f, 200f).toDouble()).coerceIn(300.0, 1200.0)
        initialPeriod = nextPeriod
        if (count < 4) {
            period = nextPeriod
        }
    }

    fun advance(ms: Long, energy: Float): Long {
        val dt = ms - last
        if (dt !in 0L..500L) return seek(ms)
        last = ms
        val correction = pull.coerceIn(-dt * .14, dt * .14)
        position += dt * 500.0 / period + correction
        pull -= correction

        val rms = if (energy.isFinite()) energy.coerceIn(0f, 1f) else 0f
        // Smooth envelope rises steadily and decays calmly to avoid intro jitter
        val envRate = if (rms > energyEnvelope) (dt / 120f) else (dt / 320f)
        energyEnvelope = (energyEnvelope + (rms - energyEnvelope) * envRate.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        if (energyEnvelope > 0.014f) {
            activeEnergyMs += dt
        } else {
            activeEnergyMs = (activeEnergyMs - dt / 2).coerceAtLeast(0L)
        }

        if (rms > max(.003f, floor * 1.22f) && rms - previous > max(.002f, floor * .13f) &&
            (count == 0 || ms - attacks[count - 1] >= 145)
        ) {
            attack(ms)
        } else if (count > 0 && ms - attacks[count - 1] > 2400L) {
            onsetConfidence = (onsetConfidence * 0.92f).coerceAtLeast(0f)
        }
        previous = rms
        floor += (rms - floor) * (dt / 180f).coerceAtMost(1f)
        return position.roundToLong()
    }

    /**
     * Returns true once the track has enough sustained rhythmic energy/confidence to start
     * spawning active visualizer elements without firing prematurely on quiet slow intros.
     */
    fun isRhythmReady(
        elapsedMs: Long,
        introHoldMs: Long,
        minEnergy: Float = 0.014f,
        minConfidence: Float = 0.30f,
    ): Boolean {
        if (elapsedMs < 600L) return false
        val hasSustainedAudio = energyEnvelope >= minEnergy && activeEnergyMs >= 450L
        val lockedBeat = hasSustainedAudio && onsetConfidence >= minConfidence && elapsedMs >= (introHoldMs * 0.55f).toLong()
        val slowWakeFailsafe = hasSustainedAudio && elapsedMs >= introHoldMs + 1800L
        val silentFallback = elapsedMs >= introHoldMs + 4500L
        return lockedBeat || slowWakeFailsafe || silentFallback
    }

    private fun attack(ms: Long) {
        if (count > 0 && ms - attacks[count - 1] > 2600) {
            count = 0
            onsetConfidence *= 0.45f
        }
        if (count == attacks.size) {
            attacks.copyInto(attacks, 0, 1)
            count--
        }
        attacks[count++] = ms
        if (count < 4) return

        // Vote over several beat distances spanning 50–200 BPM (300..1200 ms period).
        var best = 2.25
        var winner = 0.0
        for (i in 0 until count - 1) {
            val gap = ms - attacks[i]
            val maxBeats = min(8, (gap / 300).toInt())
            for (beats in 1..maxBeats) {
                val candidate = gap.toDouble() / beats
                if (candidate !in 300.0..1200.0) continue
                var score = 0.0
                for (j in 0 until count - 1) {
                    val age = ms - attacks[j]
                    val n = round(age / candidate)
                    if (n !in 1.0..10.0) continue
                    val error = abs(age - n * candidate)
                    val tolerance = if (candidate >= 850.0) 85.0 else 68.0
                    score += max(0.0, 1 - error / tolerance) * if (n <= 4) 1.0 else .65
                }
                // Bias mildly toward staying near current period and prior tempo to prevent octave jumps
                val stabilityPenalty = abs(ln(candidate / period)) * .62 + abs(ln(candidate / initialPeriod)) * .22
                score -= stabilityPenalty
                if (score > best) {
                    best = score
                    winner = candidate
                }
            }
        }
        if (winner == 0.0) {
            onsetConfidence = (onsetConfidence * 0.90f).coerceAtLeast(0f)
            return
        }
        val targetConfidence = ((best - 1.5) / 5.5).toFloat().coerceIn(0f, 1f)
        onsetConfidence = (onsetConfidence * 0.55f + targetConfidence * 0.45f).coerceIn(0f, 1f)
        period += (winner - period) * if (count <= 6) .68 else .26
        pull = round(position / 500) * 500 - position
    }
}
