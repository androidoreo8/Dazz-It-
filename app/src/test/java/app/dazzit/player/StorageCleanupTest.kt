package app.dazzit.player

import android.content.ComponentCallbacks2
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.DetailedAudioAnalyzer
import app.dazzit.player.data.LibraryIndexRepository
import app.dazzit.player.data.LibraryIndexState
import app.dazzit.player.data.PersistedLibraryTrack
import app.dazzit.player.data.StorageCleanup
import app.dazzit.player.data.replaceIndex
import app.dazzit.player.hardware.ArtworkLoader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageCleanupTest {
    @get:Rule val temp = TemporaryFolder()

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L
    private val started = now - 30_000L

    private fun file(root: File, path: String, at: Long, bytes: Int = 1) = File(root, path).apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(bytes))
        assertTrue(setLastModified(at))
    }

    private fun clean(cache: File, files: File, installedAt: Long) =
        StorageCleanup.clean(cache, files, StorageCleanup.leftoverCutoff(started, now, 30_000L), installedAt, now)

    @Test
    fun onlyLeftoversFromAnEarlierRunAreRemoved() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val old = now - 60 * 60 * 1000
        file(cache, "songs/.part-abcdefghijk.1/audio", old)
        File(cache, "songs/.part-abcdefghijk.1").setLastModified(old)
        val stale = listOf(
            file(cache, "dazzit_dl_1.flac", old),
            file(cache, "catalog-1.part", old),
            file(cache, "dazzit_tag_1.tmp", old),
            file(cache, "artwork_video/a.mp4.part", old),
            file(files, "smart_lyric_models/model.part", old),
        )
        val kept = listOf(
            file(cache, "dazzit_dl_2.flac", now),
            file(cache, "songs/abcdefghijk/audio", old),
            file(cache, "artwork_video/a.mp4", old),
            file(files, "downloads/song.flac", old),
            file(files, "artwork_overrides/a.img", old),
            file(files, "smart_lyric_models/model", old),
            file(files, "library_index.json", old),
        )
        clean(cache, files, installedAt = 0L)
        assertFalse(File(cache, "songs/.part-abcdefghijk.1").exists())
        stale.forEach { assertFalse(it.path, it.exists()) }
        kept.forEach { assertTrue(it.path, it.exists()) }
    }

    @Test
    fun updateFileGoesAfterInstallOrADay() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val hourAgo = now - 60 * 60 * 1000
        val apk = file(cache, "updates/dazzit.apk", hourAgo)
        clean(cache, files, installedAt = hourAgo - 1000)
        assertTrue("Still waiting for the installer", apk.exists())
        clean(cache, files, installedAt = hourAgo + 1000)
        assertFalse(apk.exists())
        val forgotten = file(cache, "updates/dazzit.apk", now - day - 1000)
        clean(cache, files, installedAt = 0L)
        assertFalse(forgotten.exists())
    }

    @Test
    fun clockCorrectionsNeverMakeLiveFilesLookOld() {
        // The clock started a year ahead and was put right while the app ran.
        val wrongStart = now + 365 * day
        val cutoff = StorageCleanup.leftoverCutoff(wrongStart, now, runningForMs = 30_000L)
        assertTrue(now - 30_000L > cutoff)
        assertTrue(started > StorageCleanup.leftoverCutoff(started, now + 365 * day, 30_000L))
    }

    @Test
    fun trimmingRemovesTheOldestFirstAndOnlyWhenOverTheLimit() {
        val root = temp.newFolder()
        val covers = (1..5).map { file(root, "$it.img", now + it * 1000L, bytes = 100) }
        StorageCleanup.trimOldest(covers, limitBytes = 500)
        assertTrue(covers.all { it.exists() })
        StorageCleanup.trimOldest(covers, limitBytes = 400, keepBytes = 300)
        assertEquals(listOf(false, false, true, true, true), covers.map { it.exists() })
    }

    @Test
    fun trimmingLeavesNewWritesAloneEvenWhenStillOverBudget() {
        val root = temp.newFolder()
        val old = file(root, "old.img", started - day, bytes = 10)
        val live = file(root, "live.img", started, bytes = 100)
        StorageCleanup.trimOldest(listOf(live, old), limitBytes = 50, beforeMs = started)
        assertFalse(old.exists())
        assertTrue(live.exists())
    }

    @Test
    fun interruptedIndexWritePreservesThePreviousFile() {
        val index = temp.newFile("library_index.json").apply { writeText("previous") }
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            replaceIndex(index) {
                it.write(123)
                throw java.io.IOException("disk full")
            }
        }
        assertEquals("previous", index.readText())
        assertFalse(File(index.path + ".tmp").exists())
    }

    @Test
    fun fullSizeCoversHaveTheirOwnLimit() {
        val root = temp.newFolder()
        val small = file(root, "a_144.jpg", now, bytes = 100)
        val full = listOf(file(root, "a_0.jpg", now, 300), file(root, "b_0.jpg", now + 1000, 300))
        ArtworkLoader.trimDiskCovers(listOf(small) + full, sharedLimit = 200, otherLimit = 400)
        assertTrue(small.exists())
        assertEquals(listOf(false, true), full.map { it.exists() })
    }

    @Test
    fun analysisCacheFollowsTheMemoryOfTheDevice() {
        val oneSong = 768 * 384 * 4 * 3 + 1024
        fun songs(heapMb: Long) = DetailedAudioAnalyzer.cacheBudget(heapMb shl 20) / oneSong
        assertEquals(2, songs(128))
        assertEquals(2, songs(256))
        assertEquals(4, songs(512))
        DetailedAudioAnalyzer.trim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    @Test
    fun libraryBackupNeverTakesABrokenIndex() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val index = File(context.filesDir, "library_index.json")
        val backup = File(context.filesDir, "library_index.json.bak")
        index.delete()
        backup.delete()
        fun library(id: String) = LibraryIndexState(
            tracks = listOf(
                PersistedLibraryTrack(
                    id = id, uriString = "content://song/$id", title = "Tïtle 音楽", artist = "Artist", album = "Album",
                    codecName = "FLAC", sampleRate = 44_100, bitDepth = 16, channels = 2, durationMs = 1_000L,
                    bitrateKbps = 900, sourceTag = "test",
                ),
            ),
        )
        val repo = LibraryIndexRepository(context)
        repo.save(library("one"))
        repo.save(library("two"))
        assertTrue(backup.readText().contains("song/one"))
        assertEquals("Tïtle 音楽", repo.load().tracks.single().title)

        index.writeText("{broken")
        repo.save(library("three"))
        assertTrue(backup.readText().contains("song/one"))
        index.writeText("")
        repo.save(library("four"))
        assertTrue(backup.readText().contains("song/one"))
        assertEquals(listOf("four"), repo.load().tracks.map { it.id })
    }

    @Test
    fun inspectStorageLocationsCountsExtraCaches() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = context.cacheDir
        val files = context.filesDir
        listOf("songs", "artwork_cache", "artwork_auto_online", "lyrics_cache", "artwork_video").forEach {
            File(cache, it).deleteRecursively()
        }
        File(files, "downloads").deleteRecursively()
        file(cache, "songs/track1/audio", now, bytes = 12)
        file(files, "downloads/song.flac", now, bytes = 34)
        file(cache, "artwork_cache/a_144.jpg", now, bytes = 56)
        file(cache, "artwork_auto_online/b.jpg", now, bytes = 78)
        file(cache, "lyrics_cache/c.json", now, bytes = 90)
        file(cache, "artwork_video/d.mp4", now, bytes = 111)

        val summary = app.dazzit.player.hardware.StreamDownloadManager.inspectStorageLocations(
            context = context,
            settings = app.dazzit.player.data.UserSettings(),
        )
        assertEquals(1, summary.cacheItemCount)
        assertEquals(12L, summary.cacheBytes)
        assertEquals(1, summary.downloadItemCount)
        assertEquals(34L, summary.downloadBytes)
        assertEquals(56L, summary.coverCacheBytes)
        assertEquals(78L, summary.onlineCoverCacheBytes)
        assertEquals(90L, summary.lyricsCacheBytes)
        assertEquals(111L, summary.artworkVideoCacheBytes)
    }
}
