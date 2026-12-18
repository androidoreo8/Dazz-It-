package app.dazzit.player.hardware

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.graphics.Color
import app.dazzit.player.data.PerformanceTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class DecodedArtwork(
    val bitmap: Bitmap,
    val accent: Color?,
)

/**
 * Extracts album artwork from embedded audio tags (MediaMetadataRetriever) with
 * sibling folder artwork fallback (cover.jpg, folder.jpg, front.jpg, etc.) and
 * a bounded on-disk JPEG thumbnail cache for fast cold starts.
 */
object ArtworkLoader {

    private val FOLDER_ART_NAMES = listOf(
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

    private const val MAX_SOURCE_BYTES = 8 * 1024 * 1024

    suspend fun loadNotificationBitmap(
        context: Context,
        uri: Uri,
        maxDimPx: Int = 384,
    ): Bitmap? = loadBitmapWithAccent(context, uri, maxDimPx)?.bitmap

    internal fun resolveSongCacheCoverFile(cacheDir: File, uriPath: String?): File? {
        if (uriPath.isNullOrBlank()) return null
        val songsPrefix = File(cacheDir, "songs").path + "/"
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
    ): DecodedArtwork? = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        if (uri.scheme == "file" && uri.lastPathSegment == "audio" && uri.path?.startsWith(context.cacheDir.path + "/songs/") == true) {
            val cover = resolveSongCacheCoverFile(context.cacheDir, uri.path) ?: return@withContext null
            val bmp = runCatching { decodeDownsampled(cover.readBytes(), maxDimPx) }.getOrNull() ?: return@withContext null
            return@withContext DecodedArtwork(bmp, sampleBitmapAccent(bmp))
        }

        // 1. User-approved / repaired artwork override takes priority over older thumbnails
        val overrideFile = MetadataAndArtResolver.artworkOverrideFile(context, uri)
        if (overrideFile.exists() && overrideFile.length() > 0L) {
            val overrideBytes = runCatching { overrideFile.readBytes() }.getOrNull()
            val overrideBmp = overrideBytes?.let { decodeDownsampled(it, maxDimPx) }
            if (overrideBmp != null) {
                return@withContext DecodedArtwork(overrideBmp, sampleBitmapAccent(overrideBmp))
            }
        }

        val diskFile = diskCacheFile(context, uri, maxDimPx)
        if (diskFile.exists() && diskFile.length() > 0L) {
            val cachedBmp = runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
            if (cachedBmp != null) {
                return@withContext DecodedArtwork(cachedBmp, sampleBitmapAccent(cachedBmp))
            }
        }

        val autoOnlineFile = MetadataAndArtResolver.artworkAutoCacheFile(context, uri)
        val rawBytes = extractEmbeddedBytes(context, uri)
            ?: findSiblingFolderArtBytes(context, uri)
            ?: autoOnlineFile.takeIf { it.exists() && it.length() > 0L }?.let { runCatching { it.readBytes() }.getOrNull() }
        if (rawBytes == null || rawBytes.isEmpty()) {
            return@withContext null
        }

        val decoded = decodeDownsampled(rawBytes, maxDimPx) ?: return@withContext null
        val accent = sampleBitmapAccent(decoded)

        runCatching {
            FileOutputStream(diskFile).use { out ->
                decoded.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000f
        PerformanceTelemetry.recordOperation("Artwork Decode (${maxDimPx}px)", elapsedMs)
        DecodedArtwork(decoded, accent)
    }

    fun invalidateUri(context: Context, uri: Uri) {
        val dir = File(context.cacheDir, "artwork_cache")
        if (!dir.exists()) return
        val prefix = uriHashPrefix(uri)
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(prefix)) {
                runCatching { file.delete() }
            }
        }
    }

    private fun extractEmbeddedBytes(context: Context, uri: Uri): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun findSiblingFolderArtBytes(context: Context, audioUri: Uri): ByteArray? {
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            val parent = audioUri.path?.let { File(it).parentFile } ?: return null
            for (name in FOLDER_ART_NAMES) {
                val candidate = File(parent, name)
                if (candidate.exists() && candidate.isFile && candidate.length() in 1..MAX_SOURCE_BYTES) {
                    val bytes = runCatching { candidate.readBytes() }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) return bytes
                }
            }
            return null
        }

        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            val docId = runCatching { DocumentsContract.getDocumentId(audioUri) }.getOrNull() ?: return null
            val slashIdx = docId.lastIndexOf('/')
            if (slashIdx <= 0) return null
            val folderPrefix = docId.substring(0, slashIdx + 1)
            for (name in FOLDER_ART_NAMES) {
                val siblingUri = runCatching {
                    DocumentsContract.buildDocumentUriUsingTree(audioUri, folderPrefix + name)
                }.getOrNull() ?: continue
                val bytes = readBoundedUriBytes(context, siblingUri)
                if (bytes != null && bytes.isNotEmpty()) return bytes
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
        val srcMax = maxOf(bounds.outWidth, bounds.outHeight)
        if (srcMax <= 0) return null
        val effectiveLimit = if (maxDimPx > 0) maxDimPx else 2048
        val sampleSize = if (srcMax > effectiveLimit) {
            var s = 1
            while (srcMax / (s * 2) >= effectiveLimit) {
                s *= 2
            }
            s.coerceAtLeast(2)
        } else {
            1
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun uriHashPrefix(uri: Uri): String {
        return MessageDigest.getInstance("SHA-1")
            .digest(uri.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun diskCacheFile(context: Context, uri: Uri, maxDimPx: Int): File {
        val dir = File(context.cacheDir, "artwork_cache")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${uriHashPrefix(uri)}_$maxDimPx.jpg")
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
