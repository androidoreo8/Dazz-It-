package app.dazzit.player

import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.folderPlaylistId
import app.dazzit.player.ui.screens.playerSwipeDirection
import org.junit.Assert.*
import org.junit.Test

class PlayerRefreshTest {
    @Test fun folderIdsAreStableAndSeparateSameNamedFolders() {
        assertEquals(folderPlaylistId("a/rock"), folderPlaylistId("a/rock"))
        assertNotEquals(folderPlaylistId("a/rock"), folderPlaylistId("b/rock"))
    }

    @Test fun skipDirectionAndDefaultNavigation() {
        assertEquals(-1, playerSwipeDirection(-100f))
        assertEquals(1, playerSwipeDirection(100f))
        assertEquals(PlayerNavButtonTarget.HOME, PlayerNavButtonTarget.fromStoredName(null))
        assertEquals(PlayerNavButtonTarget.OFF, PlayerNavButtonTarget.fromStoredName("OFF"))
    }

    @Test fun noEarlyLineAcrossInstrumentalGap() {
        val lyrics = TrackLyrics(listOf(LyricLine(1000, "first"), LyricLine(2000, ""),
            LyricLine(4000, "second")), true, "test")
        assertEquals(-1, LyricsResolver.activeLineIndex(lyrics, 999))
        assertEquals(1, LyricsResolver.activeLineIndex(lyrics, 3999))
        assertEquals(2, LyricsResolver.activeLineIndex(lyrics, 4000))
    }
}
