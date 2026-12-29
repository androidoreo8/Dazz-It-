package app.dazzit.player.widget

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Small covers for the widgets. Never goes to the network, so it also respects Local-only mode, and
 * a cover that is not on the device yet is looked for again a little later.
 */
internal object WidgetArt {
    private const val KEEP = 18
    private const val TRY_AGAIN_MS = 20_000L

    private class Entry(val image: ImageBitmap?, val atMs: Long)

    private val covers = object : LinkedHashMap<String, Entry>(KEEP, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>) = size > KEEP
    }

    fun clear() = synchronized(covers) { covers.clear() }

    suspend fun load(context: Context, uri: String, coverUrl: String, px: Int): ImageBitmap? {
        if (uri.isBlank() && coverUrl.isBlank()) return null
        val key = "$px|$coverUrl|$uri"
        val now = SystemClock.elapsedRealtime()
        synchronized(covers) { covers[key] }?.let { if (it.image != null || now - it.atMs < TRY_AGAIN_MS) return it.image }
        val image = try {
            withTimeoutOrNull(2_500L) { decode(context, uri, coverUrl, px) }?.let { square(it, px) }?.asImageBitmap()
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (_: Exception) {
            null
        }
        synchronized(covers) { covers[key] = Entry(image, now) }
        return image
    }

    private suspend fun decode(context: Context, uri: String, coverUrl: String, px: Int): Bitmap? {
        if (coverUrl.isNotBlank()) {
            val request = ImageRequest.Builder(context)
                .data(upgradeYouTubeArtworkUrl(coverUrl))
                .size(px)
                .allowHardware(false)
                .networkCachePolicy(CachePolicy.DISABLED)
                .build()
            (coil.Coil.imageLoader(context).execute(request) as? SuccessResult)?.let { return it.drawable.toBitmap() }
        }
        if (uri.isBlank()) return null
        val parsed = Uri.parse(uri)
        if (parsed.scheme?.startsWith("http") == true) return null
        return ArtworkLoader.loadNotificationBitmap(context, parsed, px)
    }

    /** The middle square, no bigger than asked, as a plain software bitmap the widget can draw. */
    private fun square(source: Bitmap, px: Int): Bitmap {
        val plain = if (source.config == Bitmap.Config.ARGB_8888) source else source.copy(Bitmap.Config.ARGB_8888, false)
        val side = minOf(plain.width, plain.height)
        val cut = if (plain.width == plain.height) plain else {
            Bitmap.createBitmap(plain, (plain.width - side) / 2, (plain.height - side) / 2, side, side)
        }
        return if (side <= (px * 1.25f).roundToInt()) cut else Bitmap.createScaledBitmap(cut, px, px, true)
    }
}
