package app.dazzit.player

import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.OnlineMetadataCandidate
import app.dazzit.player.ui.screens.VisualizerClock
import app.dazzit.player.ui.screens.firstAt
import org.junit.Assert.*
import org.junit.Test

class LibraryImportAndTimingTest {
    @Test fun playlistsAreNotIndividualTracks() {
        assertFalse(LibraryScanner.isAudioFile("audio/x-mpegurl", "list"))
        assertFalse(LibraryScanner.isAudioFile("audio/mpeg", "Tracks.M3U8"))
        assertTrue(LibraryScanner.isAudioFile("audio/flac", "track"))
    }

    @Test fun autoTaggingRequiresEvidence() {
        val a = OnlineMetadataCandidate("Record", "Test Artist", "Album", null, 180000L, "test")
        fun matches(ms: Long, vararg candidates: OnlineMetadataCandidate) =
            MetadataAndArtResolver.automaticMatches("Record", "", ms, candidates.toList())
        assertTrue(matches(0, a).isEmpty())
        assertTrue(matches(120000, a).isEmpty())
        assertTrue(matches(180000, a.copy(title = "Records")).isEmpty())
        assertTrue(matches(180000, a, a.copy(artist = "Other")).isEmpty())
        assertEquals(listOf(a), matches(179999, a))
    }

    @Test fun frameClockCarriesFractionalMilliseconds() {
        for (fps in listOf(60, 90, 120, 144)) {
            val clock = VisualizerClock()
            assertEquals(1000L, (0..fps).sumOf { clock.advance(it * 1000000000L / fps) })
        }
    }

    @Test fun timelineIncludesSimultaneousEventsAndHandlesSeeks() {
        val times = listOf(1L, 2L, 2L, 10L)
        assertEquals(4, times.firstAt(11) { it })
        assertEquals(1, times.firstAt(2) { it })
        assertEquals(0, times.firstAt(0) { it })
    }
}
