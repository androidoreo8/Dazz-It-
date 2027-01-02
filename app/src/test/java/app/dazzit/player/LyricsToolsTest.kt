package app.dazzit.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.RejectedLyrics
import app.dazzit.player.hardware.TagEdit
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.matchesLyrics
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LyricsToolsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val song = LibraryTrack("a", "A", "Band", "", LocalCodec.FLAC, AudioFormat(44100, 16, 2), 5000L, 800)
    private val words = "[00:01.005]<00:01.007>One <00:01.817>two"
    private val online = LyricsResolver.parseLyricsText(words, "Provider")!!.copy(online = true)

    @Test fun actionsRequireTheDisplayedSourceAndSong() {
        val state = DazzitUiState(activeTrack = song, activeLyrics = online)
        assertTrue(state.matchesLyrics(song, online))
        assertFalse(state.matchesLyrics(song.copy(id = "b"), online))
        assertFalse(state.matchesLyrics(song.copy(uri = Uri.parse("file:///b")), online))
        assertFalse(state.matchesLyrics(song, online.copy(sourceLabel = "Other")))
        assertFalse(state.copy(activeLyrics = null).matchesLyrics(song, online))
    }

    @Test fun saveRequiresConsentForExistingFilesAndKeepsStreamCopiesSeparate() = runBlocking {
        val uri = Uri.fromFile(File(context.cacheDir, "song.flac"))
        val file = File(context.cacheDir, "song.lrc").apply { writeText("Mine") }
        val text = LyricsResolver.savedLrc(online, 150)
        val blocked = AudioTagWriter.writeLrcSidecar(context, uri, text, song.id, replaceExisting = false)
        assertTrue(blocked.lyricsConflict)
        assertEquals("Mine", file.readText())
        assertTrue(AudioTagWriter.writeLrcSidecar(context, uri, text, song.id).succeeded)
        assertEquals(text, file.readText())
        suspend fun save(id: String) = AudioTagWriter.writeLrcSidecar(context, null, text, id, replaceExisting = false)
        val first = save("stream1")
        assertTrue(first.succeeded)
        assertTrue(save("stream1").lyricsConflict)
        assertNotEquals(first.writtenSidecarUri, save("stream2").writtenSidecarUri)
    }

    @Test fun embeddedSaveProtectsLyricsWhileOrdinaryTagEditsStillWork() = runBlocking {
        val mp3 = byteArrayOf(-1, -5, -112, 0) + ByteArray(32)
        val flac = "fLaC".toByteArray() + byteArrayOf(-128, 0, 0, 34) + ByteArray(34) + byteArrayOf(-1, -8, 1, 2)
        val text = LyricsResolver.savedLrc(online, 100)
        val save = TagEdit(lyrics = text, replaceLyrics = false)
        val samples = listOf(mp3, flac) + listOf("song.ogg", "song.opus", "song.m4a").map { name ->
            LyricsToolsTest::class.java.getResourceAsStream("/tags/$name")!!.use { it.readBytes() }
        }
        for (sample in samples) {
            val file = File(context.cacheDir, "audio").apply { writeBytes(sample) }
            val uri = Uri.fromFile(file)
            suspend fun write(edit: TagEdit) = AudioTagWriter.writeTags(context, uri, edit)
            assertTrue(write(save).succeeded)
            val before = file.readBytes()
            assertTrue(write(TagEdit(lyrics = "[00:01]Other", replaceLyrics = false)).lyricsConflict)
            assertArrayEquals(before, file.readBytes())
            assertTrue(write(TagEdit(title = "New title")).succeeded)
            fun read() = file.inputStream().use { LyricsResolver.extractEmbeddedLyricsFromStream(it) }!!
            assertEquals(online.lines, read().lines)
            assertEquals(online.sourceLabel, read().sourceLabel)
            assertTrue(write(TagEdit(lyrics = "[00:01]Other")).succeeded)
            assertEquals("Other", read().lines.single().text)
        }
    }

    @Test fun savedCopyPreservesSourceAndWordClockWithoutApplyingTheSyncControlsTwice() {
        val text = LyricsResolver.savedLrc(online, -300)
        assertTrue(text.contains("[offset:-300]"))
        val saved = LyricsResolver.parseLyricsText(text, "Custom LRC")!!
        assertEquals(online.lines, saved.lines)
        assertEquals(online.sourceLabel, saved.sourceLabel)
        assertTrue(saved.isWordSynced && saved.saved)
        assertFalse(online.saved)
        val ordinary = LyricsResolver.parseLyricsText("[offset:-300]\n$words", "LRC")!!
        assertEquals(1305L, ordinary.lines.single().timeMs)
    }

    @Test fun rejectingEmbeddedWordsRevealsPlainTagWithoutEditingTheSong() = runBlocking {
        val flac = "fLaC".toByteArray() + byteArrayOf(-128, 0, 0, 34) + ByteArray(34) + byteArrayOf(-1, -8, 1, 2)
        val plain = AudioTagWriter.patchBytes(flac, TagEdit(lyrics = "My plain lyrics"))!!
        val both = AudioTagWriter.patchBytes(plain, TagEdit(lyrics = words))!!
        val file = File(context.cacheDir, "both.flac").apply { writeBytes(both) }
        val track = song.copy(uri = Uri.fromFile(file))
        suspend fun resolve() = LyricsResolver.resolveForTrack(context, track, onlineEnabled = false)
        val timed = resolve()!!
        assertTrue(timed.isWordSynced)
        RejectedLyrics.set(context, track, timed, true)
        assertEquals("My plain lyrics", resolve()!!.lines.single().text)
        RejectedLyrics.set(context, track, timed, false)
        assertEquals(timed, resolve())
        assertArrayEquals(both, file.readBytes())
    }

    @Test fun saveKeepsUntimedPrefixesAndWordEndTags() {
        val original = LyricsResolver.parseLyricsText("[00:01]Hey <00:02>one<00:03><00:04>two<00:05>", "Provider")!!
        val saved = LyricsResolver.parseLyricsText(LyricsResolver.savedLrc(original, 0), "LRC")!!
        assertEquals(original.lines, saved.lines)
    }

    @Test fun rejectionSurvivesReloadAndOnlyHidesTheExactMatchOnThatSong() {
        RejectedLyrics.set(context, song, online, true)
        val loaded = RejectedLyrics.load(context, song)
        assertFalse(loaded.accepts(online.copy(sourceLabel = "Mirror", online = false)))
        assertTrue(loaded.accepts(LyricsResolver.parseLyricsText(words.replace("817", "818"), "Provider")!!))
        assertTrue(loaded.accepts(LyricsResolver.parseLyricsText(words.replace("two", "three"), "Provider")!!))
        assertTrue(RejectedLyrics.load(context, song.copy(id = "b")).accepts(online))
        assertTrue(RejectedLyrics.load(context, song.copy(uri = Uri.parse("file:///b"))).accepts(online))
        RejectedLyrics.set(context, song, online, false)
        assertTrue(RejectedLyrics.load(context, song).accepts(online))
    }

    @Test fun rejectSkipsMirrorsAndTriesKnownMatchesInTimingOrder() = runBlocking {
        val line = LyricsResolver.parseLyricsText("[00:02]Line", "Second")!!.copy(online = true)
        val word = LyricsResolver.parseLyricsText(words.replace("two", "three"), "Third")!!.copy(online = true)
        val alternatives = listOf(online.copy(sourceLabel = "Mirror"), line, word)
        RejectedLyrics.set(context, song, online, true)
        val next = LyricsResolver.resolveForTrack(context, song, alternatives = alternatives)!!
        assertEquals(word.copy(alternatives = listOf(line)), next)
        RejectedLyrics.set(context, song, word, true)
        assertEquals(line, LyricsResolver.resolveForTrack(context, song, alternatives = next.alternatives))
    }

    @Test fun skipRejectedOverrideAndSiblingThenUndoWithoutChangingFiles() = runBlocking {
        val file = File(context.cacheDir, "song.flac").apply { writeText("") }
        val wordFile = File(context.cacheDir, "song.elrc").apply { writeText(words) }
        val lineFile = File(context.cacheDir, "song.lrc").apply { writeText("[00:01.005]One two") }
        val track = song.copy(uri = Uri.fromFile(file))
        suspend fun resolve() = LyricsResolver.resolveForTrack(context, track, Uri.fromFile(wordFile), onlineEnabled = false)
        val first = resolve()!!
        assertTrue(first.isWordSynced)
        RejectedLyrics.set(context, track, first, true)
        val next = resolve()!!
        assertTrue(next.isSynced && !next.isWordSynced)
        RejectedLyrics.set(context, track, next, true)
        assertNull(resolve())
        assertEquals(words, wordFile.readText())
        assertEquals("[00:01.005]One two", lineFile.readText())
        RejectedLyrics.set(context, track, next, false)
        assertEquals(next, resolve())
    }
}
