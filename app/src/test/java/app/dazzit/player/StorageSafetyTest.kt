package app.dazzit.player

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.media.AudioManager
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.LibraryFolderEntry
import app.dazzit.player.data.LibraryIndexRepository
import app.dazzit.player.data.LibraryIndexState
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.PersistedLibraryTrack
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.hardware.LocalAudioEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.StorageVolumeBuilder
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageSafetyTest {

    private fun sampleTrack(id: String) = PersistedLibraryTrack(
        id = id,
        uriString = "content://media/external_primary/audio/media/1",
        title = "Test Track",
        artist = "Test Artist",
        album = "Test Album",
        codecName = "FLAC",
        sampleRate = 44_100,
        bitDepth = 16,
        channels = 2,
        durationMs = 180_000L,
        bitrateKbps = 900,
        sourceTag = "mediastore:external_primary",
    )

    @Test
    fun libraryIndexRecoversNonEmptyBackupAndEmptySaveDoesNotClobberIt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val filesDir = context.filesDir
        listOf(
            "library_index.json",
            "library_index.json.bak",
            "library_index.json.tmp",
        ).forEach { File(filesDir, it).delete() }

        val repo = LibraryIndexRepository(context)
        val withTrack = LibraryIndexState(
            folderEntries = listOf(LibraryFolderEntry("content://folder", "Music")),
            tracks = listOf(sampleTrack("track-1")),
        )
        repo.save(withTrack)
        repo.save(LibraryIndexState())
        repo.save(LibraryIndexState())

        val backup = File(filesDir, "library_index.json.bak")
        assertTrue(backup.exists())
        assertTrue(backup.readText().contains("track-1"))
        // Intentionally saved empty index must not resurrect .bak.
        assertTrue(repo.load().tracks.isEmpty())
        assertTrue(repo.load().folderEntries.isEmpty())
        // Missing or corrupt primary restores from .bak.
        File(filesDir, "library_index.json").writeText("{corrupt")
        assertEquals(listOf("track-1"), repo.load().tracks.map { it.id })
    }

    @Test
    fun playlistRepositoryRecoversCorruptPrimaryFromBackup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val filesDir = context.filesDir
        listOf(
            "custom_playlists.json",
            "custom_playlists.json.bak",
            "custom_playlists.json.tmp",
        ).forEach { File(filesDir, it).delete() }

        val repo = PlaylistRepository(context)
        val first = listOf(CustomPlaylist(id = "p1", name = "Road Trip", trackIds = listOf("t1")))
        val second = listOf(CustomPlaylist(id = "p2", name = "Workout", trackIds = listOf("t2")))
        repo.save(first)
        repo.save(second)

        val backup = File(filesDir, "custom_playlists.json.bak")
        assertTrue(backup.exists())
        File(filesDir, "custom_playlists.json").writeText("{corrupt")

        assertEquals(listOf("p1"), repo.load().map { it.id })
        assertEquals(listOf("p1"), repo.load().map { it.id })

        // Saving an empty playlist list must not overwrite the non-empty backup.
        repo.save(emptyList())
        assertTrue(backup.readText().contains("Road Trip"))
        File(filesDir, "custom_playlists.json").writeText("not-json")
        assertEquals(listOf("p1"), repo.load().map { it.id })
        assertFalse(File(filesDir, "custom_playlists.json.tmp").exists())
    }

    @Test
    fun mediaStoreQueryFailurePreservesExistingScannedTrack() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(LibraryScanner.requiredAudioReadPermission())
        ShadowContentResolver.registerProviderInternal("media", queryFailingProvider("media"))

        val existing = sampleTrack("content://media/external_primary/audio/media/1").copy(
            id = "content://media/external_primary/audio/media/1",
            uriString = "content://media/external_primary/audio/media/1",
            sourceTag = "mediastore:media",
        )
        val outcome = LibraryScanner.scanSources(
            context = app,
            localEngine = LocalAudioEngine(app, app.getSystemService(Context.AUDIO_SERVICE) as AudioManager),
            folders = emptyList(),
            includeAllStorage = true,
            existingTracks = listOf(existing),
            depth = LibraryScanDepth.FULL,
        )

        assertEquals(listOf(existing.id), outcome.tracks.map { it.id })
        assertEquals(0, outcome.removedCount)
    }

    @Test
    fun safFolderQueryFailurePreservesExistingFolderTracks() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val authority = "com.android.externalstorage.documents"
        ShadowContentResolver.registerProviderInternal(authority, queryFailingProvider(authority))
        val treeUri = "content://$authority/tree/ABCD-1234%3AMusic"
        val existing = sampleTrack("saf-track").copy(
            id = "saf-track",
            uriString = "content://$authority/tree/ABCD-1234%3AMusic/document/ABCD-1234%3AMusic%2Ftrack.flac",
            sourceTag = "folder:$treeUri",
        )
        val outcome = LibraryScanner.scanSources(
            context = app,
            localEngine = LocalAudioEngine(app, app.getSystemService(Context.AUDIO_SERVICE) as AudioManager),
            folders = listOf(LibraryFolderEntry(treeUri, "Music")),
            includeAllStorage = false,
            existingTracks = listOf(existing),
            depth = LibraryScanDepth.FULL,
        )

        assertEquals(listOf(existing.id), outcome.tracks.map { it.id })
        assertEquals(0, outcome.removedCount)
    }

    @Test
    fun scopedFailureDoesNotPruneOtherSourcesOrReinspectManualFiles() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val authority = "com.android.externalstorage.documents"
        ShadowContentResolver.registerProviderInternal(authority, queryFailingProvider(authority))
        val tree = "content://$authority/tree/ABCD-1234%3AMusic"
        val child = "$tree/document/ABCD-1234%3AMusic%2FJazz"
        assertEquals("ABCD-1234:Music/Jazz", LibraryScanner.selectedDocument(android.net.Uri.parse(child)))
        val records = listOf("manual", "folder:$tree", "folder:sibling", "mediastore:media").mapIndexed { i, tag ->
            sampleTrack("keep$i").copy(id = "keep$i", uriString = "file:///missing/$i", sourceTag = tag)
        }
        val outcome = LibraryScanner.scanSources(
            context = app,
            localEngine = LocalAudioEngine(app, app.getSystemService(Context.AUDIO_SERVICE) as AudioManager),
            folders = listOf(LibraryFolderEntry(child, "Jazz")),
            includeAllStorage = false, additive = true, existingTracks = records, depth = LibraryScanDepth.FULL,
        )
        assertEquals(records, outcome.tracks)
        assertEquals(0, outcome.removedCount)
    }

    @Test
    fun manualTracksSurviveOfflineProviderButPruneMissingFile() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val offline = sampleTrack("manual-offline").copy(
            id = "manual-offline",
            uriString = "content://com.example.offline/audio/track.flac",
            sourceTag = "manual",
        )
        val missing = sampleTrack("manual-missing").copy(
            id = "manual-missing",
            uriString = File(app.filesDir, "missing-track.flac").toURI().toString(),
            sourceTag = "manual",
        )
        val outcome = LibraryScanner.scanSources(
            context = app,
            localEngine = LocalAudioEngine(app, app.getSystemService(Context.AUDIO_SERVICE) as AudioManager),
            folders = emptyList(),
            includeAllStorage = false,
            existingTracks = listOf(offline, missing),
            depth = LibraryScanDepth.FULL,
        )

        assertEquals(listOf(offline.id), outcome.tracks.map { it.id })
        assertEquals(1, outcome.removedCount)
    }

    @Test fun mappedFolderRemovalAndMissingRowsRequireAWorkingMountedIndex() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val storage = app.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        val root = Environment.getExternalStorageDirectory()
        val music = File(root, "Music").apply { mkdirs() }
        val folder = LibraryFolderEntry("content://com.android.externalstorage.documents/tree/primary%3AMusic", "Music")
        val uri = "content://media/external_primary/audio/media/"
        val mapped = sampleTrack(uri + 1).copy(sourceTag = "mediastore:folder:$music")
        val whole = sampleTrack(uri + 2).copy(uriString = uri + 2, sourceTag = "mediastore:media")
        val deleted = mapped.copy(id = uri + 3, uriString = uri + 3)
        val cardUri = "content://media/abcd-1234/audio/media/4"
        val card = mapped.copy(id = cardUri, uriString = cardUri, sourceTag = "mediastore:folder:/storage/ABCD-1234/Music")
        val records = listOf(mapped, whole, deleted, card)
        val engine = LocalAudioEngine(app, app.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
        suspend fun scan(folders: List<LibraryFolderEntry>) = LibraryScanner.scanSources(
            app, engine, folders, false, records, LibraryScanDepth.QUICK,
        ).tracks
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        shadowOf(storage).addStorageVolume(StorageVolumeBuilder("primary", root, "primary",
            android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED).build())
        shadowOf(app).grantPermissions(LibraryScanner.requiredAudioReadPermission())
        ShadowContentResolver.registerProviderInternal("media", queryFailingProvider("media"))
        assertEquals(records, scan(emptyList()))
        ShadowContentResolver.registerProviderInternal("media", queryFailingProvider("media") { columns, selection ->
            MatrixCursor(columns).apply {
                if (selection?.contains(" IN ") == true) {
                    addRow(arrayOf(1L, "$music/a.flac"))
                    addRow(arrayOf(2L, "$music/b.flac"))
                }
            }
        })
        assertEquals(listOf(mapped, whole, card), scan(listOf(folder)))
        assertEquals(listOf(whole, card), scan(emptyList()))
        shadowOf(app).denyPermissions(LibraryScanner.requiredAudioReadPermission())
        assertEquals(records, scan(emptyList()))
    }

    private fun queryFailingProvider(
        authority: String,
        result: (Array<out String>, String?) -> Cursor? = { _, _ -> null },
    ): ContentProvider {
        val info = ProviderInfo().apply {
            this.authority = authority
            packageName = ApplicationProvider.getApplicationContext<Context>().packageName
            name = "FailingProvider"
        }
        return object : ContentProvider() {
            override fun onCreate(): Boolean = true

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = result(projection ?: emptyArray(), selection)

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int = 0
        }.also { it.attachInfo(ApplicationProvider.getApplicationContext(), info) }
    }
}
