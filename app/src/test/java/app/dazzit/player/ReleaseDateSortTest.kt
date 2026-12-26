package app.dazzit.player

import app.dazzit.player.core.ReleaseDateSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseDateSortTest {
    private data class Item(val title: String, val releaseDate: String?)

    @Test fun parsesFullPartialYearAndTimestampDates() {
        assertEquals(20240315, ReleaseDateSort.parseSortKey("2024-03-15"))
        assertEquals(20240315, ReleaseDateSort.parseSortKey("  2024-03-15  "))
        assertEquals(20240300, ReleaseDateSort.parseSortKey("2024-03"))
        assertEquals(20240000, ReleaseDateSort.parseSortKey("2024"))
        assertEquals(20240315, ReleaseDateSort.parseSortKey("2024-03-15T18:30:00Z"))
        assertEquals(20240315, ReleaseDateSort.parseSortKey("2024-03-15T18:30:00.250+09:00"))
        assertEquals(20240315, ReleaseDateSort.parseSortKey("2024-03-15t00:00z"))
        assertEquals(20240315, ReleaseDateSort.parseSortKey("2024-03-15 12:45:10"))
        assertEquals(20240315, ReleaseDateSort.parseSortKey("2024-03-15Z"))
        assertEquals(20240229, ReleaseDateSort.parseSortKey("2024-02-29"))
        assertEquals(20000229, ReleaseDateSort.parseSortKey("2000-02-29"))
    }

    @Test fun rejectsBlankAndInvalidDates() {
        val invalid = listOf(
            null,
            "",
            "   ",
            "unknown",
            "24",
            "0000",
            "0999",
            "20245",
            "2024-00",
            "2024-13",
            "2024-3",
            "2024-03-00",
            "2024-03-32",
            "2024-04-31",
            "2023-02-29",
            "1900-02-29",
            "2024-02-30",
            "2024-03-15T",
            "2024-03-15 extra",
            "2024-03-15T24:00:00Z",
            "2024-03-15T12:60:00Z",
            "2024-03-15T12:30:60Z",
            "2024T12:00:00Z",
            "2024-03T12:00:00Z",
        )
        for (raw in invalid) {
            assertNull("Expected null for '$raw'", ReleaseDateSort.parseSortKey(raw))
        }
    }

    @Test fun ascendingSortsChronologicallyWithUndatedLastAndTitleTieBreak() {
        val items = listOf(
            Item("No Date B", null),
            Item("Bad Date", "not-a-date"),
            Item("March Mid B", "2024-03-15T23:59:59Z"),
            Item("march mid a", "2024-03-15"),
            Item("March Only", "2024-03"),
            Item("Year Only", "2024"),
            Item("Older", "2023-12-31"),
            Item("Newer", "2025-01-01"),
            Item("No Date A", ""),
        )

        val sorted = items.sortedWith(ReleaseDateSort.ascendingComparator(Item::releaseDate, Item::title))
        assertEquals(
            listOf(
                "Older",
                "Year Only",
                "March Only",
                "march mid a",
                "March Mid B",
                "Newer",
                "Bad Date",
                "No Date A",
                "No Date B",
            ),
            sorted.map(Item::title),
        )
    }

    @Test fun descendingSortsNewestFirstWithUndatedStillLastAndTitleTieBreak() {
        val items = listOf(
            Item("No Date B", null),
            Item("Bad Date", "2024-13-01"),
            Item("March Mid B", "2024-03-15T23:59:59Z"),
            Item("march mid a", "2024-03-15"),
            Item("March Only", "2024-03"),
            Item("Year Only", "2024"),
            Item("Older", "2023-12-31"),
            Item("Newer", "2025-01-01"),
            Item("No Date A", "   "),
        )

        val sorted = items.sortedWith(ReleaseDateSort.descendingComparator(Item::releaseDate, Item::title))
        assertEquals(
            listOf(
                "Newer",
                "march mid a",
                "March Mid B",
                "March Only",
                "Year Only",
                "Older",
                "Bad Date",
                "No Date A",
                "No Date B",
            ),
            sorted.map(Item::title),
        )
    }
}
