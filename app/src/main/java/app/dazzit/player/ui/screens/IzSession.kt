package app.dazzit.player.ui.screens

internal data class IzSession(
    val rounds: Int = 0,
    val correct: Int = 0,
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val score: Int = 0,
    val history: List<Int> = emptyList(),
) {
    fun finish(won: Boolean, stepIndex: Int, stepCount: Int): IzSession {
        val nextRounds = rounds + 1
        if (!won) {
            return copy(
                rounds = nextRounds,
                streak = 0,
                history = history + 0,
            )
        }

        val totalSteps = stepCount.coerceAtLeast(1)
        val winningStep = (stepIndex.toLong() + 1L)
            .coerceIn(1L, totalSteps.toLong())
            .toInt()
        val nextStreak = streak + 1
        val basePoints = totalSteps - winningStep + 1
        val roundPoints = basePoints.toLong() * nextStreak.toLong()
        val nextScore = (score.toLong() + roundPoints)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        return copy(
            rounds = nextRounds,
            correct = correct + 1,
            streak = nextStreak,
            bestStreak = maxOf(bestStreak, nextStreak),
            score = nextScore,
            history = history + winningStep,
        )
    }
}

private const val DAILY_ORDER_LIMIT = 5

internal fun izDailyOrder(ids: List<String>, day: String): List<String> {
    val ordered = ids.distinct().sorted().toMutableList()
    if (ordered.size <= 1) return ordered.take(DAILY_ORDER_LIMIT)

    var state = stableHash(day)
    for (i in ordered.lastIndex downTo 1) {
        state = state * 1_664_525 + 1_013_904_223
        val j = (state ushr 1) % (i + 1)
        val swap = ordered[i]
        ordered[i] = ordered[j]
        ordered[j] = swap
    }
    return ordered.take(DAILY_ORDER_LIMIT)
}

private fun stableHash(value: String): Int {
    var hash = 0x811c9dc5.toInt() // FNV-1a 32-bit offset basis
    for (ch in value) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    return hash
}
