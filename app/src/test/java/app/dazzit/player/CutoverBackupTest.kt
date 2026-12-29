package app.dazzit.player

import app.dazzit.player.core.BackupBundle
import app.dazzit.player.core.BackupBundleCodec
import app.dazzit.player.core.BackupSection
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.LinkedTrack
import app.dazzit.player.data.LinkedTrackStore
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.SpeedDialRules
import app.dazzit.player.data.SpeedDialState
import app.dazzit.player.data.mergeBackupPlaylists
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CutoverBackupTest {
    @Test fun identicalListsKeepTheirOwnPinsAndQuickAddAfterRepeatedRestore() {
        val lists = listOf(CustomPlaylist("a", "Mix"), CustomPlaylist("b", "Mix"))
        val dial = SpeedDialState(lists.map { SpeedDialPin(PinKind.PLAYLIST, "custom_playlist_${it.id}", it.name) }, "b")
        val first = mergeBackupPlaylists(emptyList(), lists)
        assertEquals(lists, first.playlists)
        assertEquals(dial, SpeedDialRules.merge(SpeedDialState(), dial, first.ids))
        assertEquals(first, mergeBackupPlaylists(first.playlists, lists))
        val partial = mergeBackupPlaylists(listOf(lists.last()), lists)
        assertEquals(first.ids, partial.ids)
        assertEquals(2, partial.playlists.size)
        val clashes = mergeBackupPlaylists(lists.map { it.copy(name = "Other") }, lists)
        assertEquals(4, clashes.playlists.size)
        assertEquals(clashes, mergeBackupPlaylists(clashes.playlists, lists))
    }

    @Test fun restoreLeavesAnUnreadableTrackFileIntact() = runBlocking {
        val file = File.createTempFile("linked", ".json")
        try {
            file.writeText("truncated")
            val track = LinkedTrack("yt:new", "Song", "Artist", videoId = "new")
            val store = LinkedTrackStore(file)
            assertTrue(runCatching { store.remember(listOf(track), allowEviction = false) }.isFailure)
            assertTrue(runCatching { store.load(strict = true) }.isFailure)
            assertEquals("truncated", file.readText())
        } finally {
            file.delete()
        }
    }

    @Test fun oversizedRestoreCannotEvictAnExistingSongOnDisk() = runBlocking {
        val file = File.createTempFile("linked", ".json")
        try {
            val store = LinkedTrackStore(file)
            val first = LinkedTrack("yt:existing", "Song", "Artist", videoId = "existing")
            store.remember(listOf(first))
            val incoming = List(5_000) { first.copy(id = "yt:$it", videoId = "$it") }
            val attempt = runCatching { store.remember(incoming, allowEviction = false) }
            assertTrue(attempt.exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf(first), LinkedTrackStore(file).load())
            assertEquals(5_000, store.remember(incoming.drop(1) + first, allowEviction = false).size)
        } finally {
            file.delete()
        }
    }

    @Test fun oldAppFileReportsMissingAndEmptySectionsAndServerReferencesSeparately() = runBlocking {
        val file = BackupBundle(2, appVersion = "1.0.17-nightly.3", preferences = emptyMap(),
            playlists = listOf(CustomPlaylist("1", "Mix", listOf("jellyfin:old-server:song"))))
        val text = BackupBundleCodec.read(BackupBundleCodec.encode(file).byteInputStream())
        val decoded = BackupBundleCodec.decode(text).getOrThrow()
        val selected = setOf(BackupSection.PLAYLISTS, BackupSection.SETTINGS, BackupSection.APP_DATA)
        val result = BackupBundleCodec.restore(decoded, selected) { it == BackupSection.PLAYLISTS }
        assertEquals(listOf(BackupSection.APP_DATA), result.skippedSections)
        assertEquals(listOf(BackupSection.SETTINGS), result.unusedSections)
        assertTrue(result.message().contains("server songs"))
        val onlySettings = BackupBundleCodec.restore(decoded, setOf(BackupSection.SETTINGS)) { false }
        assertEquals("Nothing to import: Settings", onlySettings.message())
    }
}
