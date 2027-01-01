package app.dazzit.player.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils.blendARGB
import androidx.core.graphics.drawable.toBitmap
import app.dazzit.player.R
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.translucentVinylTint
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Shared loader results are borrowed only while printing. Never recycle a cache entry. */
private suspend fun LibraryTrack.cover(context: Context, pixels: Int): Bitmap? {
    val local = uri?.takeIf {
        it.scheme == "file" || it.scheme == "content" && it.authority in setOf(
            "media", "com.android.providers.media.documents", "com.android.externalstorage.documents",
        )
    }
    if (local != null) {
        runCatching { ArtworkLoader.loadNotificationBitmap(context, local, pixels) }.getOrNull()?.let { return it }
    }
    currentCoroutineContext().ensureActive()
    if (!coverUrl.startsWith("https://") && !coverUrl.startsWith("http://")) return null
    return runCatching {
        val request = ImageRequest.Builder(context)
            .data(upgradeYouTubeArtworkUrl(coverUrl))
            .networkCachePolicy(CachePolicy.DISABLED)
            .allowHardware(false).size(pixels).scale(Scale.FIT).build()
        (coil.Coil.imageLoader(context).execute(request) as? SuccessResult)?.drawable?.toBitmap()
    }.getOrNull()
}

internal suspend fun pressingCovers(
    context: Context,
    summary: DazzWazzItSummary,
    queue: List<LibraryTrack>,
): List<Bitmap> {
    val ranked = summary.topTracks.mapNotNull { song ->
        queue.firstOrNull { it.id == song.id }
            ?: queue.firstOrNull { it.title == song.title && it.artist == song.artist && it.album == song.album }
    }.toMutableList()
    val album = summary.topAlbum?.takeUnless { it.isBlank() || it == "Unknown Album" }
    if (album != null && ranked.none { it.album == album }) {
        queue.firstOrNull { it.album == album }?.let { ranked.add(minOf(1, ranked.size), it) }
    }
    val covers = mutableListOf<Bitmap>()
    val albums = mutableSetOf<String>()
    for (track in ranked) {
        currentCoroutineContext().ensureActive()
        val key = track.album.takeUnless { it.isBlank() || it == "Unknown Album" } ?: track.id
        if (key in albums) continue
        val image = track.cover(context, if (covers.isEmpty()) 720 else 480) ?: continue
        albums.add(key)
        covers.add(image)
        if (covers.size == 3) break
    }
    return covers
}

internal class PressingArt(
    val front: Bitmap,
    val back: Bitmap,
    val disc: Bitmap,
    val wrap: Bitmap,
    private val ground: Int,
) {
    /** This very bitmap is shown for approval, then encoded without drawing the window. */
    fun picture(face: CardFace): Bitmap {
        val result = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(ground)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (face == CardFace.RECORD) {
            canvas.drawBitmap(disc, null, RectF(402f, 210f, 1062f, 870f), paint)
            canvas.drawBitmap(front, null, RectF(18f, 210f, 678f, 870f), paint)
        } else {
            canvas.drawBitmap(if (face == CardFace.BACK) back else front, null, RectF(0f, 0f, 1080f, 1080f), paint)
        }
        return result
    }
}

internal class PressInks(context: Context, val copy: ListeningPressing, covers: List<Bitmap>) {
    val regular: Typeface = context.resources.getFont(R.font.inter_regular)
    val bold: Typeface = context.resources.getFont(R.font.inter_bold)
    private val colours = covers.mapNotNull { ArtworkLoader.sampleBitmapAccent(it)?.toArgb() }
    private val hue = Math.floorMod(copy.seed, 360).toFloat()
    val tint = colours.firstOrNull() ?: Color.HSVToColor(floatArrayOf(hue, .68f, .78f))
    val vinyl = if (copy.empty) 0xff26282c.toInt()
        else translucentVinylTint(androidx.compose.ui.graphics.Color(tint)).toArgb()
    val second = colours.getOrNull(1) ?: Color.HSVToColor(floatArrayOf((hue + 147f) % 360f, .56f, .94f))
    val paper = if (copy.empty) 0xfffaf9f4.toInt() else blendARGB(0xfffff9ed.toInt(), tint, .13f)
    val ink = blendARGB(tint, 0xff140f1a.toInt(), .82f)
}

private fun layer(size: Int, draw: Canvas.() -> Unit): Bitmap {
    val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    Canvas(result).apply {
        scale(size / 1080f, size / 1080f)
        translate(40f, 40f)
        draw()
    }
    return result
}

internal suspend fun printPressing(
    context: Context,
    copy: ListeningPressing,
    covers: List<Bitmap>,
): PressingArt {
    currentCoroutineContext().ensureActive()
    val inks = PressInks(context, copy, covers)
    val front = layer(1080) { jacket(inks, covers, back = false) }
    currentCoroutineContext().ensureActive()
    val back = layer(1080) { jacket(inks, covers, back = true) }
    currentCoroutineContext().ensureActive()
    return PressingArt(front, back, layer(720) { record(inks) }, layer(540) { film(inks) },
        blendARGB(inks.paper, inks.ink, .22f))
}
