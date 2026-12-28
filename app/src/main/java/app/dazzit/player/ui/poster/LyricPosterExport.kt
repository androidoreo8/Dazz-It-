package app.dazzit.player.ui.poster

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.LibraryTrack
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Artwork loading, sharing and saving for lyric posters. */
internal object LyricPosterExport {
    private const val PREFIX = "lyric_poster_"
    private const val ART_SIZE = 1080

    /** Null when the track has no readable artwork. Local-only mode reads cached images only. */
    suspend fun loadArtwork(context: Context, track: LibraryTrack, localOnly: Boolean): Bitmap? =
        withContext(Dispatchers.IO) {
            val fromUrl = track.coverUrl.takeIf { it.isNotBlank() }?.let { url ->
                runCatching {
                    val request = ImageRequest.Builder(context)
                        .data(upgradeYouTubeArtworkUrl(url))
                        .size(ART_SIZE)
                        .allowHardware(false)
                        .apply { if (localOnly) networkCachePolicy(CachePolicy.DISABLED) }
                        .build()
                    (coil.Coil.imageLoader(context).execute(request) as? SuccessResult)?.drawable?.toBitmap()
                }.getOrNull()
            }
            fromUrl ?: track.uri
                ?.takeUnless { localOnly && it.scheme?.startsWith("http") == true }
                ?.let { uri -> runCatching { ArtworkLoader.loadNotificationBitmap(context, uri, ART_SIZE) }.getOrNull() }
        }

    /** Writes the PNG off the main thread, then opens the Android share sheet. */
    suspend fun share(context: Context, bitmap: Bitmap): Boolean = runCatching {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 60L * 60L * 1000L
            dir.listFiles()?.filter { it.name.startsWith(PREFIX) && it.lastModified() < cutoff }?.forEach { it.delete() }
            val file = File(dir, "$PREFIX${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Lyric poster", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, "Share lyrics")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
        true
    }.getOrDefault(false)

    /** Adds the PNG to Pictures/DazzIt. Android 9 and older need storage permission first. */
    suspend fun saveToPictures(context: Context, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "DazzIt_lyrics_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DazzIt")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = runCatching { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
            ?: return@withContext false
        val written = runCatching {
            checkNotNull(resolver.openOutputStream(uri)).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
        }.isSuccess
        if (!written) runCatching { resolver.delete(uri, null, null) }
        written
    }
}
