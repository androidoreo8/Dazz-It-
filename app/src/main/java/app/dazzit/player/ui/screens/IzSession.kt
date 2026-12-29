package app.dazzit.player.ui.screens

internal const val IZ_ROUNDS_PER_GAME = 5

internal val IZ_SNIPPET_STEPS_MS = listOf(
    10L,
    100L,
    1_000L,
    3_000L,
    5_000L,
    10_000L,
    15_000L,
    20_000L,
    30_000L,
)

internal val IZ_SNIPPET_LABELS = listOf(
    "0.01s",
    "0.1s",
    "1s",
    "3s",
    "5s",
    "10s",
    "15s",
    "20s",
    "30s",
)

internal val IZ_SNIPPET_SHORT_LABELS = listOf(
    ".01s",
    ".1s",
    "1s",
    "3s",
    "5s",
    "10s",
    "15s",
    "20s",
    "30s",
)

/** Weighted base points strongly rewarding sub-second sniper solves across the 9 tiers. */
internal val IZ_TIER_BASE_POINTS = listOf(25, 20, 15, 12, 9, 7, 5, 3, 2)

internal val IZ_GRADE_ORDER = listOf("—", "D", "C", "B", "A", "A+", "S", "S+")

internal fun izBasePointsForStep(stepIndex: Int, stepCount: Int): Long {
    if (stepCount <= 0) return 0L
    val clampedStep = stepIndex.toLong().coerceIn(0L, (stepCount.toLong() - 1L)).toInt()
    if (stepCount == IZ_TIER_BASE_POINTS.size) {
        return IZ_TIER_BASE_POINTS[clampedStep].toLong()
    }
    val winningStep = clampedStep.toLong() + 1L
    return (stepCount.toLong() - winningStep + 1L).coerceAtLeast(1L)
}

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
        val basePoints = izBasePointsForStep(winningStep - 1, totalSteps)
        val roundPoints = if (nextStreak > 0 && basePoints > Long.MAX_VALUE / nextStreak.toLong()) {
            Long.MAX_VALUE
        } else {
            basePoints * nextStreak.toLong()
        }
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

/**
 * Rebalanced 9-tier grade curve (0.01s..30s):
 * - 5/5 at 0.01s or 0.1s hits S+
 * - 5/5 at 1s or 3s hits S
 * - 5/5 at 5s or 10s hits A+
 * - 5/5 at 15s hits A
 * - 5/5 at 20s or 30s lands cleanly in B (respectful, clearly below sniper solves)
 */
internal fun computeIzDazzItGrade(
    correctCount: Int,
    totalAttempts: Int,
    avgStepIndex: Float,
    stepLastIndex: Int = IZ_SNIPPET_STEPS_MS.lastIndex,
): String {
    if (totalAttempts <= 0) return "—"
    val safeLast = stepLastIndex.coerceAtLeast(1).toFloat()
    val accuracy = (correctCount.toFloat() / totalAttempts.toFloat()).coerceIn(0f, 1f)
    val speedBonus = ((safeLast - avgStepIndex) / safeLast).coerceIn(0f, 1f)
    val rating = accuracy * 0.65f + speedBonus * 0.35f
    return when {
        rating >= 0.93f -> "S+"
        rating >= 0.85f -> "S"
        rating >= 0.78f -> "A+"
        rating >= 0.70f -> "A"
        rating >= 0.54f -> "B"
        rating >= 0.38f -> "C"
        else -> "D"
    }
}

internal fun gradeForSession(session: IzSession): String {
    if (session.rounds <= 0) return "—"
    val lastIdx = IZ_SNIPPET_STEPS_MS.lastIndex
    val avgStep = if (session.history.isEmpty()) 0f else {
        session.history.map { step ->
            if (step > 0) (step - 1).coerceIn(0, lastIdx) else lastIdx
        }.average().toFloat()
    }
    return computeIzDazzItGrade(session.correct, session.rounds, avgStep, lastIdx)
}

internal enum class IzCelebrationTier {
    MYTHIC,  // 0.01s
    INSANE,  // 0.1s
    FAST,    // 1s–3s
    MID,     // 5s–10s
    CLUTCH,  // 15s–30s
}

internal fun izCelebrationTierForStep(stepIndex: Int): IzCelebrationTier = when (stepIndex) {
    0 -> IzCelebrationTier.MYTHIC
    1 -> IzCelebrationTier.INSANE
    2, 3 -> IzCelebrationTier.FAST
    4, 5 -> IzCelebrationTier.MID
    else -> IzCelebrationTier.CLUTCH
}

internal enum class IzRecapTier {
    GODLIKE,
    SUB_SECOND_SAVANT,
    PERFECT_SNIPER,
    BUZZER_SWEEP,
    PERFECT,
    GREAT,
    CLUTCH_PARTIAL,
    ZERO,
}

internal data class IzRecapDescriptor(
    val tier: IzRecapTier,
    val title: String,
    val subtitle: String,
    val callout: String? = null,
)

internal fun classifyIzRecap(session: IzSession): IzRecapDescriptor {
    val rounds = session.rounds.coerceAtLeast(session.history.size)
    val correct = session.correct
    val history = session.history
    val sniperCount = history.count { it == 1 || it == 2 }
    val godCount = history.count { it == 1 }
    val clutch30Count = history.count { it == IZ_SNIPPET_STEPS_MS.size }
    val allSolved = rounds > 0 && correct == rounds && history.size == rounds && history.all { it in 1..IZ_SNIPPET_STEPS_MS.size }

    val sniperCallout = when {
        godCount > 0 -> "$godCount × 0.01s godlike hit${if (godCount == 1) "" else "s"}"
        sniperCount > 0 -> "$sniperCount sub-second sniper hit${if (sniperCount == 1) "" else "s"}"
        else -> null
    }

    return when {
        allSolved && history.all { it == 1 } -> IzRecapDescriptor(
            tier = IzRecapTier.GODLIKE,
            title = "0.01s GODLIKE",
            subtitle = "Unbelievable ears — every track nailed in ten milliseconds.",
            callout = "All $rounds at 0.01s",
        )
        allSolved && history.all { it in 1..2 } -> IzRecapDescriptor(
            tier = IzRecapTier.SUB_SECOND_SAVANT,
            title = "SUB-SECOND SAVANT",
            subtitle = "Every single song caught before a second even passed.",
            callout = sniperCallout,
        )
        allSolved && sniperCount > 0 -> IzRecapDescriptor(
            tier = IzRecapTier.PERFECT_SNIPER,
            title = "PERFECT · SNIPER",
            subtitle = "Clean sweep with surgical sub-second reads.",
            callout = sniperCallout,
        )
        allSolved && history.all { it == IZ_SNIPPET_STEPS_MS.size } -> IzRecapDescriptor(
            tier = IzRecapTier.BUZZER_SWEEP,
            title = "BUZZER-BEATER SWEEP",
            subtitle = "Down to the wire every round — and still went $correct/$rounds!",
            callout = "All $rounds at 30s",
        )
        allSolved -> IzRecapDescriptor(
            tier = IzRecapTier.PERFECT,
            title = "PERFECT $correct/$rounds",
            subtitle = "Zero misses across the whole set.",
            callout = if (clutch30Count > 0) "$clutch30Count × 30s clutch" else null,
        )
        correct >= 3 -> IzRecapDescriptor(
            tier = IzRecapTier.GREAT,
            title = "GREAT RUN",
            subtitle = "Solid recall — $correct of $rounds solved.",
            callout = sniperCallout ?: if (clutch30Count > 0) "$clutch30Count × 30s save${if (clutch30Count == 1) "" else "s"}" else null,
        )
        correct >= 1 -> IzRecapDescriptor(
            tier = IzRecapTier.CLUTCH_PARTIAL,
            title = if (clutch30Count > 0) "CLUTCH SAVE" else "NICE CATCH",
            subtitle = "Caught $correct of $rounds — queue another set to dial it in.",
            callout = sniperCallout ?: if (clutch30Count > 0) "$clutch30Count × 30s clutch" else null,
        )
        else -> IzRecapDescriptor(
            tier = IzRecapTier.ZERO,
            title = "TOUGH ROUND",
            subtitle = "0/$rounds this time — even audiophiles get stumped.",
            callout = null,
        )
    }
}

internal enum class IzDailyAttemptState {
    NOT_STARTED,
    IN_PROGRESS,
    COMPLETED,
    FORFEITED;

    companion object {
        fun fromStored(raw: String?): IzDailyAttemptState =
            entries.firstOrNull { it.name == raw } ?: NOT_STARTED
    }
}

internal data class IzDailyCheckResult(
    val state: IzDailyAttemptState,
    val didForfeitOnReopen: Boolean,
    val canRecordScore: Boolean,
    val notice: String? = null,
)

internal object IzDailyAttemptPolicy {
    const val FORFEIT_NOTICE =
        "Daily run forfeited — practice plays won't record a score."
    const val COMPLETED_NOTICE =
        "Today's scored Daily is complete — replays are unscored practice."

    fun resolveForLobby(
        storedDate: String?,
        storedState: IzDailyAttemptState,
        todayKey: String,
    ): IzDailyCheckResult {
        if (storedDate != todayKey) {
            return IzDailyCheckResult(
                state = IzDailyAttemptState.NOT_STARTED,
                didForfeitOnReopen = false,
                canRecordScore = true,
                notice = null,
            )
        }
        return when (storedState) {
            IzDailyAttemptState.NOT_STARTED -> IzDailyCheckResult(
                state = IzDailyAttemptState.NOT_STARTED,
                didForfeitOnReopen = false,
                canRecordScore = true,
                notice = null,
            )
            IzDailyAttemptState.IN_PROGRESS -> IzDailyCheckResult(
                state = IzDailyAttemptState.FORFEITED,
                didForfeitOnReopen = true,
                canRecordScore = false,
                notice = FORFEIT_NOTICE,
            )
            IzDailyAttemptState.COMPLETED -> IzDailyCheckResult(
                state = IzDailyAttemptState.COMPLETED,
                didForfeitOnReopen = false,
                canRecordScore = false,
                notice = COMPLETED_NOTICE,
            )
            IzDailyAttemptState.FORFEITED -> IzDailyCheckResult(
                state = IzDailyAttemptState.FORFEITED,
                didForfeitOnReopen = false,
                canRecordScore = false,
                notice = FORFEIT_NOTICE,
            )
        }
    }

    fun beginAttempt(
        storedDate: String?,
        storedState: IzDailyAttemptState,
        todayKey: String,
    ): Pair<IzDailyAttemptState, Boolean> {
        val resolved = resolveForLobby(storedDate, storedState, todayKey)
        return if (resolved.canRecordScore) {
            IzDailyAttemptState.IN_PROGRESS to true
        } else {
            resolved.state to false
        }
    }

    fun confirmExit(
        currentState: IzDailyAttemptState,
        isDailyMode: Boolean,
        isScoredRun: Boolean,
    ): IzDailyAttemptState =
        if (isDailyMode && isScoredRun && currentState == IzDailyAttemptState.IN_PROGRESS) {
            IzDailyAttemptState.FORFEITED
        } else {
            currentState
        }

    fun completeAttempt(
        currentState: IzDailyAttemptState,
        isDailyMode: Boolean,
        isScoredRun: Boolean,
    ): IzDailyAttemptState =
        if (isDailyMode && isScoredRun && currentState == IzDailyAttemptState.IN_PROGRESS) {
            IzDailyAttemptState.COMPLETED
        } else {
            currentState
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
