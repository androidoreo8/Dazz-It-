package app.dazzit.player.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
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
        val won = initial.finish(won = true, stepIndex = 2, stepCount = 6)

        assertEquals(1, won.rounds)
        assertEquals(1, won.correct)
        assertEquals(1, won.streak)
        assertEquals(1, won.bestStreak)
        assertEquals(listOf(3), won.history)
        assertTrue(won.score > 0)

        assertNotSame(initial, won)
        assertEquals(0, initial.rounds)
        assertEquals(0, initial.correct)
        assertEquals(0, initial.streak)
        assertEquals(0, initial.bestStreak)
        assertEquals(0, initial.score)
        assertTrue(initial.history.isEmpty())
    }

    @Test
    fun earlierWinScoresMoreThanLaterWin() {
        val early = IzSession().finish(won = true, stepIndex = 0, stepCount = 6)
        val late = IzSession().finish(won = true, stepIndex = 5, stepCount = 6)

        assertTrue(early.score > late.score)
        assertEquals(listOf(1), early.history)
        assertEquals(listOf(6), late.history)
    }

    @Test
    fun consecutiveWinsRewardStreakAndMissResetsIt() {
        val first = IzSession().finish(won = true, stepIndex = 1, stepCount = 6)
        val second = first.finish(won = true, stepIndex = 1, stepCount = 6)

        assertEquals(2, second.rounds)
        assertEquals(2, second.correct)
        assertEquals(2, second.streak)
        assertEquals(2, second.bestStreak)
        assertTrue(second.score - first.score > first.score)
        assertEquals(listOf(2, 2), second.history)

        val missed = second.finish(won = false, stepIndex = 3, stepCount = 6)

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

        val rebuilt = missed.finish(won = true, stepIndex = 1, stepCount = 6)
        assertEquals(1, rebuilt.streak)
        assertEquals(2, rebuilt.bestStreak)
        assertEquals(3, rebuilt.correct)
        assertEquals(first.score, rebuilt.score - missed.score)
        assertEquals(listOf(2, 2, 0, 2), rebuilt.history)
    }

    @Test
    fun winningStepIsClampedAndMissRecordsZero() {
        val start = IzSession()

        assertEquals(listOf(1), start.finish(won = true, stepIndex = -4, stepCount = 6).history)
        assertEquals(listOf(6), start.finish(won = true, stepIndex = 99, stepCount = 6).history)
        assertEquals(listOf(1), start.finish(won = true, stepIndex = 0, stepCount = 0).history)
        assertEquals(listOf(0), start.finish(won = false, stepIndex = 2, stepCount = 6).history)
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
    fun scoreFollowsExactBaseTimesStreakFormula() {
        var session = IzSession()
        repeat(5) {
            session = session.finish(won = true, stepIndex = 0, stepCount = 6)
        }
        assertEquals(90, session.score)
        assertEquals(5, session.bestStreak)
        assertEquals(listOf(1, 1, 1, 1, 1), session.history)

        val mixed = IzSession()
            .finish(won = true, stepIndex = 5, stepCount = 6)
            .finish(won = true, stepIndex = 0, stepCount = 6)
        assertEquals(13, mixed.score)
    }

    @Test
    fun scoreSaturatesInsteadOfOverflowing() {
        val hugeStep = IzSession(streak = 1)
            .finish(won = true, stepIndex = 0, stepCount = Int.MAX_VALUE)
        assertEquals(Int.MAX_VALUE, hugeStep.score)
        assertEquals(2, hugeStep.streak)
        assertEquals(2, hugeStep.bestStreak)

        val nearMax = IzSession(score = Int.MAX_VALUE - 2)
            .finish(won = true, stepIndex = 0, stepCount = 6)
        assertEquals(Int.MAX_VALUE, nearMax.score)
    }

    @Test
    fun extremeStepIndexClampsWithoutOverflow() {
        val start = IzSession()
        val maxIdx = start.finish(won = true, stepIndex = Int.MAX_VALUE, stepCount = 6)
        val minIdx = start.finish(won = true, stepIndex = Int.MIN_VALUE, stepCount = 6)
        val negSteps = start.finish(won = true, stepIndex = 3, stepCount = -5)

        assertEquals(listOf(6), maxIdx.history)
        assertEquals(1, maxIdx.score)
        assertEquals(listOf(1), minIdx.history)
        assertEquals(6, minIdx.score)
        assertEquals(listOf(1), negSteps.history)
        assertEquals(1, negSteps.score)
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
