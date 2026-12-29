package app.dazzit.player.hardware

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.compose.ui.graphics.Color
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.StorageCleanup
import app.dazzit.player.ui.components.ArtMissTracker
import app.dazzit.player.ui.components.DEFAULT_ART_MISS_TTL_MS
import app.dazzit.player.ui.components.uriMatchesFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

data class DecodedArtwork(
    val bitmap: Bitmap,
    val accent: Color?,
)

internal enum class MediaStoreArtSource {
    SIBLING_FOLDER,
    MEDIASTORE_ALBUM_ART,
    NONE,
}

/**
 * Extracts `/storage/<VOL>` when [filePath] resides on a removable SD/USB volume.
 * Returns `null` for emulated internal storage, `/storage/self`, or non-`/storage/` paths.
 */
internal fun removableVolumeRoot(filePath: String?): String? {
    if (filePath.isNullOrBlank()) return null
    val normalized = filePath.replace('\\', '/')
    if (!normalized.startsWith("/storage/")) return null
    val rest = normalized.removePrefix("/storage/")
    val volume = rest.substringBefore('/')
    if (volume.isBlank() || volume.equals("emulated", ignoreCase = true) || volume.equals("self", ignoreCase = true)) {
        return null
    }
    return "/storage/$volume"
}

/**
 * Encodes strict MediaStore artwork priority:
 * 1. If the backing removable volume is unavailable/unmounted, return [MediaStoreArtSource.NONE]
 *    so stale or colliding MediaStore `albumId` covers are never served.
 * 2. Prefer per-folder sibling cover art ([MediaStoreArtSource.SIBLING_FOLDER]).
 * 3. Only fall back to MediaStore `albumId` ([MediaStoreArtSource.MEDIASTORE_ALBUM_ART]) when no
 *    sibling art exists and the storage volume is accessible.
 */
internal fun resolveMediaStoreArtSource(
    filePath: String?,
    albumId: Long,
    volumeAvailable: Boolean,
    hasSiblingArt: Boolean,
): MediaStoreArtSource {
    if (!filePath.isNullOrBlank() && !volumeAvailable) return MediaStoreArtSource.NONE
    if (hasSiblingArt) return MediaStoreArtSource.SIBLING_FOLDER
    return if (albumId > 0L && volumeAvailable) MediaStoreArtSource.MEDIASTORE_ALBUM_ART else MediaStoreArtSource.NONE
}

private val FOLDER_ART_NAME_LIST = listOf(
    "cover.jpg",
    "cover.jpeg",
    "cover.png",
    "folder.jpg",
    "folder.jpeg",
    "folder.png",
    "front.jpg",
    "front.png",
    "artwork.jpg",
    "album.jpg",
)

private val FOLDER_ART_NAME_SET = FOLDER_ART_NAME_LIST.toSet()

internal fun isMatchingFolderArtFileName(name: String): Boolean =
    name.trim().lowercase(Locale.US) in FOLDER_ART_NAME_SET

/**
 * Extracts album artwork from embedded audio tags (MediaMetadataRetriever) with
 * sibling folder artwork fallback (cover.jpg, folder.jpg, front.jpg, etc.) and
 * a bounded on-disk JPEG thumbnail cache for fast cold starts.
 */
object ArtworkLoader {

    private val requests = SingleFlight<Pair<Uri, Int>, DecodedArtwork?>()
    private val preparations = SingleFlight<Uri, Unit>()
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(
        when (Runtime.getRuntime().availableProcessors()) { in 0..5 -> 2; in 6..7 -> 3; else -> 4 },
    )
    private const val SMALL = 144
    /** Songs recently opened with no picture (short TTL so SD remounts recover automatically). */
    private val withoutArt = ArtMissTracker(ttlMs = DEFAULT_ART_MISS_TTL_MS, maxEntries = 2048)
    private val SPATIAL_SIZES = intArrayOf(96, SMALL, 224, 336, 480, 720)
    private data class ThumbKey(val path: String, val time: Long, val size: Long, val limit: Int)
    private val thumbnails = object : android.util.LruCache<ThumbKey, DecodedArtwork>(
        (Runtime.getRuntime().maxMemory() / 48).coerceIn(1024L * 1024, 6L * 1024 * 1024).toInt()
    ) {
        override fun sizeOf(key: ThumbKey, value: DecodedArtwork) = value.bitmap.allocationByteCount.coerceAtLeast(1)
    }

    internal fun clearThumbnails() = thumbnails.evictAll()

    fun invalidateMisses() {
        withoutArt.clear()
    }

    internal fun isPathVolumeAvailable(filePath: String?): Boolean {
        val root = removableVolumeRoot(filePath) ?: return true
        return runCatching {
            val dir = File(root)
            val state = Environment.getExternalStorageState(dir)
            (state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY) && dir.canRead()
        }.getOrDefault(false)
    }

    private fun fileArtwork(file: File, limit: Int): DecodedArtwork? {
        val bytes = file.length()
        if (bytes == 0L || !file.isFile) return null
        val key = ThumbKey(file.path, file.lastModified(), bytes, limit)
        thumbnails.get(key)?.takeUnless { it.bitmap.isRecycled }?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val opts = sampleOptions(bounds, limit) ?: return null
        val bitmap = fitThumbnail(BitmapFactory.decodeFile(file.path, opts) ?: return null, limit)
        val result = DecodedArtwork(bitmap, sampleBitmapAccent(bitmap))
        if (bitmap.allocationByteCount <= thumbnails.maxSize() / 3) thumbnails.put(key, result)
        return result
    }

    private val FOLDER_ART_NAMES = FOLDER_ART_NAME_LIST

    private const val MAX_SOURCE_BYTES = 8 * 1024 * 1024

    suspend fun loadNotificationBitmap(
        context: Context,
        uri: Uri,
        maxDimPx: Int = 384,
    ): Bitmap? = loadBitmapWithAccent(context, uri, maxDimPx)?.bitmap

    internal fun resolveSongCacheCoverFile(cacheDir: File, uriPath: String?): File? {
        if (uriPath.isNullOrBlank()) return null
        val songsPrefix = File(cacheDir, "songs").path + File.separator
        if (!uriPath.startsWith(songsPrefix)) return null
        val audioFile = File(uriPath)
        if (audioFile.name != "audio") return null
        val parentDir = audioFile.parentFile ?: return null
        val directCover = File(parentDir, "cover")
        if (directCover.isFile) return directCover
        if (parentDir.name.startsWith(".part-")) {
            val id = parentDir.name.removePrefix(".part-").substringBefore('.').take(11)
            if (id.matches(Regex("[A-Za-z0-9_-]{11}"))) {
                val publishedCover = File(File(cacheDir, "songs"), "$id/cover")
                if (publishedCover.isFile) return publishedCover
            }
        }
        return null
    }

    suspend fun loadBitmapWithAccent(
        context: Context,
        uri: Uri,
        maxDimPx: Int = 0,
    ): DecodedArtwork? = requests.load(uri to maxDimPx) {
        withContext(decodeDispatcher) { decodeArtwork(context, uri, maxDimPx) }
    }

    private fun decodeArtwork(context: Context, uri: Uri, maxDimPx: Int): DecodedArtwork? {
        if (uri.scheme == "file") {
            val path = uri.path.orEmpty()
            if (!isPathVolumeAvailable(path)) return null
            val cover = File(path)
            if (cover.parentFile == File(context.cacheDir, "peer_art")) return fileArtwork(cover, maxDimPx)
        }
        val startNs = System.nanoTime()
        if (uri.scheme == "file" && uri.lastPathSegment == "audio" && uri.path?.startsWith(context.cacheDir.path + "/songs/") == true) {
            val cover = resolveSongCacheCoverFile(context.cacheDir, uri.path) ?: return null
            return fileArtwork(cover, maxDimPx)
        }

        // 1. User-approved / repaired artwork override takes priority over older thumbnails
        val overrideFile = MetadataAndArtResolver.artworkOverrideFile(context, uri)
        fileArtwork(overrideFile, maxDimPx)?.let { return it }

        val prefix = uriHashPrefix(uri)
        val diskFile = diskCacheFile(context, prefix, maxDimPx)
        fileArtwork(diskFile, maxDimPx)?.let { return it }

        // A larger copy made earlier is far quicker to shrink than the song file is to open.
        if (maxDimPx > 0) for (size in SPATIAL_SIZES) {
            if (size <= maxDimPx) continue
            val larger = File(diskFile.parentFile, "${prefix}_$size.jpg")
            fileArtwork(larger, maxDimPx)?.let { return it }
        }

        val autoOnlineFile = MetadataAndArtResolver.artworkAutoCacheFile(context, uri)
        val decoded = decodeFirstValid(context, uri, maxDimPx)
            ?: return fileArtwork(autoOnlineFile, maxDimPx)
        val accent = sampleBitmapAccent(decoded)
        if (maxDimPx == 0 || maxDimPx > SMALL) saveSmallCopy(context, prefix, decoded)

        runCatching {
            val temp = File.createTempFile("cover-", ".tmp", diskFile.parentFile)
            try {
                val saved = FileOutputStream(temp).use { decoded.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                if (saved && (temp.renameTo(diskFile) || (diskFile.delete() && temp.renameTo(diskFile)))) {
                    trimSpatialCache(diskFile.parentFile)
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
        PerformanceTelemetry.recordOperation("Artwork Decode (${maxDimPx}px)", elapsedMs)
        return DecodedArtwork(decoded, accent)
    }

    /** Makes the small disk copy used while covers fly past. Returns at once when one already exists. */
    suspend fun prepareThumbnail(context: Context, uri: Uri) = preparations.load(uri) {
        withContext(app.dazzit.player.core.QuietWork) {
            val rawUri = uri.toString()
            if (withoutArt.isFreshMiss(rawUri)) return@withContext
            if (uri.scheme.equals("file", ignoreCase = true) && !isPathVolumeAvailable(uri.path)) return@withContext
            if (uri.scheme == "file" && uri.path?.startsWith(context.cacheDir.path) == true) return@withContext
            val prefix = uriHashPrefix(uri)
            val dir = File(context.cacheDir, "artwork_cache")
            if (SPATIAL_SIZES.any { it >= SMALL && File(dir, "${prefix}_$it.jpg").length() > 0L }) return@withContext
            val decoded = decodeFirstValid(context, uri, SMALL)
            if (decoded == null) withoutArt.recordMiss(rawUri) else saveSmallCopy(context, prefix, decoded)
        }
    }

    private fun saveSmallCopy(context: Context, prefix: String, source: Bitmap) {
        val target = diskCacheFile(context, prefix, SMALL)
        if (target.length() > 0L) return
        runCatching {
            val scale = SMALL.toFloat() / maxOf(source.width, source.height)
            val small = if (scale >= 1f) source else Bitmap.createScaledBitmap(
                source, (source.width * scale).toInt().coerceAtLeast(1), (source.height * scale).toInt().coerceAtLeast(1), true,
            )
            val temp = File.createTempFile("cover-", ".tmp", target.parentFile)
            try {
                if (FileOutputStream(temp).use { small.compress(Bitmap.CompressFormat.JPEG, 82, it) }) temp.renameTo(target)
            } finally {
                if (temp.exists()) temp.delete()
                if (small !== source) small.recycle()
            }
            trimSpatialCache(target.parentFile)
        }
    }

    fun invalidateUri(context: Context, uri: Uri) {
        thumbnails.evictAll()
        withoutArt.remove(uri.toString())
        val dir = File(context.cacheDir, "artwork_cache")
        if (!dir.exists()) return
        val prefix = "${uriHashPrefix(uri)}_"
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(prefix)) {
                runCatching { file.delete() }
            }
        }
    }

    /**
     * Targeted invalidation for a folder (e.g. after removable SD remount or replacing `cover.jpg`).
     * Clears matching negative misses and cached thumbnails, plus disk covers for [trackUris].
     */
    fun invalidateFolder(context: Context, folderPath: String, trackUris: Collection<Uri> = emptyList()) {
        if (folderPath.isBlank()) return
        withoutArt.removeMatching { uriMatchesFolder(it, folderPath) }
        for (key in thumbnails.snapshot().keys) {
            if (uriMatchesFolder(key.path, folderPath)) {
                thumbnails.remove(key)
            }
        }
        if (trackUris.isEmpty()) return
        val dir = File(context.cacheDir, "artwork_cache")
        if (!dir.exists()) return
        val prefixes = trackUris.mapTo(mutableSetOf()) { "${uriHashPrefix(it)}_" }
        trackUris.forEach { withoutArt.remove(it.toString()) }
        dir.listFiles()?.forEach { file ->
            if (prefixes.any { file.name.startsWith(it) }) {
                runCatching { file.delete() }
            }
        }
    }

    private fun decodeFirstValid(context: Context, uri: Uri, maxDimPx: Int): Bitmap? {
        val candidates = sequence {
            yield(extractEmbeddedBytes(context, uri))
            yield(extractFlacPictureBytes(context, uri))
            yield(findSiblingFolderArtBytes(context, uri))
        }
        for (bytes in candidates) {
            if (bytes == null || bytes.isEmpty()) continue
            val decoded = decodeDownsampled(bytes, maxDimPx)
            if (decoded != null) return fitThumbnail(decoded, maxDimPx)
        }
        return null
    }

    private fun extractEmbeddedBytes(context: Context, uri: Uri): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture
        } catch (e: Exception) {
            android.util.Log.w("ArtworkLoader", "Embedded art read failed for ${uri.scheme}://${uri.authority}: ${e.javaClass.simpleName}: ${e.message}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Pure-Kotlin fallback for FLAC PICTURE metadata blocks (RFC 9639, block type 6).
     * Fixes missing covers on large 24/192 FLACs and SAF content:// URIs where Android's
     * MediaMetadataRetriever.embeddedPicture returns null without throwing.
     */
    private fun extractFlacPictureBytes(context: Context, uri: Uri): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val magic = ByteArray(4)
                if (!readFully(stream, magic, 4)) return@use null
                if (magic[0] != 'f'.code.toByte() ||
                    magic[1] != 'L'.code.toByte() ||
                    magic[2] != 'a'.code.toByte() ||
                    magic[3] != 'C'.code.toByte()
                ) {
                    return@use null
                }
                val hdr = ByteArray(4)
                var blocksRead = 0
                while (blocksRead < 64) {
                    if (!readFully(stream, hdr, 4)) return@use null
                    val isLast = (hdr[0].toInt() and 0x80) != 0
                    val blockType = hdr[0].toInt() and 0x7F
                    val blockLen = ((hdr[1].toInt() and 0xFF) shl 16) or
                        ((hdr[2].toInt() and 0xFF) shl 8) or
                        (hdr[3].toInt() and 0xFF)
                    if (blockType == 6 && blockLen in 32..MAX_SOURCE_BYTES) {
                        val block = ByteArray(blockLen)
                        if (!readFully(stream, block, blockLen)) return@use null
                        val picBytes = parseFlacPictureBlock(block)
                        if (picBytes != null && picBytes.isNotEmpty()) return@use picBytes
                    } else if (blockLen > 0) {
                        if (!skipFully(stream, blockLen.toLong())) return@use null
                    }
                    if (isLast) break
                    blocksRead++
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseFlacPictureBlock(block: ByteArray): ByteArray? {
        var pos = 0
        fun readIntBE(): Int {
            if (pos + 4 > block.size) return -1
            val v = ((block[pos].toInt() and 0xFF) shl 24) or
                ((block[pos + 1].toInt() and 0xFF) shl 16) or
                ((block[pos + 2].toInt() and 0xFF) shl 8) or
                (block[pos + 3].toInt() and 0xFF)
            pos += 4
            return v
        }
        if (readIntBE() < 0) return null // pictureType
        val mimeLen = readIntBE()
        if (mimeLen < 0 || pos + mimeLen > block.size) return null
        pos += mimeLen
        val descLen = readIntBE()
        if (descLen < 0 || pos + descLen > block.size) return null
        pos += descLen
        if (pos + 16 > block.size) return null
        pos += 16 // width, height, depth, indexed colors
        val dataLen = readIntBE()
        if (dataLen <= 0 || dataLen > MAX_SOURCE_BYTES || pos + dataLen > block.size) return null
        return block.copyOfRange(pos, pos + dataLen)
    }

    private fun readFully(stream: java.io.InputStream, buf: ByteArray, len: Int): Boolean {
        var offset = 0
        while (offset < len) {
            val n = stream.read(buf, offset, len - offset)
            if (n <= 0) return false
            offset += n
        }
        return true
    }

    private fun skipFully(stream: java.io.InputStream, count: Long): Boolean {
        var remaining = count
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (n <= 0) return false
                remaining -= n
            }
        }
        return true
    }

    private fun readSiblingFileArtBytes(parent: File?): ByteArray? {
        if (parent == null || !isPathVolumeAvailable(parent.path)) return null
        for (name in FOLDER_ART_NAMES) {
            val bytes = runCatching {
                val candidate = File(parent, name)
                if (candidate.exists() && candidate.isFile && candidate.length() in 1..MAX_SOURCE_BYTES) {
                    candidate.readBytes().takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }.getOrNull()
            if (bytes != null) return bytes
        }
        // Case-insensitive fallback for ext4 / case-sensitive removable media containing Cover.JPG, etc.
        val listing = runCatching { parent.listFiles() }.getOrNull() ?: return null
        val matched = listing
            .filter { file ->
                runCatching { file.isFile && file.length() in 1..MAX_SOURCE_BYTES && isMatchingFolderArtFileName(file.name) }
                    .getOrDefault(false)
            }
            .minByOrNull { FOLDER_ART_NAMES.indexOf(it.name.lowercase(Locale.US)).let { idx -> if (idx < 0) Int.MAX_VALUE else idx } }
            ?: return null
        return runCatching { matched.readBytes().takeIf { it.isNotEmpty() } }.getOrNull()
    }

    private fun findSiblingFolderArtBytes(context: Context, audioUri: Uri): ByteArray? {
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            return readSiblingFileArtBytes(audioUri.path?.let { File(it).parentFile })
        }

        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            val docId = runCatching { DocumentsContract.getDocumentId(audioUri) }.getOrNull() ?: return null
            val sepIdx = maxOf(docId.lastIndexOf('/'), docId.lastIndexOf(':'))
            if (sepIdx <= 0) return null
            val folderPrefix = docId.substring(0, sepIdx + 1)
            for (name in FOLDER_ART_NAMES) {
                val siblingUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(audioUri, folderPrefix + name)
                }.getOrNull() ?: continue
                val bytes = readBoundedUriBytes(context, siblingUri)
                if (bytes != null && bytes.isNotEmpty()) return bytes
            }
        }

        // MediaStore content://media/... fallback for Android 8–10 DAPs (e.g. Surfans F20 Pro Plus):
        // check sibling cover files via _DATA first, then MediaStore album art URI.
        if (audioUri.scheme.equals("content", ignoreCase = true) && audioUri.authority == "media") {
            val projection = arrayOf(
                android.provider.MediaStore.Audio.Media.ALBUM_ID,
                android.provider.MediaStore.Audio.Media.DATA,
            )
            val pair = runCatching {
                context.contentResolver.query(audioUri, projection, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) null
                    else {
                        val albumIdIdx = c.getColumnIndex(android.provider.MediaStore.Audio.Media.ALBUM_ID)
                        val dataIdx = c.getColumnIndex(android.provider.MediaStore.Audio.Media.DATA)
                        val albumId = if (albumIdIdx >= 0 && !c.isNull(albumIdIdx)) c.getLong(albumIdIdx) else -1L
                        val filePath = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                        albumId to filePath
                    }
                }
            }.getOrNull()
            val albumId = pair?.first ?: -1L
            val filePath = pair?.second
            val volumeAvailable = isPathVolumeAvailable(filePath)
            if (!filePath.isNullOrBlank() && !volumeAvailable) return null
            val siblingBytes = if (!filePath.isNullOrBlank()) {
                readSiblingFileArtBytes(File(filePath).parentFile)
            } else {
                null
            }
            when (resolveMediaStoreArtSource(filePath, albumId, volumeAvailable, siblingBytes != null)) {
                MediaStoreArtSource.SIBLING_FOLDER -> return siblingBytes
                MediaStoreArtSource.MEDIASTORE_ALBUM_ART -> {
                    val albumArtUri = android.content.ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId,
                    )
                    return readBoundedUriBytes(context, albumArtUri)?.takeIf { it.isNotEmpty() }
                }
                MediaStoreArtSource.NONE -> return null
            }
        }
        return null
    }

    private fun readBoundedUriBytes(context: Context, uri: Uri): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_SOURCE_BYTES) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeDownsampled(bytes: ByteArray, maxDimPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampleOptions(bounds, maxDimPx) ?: return null)
    }

    private fun fitThumbnail(source: Bitmap, limit: Int): Bitmap {
        if (limit !in 1..336) return source
        val edge = maxOf(source.width, source.height)
        if (edge <= limit) return source
        return Bitmap.createScaledBitmap(source, (source.width * limit / edge).coerceAtLeast(1),
            (source.height * limit / edge).coerceAtLeast(1), true)
    }

    private fun sampleOptions(bounds: BitmapFactory.Options, maxDimPx: Int): BitmapFactory.Options? {
        val srcMax = maxOf(bounds.outWidth, bounds.outHeight)
        if (srcMax <= 0) return null
        val effectiveLimit = if (maxDimPx > 0) maxDimPx else 2048
        val sampleSize = if (srcMax > effectiveLimit) {
            var s = 1
            while (srcMax / (s * 2) >= effectiveLimit) {
                s *= 2
            }
            if (maxDimPx in 1..336) s else s.coerceAtLeast(2)
        } else {
            1
        }
        return BitmapFactory.Options().apply { inSampleSize = sampleSize }
    }

    private val writes = java.util.concurrent.atomic.AtomicInteger()
    private fun trimSpatialCache(directory: File?) {
        if (writes.getAndIncrement() % 128 != 0) return
        trimDiskCovers(directory?.listFiles().orEmpty().filter { it.name.endsWith(".jpg") })
    }

    /** Shared list sizes and every other size have their own limit, so full-size covers can't push out the small ones. */
    internal fun trimDiskCovers(covers: List<File>, sharedLimit: Long = 96L shl 20, otherLimit: Long = 200L shl 20) {
        val (shared, other) = covers.partition { file ->
            when (file.name.substringAfterLast('_')) {
                "96.jpg", "144.jpg", "224.jpg", "336.jpg", "480.jpg", "720.jpg" -> true
                else -> false
            }
        }
        StorageCleanup.trimOldest(shared, sharedLimit, sharedLimit / 6 * 5)
        StorageCleanup.trimOldest(other, otherLimit)
    }

    private fun uriHashPrefix(uri: Uri): String {
        return MessageDigest.getInstance("SHA-1")
            .digest(uri.toString().toByteArray(Charsets.UTF_8))
            .let { bytes ->
                val hex = "0123456789abcdef"
                buildString(bytes.size * 2) {
                    for (byte in bytes) {
                        append(hex[(byte.toInt() ushr 4) and 15])
                        append(hex[byte.toInt() and 15])
                    }
                }
            }
    }

    private fun diskCacheFile(context: Context, prefix: String, maxDimPx: Int): File {
        val dir = File(context.cacheDir, "artwork_cache")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${prefix}_$maxDimPx.jpg")
    }

    fun sampleBitmapAccent(bitmap: Bitmap): Color? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val stepX = (w / 6).coerceAtLeast(1)
        val stepY = (h / 6).coerceAtLeast(1)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var weightSum = 0L
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val px = bitmap.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val maxC = maxOf(r, maxOf(g, b))
                val minC = minOf(r, minOf(g, b))
                val satWeight = (1 + (maxC - minC) / 16).toLong()
                rSum += r * satWeight
                gSum += g * satWeight
                bSum += b * satWeight
                weightSum += satWeight
                x += stepX
            }
            y += stepY
        }
        if (weightSum <= 0L) return null
        return Color(
            red = (rSum / weightSum).toInt().coerceIn(0, 255),
            green = (gSum / weightSum).toInt().coerceIn(0, 255),
            blue = (bSum / weightSum).toInt().coerceIn(0, 255),
        )
    }
}
