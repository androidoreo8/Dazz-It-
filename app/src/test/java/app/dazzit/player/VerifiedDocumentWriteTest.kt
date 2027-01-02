package app.dazzit.player

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.dazzit.player.hardware.AudioTagWriter
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VerifiedDocumentWriteTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun failedStagingAndCancelledReplaceLeaveOriginalIntact() {
        val file = folder.newFile("song.lrc").apply { writeText("original") }
        var reads = 0
        val failure = runCatching {
            AudioTagWriter.replaceLocalFile(file, {
                (if (reads++ == 0) "short" else "shorter").byteInputStream()
            }) {}
        }
        assertTrue(failure.isFailure)
        assertEquals("original", file.readText())
        assertTrue(runCatching {
            AudioTagWriter.replaceLocalFile(file, { "new".byteInputStream() }) { throw IOException() }
        }.isFailure)
        assertEquals("original", file.readText())
        AudioTagWriter.writeLocalBytes(file, "new".toByteArray())
        assertEquals("new", file.readText())
        assertEquals(1, folder.root.listFiles()!!.size)
    }

    @Test fun nullProviderStreamFailsWithoutRetryOrTruncation() {
        val original = folder.newFile().apply { writeText("original") }
        val staged = folder.newFile().apply { writeText("new") }
        var opens = 0
        val failure = runCatching {
            AudioTagWriter.overwrite(staged, original, original::inputStream) { opens++; null }
        }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertEquals(1, opens)
        assertEquals("original", original.readText())
    }

    @Test fun unreadableReplacementNeverTrimsOriginalBeforeRollback() {
        val original = folder.newFile().apply { writeText("original") }
        val staged = folder.newFile().apply { writeText("new") }
        val target = folder.newFile().apply { writeText("original") }
        var reads = 0
        val handles = mutableListOf<RandomAccessFile>()
        fun output() = FileOutputStream(RandomAccessFile(target, "rw").also(handles::add).fd)
        try {
            val failure = runCatching {
                AudioTagWriter.overwrite(staged, original, {
                    if (++reads == 2) {
                        assertEquals(original.length(), target.length())
                        "bad".byteInputStream()
                    } else target.inputStream()
                }, ::output)
            }
            assertTrue(failure.exceptionOrNull() is IOException)
            assertEquals("original", target.readText())
            AudioTagWriter.overwrite(staged, original, target::inputStream, ::output)
            assertEquals("new", target.readText())
        } finally {
            handles.forEach { it.close() }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NullDocumentProviderTest {
    @Test fun providerReturningNullOnWriteLeavesExistingPlaylistAlone() {
        val app = RuntimeEnvironment.getApplication()
        val file = java.io.File(app.cacheDir, "mix.m3u").apply { writeText("original") }
        val modes = mutableListOf<String>()
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                               selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
                modes += mode
                return if (mode == "r") ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) else null
            }
        }
        val info = ProviderInfo().apply {
            authority = "null.write"
            packageName = app.packageName
            name = "RefusingProvider"
        }
        provider.attachInfo(app, info)
        ShadowContentResolver.registerProviderInternal("null.write", provider)
        val failure = runCatching {
            AudioTagWriter.writeDocument(app, Uri.parse("content://null.write/mix.m3u"), "new".toByteArray())
        }
        assertTrue(failure.isFailure)
        assertEquals(listOf("r", "rw"), modes)
        assertEquals("original", file.readText())
    }
}
