package app.dazzit.player

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.ui.components.EmbeddedArtCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.Deflater

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtworkRecoveryTest {

    private lateinit var ctx: Context
    private lateinit var tempRoot: File

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        tempRoot = Files.createTempDirectory("dazzit_art_recovery").toFile()
        ArtworkLoader.clearThumbnails()
        EmbeddedArtCache.clearMisses()
        File(ctx.cacheDir, "artwork_cache").deleteRecursively()
        File(ctx.cacheDir, "artwork_auto_online").deleteRecursively()
        File(ctx.filesDir, "artwork_overrides").deleteRecursively()
    }

    @After
    fun tearDown() {
        ArtworkLoader.clearThumbnails()
        EmbeddedArtCache.clearMisses()
        tempRoot.deleteRecursively()
    }

    @Test
    fun identicalAlbumNamesAcrossFoldersNeverCollideOrOverwrite() = runBlocking {
        val rockDir = File(tempRoot, "Rock/Greatest Hits").apply { mkdirs() }
        val jazzDir = File(tempRoot, "Jazz/Greatest Hits").apply { mkdirs() }
        val rockTrack = File(rockDir, "01.flac").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val jazzTrack = File(jazzDir, "01.flac").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }
        val rockCover = File(rockDir, "cover.png").apply { writeBytes(solidPng(Color.RED)) }
        File(jazzDir, "cover.png").writeBytes(solidPng(Color.BLUE))

        val rockUri = Uri.fromFile(rockTrack)
        val jazzUri = Uri.fromFile(jazzTrack)

        val rockArt = ArtworkLoader.loadBitmapWithAccent(ctx, rockUri, 0)
        val jazzArt = ArtworkLoader.loadBitmapWithAccent(ctx, jazzUri, 0)
        assertNotNull(rockArt)
        assertNotNull(jazzArt)
        assertDominantChannel(rockArt!!.bitmap.getPixel(2, 2), expectedRed = true)
        assertDominantChannel(jazzArt!!.bitmap.getPixel(2, 2), expectedBlue = true)

        // One track may own several sizes, all sharing its prefix.
        fun cachedTracks() = File(ctx.cacheDir, "artwork_cache").listFiles().orEmpty()
            .mapTo(HashSet()) { it.name.substringBefore('_') }
        val cachedBefore = cachedTracks()
        assertEquals("Each folder track must get its own disk cache entry", 2, cachedBefore.size)

        // Replace Rock cover and invalidate ONLY Rock URI; Jazz cache must stay intact.
        rockCover.writeBytes(solidPng(Color.GREEN))
        ArtworkLoader.invalidateUri(ctx, rockUri)

        assertEquals("Invalidating one URI must leave the other folder's cache files intact", 1, cachedTracks().size)

        val rockReloaded = ArtworkLoader.loadBitmapWithAccent(ctx, rockUri, 0)
        val jazzReloaded = ArtworkLoader.loadBitmapWithAccent(ctx, jazzUri, 0)
        assertNotNull(rockReloaded)
        assertNotNull(jazzReloaded)
        assertDominantChannel(rockReloaded!!.bitmap.getPixel(2, 2), expectedGreen = true)
        assertDominantChannel(jazzReloaded!!.bitmap.getPixel(2, 2), expectedBlue = true)
    }

    @Test
    fun identicalAlbumNamesSharingMediaStoreAlbumIdUseOwnSiblingCovers() = runBlocking {
        val rockDir = File(tempRoot, "SD/Rock/Greatest Hits").apply { mkdirs() }
        val jazzDir = File(tempRoot, "SD/Jazz/Greatest Hits").apply { mkdirs() }
        val rockTrack = File(rockDir, "01.flac").apply { writeBytes(byteArrayOf(0)) }
        val jazzTrack = File(jazzDir, "01.flac").apply { writeBytes(byteArrayOf(0)) }
        File(rockDir, "cover.png").writeBytes(solidPng(Color.RED))
        File(jazzDir, "cover.png").writeBytes(solidPng(Color.BLUE))
        val yellowAlbumArt = File(tempRoot, "albumart_77.png").apply { writeBytes(solidPng(Color.YELLOW)) }

        val provider = createAttachedProvider(
            authority = "media",
            rows = mapOf(
                "content://media/external/audio/media/101" to MediaRow(77L, rockTrack.path, rockTrack),
                "content://media/external/audio/media/102" to MediaRow(77L, jazzTrack.path, jazzTrack),
            ),
            files = mapOf(
                "content://media/external/audio/albumart/77" to yellowAlbumArt,
            ),
        )
        ShadowContentResolver.registerProviderInternal("media", provider)

        val rockUri = Uri.parse("content://media/external/audio/media/101")
        val jazzUri = Uri.parse("content://media/external/audio/media/102")

        val rockArt = ArtworkLoader.loadBitmapWithAccent(ctx, rockUri, 0)
        val jazzArt = ArtworkLoader.loadBitmapWithAccent(ctx, jazzUri, 0)
        assertNotNull(rockArt)
        assertNotNull(jazzArt)
        assertDominantChannel(rockArt!!.bitmap.getPixel(2, 2), expectedRed = true)
        assertDominantChannel(jazzArt!!.bitmap.getPixel(2, 2), expectedBlue = true)
    }

    @Test
    fun missingCoverAppearsAfterRescanAndInvalidation() = runBlocking {
        val albumDir = File(tempRoot, "NoCoverInitially").apply { mkdirs() }
        val trackFile = File(albumDir, "01.flac").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val uri = Uri.fromFile(trackFile)

        assertNull(EmbeddedArtCache.load(ctx, uri, 0))
        assertTrue("Missing cover should enter negative miss cache", EmbeddedArtCache.isKnownMiss(uri))

        // Cover arrives on disk after initial scan miss
        File(albumDir, "cover.png").writeBytes(solidPng(Color.GREEN))

        // Still cached as a miss until invalidation / rescan clears it
        assertNull(EmbeddedArtCache.load(ctx, uri, 0))

        // Rescan / invalidation clears miss cache and disk cache for this URI
        ArtworkLoader.invalidateUri(ctx, uri)
        EmbeddedArtCache.invalidateUri(uri)
        assertFalse(EmbeddedArtCache.isKnownMiss(uri))

        val loaded = EmbeddedArtCache.load(ctx, uri, 0)
        assertNotNull("Newly appeared cover must load after invalidation", loaded)
        val px = IntArray(16)
        loaded!!.readPixels(px)
        assertDominantChannel(px[5], expectedGreen = true)
    }

    @Test
    fun cardRemovalAndRemountDoesNotThrowOrTriggerRepeatedLookups() = runBlocking {
        val sdRoot = File(tempRoot, "sdcard").apply { mkdirs() }
        val albumDir = File(sdRoot, "Live").apply { mkdirs() }
        val trackFile = File(albumDir, "01.flac").apply { writeBytes(byteArrayOf(9, 9, 9)) }
        val trackUri = Uri.fromFile(trackFile)
        val mediaUri = Uri.parse("content://media/external/audio/media/501")

        // Simulate card ejected / unmounted before artwork lookup
        sdRoot.deleteRecursively()
        val provider = createAttachedProvider(
            authority = "media",
            rows = emptyMap(),
            files = emptyMap(),
            throwOnQuery = SecurityException("SD card unmounted"),
        )
        ShadowContentResolver.registerProviderInternal("media", provider)

        // Must return null without throwing for both file:// and content://media/ URIs
        assertNull(ArtworkLoader.loadBitmapWithAccent(ctx, trackUri, 0))
        assertNull(ArtworkLoader.loadBitmapWithAccent(ctx, mediaUri, 0))
        assertEquals("A single cover miss must issue at most one MediaStore query", 1, provider.queryCount)

        // Simulate card remount with a new cover file
        albumDir.mkdirs()
        trackFile.writeBytes(byteArrayOf(9, 9, 9))
        File(albumDir, "cover.png").writeBytes(solidPng(Color.BLUE))
        ArtworkLoader.invalidateUri(ctx, trackUri)
        EmbeddedArtCache.invalidateUri(trackUri)

        val remounted = ArtworkLoader.loadBitmapWithAccent(ctx, trackUri, 0)
        assertNotNull("Artwork must recover cleanly after card remount", remounted)
        assertDominantChannel(remounted!!.bitmap.getPixel(2, 2), expectedBlue = true)
    }

    @Test
    fun fallbackOrderEmbeddedThenSiblingThenMediaStoreAndHandlesCorruptEmbeddedAndMissingDataColumn() = runBlocking {
        val albumDir = File(tempRoot, "OrderTest").apply { mkdirs() }
        val siblingCover = File(albumDir, "cover.png").apply { writeBytes(solidPng(Color.GREEN)) }
        val mediaStoreArt = File(tempRoot, "albumart_99.png").apply { writeBytes(solidPng(Color.BLUE)) }

        val validEmbeddedFlac = File(albumDir, "valid_embedded.flac").apply {
            writeBytes(buildFlacWithPicture(solidPng(Color.RED)))
        }
        val corruptEmbeddedFlac = File(albumDir, "corrupt_embedded.flac").apply {
            writeBytes(buildFlacWithPicture("not-an-image".toByteArray()))
        }
        val noEmbeddedFile = File(albumDir, "no_embedded.flac").apply {
            writeBytes(byteArrayOf(0, 1, 2, 3))
        }
        val noSiblingDir = File(tempRoot, "NoSibling").apply { mkdirs() }
        val noSiblingFile = File(noSiblingDir, "only_mediastore.flac").apply {
            writeBytes(byteArrayOf(0, 1, 2, 3))
        }

        val provider = createAttachedProvider(
            authority = "media",
            rows = mapOf(
                "content://media/external/audio/media/201" to MediaRow(99L, validEmbeddedFlac.path, validEmbeddedFlac),
                "content://media/external/audio/media/202" to MediaRow(99L, corruptEmbeddedFlac.path, corruptEmbeddedFlac),
                "content://media/external/audio/media/203" to MediaRow(99L, noEmbeddedFile.path, noEmbeddedFile),
                "content://media/external/audio/media/204" to MediaRow(99L, noSiblingFile.path, noSiblingFile),
                "content://media/external/audio/media/205" to MediaRow(99L, null, noSiblingFile, omitDataColumn = true),
            ),
            files = mapOf(
                "content://media/external/audio/albumart/99" to mediaStoreArt,
            ),
        )
        ShadowContentResolver.registerProviderInternal("media", provider)

        // 1. Valid embedded FLAC art (red) beats sibling (green) and MediaStore (blue)
        val embeddedUri = Uri.parse("content://media/external/audio/media/201")
        val streamed = ctx.contentResolver.openInputStream(embeddedUri)?.use { it.readBytes() }
        assertNotNull("Test setup: openInputStream must serve FLAC bytes", streamed)
        assertTrue("Test setup: streamed bytes must match FLAC header", streamed!!.size > 4 && streamed[0] == 'f'.code.toByte())
        val embeddedArt = ArtworkLoader.loadBitmapWithAccent(ctx, embeddedUri, 0)
        assertNotNull(embeddedArt)
        assertDominantChannel(embeddedArt!!.bitmap.getPixel(2, 2), expectedRed = true)

        // 2. Corrupt embedded art falls back to sibling cover (green), NOT null and NOT MediaStore (blue)
        val corruptFallback = ArtworkLoader.loadBitmapWithAccent(ctx, Uri.parse("content://media/external/audio/media/202"), 0)
        assertNotNull("Corrupt embedded art must fall through to sibling cover", corruptFallback)
        assertDominantChannel(corruptFallback!!.bitmap.getPixel(2, 2), expectedGreen = true)

        // 3. No embedded art -> sibling cover (green) beats MediaStore (blue)
        val siblingArt = ArtworkLoader.loadBitmapWithAccent(ctx, Uri.parse("content://media/external/audio/media/203"), 0)
        assertNotNull(siblingArt)
        assertDominantChannel(siblingArt!!.bitmap.getPixel(2, 2), expectedGreen = true)

        // 4. No embedded art and no sibling -> MediaStore albumart (blue)
        val storeArt = ArtworkLoader.loadBitmapWithAccent(ctx, Uri.parse("content://media/external/audio/media/204"), 0)
        assertNotNull(storeArt)
        assertDominantChannel(storeArt!!.bitmap.getPixel(2, 2), expectedBlue = true)

        // 5. Missing _DATA column in MediaStore cursor must still fall back to albumart/<albumId> (blue)
        val noDataColArt = ArtworkLoader.loadBitmapWithAccent(ctx, Uri.parse("content://media/external/audio/media/205"), 0)
        assertNotNull("Missing _DATA column must not discard ALBUM_ID", noDataColArt)
        assertDominantChannel(noDataColArt!!.bitmap.getPixel(2, 2), expectedBlue = true)

        // Verify sibling cover is still untouched
        assertTrue(siblingCover.exists())
    }

    @Test
    fun safRootSdCardDocumentUriFindsSiblingCover() = runBlocking {
        val sdTrack = File(tempRoot, "sd_root_track.flac").apply { writeBytes(byteArrayOf(0, 1)) }
        val sdCover = File(tempRoot, "sd_root_cover.png").apply { writeBytes(solidPng(Color.GREEN)) }

        val authority = "com.android.externalstorage.documents"
        val docUri = Uri.parse("content://$authority/tree/1234-5678%3A/document/1234-5678%3Atrack.flac")
        val siblingCoverUri = "content://$authority/tree/1234-5678%3A/document/1234-5678%3Acover.jpg"

        val provider = createAttachedProvider(
            authority = authority,
            rows = emptyMap(),
            files = mapOf(
                docUri.toString() to sdTrack,
                siblingCoverUri to sdCover,
            ),
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)
        val pm = shadowOf(ctx.packageManager)
        val providerInfo = ProviderInfo().apply {
            this.authority = authority
            packageName = ctx.packageName
            name = FakeMediaProvider::class.java.name
        }
        pm.addOrUpdateProvider(providerInfo)
        pm.addIntentFilterForProvider(
            android.content.ComponentName(ctx.packageName, FakeMediaProvider::class.java.name),
            android.content.IntentFilter(DocumentsContract.PROVIDER_INTERFACE),
        )
        assertTrue("Test setup: DocumentsContract.isDocumentUri must be true", DocumentsContract.isDocumentUri(ctx, docUri))

        val art = ArtworkLoader.loadBitmapWithAccent(ctx, docUri, 0)
        assertNotNull("Root SD card SAF document URI must resolve 1234-5678:cover.jpg", art)
        assertDominantChannel(art!!.bitmap.getPixel(2, 2), expectedGreen = true)
    }

    private fun assertDominantChannel(
        pixel: Int,
        expectedRed: Boolean = false,
        expectedGreen: Boolean = false,
        expectedBlue: Boolean = false,
    ) {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        when {
            expectedRed -> assertTrue("Expected red pixel, got ($r,$g,$b)", r > 180 && g < 80 && b < 80)
            expectedGreen -> assertTrue("Expected green pixel, got ($r,$g,$b)", g > 180 && r < 80 && b < 80)
            expectedBlue -> assertTrue("Expected blue pixel, got ($r,$g,$b)", b > 180 && r < 80 && g < 80)
        }
    }

    private fun createAttachedProvider(
        authority: String,
        rows: Map<String, MediaRow>,
        files: Map<String, File>,
        throwOnQuery: Exception? = null,
    ): FakeMediaProvider {
        val info = ProviderInfo().apply {
            this.authority = authority
            packageName = ctx.packageName
            name = FakeMediaProvider::class.java.name
        }
        return FakeMediaProvider(rows, files, throwOnQuery).also { it.attachInfo(ctx, info) }
    }

    private data class MediaRow(
        val albumId: Long,
        val dataPath: String?,
        val file: File,
        val omitDataColumn: Boolean = false,
    )

    private class FakeMediaProvider(
        private val rows: Map<String, MediaRow>,
        private val files: Map<String, File>,
        private val throwOnQuery: Exception? = null,
    ) : ContentProvider() {
        var queryCount: Int = 0
            private set

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? {
            queryCount++
            throwOnQuery?.let { throw it }
            val row = rows[uri.toString()] ?: return null
            return if (row.omitDataColumn) {
                MatrixCursor(arrayOf(MediaStore.Audio.Media.ALBUM_ID)).apply {
                    addRow(arrayOf(row.albumId))
                }
            } else {
                MatrixCursor(arrayOf(MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DATA)).apply {
                    addRow(arrayOf<Any?>(row.albumId, row.dataPath))
                }
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = files[uri.toString()] ?: rows[uri.toString()]?.file
                ?: throw FileNotFoundException(uri.toString())
            if (!file.exists()) throw FileNotFoundException(file.path)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    private fun buildFlacWithPicture(imageBytes: ByteArray): ByteArray {
        val mime = "image/png".toByteArray(Charsets.US_ASCII)
        val picBlock = ByteBuffer.allocate(4 + 4 + mime.size + 4 + 16 + 4 + imageBytes.size)
            .putInt(3) // front cover
            .putInt(mime.size)
            .put(mime)
            .putInt(0) // empty description
            .putInt(4) // width
            .putInt(4) // height
            .putInt(24) // depth
            .putInt(0) // indexed colors
            .putInt(imageBytes.size)
            .put(imageBytes)
            .array()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()))
        val len = picBlock.size
        out.write(byteArrayOf((0x80 or 6).toByte(), ((len ushr 16) and 0xFF).toByte(), ((len ushr 8) and 0xFF).toByte(), (len and 0xFF).toByte()))
        out.write(picBlock)
        return out.toByteArray()
    }

    private fun solidPng(color: Int, size: Int = 4): ByteArray {
        val raw = ByteArrayOutputStream()
        val r = Color.red(color).toByte()
        val g = Color.green(color).toByte()
        val b = Color.blue(color).toByte()
        repeat(size) {
            raw.write(0) // filter byte None
            repeat(size) {
                raw.write(byteArrayOf(r, g, b))
            }
        }
        val compressed = ByteArrayOutputStream().apply {
            val deflater = Deflater()
            deflater.setInput(raw.toByteArray())
            deflater.finish()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                write(buf, 0, count)
            }
            deflater.end()
        }.toByteArray()

        val ihdr = ByteBuffer.allocate(13)
            .putInt(size)
            .putInt(size)
            .put(8) // bit depth
            .put(2) // RGB
            .put(0)
            .put(0)
            .put(0)
            .array()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        writePngChunk(out, "IHDR", ihdr)
        writePngChunk(out, "IDAT", compressed)
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.write(ByteBuffer.allocate(4).putInt(data.size).array())
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value
        out.write(ByteBuffer.allocate(4).putInt(crc.toInt()).array())
    }
}
