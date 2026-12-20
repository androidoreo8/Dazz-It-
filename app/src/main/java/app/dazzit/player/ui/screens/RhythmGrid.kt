package app.dazzit.player.ui.screens

import kotlin.math.*

/** Monotone display clock. Neither the decoder's timestamps nor audio samples are changed. */
internal class RhythmGrid(start: Long = 0) {
    private val attacks = LongArray(20)
    private var count = 0
    private var floor = 0f
    private var previous = 0f
    private var last = start
    private var position = start.toDouble()
    private var pull = 0.0
    var period = 500.0
        private set

    fun seek(ms: Long): Long {
        count = 0
        previous = 0f
        floor = 0f
        pull = 0.0
        last = ms
        position = ms * 500.0 / period
        return position.roundToLong()
    }

    fun advance(ms: Long, energy: Float): Long {
        val dt = ms - last
        if (dt !in 0L..500L) return seek(ms)
        last = ms
        val correction = pull.coerceIn(-dt * .14, dt * .14)
        position += dt * 500.0 / period + correction
        pull -= correction
        val rms = if (energy.isFinite()) energy.coerceIn(0f, 1f) else 0f
        if (rms > max(.003f, floor * 1.22f) && rms - previous > max(.002f, floor * .13f) &&
            (count == 0 || ms - attacks[count - 1] >= 145)) {
            attack(ms)
        }
        previous = rms
        floor += (rms - floor) * (dt / 180f).coerceAtMost(1f)
        return position.roundToLong()
    }

    private fun attack(ms: Long) {
        if (count > 0 && ms - attacks[count - 1] > 2000) count = 0
        if (count == attacks.size) {
            attacks.copyInto(attacks, 0, 1)
            count--
        }
        attacks[count++] = ms
        if (count < 4) return
        // Vote over several beat distances so syncopations and missing attacks can coexist.
        var best = 2.35
        var winner = 0.0
        for (i in 0 until count - 1) {
            val gap = ms - attacks[i]
            for (beats in 1..min(8, (gap / 300).toInt())) {
                val candidate = gap.toDouble() / beats
                if (candidate !in 300.0..800.0) continue
                var score = 0.0
                for (j in 0 until count - 1) {
                    val age = ms - attacks[j]
                    val n = round(age / candidate)
                    if (n !in 1.0..10.0) continue
                    val error = abs(age - n * candidate)
                    score += max(0.0, 1 - error / 65) * if (n <= 4) 1.0 else .65
                }
                score -= abs(ln(candidate / period)) * .6
                if (score > best) {
                    best = score
                    winner = candidate
                }
            }
        }
        if (winner == 0.0) return
        period += (winner - period) * if (count <= 6) .75 else .28
        pull = round(position / 500) * 500 - position
    }
}
