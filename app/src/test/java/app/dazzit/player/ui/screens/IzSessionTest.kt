package app.dazzit.player.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IzSessionTest {
    @Test
    fun defaultSessionStartsEmpty() {
        val session = IzSession()

        assertEquals(0, session.rounds)
        assertEquals(0, session.correct)
        assertEquals(0, session.streak)
        assertEquals(0, session.bestStreak)
        assertEquals(0, session.score)
        assertTrue(session.history.isEmpty())
    }

    @Test
    fun winUpdatesSessionWithoutMutatingOriginal() {
        val initial = IzSession()
        val won = initial.finish(won = true, stepIndex = 2, stepCount = 9)

        assertEquals(1, won.rounds)
        assertEquals(1, won.correct)
        assertEquals(1, won.streak)
        assertEquals(1, won.bestStreak)
        assertEquals(listOf(3), won.history)
        assertEquals(15, won.score)

        assertNotSame(initial, won)
        assertEquals(0, initial.rounds)
        assertEquals(0, initial.correct)
        assertEquals(0, initial.streak)
        assertEquals(0, initial.bestStreak)
        assertEquals(0, initial.score)
        assertTrue(initial.history.isEmpty())
    }

    @Test
    fun nineTierPointCurveStrictlyDecreases() {
        assertEquals(9, IZ_SNIPPET_STEPS_MS.size)
        assertEquals(9, IZ_SNIPPET_LABELS.size)
        assertEquals(9, IZ_SNIPPET_SHORT_LABELS.size)
        assertEquals(9, IZ_TIER_BASE_POINTS.size)

        val scores = (0 until 9).map { idx ->
            IzSession().finish(won = true, stepIndex = idx, stepCount = 9).score
        }
        assertEquals(listOf(25, 20, 15, 12, 9, 7, 5, 3, 2), scores)
        for (i in 0 until scores.lastIndex) {
            assertTrue("Expected tier $i (${scores[i]}) > tier ${i + 1} (${scores[i + 1]})", scores[i] > scores[i + 1])
        }
    }

    @Test
    fun consecutiveWinsRewardStreakAndMissResetsIt() {
        val first = IzSession().finish(won = true, stepIndex = 1, stepCount = 9)
        val second = first.finish(won = true, stepIndex = 1, stepCount = 9)

        assertEquals(2, second.rounds)
        assertEquals(2, second.correct)
        assertEquals(2, second.streak)
        assertEquals(2, second.bestStreak)
        assertEquals(20, first.score)
        assertEquals(60, second.score)
        assertEquals(listOf(2, 2), second.history)

        val missed = second.finish(won = false, stepIndex = 3, stepCount = 9)

        assertEquals(3, missed.rounds)
        assertEquals(2, missed.correct)
        assertEquals(0, missed.streak)
        assertEquals(2, missed.bestStreak)
        assertEquals(second.score, missed.score)
        assertEquals(listOf(2, 2, 0), missed.history)

        // The miss did not mutate the previous state.
        assertEquals(2, second.rounds)
        assertEquals(2, second.streak)
        assertEquals(listOf(2, 2), second.history)

        val rebuilt = missed.finish(won = true, stepIndex = 1, stepCount = 9)
        assertEquals(1, rebuilt.streak)
        assertEquals(2, rebuilt.bestStreak)
        assertEquals(3, rebuilt.correct)
        assertEquals(first.score, rebuilt.score - missed.score)
        assertEquals(listOf(2, 2, 0, 2), rebuilt.history)
    }

    @Test
    fun winningStepIsClampedAndMissRecordsZero() {
        val start = IzSession()

        assertEquals(listOf(1), start.finish(won = true, stepIndex = -4, stepCount = 9).history)
        assertEquals(listOf(9), start.finish(won = true, stepIndex = 99, stepCount = 9).history)
        assertEquals(listOf(1), start.finish(won = true, stepIndex = 0, stepCount = 0).history)
        assertEquals(listOf(0), start.finish(won = false, stepIndex = 2, stepCount = 9).history)
    }

    @Test
    fun scoreFollowsWeightedNineTierTimesStreakFormula() {
        var godRun = IzSession()
        repeat(5) {
            godRun = godRun.finish(won = true, stepIndex = 0, stepCount = 9)
        }
        assertEquals(25 * 15, godRun.score)
        assertEquals(5, godRun.bestStreak)
        assertEquals(listOf(1, 1, 1, 1, 1), godRun.history)

        var buzzerRun = IzSession()
        repeat(5) {
            buzzerRun = buzzerRun.finish(won = true, stepIndex = 8, stepCount = 9)
        }
        assertEquals(2 * 15, buzzerRun.score)
        assertTrue(godRun.score > buzzerRun.score * 10)

        // 30s (2 * 1) + 0.01s (25 * 2) = 52
        val mixed = IzSession()
            .finish(won = true, stepIndex = 8, stepCount = 9)
            .finish(won = true, stepIndex = 0, stepCount = 9)
        assertEquals(52, mixed.score)
    }

    @Test
    fun gradeCurveRewardsSniperSolvesOverLateSolves() {
        assertEquals("S+", computeIzDazzItGrade(5, 5, 0f))
        assertEquals("S+", computeIzDazzItGrade(5, 5, 1f))
        assertEquals("S", computeIzDazzItGrade(5, 5, 2f))
        assertEquals("A+", computeIzDazzItGrade(5, 5, 4f))
        assertEquals("A", computeIzDazzItGrade(5, 5, 6f))
        assertEquals("B", computeIzDazzItGrade(5, 5, 8f))
        assertEquals("C", computeIzDazzItGrade(3, 5, 8f))
        assertEquals("D", computeIzDazzItGrade(0, 5, 8f))
        assertEquals("—", computeIzDazzItGrade(0, 0, 0f))

        val godSession = IzSession(rounds = 5, correct = 5, history = listOf(1, 1, 1, 1, 1))
        val buzzerSession = IzSession(rounds = 5, correct = 5, history = listOf(9, 9, 9, 9, 9))
        assertEquals("S+", gradeForSession(godSession))
        assertEquals("B", gradeForSession(buzzerSession))
        assertTrue(IZ_GRADE_ORDER.indexOf(gradeForSession(godSession)) > IZ_GRADE_ORDER.indexOf(gradeForSession(buzzerSession)))
    }

    @Test
    fun recapClassifierCoversAllOutcomeVariations() {
        assertEquals(
            IzRecapTier.GODLIKE,
            classifyIzRecap(IzSession(rounds = 5, correct = 5, history = listOf(1, 1, 1, 1, 1))).tier,
        )
        assertEquals(
            IzRecapTier.SUB_SECOND_SAVANT,
            classifyIzRecap(IzSession(rounds = 5, correct = 5, history = listOf(1, 2, 2, 1, 2))).tier,
        )
        assertEquals(
            IzRecapTier.PERFECT_SNIPER,
            classifyIzRecap(IzSession(rounds = 5, correct = 5, history = listOf(2, 4, 5, 6, 3))).tier,
        )
        assertEquals(
            IzRecapTier.BUZZER_SWEEP,
            classifyIzRecap(IzSession(rounds = 5, correct = 5, history = listOf(9, 9, 9, 9, 9))).tier,
        )
        assertEquals(
            IzRecapTier.PERFECT,
            classifyIzRecap(IzSession(rounds = 5, correct = 5, history = listOf(3, 4, 5, 6, 7))).tier,
        )
        val great = classifyIzRecap(IzSession(rounds = 5, correct = 4, history = listOf(1, 4, 0, 5, 6)))
        assertEquals(IzRecapTier.GREAT, great.tier)
        assertNotNull(great.callout)

        val clutch = classifyIzRecap(IzSession(rounds = 5, correct = 1, history = listOf(0, 0, 9, 0, 0)))
        assertEquals(IzRecapTier.CLUTCH_PARTIAL, clutch.tier)
        assertNotNull(clutch.callout)

        assertEquals(
            IzRecapTier.ZERO,
            classifyIzRecap(IzSession(rounds = 5, correct = 0, history = listOf(0, 0, 0, 0, 0))).tier,
        )
    }

    @Test
    fun dailyAntiCheatPolicyHandlesAllTransitionsAndNextDayReset() {
        val today = "2026-12-29"
        val tomorrow = "2026-12-30"

        // Fresh day
        val fresh = IzDailyAttemptPolicy.resolveForLobby(null, IzDailyAttemptState.NOT_STARTED, today)
        assertEquals(IzDailyAttemptState.NOT_STARTED, fresh.state)
        assertFalse(fresh.didForfeitOnReopen)
        assertTrue(fresh.canRecordScore)
        assertNull(fresh.notice)

        // Begin fresh attempt -> IN_PROGRESS + scored
        val (startedState, isScored) = IzDailyAttemptPolicy.beginAttempt(null, IzDailyAttemptState.NOT_STARTED, today)
        assertEquals(IzDailyAttemptState.IN_PROGRESS, startedState)
        assertTrue(isScored)

        // Force-exit / killed app mid-run -> reopening lobby forfeits immediately
        val reopenedAfterKill = IzDailyAttemptPolicy.resolveForLobby(today, IzDailyAttemptState.IN_PROGRESS, today)
        assertEquals(IzDailyAttemptState.FORFEITED, reopenedAfterKill.state)
        assertTrue(reopenedAfterKill.didForfeitOnReopen)
        assertFalse(reopenedAfterKill.canRecordScore)
        assertNotNull(reopenedAfterKill.notice)

        // Replaying after forfeit is unscored practice
        val (replayState, replayScored) = IzDailyAttemptPolicy.beginAttempt(today, IzDailyAttemptState.FORFEITED, today)
        assertEquals(IzDailyAttemptState.FORFEITED, replayState)
        assertFalse(replayScored)

        // Confirmed manual exit during scored Daily forfeits
        assertEquals(
            IzDailyAttemptState.FORFEITED,
            IzDailyAttemptPolicy.confirmExit(IzDailyAttemptState.IN_PROGRESS, isDailyMode = true, isScoredRun = true),
        )
        // Confirmed manual exit during unscored practice does NOT change state
        assertEquals(
            IzDailyAttemptState.COMPLETED,
            IzDailyAttemptPolicy.confirmExit(IzDailyAttemptState.COMPLETED, isDailyMode = true, isScoredRun = false),
        )
        // Confirmed manual exit during non-daily mode does NOT forfeit
        assertEquals(
            IzDailyAttemptState.IN_PROGRESS,
            IzDailyAttemptPolicy.confirmExit(IzDailyAttemptState.IN_PROGRESS, isDailyMode = false, isScoredRun = true),
        )

        // Completing scored run -> COMPLETED
        assertEquals(
            IzDailyAttemptState.COMPLETED,
            IzDailyAttemptPolicy.completeAttempt(IzDailyAttemptState.IN_PROGRESS, isDailyMode = true, isScoredRun = true),
        )
        // Completing practice after forfeit keeps FORFEITED
        assertEquals(
            IzDailyAttemptState.FORFEITED,
            IzDailyAttemptPolicy.completeAttempt(IzDailyAttemptState.FORFEITED, isDailyMode = true, isScoredRun = false),
        )

        // Replay after completion is unscored practice
        val completedCheck = IzDailyAttemptPolicy.resolveForLobby(today, IzDailyAttemptState.COMPLETED, today)
        assertEquals(IzDailyAttemptState.COMPLETED, completedCheck.state)
        assertFalse(completedCheck.canRecordScore)
        assertNotNull(completedCheck.notice)
        val (postCompleteState, postCompleteScored) = IzDailyAttemptPolicy.beginAttempt(today, IzDailyAttemptState.COMPLETED, today)
        assertEquals(IzDailyAttemptState.COMPLETED, postCompleteState)
        assertFalse(postCompleteScored)

        // Next day cleanly resets even if yesterday was FORFEITED or IN_PROGRESS
        val nextDay = IzDailyAttemptPolicy.resolveForLobby(today, IzDailyAttemptState.FORFEITED, tomorrow)
        assertEquals(IzDailyAttemptState.NOT_STARTED, nextDay.state)
        assertFalse(nextDay.didForfeitOnReopen)
        assertTrue(nextDay.canRecordScore)
        assertNull(nextDay.notice)

        val nextDayAfterStaleProgress = IzDailyAttemptPolicy.resolveForLobby(today, IzDailyAttemptState.IN_PROGRESS, tomorrow)
        assertEquals(IzDailyAttemptState.NOT_STARTED, nextDayAfterStaleProgress.state)
        assertTrue(nextDayAfterStaleProgress.canRecordScore)

        assertEquals(IzDailyAttemptState.NOT_STARTED, IzDailyAttemptState.fromStored("GARBAGE"))
        assertEquals(IzDailyAttemptState.FORFEITED, IzDailyAttemptState.fromStored("FORFEITED"))
    }

    @Test
    fun scoreSaturatesInsteadOfOverflowing() {
        val hugeStep = IzSession(streak = 1)
            .finish(won = true, stepIndex = 0, stepCount = Int.MAX_VALUE)
        assertEquals(Int.MAX_VALUE, hugeStep.score)
        assertEquals(2, hugeStep.streak)
        assertEquals(2, hugeStep.bestStreak)

        val nearMax = IzSession(score = Int.MAX_VALUE - 2)
            .finish(won = true, stepIndex = 0, stepCount = 9)
        assertEquals(Int.MAX_VALUE, nearMax.score)
    }

    @Test
    fun extremeStepIndexClampsWithoutOverflow() {
        val start = IzSession()
        val maxIdx = start.finish(won = true, stepIndex = Int.MAX_VALUE, stepCount = 9)
        val minIdx = start.finish(won = true, stepIndex = Int.MIN_VALUE, stepCount = 9)
        val negSteps = start.finish(won = true, stepIndex = 3, stepCount = -5)

        assertEquals(listOf(9), maxIdx.history)
        assertEquals(2, maxIdx.score)
        assertEquals(listOf(1), minIdx.history)
        assertEquals(25, minIdx.score)
        assertEquals(listOf(1), negSteps.history)
        assertEquals(1, negSteps.score)
    }

    @Test
    fun dailyOrderIsDeterministicDistinctAndLimited() {
        val ids = listOf("a", "b", "c", "d", "e", "f", "g", "h")

        val first = izDailyOrder(ids, "2026-12-26")
        val second = izDailyOrder(ids, "2026-12-26")

        assertEquals(first, second)
        assertEquals(5, first.size)
        assertEquals(5, first.toSet().size)
        assertTrue(ids.containsAll(first))

        val short = izDailyOrder(listOf("b", "a", "b", "c"), "2026-12-26")
        assertEquals(3, short.size)
        assertEquals(setOf("a", "b", "c"), short.toSet())
        assertTrue(izDailyOrder(emptyList(), "2026-12-26").isEmpty())
        assertEquals(listOf("solo"), izDailyOrder(listOf("solo", "solo"), "2026-12-26"))
    }

    @Test
    fun dailyOrderIsIndependentOfInputOrderAndDuplicates() {
        val ids = (1..12).map { "id-$it" }
        val manuallyShuffled = listOf(
            "id-7", "id-2", "id-11", "id-4", "id-9", "id-1",
            "id-12", "id-5", "id-8", "id-3", "id-10", "id-6",
        )

        val expected = izDailyOrder(ids, "day-a")
        assertEquals(expected, izDailyOrder(ids.reversed(), "day-a"))
        assertEquals(expected, izDailyOrder(manuallyShuffled, "day-a"))
        assertEquals(expected, izDailyOrder(manuallyShuffled + manuallyShuffled.take(4), "day-a"))
    }

    @Test
    fun dailyOrderChangesWithDayAndShuffles() {
        val ids = (1..12).map { "track-$it" }
        val base = izDailyOrder(ids, "day-0")
        val variations = (1..31).map { izDailyOrder(ids, "day-$it") }

        assertTrue(variations.any { it != base })
        assertTrue(variations.any { it != ids.take(5) })
        assertEquals(variations, (1..31).map { izDailyOrder(ids, "day-$it") })
    }

    @Test
    fun dailyOrderHandlesFiveItemBoundaryAndUnicodeIds() {
        val five = listOf("id-5", "id-1", "id-4", "id-2", "id-3")
        val fiveResult = izDailyOrder(five, "2026-12-26")
        assertEquals(5, fiveResult.size)
        assertEquals(five.toSet(), fiveResult.toSet())
        assertEquals(fiveResult, izDailyOrder(five.reversed(), "2026-12-26"))

        val unicodeIds = listOf("\u591c", "\uc0ac\ub791", "Caf\u00e9", "\u0130stanbul", "Track-5", "\u30ac", "ti\u1ebfng")
        val first = izDailyOrder(unicodeIds, "2026-12-26")
        assertEquals(5, first.size)
        assertEquals(5, first.toSet().size)
        assertEquals(first, izDailyOrder(unicodeIds.reversed() + unicodeIds.take(2), "2026-12-26"))
    }
}
