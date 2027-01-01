package app.dazzit.player.ui.screens

import app.dazzit.player.data.ArtistStatSummary
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.JournalRange
import app.dazzit.player.data.TrackStatSummary
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ListeningPressingTest {
    private val date = LocalDate.of(2026, 12, 31)
    private val song = TrackStatSummary("private-id", "Test Orbit", "Test Trio", "Secret album",
        "FLAC", true, 48000, 24, 2, 120000)
    private val stats = DazzWazzItSummary(totalPlays = 90, totalListeningMs = 120000,
        topTracks = listOf(song), topArtists = listOf(ArtistStatSummary("Test Trio", 2, 120000)), topCodec = "FLAC")

    @Test fun anonymousProofUsesOnlyPublicTotalsAndRange() {
        val first = listeningPressing(stats, JournalRange.ALL, date, false)
        val other = stats.copy(topTracks = listOf(song.copy(title = "Another song")), topArtists = emptyList())
        assertEquals(first, listeningPressing(other, JournalRange.ALL, date, false))
        assertFalse(first.withCovers)
        assertTrue(first.tracks.isEmpty() && first.artists.isEmpty())
        assertEquals("2m", first.duration)
        assertEquals("№ 0090", first.catalogue)
    }

    @Test fun unsafeEntriesAreDroppedFromBothListsWithoutPlaceholders() {
        val unsafe = listOf("content://private", "/storage/sample", "track\\file", "private/track.flac",
            "file:/storage/private", "mailto:private", "sample@home", "listen.example.net", "https:example",
            "sample＠home", "home%2Ftrack", "private-id", "My Player", "AA:BB:CC:DD:EE:FF",
            "b104ff78-1d5c-4e1f-a91f-d087983ace03", "file.flac", "device:ABC", "123456789012345")
        val mixed = stats.copy(
            topTracks = unsafe.map { song.copy(title = it) } +
                song.copy(id = "yt:Az9K9b2WJsZ", title = "Az9K9b2WJsZ") + song,
            topArtists = unsafe.map { ArtistStatSummary(it, 1, 60000) } + stats.topArtists,
        )
        val proof = listeningPressing(mixed, JournalRange.YEAR, date, true, listOf("My Player"))
        assertEquals(listOf("Test Orbit"), proof.tracks)
        assertEquals(listOf("Test Trio"), proof.artists)
        assertTrue(proof.withCovers)
        assertFalse(proof.toString().contains("Secret"))
        assertFalse(proof.toString().contains("private"))
        assertFalse(proof.toString().contains("FLAC"))
    }

    @Test fun everyPrintedFieldIsFreeOfDividers() {
        val mixed = stats.copy(
            topTracks = listOf(song.copy(title = "Wind • Rain — Sun | Sky"), song.copy(title = "A/B")),
            topArtists = listOf(ArtistStatSummary("Field·Notes ‒ Duo - Live", 1, 60000)),
        )
        val proof = listeningPressing(mixed, JournalRange.DAYS_7, date, true)
        assertEquals(listOf("Wind Rain Sun Sky"), proof.tracks)
        assertEquals(listOf("Field Notes Duo Live"), proof.artists)
        val printed = proof.tracks + proof.artists + listOf(proof.catalogue, proof.duration)
        printed.forEach { assertFalse(it, Regex("""[/\\•·|\p{Pd}]""").containsMatchIn(it)) }
    }

    @Test fun stableCutsVaryByRangeAndUseTheRankedSongs() {
        val ranked = stats.copy(topTracks = (1..5).map { song.copy(title = "Track $it") })
        val all = JournalRange.entries.map { listeningPressing(ranked, it, date, true) }
        assertEquals(Cut.entries.toSet(), all.map { it.cut }.toSet())
        assertEquals(all.first(), listeningPressing(ranked, JournalRange.DAYS_7, date, true))
        assertNotEquals(all.first().seed, listeningPressing(stats, JournalRange.DAYS_7, date, true).seed)
        assertEquals(listOf("Track 1", "Track 2", "Track 3"), all.first().tracks.take(all.first().sideA))
        assertEquals(listOf("Track 4", "Track 5"), all.first().tracks.drop(all.first().sideA))
    }

    @Test fun openingBelongsToThePeriod() {
        val tomorrow = date.plusDays(1)
        assertEquals(JournalRange.ALL.pressPeriod(date), JournalRange.ALL.pressPeriod(tomorrow))
        assertNotEquals(JournalRange.YEAR.pressPeriod(date), JournalRange.YEAR.pressPeriod(tomorrow))
        assertNotEquals(JournalRange.DAYS_30.pressPeriod(date), JournalRange.DAYS_30.pressPeriod(tomorrow))
    }

    @Test fun emptyPressingsHaveNoInkOrCovers() {
        val blank = listeningPressing(stats.copy(totalPlays = 0, totalListeningMs = 0), JournalRange.YEAR, date, true)
        assertTrue(blank.empty)
        assertFalse(blank.withCovers)
        assertTrue(blank.tracks.isEmpty() && blank.artists.isEmpty())
        assertEquals("", blank.duration)
        assertEquals("", blank.catalogue)
        val partial = listeningPressing(DazzWazzItSummary(totalPlays = 1), JournalRange.YEAR, date, true)
        assertFalse(partial.empty)
        assertEquals("", partial.duration)
    }
}
