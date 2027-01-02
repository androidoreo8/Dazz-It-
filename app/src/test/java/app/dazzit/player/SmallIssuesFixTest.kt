package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.WidditPlayback
import app.dazzit.player.ui.buildCollectionShareText
import app.dazzit.player.ui.screens.resolveStreamInfoRoomBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun streamInfoShowsRoomStateInsteadOfIdleWhileHostingWiddit() {
        val hostingPlaying = resolveStreamInfoRoomBadge(
            outputStatus = OutputStatus.IDLE,
            widditPlayback = WidditPlayback.OFFLINE_HOST,
            dacItSending = true,
            isPlaying = true,
            senderPaused = false,
            senderIdle = false,
        )
        assertEquals("WIDDIT · PLAYING", hostingPlaying?.label)
        assertTrue(hostingPlaying?.active == true)
        assertFalse(hostingPlaying?.label?.contains("BIT-PERFECT", ignoreCase = true) == true)

        assertEquals(
            "WIDDIT · STREAMING",
            resolveStreamInfoRoomBadge(
                OutputStatus.IDLE, WidditPlayback.OFFLINE_HOST, dacItSending = true,
                isPlaying = true, senderPaused = false, senderIdle = false, muteHost = true,
            )?.label,
        )
        assertEquals(
            "WIDDIT · PAUSED",
            resolveStreamInfoRoomBadge(
                OutputStatus.IDLE, WidditPlayback.OFFLINE_HOST, dacItSending = true,
                isPlaying = false, senderPaused = true, senderIdle = false,
            )?.label,
        )
        assertEquals(
            "WIDDIT · HOSTING",
            resolveStreamInfoRoomBadge(
                OutputStatus.IDLE, WidditPlayback.OFFLINE_HOST, dacItSending = true,
                isPlaying = false, senderPaused = false, senderIdle = true,
            )?.label,
        )
        assertEquals(
            "STREAM · SENDING",
            resolveStreamInfoRoomBadge(
                OutputStatus.IDLE, WidditPlayback.SOLO, dacItSending = true,
                isPlaying = true, senderPaused = false, senderIdle = false,
            )?.label,
        )
        // Always defer to real Rust OutputStatus whenever Rust reports a non-IDLE value.
        assertNull(
            resolveStreamInfoRoomBadge(
                OutputStatus.PROCESSING, WidditPlayback.OFFLINE_HOST, dacItSending = true,
                isPlaying = true, senderPaused = false, senderIdle = false,
            ),
        )
        // Solo idle playback keeps the normal IDLE FidelityStatusPill.
        assertNull(
            resolveStreamInfoRoomBadge(
                OutputStatus.IDLE, WidditPlayback.SOLO, dacItSending = false,
                isPlaying = false, senderPaused = false, senderIdle = false,
            ),
        )
    }
}
