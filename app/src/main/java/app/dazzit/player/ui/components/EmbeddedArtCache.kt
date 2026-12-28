package app.dazzit.player.ui.components

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.dazzit.player.data.PerformanceTelemetry
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun artBudget(heap: Long) = (heap / 8).coerceIn(8L shl 20, 72L shl 20).toInt()

@Suppress("DEPRECATION")
internal fun retainedArtBytes(level: Int, budget: Int): Int? {
    val hidden = android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
    return when {
        level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> 0
        level >= hidden -> budget / 4
        level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> 0
        level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> budget / 2
        else -> null
    }
}

object EmbeddedArtCache {
    /** Drop references only. Compose may still be drawing the same bitmaps. */
    internal fun trim(level: Int) {
        val target = retainedArtBytes(level, cache.maxSize()) ?: return
        synchronized(sizes) { cache.trimToSize(target) }
        app.dazzit.player.hardware.ArtworkLoader.clearThumbnails()
        if (target == 0) {
            accentCache.evictAll()
            misses.evictAll()
        }
    }

    private val sizes = mutableMapOf<String, MutableSet<Int>>()
    private val cache = object : LruCache<String, ImageBitmap>(artBudget(Runtime.getRuntime().maxMemory())) {
        override fun sizeOf(key: String, value: ImageBitmap) =
            (value.width.toLong() * value.height * 4).coerceIn(1024L, Int.MAX_VALUE.toLong()).toInt()

        override fun entryRemoved(evicted: Boolean, key: String, oldValue: ImageBitmap, newValue: ImageBitmap?) {
            if (newValue != null) return
            val path = key.substringBeforeLast('_')
            sizes[path]?.let { entries ->
                entries.remove(key.substringAfterLast('_').toInt())
                if (entries.isEmpty()) sizes.remove(path)
            }
        }
    }
    private val accentCache = object : LruCache<String, Color>(180) {}
    /** Incremented whenever cached artwork is invalidated so Compose loaders re-fetch immediately. */
    private val _revision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val revision: kotlinx.coroutines.flow.StateFlow<Long> = _revision
    // Bounded TTL avoids permanently locking tracks to placeholder gradients after a transient decode failure.
    private const val MISS_RETRY_TTL_MS = 15_000L
    private val misses = LruCache<String, Long>(2048)
    private val locks = Array(128) { Mutex() }

    private fun isFreshMiss(rawUriKey: String): Boolean {
        val ts = misses.get(rawUriKey) ?: return false
        if (System.currentTimeMillis() - ts < MISS_RETRY_TTL_MS) return true
        misses.remove(rawUriKey)
        return false
    }

    private fun cacheKey(uri: Uri, maxDimPx: Int): String = "${uri}_$maxDimPx"

    fun getCached(uri: Uri, maxDimPx: Int = 0): ImageBitmap? {
        val bmp = cache.get(cacheKey(uri, maxDimPx))
        if (bmp != null) PerformanceTelemetry.recordArtCacheAccess(hit = true)
        return bmp
    }

    /**
     * Returns the exact cached resolution if available, or falls back synchronously to the largest
     * already-cached resolution for [uri] (treating `0` as Full native resolution) so
     * shared-element transitions never flash the fallback placeholder.
     */
    fun getBestCached(uri: Uri, preferredMaxDimPx: Int = 0): ImageBitmap? {
        getCached(uri, preferredMaxDimPx)?.let { return it }
        val bestBmp = synchronized(sizes) {
            val dim = sizes[uri.toString()]?.maxByOrNull { if (it == 0) Int.MAX_VALUE else it } ?: return null
            cache.get(cacheKey(uri, dim))
        }
        if (bestBmp != null) PerformanceTelemetry.recordArtCacheAccess(hit = true)
        return bestBmp
    }

    fun getAccentColor(uri: Uri): Color? = accentCache.get(uri.toString())

    fun isKnownMiss(uri: Uri): Boolean = isFreshMiss(uri.toString())

    fun clearMisses() {
        misses.evictAll()
    }

    suspend fun prewarm(context: Context, uris: List<Uri?>, maxDimPx: Int = 0) {
        val targets = uris.asSequence()
            .filterNotNull()
            .distinct()
            .filter { getCached(it, maxDimPx) == null && !isKnownMiss(it) }
            .take(12)
            .toList()
        if (targets.isEmpty()) return
        withContext(Dispatchers.IO) {
            coroutineScope {
                targets.map { targetUri ->
                    async { load(context, targetUri, maxDimPx) }
                }.awaitAll()
            }
        }
    }

    suspend fun load(context: Context, uri: Uri, maxDimPx: Int = 0): ImageBitmap? {
        val rawUriKey = uri.toString()
        val key = cacheKey(uri, maxDimPx)
        cache.get(key)?.let {
            PerformanceTelemetry.recordArtCacheAccess(hit = true)
            return it
        }
        if (isFreshMiss(rawUriKey)) return null
        PerformanceTelemetry.recordArtCacheAccess(hit = false)

        return locks[key.hashCode() and 127].withLock {
            cache.get(key)?.let { return@withLock it }
            if (isFreshMiss(rawUriKey)) return@withLock null
            val result = app.dazzit.player.hardware.ArtworkLoader.loadBitmapWithAccent(
                context = context,
                uri = uri,
                maxDimPx = maxDimPx,
            )
            if (result == null) {
                if (!rawUriKey.contains("/.part-")) misses.put(rawUriKey, System.currentTimeMillis())
                return@withLock null
            }
            val img = result.bitmap.asImageBitmap()
            synchronized(sizes) {
                sizes.getOrPut(rawUriKey) { mutableSetOf() }.add(maxDimPx)
                cache.put(key, img)
            }
            result.accent?.let { accentCache.put(rawUriKey, it) }
            img
        }
    }

    fun invalidateUri(uri: Uri) {
        val rawUriKey = uri.toString()
        misses.remove(rawUriKey)
        accentCache.remove(rawUriKey)
        synchronized(sizes) {
            sizes.remove(rawUriKey)?.forEach { cache.remove(cacheKey(uri, it)) }
        }
        _revision.value++
    }
}

