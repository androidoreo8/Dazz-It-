package app.dazzit.player

import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.ui.components.lyricPair
import app.dazzit.player.ui.components.translationInputs
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricDisplayTest {
    @Test fun choicesSurviveReload() {
        LyricsWindowStyle.entries.forEach { assertEquals(it, LyricsWindowStyle.fromStoredName(it.name)) }
        MiniLyricsStyle.entries.forEach { assertEquals(it, MiniLyricsStyle.fromStoredName(it.name)) }
        LyricsBehaviorMode.entries.forEach { assertEquals(it, LyricsBehaviorMode.fromStoredName(it.name)) }
        assertEquals(LyricsWindowStyle.APPLE_MUSIC, LyricsWindowStyle.fromStoredName("unknown"))
    }

    @Test fun romanizationIsOptionalAndReversible() {
        assertEquals("original" to "reading", lyricPair("original", "reading", false))
        assertEquals("reading" to "original", lyricPair("original", "reading", true))
        assertEquals("original" to null, lyricPair("original", "original", true))
        assertEquals("original" to null, lyricPair("original", null, true))
    }

    @Test fun repeatedLinesTranslateOnceAndInstrumentalMarkersAreSkipped() {
        assertEquals(listOf("hello", "\u4e16\u754c"),
            translationInputs(listOf("hello", "", "\u266a", "hello", "\u4e16\u754c", "a".repeat(2001))))
    }
}
