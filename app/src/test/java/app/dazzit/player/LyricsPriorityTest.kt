package app.dazzit.player

import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TrackLyrics
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsPriorityTest {
    private fun lyrics(synced: Boolean, words: Boolean = false, shiftMs: Long = 0L) = TrackLyrics(
        lines = listOf("The first line here", "And then a second one", "Closing on the third").mapIndexed { i, text ->
            LyricLine(if (synced) i * 5_000L + shiftMs else null, text)
        },
        isSynced = synced,
        sourceLabel = "test",
        isWordSynced = words,
    )

    @Test fun wordTimingBeatsLineTimingWhichBeatsPlainText() {
        val plain = lyrics(false)
        val line = lyrics(true)
        val word = lyrics(true, words = true)
        assertSame(line, LyricsResolver.betterTimed(plain, line))
        assertSame(word, LyricsResolver.betterTimed(line, word))
        assertSame(line, LyricsResolver.betterTimed(line, plain))
        assertSame(plain, LyricsResolver.betterTimed(null, plain))
        // A tie keeps the lyrics file beside the song ahead of the ones inside it.
        assertSame(line, LyricsResolver.betterTimed(line, lyrics(true)))
    }

    @Test fun onlyBetterTimingForTheSameRecordingReplacesOwnLyrics() {
        assertTrue(LyricsResolver.replaces(lyrics(false), lyrics(true)))
        assertTrue(LyricsResolver.replaces(lyrics(true), lyrics(true, words = true)))
        assertFalse(LyricsResolver.replaces(lyrics(true), lyrics(true, words = true, shiftMs = 30_000L)))
        assertFalse(LyricsResolver.replaces(lyrics(true), lyrics(true)))
        assertFalse(LyricsResolver.replaces(lyrics(false), lyrics(false)))
    }
}
