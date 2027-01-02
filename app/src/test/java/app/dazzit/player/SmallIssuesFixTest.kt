package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.buildCollectionShareText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmallIssuesFixTest {
    private fun track(id: String, title: String, artist: String = "Artist") =
        LibraryTrack(id, title, artist, "Album", LocalCodec.FLAC, AudioFormat(44_100, 16, 2), 180_000L, 900)

    @Test
    fun collectionShareTextIncludesWholeCollectionAndCapsLongLists() {
        val album = listOf(track("1", "One", "Band"), track("2", "Two", "Band"), track("3", "Three", "Band"))
        val text = buildCollectionShareText("Record", "Band", album)
        assertTrue(text.startsWith("Record — Band\n"))
        assertTrue(text.contains("1. One — Band"))
        assertTrue(text.contains("2. Two — Band"))
        assertTrue(text.contains("3. Three — Band"))

        val big = (1..55).map { track("$it", "Song $it", "") }
        val bigText = buildCollectionShareText("Mix", "", big)
        assertTrue(bigText.contains("50. Song 50"))
        assertFalse(bigText.contains("51. Song 51"))
        assertTrue(bigText.endsWith("…and 5 more"))

        assertEquals("Empty List", buildCollectionShareText("Empty List", "", emptyList()))
    }
}
