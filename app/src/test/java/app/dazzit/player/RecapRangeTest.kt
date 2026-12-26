package app.dazzit.player

import app.dazzit.player.data.*
import org.junit.Assert.*
import org.junit.Test

class RecapRangeTest {
    private val today = "2026-12-26"
    private val counters = ListeningStatsData(
        totalListeningMs = 600_000L, totalPlays = 10,
        dailyMs = mapOf("2026-12-19" to 480_000L, "2026-12-20" to 120_000L),
        dailyPlays = mapOf("2026-12-19" to 8, "2026-12-20" to 2),
    )

    @Test fun dailyCountersNeverLeakLifetimeTotalsIntoTheWeek() {
        val week = computeRangeSummary(counters, JournalRange.DAYS_7, today)
        assertEquals(2, week.totalMinutes)
        assertEquals(2, week.totalPlays)
        assertEquals(1, week.activeDaysCount)
        assertTrue(week.topTracks.isEmpty())
        assertNull(week.peakHour)
        assertEquals(10, computeRangeSummary(counters, JournalRange.ALL, today).totalMinutes)
    }

    @Test fun yearStartsInJanuaryAndStopsToday() {
        val data = ListeningStatsData(dailyMs = mapOf(
            "2023-12-31" to 60_000L, "2024-01-01" to 120_000L,
            "2024-02-29" to 180_000L, "2024-03-01" to 240_000L,
        ))
        val leapDay = "2024-02-29"
        assertEquals(5, computeRangeSummary(data, JournalRange.YEAR, leapDay).totalMinutes)
        assertEquals(listOf(120_000L, 180_000L),
            buildDailyTrendBars(data, JournalRange.YEAR, leapDay).map { it.listenMs })
    }

    @Test fun partialHistoryMergesPerDayAndRanksOnlyInRange() {
        fun entry(date: String) = ListeningSessionEntry(
            date, date, "Artist", "Album", "FLAC", true, durationMs = 60_000L, dateIso = date,
        )
        val data = counters.copy(playLog = listOf(
            entry("2026-12-19"), entry("2026-12-20"), entry(today), entry("2026-12-27"),
        ))
        val week = computeRangeSummary(data, JournalRange.DAYS_7, today)
        assertEquals(3, week.totalMinutes)
        assertEquals(3, week.totalPlays)
        assertEquals(2, week.activeDaysCount)
        assertEquals(setOf("2026-12-20", today), week.topTracks.map { it.id }.toSet())
    }
}
