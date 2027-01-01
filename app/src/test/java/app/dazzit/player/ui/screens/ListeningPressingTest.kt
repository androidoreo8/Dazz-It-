package app.dazzit.player.ui.screens

import app.dazzit.player.data.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ListeningPressingTest {
    private val date = LocalDate.of(2026, 12, 31)
    private val song = TrackStatSummary("private-id", "Test Orbit", "Test Trio", "Secret album",
        "FLAC", true, 48000, 24, 2, 120000)
    private val stats = DazzWazzItSummary(totalPlays = 2, totalListeningMs = 120000,
        topTracks = listOf(song), topArtists = listOf(ArtistStatSummary("Test Trio", 2, 120000)), topCodec = "FLAC")

    @Test fun sleeveCountersUseTotalsInsteadOfTheShortRankings() {
        val sleeve = listeningPressing(stats.copy(totalPlays = 90, uniqueTracksCount = 45,
            uniqueArtistsCount = 14), "Year", date, false)
        assertEquals(90, sleeve.plays)
        assertEquals(45, sleeve.trackCount)
        assertEquals(14, sleeve.artistCount)
        assertFalse(sleeve.toString().contains("Orbit"))
    }

    @Test fun hiddenNamesNeverReachTheRenderer() {
        val sleeve = listeningPressing(stats, "All-Time", date, false)
        assertEquals("2m", sleeve.duration)
        assertEquals("FLAC", sleeve.format)
        assertFalse(sleeve.toString().contains("Test"))
        assertTrue(sleeve.edition.contains(date.toString()))
    }

    @Test fun explicitNamesStillExcludePathsAndIdentifiers() {
        val named = listeningPressing(stats.copy(topTracks = listOf(song,
            song.copy(title = "content://private"), song.copy(title = "/storage/sample"))), "Year", date, true)
        assertEquals(listOf("Test Orbit", "Withheld", "Withheld"), named.tracks)
        assertEquals(listOf("Test Trio"), named.artists)
        assertFalse(named.toString().contains("private"))
        assertFalse(named.toString().contains("Secret"))
    }

    @Test fun optInStillOmitsRelativePathsAndSingleSlashUris() {
        val tracks = listOf("private/track.flac", "file:/storage/private", "mailto:private").map { song.copy(title = it) }
        val model = listeningPressing(stats.copy(topTracks = tracks), "Year", date, true)
        assertEquals(List(3) { "Withheld" }, model.tracks)
    }

    @Test fun missingHistoryAndCountersOnlyAreDistinct() {
        val blank = listeningPressing(DazzWazzItSummary(), "Year", date, false)
        assertTrue(blank.empty)
        val partial = listeningPressing(DazzWazzItSummary(totalPlays = 1, topCodec = "custom"), "Year", date, true)
        assertFalse(partial.empty)
        assertEquals("Time unavailable", partial.duration)
        assertEquals("Not recorded", partial.format)
        assertEquals(listOf("Not recorded"), partial.tracks)
    }
}
