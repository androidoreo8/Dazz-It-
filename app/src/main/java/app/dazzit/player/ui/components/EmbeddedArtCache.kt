package app.dazzit.player.ui.components

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.dazzit.player.data.PerformanceTelemetry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update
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

internal const val DEFAULT_ART_MISS_TTL_MS = 15_000L

/**
 * Thread-safe bounded negative-miss cache with a short TTL so transient failures
 * (such as an unmounted removable SD card) never permanently lock tracks to missing art.
 */
internal class ArtMissTracker(
    private val ttlMs: Long = DEFAULT_ART_MISS_TTL_MS,
    private val maxEntries: Int = 2048,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val entries = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun recordMiss(key: String) {
        if (key.isNotEmpty()) entries[key] = nowMs()
    }

    @Synchronized
    fun isFreshMiss(key: String): Boolean {
        val ts = entries[key] ?: return false
        if (nowMs() - ts < ttlMs) return true
        entries.remove(key)
        return false
    }

    @Synchronized
    fun remove(key: String): Boolean = entries.remove(key) != null

    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean): Int {
        var removed = 0
        val it = entries.entries.iterator()
        while (it.hasNext()) {
            if (predicate(it.next().key)) {
                it.remove()
                removed++
            }
        }
        return removed
    }

    @Synchronized
    fun clear(): Int {
        val count = entries.size
        entries.clear()
        return count
    }

    @Synchronized
    fun size(): Int = entries.size
}

/** RFC 3986 percent-decoding that preserves literal `+` characters in folder and file names. */
internal fun decodePercentEncoding(input: String): String {
    if ('%' !in input) return input
    val out = java.io.ByteArrayOutputStream(input.length)
    var i = 0
    while (i < input.length) {
        val ch = input[i]
        if (ch == '%' && i + 2 < input.length) {
            val hi = input[i + 1].digitToIntOrNull(16)
            val lo = input[i + 2].digitToIntOrNull(16)
            if (hi != null && lo != null) {
                out.write((hi shl 4) or lo)
                i += 3
                continue
            }
        }
        val bytes = ch.toString().toByteArray(Charsets.UTF_8)
        out.write(bytes)
        i++
    }
    return out.toString(Charsets.UTF_8.name())
}

internal fun normalizeFolderPath(raw: String): String {
    val decoded = decodePercentEncoding(raw.trim()).replace('\\', '/')
    val withoutScheme = when {
        decoded.startsWith("file://", ignoreCase = true) -> decoded.substring(7)
        else -> decoded
    }
    val collapsed = withoutScheme.replace(Regex("/+"), "/")
    return if (collapsed.length > 1) collapsed.trimEnd('/') else collapsed
}

/**
 * Produces a folder/URI-scoped cache key for sibling cover lookup so identical album names
 * in different folders or on different removable SD volumes never collide.
 */
internal fun siblingArtKey(folderPath: String, fileName: String): String {
    val normalizedFolder = normalizeFolderPath(folderPath)
    val normalizedFile = fileName.trim().lowercase(java.util.Locale.US)
    return "folder:$normalizedFolder/$normalizedFile"
}

/**
 * Extracts a stable folder key from `file://` and SAF document URIs.
 * Returns `null` for opaque ID URIs (such as `content://media/external/audio/media/42`).
 */
internal fun artFolderKey(uriString: String): String? {
    if (uriString.isBlank()) return null
    val decoded = decodePercentEncoding(uriString.trim()).replace('\\', '/')
    return when {
        decoded.startsWith("file://", ignoreCase = true) -> {
            val path = decoded.substring(7).replace(Regex("/+"), "/")
            val idx = path.lastIndexOf('/')
            if (idx <= 0) null else "file://${path.substring(0, idx)}"
        }
        decoded.startsWith("content://", ignoreCase = true) -> {
            if (decoded.startsWith("content://media/", ignoreCase = true)) return null
            val docMarker = "/document/"
            val docIdx = decoded.indexOf(docMarker)
            if (docIdx >= 0) {
                val authority = decoded.substring(0, docIdx)
                val docId = decoded.substring(docIdx + docMarker.length)
                val sepIdx = maxOf(docId.lastIndexOf('/'), docId.lastIndexOf(':'))
                if (sepIdx <= 0) null else "$authority$docMarker${docId.substring(0, sepIdx).trimEnd('/')}"
            } else {
                null
            }
        }
        else -> {
            val normalized = normalizeFolderPath(decoded)
            val idx = normalized.lastIndexOf('/')
            if (idx <= 0) null else normalized.substring(0, idx)
        }
    }
}

/**
 * Matches a track URI against [folderPath] on strict path segment boundaries so
 * `/Music/Pop` never falsely invalidates `/Music/Pop2`.
 */
internal fun uriMatchesFolder(uriString: String, folderPath: String): Boolean {
    val target = normalizeFolderPath(folderPath)
    if (target.isBlank() || target == "/") return false
    val decodedUri = decodePercentEncoding(uriString).replace('\\', '/')
    val candidatePath = when {
        decodedUri.startsWith("file://", ignoreCase = true) ->
            decodedUri.substring(7).replace(Regex("/+"), "/")
        decodedUri.contains("/document/") -> {
            val docId = decodedUri.substringAfter("/document/")
            val colonIdx = docId.indexOf(':')
            if (colonIdx > 0) {
                val vol = docId.substring(0, colonIdx)
                val rel = docId.substring(colonIdx + 1).trimStart('/')
                if (target.contains(':')) {
                    "$vol:$rel"
                } else {
                    if (vol.equals("primary", ignoreCase = true)) "/storage/emulated/0/$rel"
                    else "/storage/$vol/$rel"
                }
            } else {
                docId
            }
        }
        decodedUri.startsWith("/") -> decodedUri.replace(Regex("/+"), "/")
        else -> return false
    }
    val normalizedCandidate = if (candidatePath.length > 1) candidatePath.trimEnd('/') else candidatePath
    if (normalizedCandidate == target) return true
    if (normalizedCandidate.startsWith("$target/")) return true
    if (normalizedCandidate.startsWith("$target:")) return true
    return false
}

/** Bumped when a cover colour is cached, so the bar tint can look again. */
internal val coverColorRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)

object EmbeddedArtCache {
    /** Drop references only. Compose may still be drawing the same bitmaps. */
    internal fun trim(level: Int) {
        val target = retainedArtBytes(level, cache.maxSize()) ?: return
        synchronized(sizes) { cache.trimToSize(target) }
        app.dazzit.player.hardware.ArtworkLoader.clearThumbnails()
        if (target == 0) {
            accentCache.evictAll()
            misses.clear()
        }
    }

    private val sizes = mutableMapOf<String, MutableSet<Int>>()
    private val cache = object : LruCache<String, ImageBitmap>(artBudget(Runtime.getRuntime().maxMemory())) {
        override fun sizeOf(key: String, value: ImageBitmap) =
            (value.width.toLong() * value.height * 4).coerceIn(1024L, Int.MAX_VALUE.toLong()).toInt()

        override fun entryRemoved(evicted: Boolean, key: String, oldValue: ImageBitmap, newValue: ImageBitmap?) {
            if (newValue != null) return
            val path = key.substringBeforeLast('_')
            val dim = key.substringAfterLast('_').toIntOrNull() ?: return
            sizes[path]?.let { entries ->
                entries.remove(dim)
                if (entries.isEmpty()) sizes.remove(path)
            }
        }
    }
    private val accentCache = object : LruCache<String, Color>(180) {}
    /** Incremented whenever cached artwork is invalidated so Compose loaders re-fetch immediately. */
    private val _revision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val revision: kotlinx.coroutines.flow.StateFlow<Long> = _revision
    // Bounded TTL avoids permanently locking tracks to placeholder gradients after a transient decode failure.
    private const val MISS_RETRY_TTL_MS = DEFAULT_ART_MISS_TTL_MS
    private val misses = ArtMissTracker(ttlMs = MISS_RETRY_TTL_MS, maxEntries = 2048)
    private val locks = Array(128) { Mutex() }

    private fun isFreshMiss(rawUriKey: String): Boolean = misses.isFreshMiss(rawUriKey)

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

    /** Clears all negative-miss entries so UI loaders retry missing covers (e.g. after SD remount). */
    fun invalidateMisses() {
        if (misses.clear() > 0) _revision.value++
    }

    fun clearMisses() {
        invalidateMisses()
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
                if (!rawUriKey.contains("/.part-")) misses.recordMiss(rawUriKey)
                return@withLock null
            }
            val img = result.bitmap.asImageBitmap()
            synchronized(sizes) {
                sizes.getOrPut(rawUriKey) { mutableSetOf() }.add(maxDimPx)
                cache.put(key, img)
            }
            result.accent?.let {
                if (accentCache.put(rawUriKey, it) != it) coverColorRevision.update { count -> count + 1 }
            }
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

    /**
     * Targeted invalidation for every cached bitmap, accent swatch, and negative miss
     * whose URI falls inside [folderPath] (strict path-segment boundary matching).
     */
    fun invalidateFolder(folderPath: String) {
        if (folderPath.isBlank()) return
        var changed = misses.removeMatching { uriMatchesFolder(it, folderPath) } > 0
        for (accentKey in accentCache.snapshot().keys) {
            if (uriMatchesFolder(accentKey, folderPath)) {
                accentCache.remove(accentKey)
                changed = true
            }
        }
        synchronized(sizes) {
            val matching = sizes.keys.filter { uriMatchesFolder(it, folderPath) }
            for (rawUriKey in matching) {
                sizes.remove(rawUriKey)?.forEach { dim ->
                    cache.remove("${rawUriKey}_$dim")
                }
                changed = true
            }
        }
        if (changed) _revision.value++
    }
}

