package app.dazzit.player

import app.dazzit.player.core.TagField
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.TagEdit
import app.dazzit.player.hardware.int32Be
import app.dazzit.player.hardware.int32Le
import app.dazzit.player.hardware.readUserComment
import app.dazzit.player.ui.TagEditorState
import app.dazzit.player.ui.editorTags
import app.dazzit.player.ui.resolveCover
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class TagCommentTest {
    private val audio = byteArrayOf(-1, -5, -112, 0) + ByteArray(32)
    private fun sample(name: String) = javaClass.getResourceAsStream("/tags/$name")!!.use { it.readBytes() }
    private fun ByteArray.comment() = readUserComment(inputStream())
    private fun ByteArray.edited(edit: TagEdit) = requireNotNull(AudioTagWriter.patchBytes(this, edit))
    private fun ByteArray.containsBytes(bytes: ByteArray) =
        toString(Charsets.ISO_8859_1).contains(bytes.toString(Charsets.ISO_8859_1))

    @Test fun writableContainersKeepCommentsThroughUnrelatedEditsAndClearOnlyOnRequest() {
        val wav = "RIFF".toByteArray() + int32Le(12 + audio.size) + "WAVEdata".toByteArray() + int32Le(audio.size) + audio
        val dsf = "DSD ".toByteArray() + int32Le(28) + int32Le(0) + int32Le(28 + audio.size) + ByteArray(12) + audio
        val flac = "fLaC".toByteArray() + byteArrayOf(-128, 0, 0, 34) + ByteArray(34) + audio
        val files = listOf(audio, flac, wav, dsf, sample("song.ogg"), sample("song.opus"), sample("song.m4a"), sample("bare_alac.m4a"))
        val text = "Live in 東京\nEncore 🎧"
        for (file in files) {
            val tagged = file.edited(TagEdit(comment = text))
            assertEquals(text, tagged.comment())
            val updated = tagged.edited(TagEdit(album = "Live"))
            assertEquals(text, updated.comment())
            assertEquals("", updated.edited(TagEdit(comment = "")).comment())
        }
    }

    private fun id3(vararg comments: ByteArray, version: Int = 4): ByteArray {
        val frames = comments.fold(ByteArray(0)) { acc, body ->
            acc + "COMM".toByteArray() + int32Be(body.size) + byteArrayOf(0, 0) + body
        }
        require(frames.size < 128)
        return "ID3".toByteArray() + byteArrayOf(version.toByte(), 0, 0) + int32Be(frames.size) + frames + audio
    }

    @Test fun namedUtf16PlayerFramesStayIntactAndUnnamedCommentKeepsItsLanguage() {
        val player = byteArrayOf(1) + "eng".toByteArray() + "iTunSMPB\u0000gapless".toByteArray(Charsets.UTF_16)
        val other = byteArrayOf(2) + "eng".toByteArray() + "iTunNORM\u0000levels".toByteArray(Charsets.UTF_16BE)
        val user = byteArrayOf(3) + "fra\u0000café".toByteArray()
        assertEquals("", id3(player, other).comment())
        val original = id3(player, other, user)
        assertEquals("café", original.comment())
        val updated = original.edited(TagEdit(comment = "é".repeat(80)))
        assertEquals(4, updated[3].toInt())
        assertEquals("é".repeat(80), updated.comment())
        assertTrue(updated.containsBytes(byteArrayOf(1) + "fra".toByteArray()))
        val cleared = updated.edited(TagEdit(comment = ""))
        assertTrue(cleared.containsBytes(player))
        assertTrue(cleared.containsBytes(other))
        assertEquals("", cleared.comment())
        assertArrayEquals(audio, cleared.copyOfRange(cleared.size - audio.size, cleared.size))
    }

    @Test fun readsLatin1AndBothUtf16ByteOrdersIncludingAnEmptyDescriptionWithoutBom() {
        val latin = byteArrayOf(0) + "eng\u0000café\u0000".toByteArray(Charsets.ISO_8859_1)
        assertEquals("café", id3(latin, version = 3).comment())
        val head = byteArrayOf(1) + "eng".toByteArray()
        val text = "冬"
        assertEquals(text, id3(head + byteArrayOf(0, 0) + text.toByteArray(Charsets.UTF_16)).comment())
        assertEquals(text, id3(head + byteArrayOf(-1, -2, 0, 0) + text.toByteArray(Charsets.UTF_16LE)).comment())
        val be = byteArrayOf(2) + "eng".toByteArray() + byteArrayOf(0, 0) + text.toByteArray(Charsets.UTF_16BE)
        assertEquals(text, id3(be).comment())
    }

    @Test fun damagedAndAmbiguousCommentsAreNeverBlankOrSilentlyReplaced() {
        val user = byteArrayOf(3) + "eng\u0000text".toByteArray()
        val multiple = id3(user, user)
        val broken = id3(user).also { it[17] = 100 }
        val protected = id3(user).also { it[19] = 4 }
        val badUtf8 = id3(user + byteArrayOf(-1))
        for (file in listOf(multiple, broken, protected, badUtf8, byteArrayOf(1, 2, 3))) {
            assertNull(file.comment())
            assertNull(AudioTagWriter.patchBytes(file, TagEdit(comment = "replacement")))
        }
        assertTrue(multiple.edited(TagEdit(artist = "A")).containsBytes(user))
        assertNull(AudioTagWriter.patchBytes(broken, TagEdit(artist = "A")))
        assertNull(AudioTagWriter.patchBytes(protected, TagEdit(artist = "A")))
        assertNull(id3(user).copyOf(11).comment())
        assertNull(audio.edited(TagEdit(comment = "a".repeat(4001))).comment())
    }

    @Test fun existingFlacCommentIsReadWithoutTouchingOtherVorbisFields() {
        fun entry(s: String) = int32Le(s.toByteArray().size) + s.toByteArray()
        val fields = entry("Vendor") + int32Le(3) + entry("comment=Original") +
            entry("DESCRIPTION=Other") + entry("REPLAYGAIN_TRACK_GAIN=-5 dB")
        val file = "fLaC".toByteArray() + int32Be(34) + ByteArray(34) + int32Be((0x84 shl 24) or fields.size) + fields + audio
        assertEquals("Original", file.comment())
        val edited = file.edited(TagEdit(comment = "Changed"))
        assertEquals("Changed", edited.comment())
        assertTrue(edited.containsBytes(entry("DESCRIPTION=Other")))
        assertTrue(edited.containsBytes(entry("REPLAYGAIN_TRACK_GAIN=-5 dB")))
    }

    @Test fun batchEditsExcludeHiddenFieldsAndUnavailableOrUntouchedComments() {
        val song = mapOf(TagField.TITLE to "One", TagField.COMMENT to "A")
        for (other in listOf(song, song + (TagField.COMMENT to "B"), song - TagField.COMMENT)) {
            val shared = editorTags(listOf(song, other))
            val typed = shared.mapValues { it.value.value } +
                mapOf(TagField.TITLE to "Hidden", TagField.TRACK to "4", TagField.ALBUM to "New")
            val state = TagEditorState(emptyList(), original = shared, typed = typed)
            assertEquals(mapOf(TagField.ALBUM to "New"), state.changes)
            val requested = state.copy(typed = typed + (TagField.COMMENT to "Replacement"))
            assertEquals(TagField.COMMENT in other, TagField.COMMENT in requested.changes)
        }
    }

    @Test fun coverFailureAndLocalModeStopTheSave() = runBlocking {
        val state = TagEditorState(emptyList(), coverUrl = "https://example.invalid/art")
        val bytes = byteArrayOf(1, 2)
        var called = false
        val offline = runCatching { state.resolveCover({ true }) { called = true; bytes } }
        assertTrue(offline.exceptionOrNull() is IOException)
        assertFalse(called)
        assertTrue(runCatching { state.resolveCover({ false }) { null } }.exceptionOrNull() is IOException)
        assertTrue(runCatching { state.resolveCover({ false }) { throw IOException() } }.exceptionOrNull() is IOException)
        var local = false
        assertTrue(runCatching { state.resolveCover({ local }) { local = true; bytes } }.exceptionOrNull() is IOException)
        assertArrayEquals(bytes, state.copy(cover = bytes).resolveCover({ true }) { error("Unexpected download") })
        assertArrayEquals(bytes, state.resolveCover({ false }) { bytes })
    }
}
