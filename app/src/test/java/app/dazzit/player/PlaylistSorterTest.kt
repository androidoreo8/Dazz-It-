package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PlaylistSortOption
import app.dazzit.player.core.PlaylistSorter
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistSorterTest {
    private data class Item(
        val id: String,
        val title: String,
        val artist: String? = null,
        val addedAtMs: Long? = null,
        val releaseDate: String? = null,
        val durationMs: Long? = null,
    )

    private fun track(
        id: String,
        title: String,
        artist: String = "Artist",
        addedAtMs: Long = 0L,
        durationMs: Long = 180_000L,
    ) = LibraryTrack(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2),
        durationMs = durationMs,
        bitrateKbps = 900,
        addedAtMs = addedAtMs,
    )

    @Test fun manualPreservesOrReversesInputOrderWithoutMutating() {
        val tracks = listOf(
            track("1", "Zebra"),
            track("2", "alpha"),
            track("3", "Middle"),
        )
        assertEquals(
            listOf("1", "2", "3"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.MANUAL, ascending = true).map(LibraryTrack::id),
        )
        assertEquals(
            listOf("3", "2", "1"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.MANUAL, ascending = false).map(LibraryTrack::id),
        )
        assertEquals(listOf("1", "2", "3"), tracks.map(LibraryTrack::id))
    }

    @Test fun titleSortsCaseInsensitivelyWithBlanksLastInBothDirections() {
        val tracks = listOf(
            track("b1", "   "),
            track("c", "gamma"),
            track("a2", "Alpha"),
            track("a1", "alpha"),
            track("b", " Beta "),
            track("b2", ""),
        )
        assertEquals(
            listOf("a2", "a1", "b", "c", "b1", "b2"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.TITLE, ascending = true).map(LibraryTrack::id),
        )
        assertEquals(
            listOf("c", "b", "a2", "a1", "b1", "b2"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.TITLE, ascending = false).map(LibraryTrack::id),
        )
    }

    @Test fun artistSortsWithTitleTieBreakAndMissingLast() {
        val items = listOf(
            Item("m2", "Zoo", artist = null),
            Item("a2", "zeta", artist = "Abel"),
            Item("a1", "Alpha", artist = "abel"),
            Item("c1", "Solo", artist = "claire"),
            Item("m1", "ant", artist = "  "),
        )
        assertEquals(
            listOf("a1", "a2", "c1", "m1", "m2"),
            sortItems(items, PlaylistSortOption.ARTIST, ascending = true),
        )
        assertEquals(
            listOf("c1", "a1", "a2", "m1", "m2"),
            sortItems(items, PlaylistSortOption.ARTIST, ascending = false),
        )
    }

    @Test fun addedDateTreatsNonPositiveAndNullAsMissingLastWithTitleTieBreak() {
        val tracks = listOf(
            track("u2", "Bravo", addedAtMs = 0L),
            track("u3", "Alpha", addedAtMs = -10L),
            track("t2", "charlie", addedAtMs = 2000L),
            track("t1", "Alpha", addedAtMs = 2000L),
            track("old", "Older", addedAtMs = 1000L),
            track("new", "Newer", addedAtMs = 3000L),
        )
        assertEquals(
            listOf("old", "t1", "t2", "new", "u3", "u2"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.ADDED_DATE, ascending = true).map(LibraryTrack::id),
        )
        assertEquals(
            listOf("new", "t1", "t2", "old", "u3", "u2"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.ADDED_DATE, ascending = false).map(LibraryTrack::id),
        )
    }

    @Test fun releaseDateReusesReleaseDateSortRulesAndMapAdapter() {
        val tracks = listOf(
            track("u1", "No Date B"),
            track("u2", "Bad Date"),
            track("d2", "March B"),
            track("d1", "march a"),
            track("y", "Year Only"),
            track("old", "Older"),
            track("new", "Newer"),
        )
        val dates = mapOf(
            "u2" to "2024-13-01",
            "d2" to "2024-03-15T20:00:00Z",
            "d1" to "2024-03-15",
            "y" to "2024",
            "old" to "2023-12-31",
            "new" to "2025-01-01",
        )
        assertEquals(
            listOf("old", "y", "d1", "d2", "new", "u2", "u1"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.RELEASE_DATE, ascending = true, releaseDateById = dates)
                .map(LibraryTrack::id),
        )
        assertEquals(
            listOf("new", "d1", "d2", "y", "old", "u2", "u1"),
            PlaylistSorter.sort(tracks, PlaylistSortOption.RELEASE_DATE, ascending = false, releaseDateById = dates)
                .map(LibraryTrack::id),
        )
    }

    @Test fun durationTreatsNonPositiveAndNullAsMissingLastWithTitleTieBreak() {
        val items = listOf(
            Item("m2", "Bravo", durationMs = null),
            Item("m1", "alpha", durationMs = 0L),
            Item("m3", "Charlie", durationMs = -500L),
            Item("t2", "zeta", durationMs = 180_000L),
            Item("t1", "Beta", durationMs = 180_000L),
            Item("short", "Short", durationMs = 90_000L),
            Item("long", "Long", durationMs = 300_000L),
        )
        assertEquals(
            listOf("short", "t1", "t2", "long", "m1", "m2", "m3"),
            sortItems(items, PlaylistSortOption.DURATION, ascending = true),
        )
        assertEquals(
            listOf("long", "t1", "t2", "short", "m1", "m2", "m3"),
            sortItems(items, PlaylistSortOption.DURATION, ascending = false),
        )
    }

    @Test fun handlesEmptyAndSingleElementLists() {
        val empty = emptyList<LibraryTrack>()
        val single = listOf(track("only", "Only Track"))
        for (option in PlaylistSortOption.entries) {
            assertEquals(empty, PlaylistSorter.sort(empty, option, ascending = true))
            assertEquals(empty, PlaylistSorter.sort(empty, option, ascending = false))
            assertEquals(single, PlaylistSorter.sort(single, option, ascending = true))
            assertEquals(single, PlaylistSorter.sort(single, option, ascending = false))
        }
    }

    private fun sortItems(
        items: List<Item>,
        option: PlaylistSortOption,
        ascending: Boolean,
    ): List<String> = PlaylistSorter.sortBy(
        items = items,
        option = option,
        ascending = ascending,
        title = Item::title,
        artist = Item::artist,
        addedAtMs = Item::addedAtMs,
        releaseDate = Item::releaseDate,
        durationMs = Item::durationMs,
    ).map(Item::id)
}
