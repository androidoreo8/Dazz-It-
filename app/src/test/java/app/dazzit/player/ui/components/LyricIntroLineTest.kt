package app.dazzit.player.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsIntroQuips
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TrackLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricIntroLineTest {
    private fun synced(vararg lines: LyricLine) = TrackLyrics(lines.toList(), isSynced = true, sourceLabel = "test")

    private val song = synced(
        LyricLine(0L, ""),
        LyricLine(8_000L, "First", singerId = "A"),
        LyricLine(12_000L, "Second", singerId = "B"),
    )

    @Test
    fun promptRunsUntilTheFirstSungLine() {
        assertTrue(LyricsIntroQuips.shouldShowPreIntroQuip(song, 0L))
        assertTrue(LyricsIntroQuips.shouldShowPreIntroQuip(song, 7_999L))
        assertFalse(LyricsIntroQuips.shouldShowPreIntroQuip(song, 8_000L))
    }

    @Test
    fun veryShortIntrosAndUnsyncedLyricsGetNoPrompt() {
        val short = synced(LyricLine(LyricsIntroQuips.MIN_INTRO_MS - 1, "Now"))
        assertFalse(LyricsIntroQuips.shouldShowPreIntroQuip(short, 0L))
        assertSame(short, stageLyrics(short, "Wait for it").lyrics)
        val plain = TrackLyrics(listOf(LyricLine(null, "Words")), isSynced = false, sourceLabel = "test")
        assertSame(plain, stageLyrics(plain, "Wait for it").lyrics)
        assertSame(song, stageLyrics(song, null).lyrics)
    }

    @Test
    fun promptIsAnUntimedFirstLineAndTheSongIsUntouched() {
        val staged = stageLyrics(song, "Wait for it")
        assertEquals(listOf("Wait for it", "First", "Second"), staged.lyrics.lines.map { it.text })
        assertNull(staged.lyrics.lines.first().timeMs)
        assertEquals(3, song.lines.size)
        assertEquals("B", duetPartner(staged.lyrics.lines))
    }

    @Test
    fun everyViewOfASongSharesOnePrompt() {
        val first = introQuip("Song", "Artist")
        introQuip("Next", "Artist")
        assertEquals(first, introQuip("Song", "Artist"))
        assertTrue(first in LyricsIntroQuips.allQuips)
    }

    @Test
    fun onlyTheMythicPromptIsGold() {
        assertTrue(isMythicPrompt("Dazz It!", null, synced = true))
        assertFalse(isMythicPrompt("Dazz It!", 8_000L, synced = true))
        assertFalse(isMythicPrompt("Dazz It!", null, synced = false))
        assertFalse(isMythicPrompt("Wait for it", null, synced = true))
        assertEquals(Color.White, lyricInk(false, Color.White))
        assertEquals(MythicGold, lyricInk(true, Color.White))
        assertEquals(MythicGoldOnLight, lyricInk(true, Color(0xFF392317)))
        // An accent ink on a dark stage still gets the bright gold.
        assertEquals(MythicGold, lyricInk(true, Color(0xFF3355DD), neutral = Color.White))
        assertEquals(MythicGold.copy(alpha = .5f).alpha, lyricInk(true, Color.White.copy(alpha = .5f)).alpha, 0f)
        // Readable on the paper style's sheet.
        val paper = Color(0xFFF6EBD7).luminance()
        assertTrue((paper + 0.05f) / (MythicGoldOnLight.luminance() + 0.05f) >= 3f)
    }

    @Test
    fun handsOverToTheFirstLine() {
        val staged = stageLyrics(song, "Wait for it")
        // A blank timing marker during the intro must not move past the prompt.
        assertEquals(0, staged.stagedIndex(LyricsResolver.activeLineIndex(song, 4_000L), waiting = true))
        val first = staged.stagedIndex(LyricsResolver.activeLineIndex(song, 8_000L), waiting = false)
        assertEquals("First", staged.lyrics.lines[first].text)
        assertEquals(-1, staged.stagedIndex(-1, waiting = false))
    }

    @Test
    fun songLineIndicesStayAsTheyWere() {
        val staged = stageLyrics(song, "Wait for it")
        assertEquals(-1, staged.realIndex(0))
        for (real in 1..2) assertEquals(real, staged.realIndex(staged.stagedIndex(real, waiting = false)))
        val untouched = stageLyrics(song, null)
        assertEquals(2, untouched.stagedIndex(2, waiting = false))
        assertEquals(2, untouched.realIndex(2))
    }
}
