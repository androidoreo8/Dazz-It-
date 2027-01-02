package app.dazzit.player

import app.dazzit.player.hardware.*
import org.junit.Assert.*
import org.junit.Test

class EmbeddedLyricsWriteTest {
    private fun ByteArray.containsBytes(bytes: ByteArray) =
        toString(Charsets.ISO_8859_1).contains(bytes.toString(Charsets.ISO_8859_1))

    @Test fun changeAndClearOnlyUnnamedEnglishUslt() {
        fun frame(id: String, body: ByteArray, flag: Byte = 0) =
            id.toByteArray() + int32Be(body.size) + byteArrayOf(0, flag) + body
        val old = frame("USLT", byteArrayOf(3) + "eng\u0000old".toByteArray())
        val french = frame("USLT", byteArrayOf(0) + "fra\u0000bonjour".toByteArray())
        val named = frame("USLT", byteArrayOf(2) + "eng".toByteArray() + "a\u0000b".toByteArray(Charsets.UTF_16BE))
        val timed = frame("SYLT", int32Be(8) + byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0, 0), 1)
        val frames = old + french + named + timed
        val file = "ID3".toByteArray() + byteArrayOf(4, 0, 0) + int32Be(frames.size) + frames + byteArrayOf(-1, -5, -112, 0)
        val edited = AudioTagWriter.patchBytes(file, TagEdit(lyrics = "new"))!!
        val cleared = AudioTagWriter.patchBytes(edited, TagEdit(lyrics = ""))!!
        assertTrue(edited.containsBytes("new".toByteArray(Charsets.UTF_16LE)))
        assertFalse(cleared.containsBytes("new".toByteArray(Charsets.UTF_16LE)))
        for (result in listOf(edited, cleared)) {
            assertFalse(result.containsBytes(old))
            for (frame in listOf(french, named, timed)) assertTrue(result.containsBytes(frame))
        }
    }

    @Test fun vorbisKeepsOtherLyricFieldsAndRefusesAmbiguousEdits() {
        val comments = VorbisComments.empty()
        comments.fields["UNSYNCEDLYRICS"] = mutableListOf("other")
        comments.apply(TagEdit(lyrics = "[00:01]timed"))
        comments.apply(TagEdit(lyrics = "plain"))
        assertEquals(listOf("[00:01]timed"), comments.fields["SYNCEDLYRICS"])
        assertEquals(listOf("other"), comments.fields["UNSYNCEDLYRICS"])
        comments.fields.getValue("LYRICS").add("alternate")
        assertTrue(runCatching { comments.apply(TagEdit(lyrics = "")) }.isFailure)
        assertEquals(listOf("plain", "alternate"), comments.fields["LYRICS"])
    }

    @Test fun flacKeepsOriginalSpellingAndBytesOfAlternateLyrics() {
        fun field(value: String) = int32Le(value.toByteArray().size) + value.toByteArray()
        val alternate = field("Lyrics-fra=Matinée")
        val timed = field("SyncedLyrics=[00:01]one")
        val fields = field("Vendor") + int32Le(3) + alternate + timed + field("LYRICS=old")
        val file = "fLaC".toByteArray() + int32Be(34) + ByteArray(34) +
            int32Be((0x84 shl 24) or fields.size) + fields + byteArrayOf(-1, -8, 1, 2)
        val updated = AudioTagWriter.patchBytes(file, TagEdit(lyrics = "new"))!!
        assertTrue(updated.containsBytes(alternate))
        assertTrue(updated.containsBytes(timed))
        assertTrue(updated.containsBytes(field("LYRICS=new")))
    }

    @Test fun mp4KeepsLocalizedLyrics() {
        val audio = javaClass.getResourceAsStream("/tags/bare_alac.m4a")!!.use { it.readBytes() }
        val original = AudioTagWriter.patchBytes(audio, TagEdit(lyrics = "localized"))!!
        val offset = original.toString(Charsets.ISO_8859_1).indexOf("localized")
        original[offset - 1] = 1 // non-default locale
        val updated = AudioTagWriter.patchBytes(original, TagEdit(lyrics = "default"))!!
        val cleared = AudioTagWriter.patchBytes(updated, TagEdit(lyrics = ""))!!
        assertTrue(updated.containsBytes("default".toByteArray()))
        assertFalse(cleared.containsBytes("default".toByteArray()))
        assertTrue(cleared.containsBytes(int32Be(1) + "localized".toByteArray()))
    }
}
