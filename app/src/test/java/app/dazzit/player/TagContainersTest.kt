package app.dazzit.player

import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TagEdit
import app.dazzit.player.hardware.mergeNumbering
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Edits short real files made with ffmpeg and checks that the audio comes through unchanged. */
class TagContainersTest {
    @Test fun failedSaveVerifiesRecoveryAndRetainsOriginalIfRestoreAlsoFails() {
        val backup = java.io.File.createTempFile("original", ".bak")
        val patch = java.io.File.createTempFile("edited", ".tmp")
        try {
            val bytes = ByteArray(70001) { it.toByte() }
            backup.writeBytes(bytes)
            patch.writeBytes(byteArrayOf(1, 2, 3))
            for (failRestore in listOf(false, true)) {
                var attempts = 0
                val destination = ByteArrayOutputStream()
                val error = runCatching {
                    AudioTagWriter.overwrite(patch, backup, { destination.toByteArray().inputStream() }) {
                        attempts++
                        destination.reset()
                        if (attempts == 1 || failRestore) object : java.io.OutputStream() {
                            override fun write(b: Int) = throw java.io.IOException("Disk full")
                        } else destination
                    }
                }.exceptionOrNull()
                assertEquals(2, attempts)
                assertTrue(error is java.io.IOException)
                if (failRestore) {
                    assertArrayEquals(bytes, (error as AudioTagWriter.RecoveryRequired).original.readBytes())
                } else assertArrayEquals(bytes, destination.toByteArray())
            }
        } finally {
            backup.delete()
            patch.delete()
        }
    }

    private val lyrics = "[00:01.00]First line\n[00:05.50]Second line"
    private val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(90_000) { (it % 251).toByte() }

    private fun sample(name: String) = javaClass.getResourceAsStream("/tags/$name")!!.readBytes()
    private fun ByteArray.has(text: String) = String(this, Charsets.ISO_8859_1).contains(text)
    private fun edit(name: String, edit: TagEdit) =
        AudioTagWriter.patchBytes(sample(name), edit).also { assertNotNull("$name should be editable", it) }!!

    private fun fullEdit() = TagEdit(title = "New title", albumArtist = "Band", year = "1999", track = 7, lyrics = lyrics, cover = cover)

    private fun mdat(file: ByteArray): ByteArray {
        var pos = 0
        while (pos + 8 <= file.size) {
            val size = java.nio.ByteBuffer.wrap(file, pos, 4).int
            if (String(file, pos + 4, 4, Charsets.ISO_8859_1) == "mdat") return file.copyOfRange(pos + 8, pos + size)
            pos += size
        }
        error("no audio")
    }

    /** Joined packet data of every page after the header packets. */
    private fun oggAudio(file: ByteArray, headerPackets: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = 0
        var packets = 0
        var sequence = 0
        while (pos < file.size) {
            assertEquals("OggS", String(file, pos, 4, Charsets.ISO_8859_1))
            assertEquals(sequence++, java.nio.ByteBuffer.wrap(file, pos + 18, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int)
            val segments = file[pos + 26].toInt() and 0xFF
            val lacing = (0 until segments).map { file[pos + 27 + it].toInt() and 0xFF }
            val body = pos + 27 + segments
            if (packets >= headerPackets) out.write(file, body, lacing.sum()) else packets += lacing.count { it < 255 }
            pos = body + lacing.sum()
        }
        return out.toByteArray()
    }

    private fun assertLyrics(file: ByteArray) {
        val parsed = LyricsResolver.extractEmbeddedLyricsFromStream(file.inputStream())
        assertEquals("Second line", parsed!!.lines[1].text)
    }

    @Test
    fun mp4KeepsAudioAndOtherTags() {
        listOf("song.m4a", "bare_alac.m4a").forEach { name ->
            val edited = edit(name, fullEdit())
            assertArrayEquals(mdat(sample(name)), mdat(edited))
            assertLyrics(edited)
            assertTrue(edited.has("New title"))
            // Taking the cover's place with a small one shrinks the file again, so positions move back too.
            val smaller = AudioTagWriter.patchBytes(edited, TagEdit(cover = cover.copyOf(40)))!!
            assertArrayEquals(mdat(sample(name)), mdat(smaller))
            assertTrue(smaller.size < edited.size)
        }
        assertTrue(edit("song.m4a", fullEdit()).has("Keep"))
    }

    @Test
    fun oggKeepsAudioAndOtherTagsAcrossManyHeaderPages() {
        mapOf("song.opus" to 2, "song.ogg" to 3).forEach { (name, headers) ->
            val edited = edit(name, fullEdit())
            assertArrayEquals(oggAudio(sample(name), headers), oggAudio(edited, headers))
            assertLyrics(edited)
            assertTrue(edited.has("ARTIST=Keep"))
            assertTrue(edited.has("TRACKNUMBER=7"))
            assertTrue(edited.has("TRACKTOTAL=12"))
            val restored = AudioTagWriter.patchBytes(edited, TagEdit(title = ""))!!
            assertFalse(restored.has("TITLE="))
            assertArrayEquals(oggAudio(sample(name), headers), oggAudio(restored, headers))
        }
    }

    @Test
    fun damagedFilesAreRefused() {
        val edit = TagEdit(title = "x")
        listOf("song.m4a", "song.opus", "song.ogg").forEach { name ->
            val file = sample(name)
            assertNull("$name cut short", AudioTagWriter.patchBytes(file.copyOf(file.size - 20), edit))
        }
        val flipped = sample("song.opus").also { it[it.size - 5] = (it[it.size - 5] + 1).toByte() }
        assertNull(AudioTagWriter.patchBytes(flipped, edit))
        assertNull(AudioTagWriter.patchBytes(ByteArray(64), edit))
        // ID3v2.2 frames can't be carried over, so the file is left alone instead of losing its tags.
        val oldTag = "ID3".toByteArray() + byteArrayOf(2, 0, 0, 0, 0, 0, 4, 0, 0, 0, 0, 0xFF.toByte(), 0xFB.toByte())
        assertNull(AudioTagWriter.patchBytes(oldTag, edit))
    }

    @Test
    fun numberingKeepsTheHalfYouDoNotEdit() {
        assertEquals("7/12", mergeNumbering("3/12", 7, null))
        assertEquals("3/10", mergeNumbering("3/12", null, 10))
        assertEquals("3", mergeNumbering("3/12", null, 0))
        assertNull(mergeNumbering("3", 0, null))
        assertEquals("5", mergeNumbering(null, 5, null))
    }
}
