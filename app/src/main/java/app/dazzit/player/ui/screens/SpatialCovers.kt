package app.dazzit.player.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LibraryBrowserItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.*

/** Share a small number of disk keys across zoom levels and both library views. */
internal fun coverPixels(displayPx: Float, limit: Int): Int {
    val bucket = when {
        displayPx <= 90 -> 96
        displayPx <= 138 -> 144
        displayPx <= 216 -> 224
        displayPx <= 320 -> 336
        displayPx <= 460 -> 480
        displayPx <= 700 -> 720
        else -> return limit
    }
    return if (limit > 0) min(limit, bucket) else bucket
}

internal fun wallRange(count: Int, stride: Int, center: Float, pan: Float, half: Float, cell: Float): IntRange {
    if (count <= 0 || stride <= 0 || cell <= 0f) return IntRange.EMPTY
    val low = floor(center + (-pan - half) / cell).toInt().coerceIn(0, count / stride)
    val high = ceil(center + (-pan + half) / cell).toInt().coerceIn(0, count / stride)
    return low * stride until min(count, (high + 1) * stride)
}

/** Axial rows sorted by q. Look up only rows and columns touching the viewport. */
internal class HexIndex(private val cells: List<Pair<Int, Int>>) {
    private val rows = cells.indices.groupBy { cells[it].second }.mapValues { (_, ids) ->
        ids.sortedBy { cells[it].first }
    }

    fun window(x: Float, y: Float, halfW: Float, halfH: Float): List<Int> = buildList {
        val bottom = floor((y - halfH) / 1.5f).toInt()
        val top = ceil((y + halfH) / 1.5f).toInt()
        for (r in bottom..top) {
            val row = rows[r] ?: continue
            val left = floor((x - halfW) / sqrt(3f) - r * 0.5f).toInt()
            val right = ceil((x + halfW) / sqrt(3f) - r * 0.5f).toInt()
            val start = row.binarySearchBy(left) { cells[it].first }
            for (i in (if (start < 0) -start - 1 else start) until row.size) {
                val id = row[i]
                if (cells[id].first > right) break
                add(id)
            }
        }
        sort()
    }
}

/** Speculative reads run serially, leaving the other decode slot for visible tiles. */
@Composable
internal fun WarmSpatialCovers(items: List<LibraryBrowserItem>, nearby: Iterable<Int>, pixels: Int) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(items, nearby, pixels) {
        if (pixels !in 1..720) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val unique = HashSet<android.net.Uri>()
            for (index in nearby) {
                ensureActive()
                val uri = items.getOrNull(index)?.primaryTrack?.uri ?: continue
                if (!unique.add(uri) || EmbeddedArtCache.getCached(uri, pixels) != null) continue
                if (EmbeddedArtCache.isKnownMiss(uri)) continue
                EmbeddedArtCache.load(context, uri, pixels)
            }
            // On a stationary overview, populate small libraries without evicting the visible window.
            if (pixels <= 144 && items.size.toLong() * pixels * pixels * 4 <=
                app.dazzit.player.ui.components.artBudget(Runtime.getRuntime().maxMemory()) * 3L / 4) {
                delay(500)
                for (item in items) {
                    ensureActive()
                    val uri = item.primaryTrack.uri ?: continue
                    if (unique.add(uri)) EmbeddedArtCache.load(context, uri, pixels)
                }
            }
        }
        // While the view rests, make small copies of covers never seen before, nearest first. Pulling a cover
        // out of a song is the slow part, so the next fast swipe only has to read a tiny picture.
        delay(900)
        val middle = nearby.minOrNull() ?: 0
        withContext(app.dazzit.player.core.QuietWork) {
            for (index in items.indices.sortedBy { abs(it - middle) }.take(1500)) {
                ensureActive()
                items[index].primaryTrack.uri?.let { app.dazzit.player.hardware.ArtworkLoader.prepareThumbnail(context, it) }
            }
        }
    }
}
