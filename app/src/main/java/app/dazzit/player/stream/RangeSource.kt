package app.dazzit.player.stream

import android.media.MediaDataSource
import java.io.File
import java.io.IOException

internal class RangeSource(
    private val cache: ReadAhead,
    private val owner: Boolean,
    private val onRelease: (() -> Unit)? = null,
) : MediaDataSource() {
    override fun getSize() = cache.length
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int) =
        cache.read(position, buffer, offset, size)
    override fun close() {
        if (owner) cache.close()
        onRelease?.invoke()
    }
}

private fun range(url: String, start: Long, count: Int, open: StreamConnection): Pair<Long, ByteArray>? {
    val c = open(url)
    try {
        c.setRequestProperty("Range", "bytes=$start-${start + count - 1}")
        c.setRequestProperty("Accept-Encoding", "identity")
        val code = c.responseCode
        // Explicit media refusals stay typed and terminal instead of collapsing
        // to null (which callers treated as "try a full download/another path").
        // Direct stream URLs carry no saved session, so these are guest refusals.
        if (code == 401 || code == 403) throw YouTubeAccessDenied(code, usedSavedSession = false)
        if (code != 206) return null
        val header = c.getHeaderField("Content-Range") ?: return null
        val total = header.substringAfterLast('/').toLongOrNull() ?: return null
        if (total !in 1L..256_000_000L || start >= total) throw IOException("Invalid stream length")
        val end = minOf(total, start + count) - 1
        if (header != "bytes $start-$end/$total") return null
        val bytes = ByteArray((end - start + 1).toInt())
        c.inputStream.use { java.io.DataInputStream(it).readFully(bytes) }
        return total to bytes
    } finally { c.disconnect() }
}

internal fun streamCueDue(positionMs: Long, durationMs: Long): Boolean =
    durationMs > 0 && positionMs in 1L until durationMs &&
        durationMs - positionMs <= maxOf(35_000L, durationMs / 4)

internal class StreamIntro(val url: String, val length: Long, val bytes: ByteArray, val cueMs: Long)

internal fun warmIntro(stream: Stream, open: StreamConnection = ::connect): StreamIntro? =
    range(stream.url, 0, 8 * BLOCK, open)?.let { (length, bytes) ->
        val cue = runCatching { uniffi.dazzit_core.analyzeStreamIntro(bytes)?.toLong() }.getOrNull()
        StreamIntro(stream.url, length, bytes, cue ?: 0L)
    }

internal fun openRanges(
    stream: Stream,
    mode: CacheMode,
    temp: File,
    targetBufferSeconds: Int = DEFAULT_STREAM_BUFFER_SECONDS,
    intro: StreamIntro? = null,
    open: StreamConnection = ::connect,
): ReadAhead? {
    if (mode == CacheMode.FULL) return null
    val before = System.nanoTime()
    val warm = intro?.takeIf { it.url == stream.url }
    val (length, first) = warm?.let { it.length to it.bytes } ?: range(stream.url, 0, BLOCK, open) ?: return null
    val window = BufferWindow(mode, stream.kbps, targetBufferSeconds)
    if (warm == null) window.sample(first.size, (System.nanoTime() - before) / 1_000_000)
    return ReadAhead(File(temp, "audio"), length, window, first, { start, count ->
        val response = range(stream.url, start, count, open)
        if (response == null || response.first != length) throw IOException("Range unavailable")
        response.second
    }, { temp.deleteRecursively() }).also { it.introCueMs = warm?.cueMs ?: 0L }
}
