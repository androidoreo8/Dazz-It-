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

internal class ExpiredStreamLink : IOException("Stream link expired")

internal fun range(
    stream: Stream, start: Long, count: Int, open: StreamConnection, nowMs: Long,
    expectedMime: String? = null,
): Pair<Long, ByteArray>? {
    if (stream.expired(nowMs)) throw ExpiredStreamLink()
    return mediaRange(stream.url, start, count, open, expectedMime)
}

internal fun mediaRange(
    url: String, start: Long, count: Int, open: StreamConnection, expectedMime: String?,
): Pair<Long, ByteArray>? {
    val c = open(url)
    try {
        c.setRequestProperty("Range", "bytes=$start-${start + count - 1}")
        c.setRequestProperty("Accept-Encoding", "identity")
        val code = c.responseCode
        // Explicit media refusals stay typed and terminal instead of collapsing
        // to null (which callers treated as "try a full download/another path").
        // Direct stream URLs carry no saved session, so these are guest refusals.
        if (code.isYouTubeDenial()) throw YouTubeAccessDenied(code, usedSavedSession = false)
        if (code == 408 || code in 500..599) throw IOException("Range HTTP $code")
        if (code != 206) return null
        if (expectedMime != null && c.contentType?.substringBefore(';')?.trim() != expectedMime) return null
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

/**
 * A song link that can go dead in the middle of a song: YouTube answers 403 although the song is still
 * allowed. Some guest IDs only get the first 1 MB of a song, so the new link should come from a new guest ID.
 * At most [RENEWALS] in a row; after that, or when the new request itself is refused, the refusal is final.
 */
internal class RenewingLink(first: Stream, private val renew: (() -> Stream)?) {
    private var stream = first
    private var renewed = 0

    fun <T> use(
        videoId: String? = null, reader: Boolean = true, resetOnSuccess: Boolean = true,
        block: (Stream) -> T,
    ): T {
        while (true) {
            val failure = try {
                return block(stream).also { if (resetOnSuccess) renewed = 0 }
            } catch (e: ExpiredStreamLink) {
                if (videoId != null) invalidateResolvedStreamCache(videoId, stream)
                e
            } catch (e: YouTubeAccessDenied) {
                if (videoId != null) invalidateResolvedStreamCache(videoId, stream)
                if (e.statusCode != 403) throw e
                e
            }
            if (renew == null || renewed >= RENEWALS) throw failure
            renewed++
            stream = try {
                renew.invoke()
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (!reader) throw e
                // The account changed or the cache was cleared; this reader is on its way out.
                throw failure
            }
        }
    }

    private companion object { const val RENEWALS = 2 }
}

internal fun streamCueDue(positionMs: Long, durationMs: Long): Boolean =
    durationMs > 0 && positionMs in 1L until durationMs &&
        durationMs - positionMs <= maxOf(35_000L, durationMs / 4)

internal class StreamIntro(val url: String, val length: Long, val bytes: ByteArray, val cueMs: Long)

internal fun warmIntro(stream: Stream, open: StreamConnection = ::connect): StreamIntro? =
    range(stream, 0, 8 * BLOCK, open, System.currentTimeMillis())?.let { (length, bytes) ->
        val cue = runCatching { uniffi.dazzit_core.analyzeStreamIntro(bytes)?.toLong() }
            .onFailure { it.throwIfCancelledOrRefused() }.getOrNull()
        StreamIntro(stream.url, length, bytes, cue ?: 0L)
    }

internal fun openRanges(
    stream: Stream,
    mode: CacheMode,
    temp: File,
    targetBufferSeconds: Int = DEFAULT_STREAM_BUFFER_SECONDS,
    intro: StreamIntro? = null,
    open: StreamConnection = ::connect,
    renew: (() -> Stream)? = null,
    videoId: String? = null,
    nowMs: () -> Long = System::currentTimeMillis,
): ReadAhead? {
    if (mode == CacheMode.FULL) return null
    val before = System.nanoTime()
    val warm = intro?.takeIf { it.url == stream.url }
    val (length, first) = warm?.let { it.length to it.bytes } ?: range(stream, 0, BLOCK, open, nowMs()) ?: return null
    val window = BufferWindow(mode, stream.kbps, targetBufferSeconds)
    if (warm == null) window.sample(first.size, (System.nanoTime() - before) / 1_000_000)
    val link = RenewingLink(stream, renew)
    return ReadAhead(File(temp, "audio"), length, window, first, { start, count ->
        val response = link.use(videoId) {
            if (it !== stream && (stream.itag <= 0 || stream.itag != it.itag)) throw IOException("Stream format changed")
            range(it, start, count, open, nowMs())
        }
        // A new link must lead to the very same file, or the song would break at the seam.
        if (response == null || response.first != length) throw IOException("Range unavailable")
        response.second
    }, { temp.deleteRecursively() }).also { it.introCueMs = warm?.cueMs ?: 0L }
}
