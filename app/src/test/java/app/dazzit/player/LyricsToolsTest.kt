package app.dazzit.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.RejectedLyrics
import app.dazzit.player.ui.LibraryTrack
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
