package app.dazzit.youtube

import android.content.Context
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.PlayableStream
import com.metrolist.innertubex.extraction.YouTubeStreams
import com.metrolist.innertubex.extraction.potoken.WebViewTokenProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request

/** One song's sound, readable at any byte. Never log what is in here: the addresses are signed. */
internal interface Song {
    val mime: String
    val codecs: String
    val bitrate: Int
    val sampleRate: Int
    val length: Long
    val transport: String
    /** Which YouTube client supplied it. */
    val profile: String

    /** Blocks until the bytes are there. */
    fun read(start: Long, count: Int): ByteArray
    fun close() {}
}

internal class Songs(context: Context) {
    private val dir = File(context.cacheDir, "songs").apply { deleteRecursively(); mkdirs() }
    private val web = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private val streams = YouTubeStreams(InnerTube(HttpClient(OkHttp)), WebViewTokenProvider(context))
    private val open = LinkedHashMap<String, Song>(8, 1f, true)
    private val pending = HashMap<String, Deferred<Song>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun existing(id: String): Song? = synchronized(open) { open[id] }

    /** Two calls for the same song share one search; different songs do not wait for each other. */
    fun get(id: String): Song {
        val search = synchronized(open) {
            open[id]?.let { return it }
            pending.getOrPut(id) {
                scope.async {
                    try {
                        withTimeout(40_000) { find(id) }.also { keep(id, it) }
                    } finally {
                        synchronized(open) { pending.remove(id) }
                    }
                }
            }
        }
        return runBlocking { search.await() }
    }

    /** The same song from another client after [broken] stopped, if it is the very same file. */
    fun replace(id: String, broken: Song): Song? {
        existing(id)?.let { if (it !== broken) return it }
        val next = runCatching { runBlocking { withTimeout(25_000) { find(id, setOf(broken.profile)) } } }.getOrNull()
        if (next != null && next.length == broken.length && next.mime == broken.mime && next.codecs == broken.codecs) {
            keep(id, next)
            broken.close()
            return next
        }
        next?.close()
        drop(id)
        return null
    }

    fun drop(id: String) {
        synchronized(open) { open.remove(id) }?.close()
    }

    private fun keep(id: String, song: Song) {
        val old = synchronized(open) {
            open[id] = song
            if (open.size > MAX_OPEN) open.entries.iterator().run { next().value.also { remove() } } else null
        }
        old?.close()
    }

    /** A stream counts only once its first bytes arrive; otherwise the next client gets its turn. */
    private suspend fun find(id: String, avoid: Set<String> = emptySet()): Song {
        val failed = avoid.toMutableSet()
        var last: Exception? = null
        repeat(MAX_TRIES) {
            val playable = try {
                streams.resolve(id, HINTS, AudioQuality.HIGH, failed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw last ?: e
            }
            var song: Song? = null
            try {
                song = when (playable) {
                    is PlayableStream.Direct -> DirectSong(playable, web)
                    is PlayableStream.Sabr -> SabrSong(playable, File.createTempFile("song", null, dir))
                    is PlayableStream.Hls -> throw IOException("Live streams are not supported")
                }
                song.read(0, 1024)
                return song
            } catch (e: CancellationException) {
                song?.close()
                throw e
            } catch (e: Exception) {
                song?.close()
                last = e
                failed += playable.stream.profileId
            }
        }
        throw last ?: IOException("No playable stream")
    }

    private companion object {
        const val MAX_OPEN = 6
        const val MAX_TRIES = 4
        val HINTS = ContentHints().withStreamCapabilities(allowHls = false)
    }
}

/** An ordinary file on YouTube's servers, fetched in the piece sizes they allow. */
private class DirectSong(playable: PlayableStream.Direct, private val web: OkHttpClient) : Song {
    private val stream = playable.stream
    override val mime = stream.mimeType?.substringBefore(';') ?: "audio/mp4"
    override val codecs = stream.codecs.orEmpty()
    override val bitrate = stream.bitrate ?: 0
    override val sampleRate = stream.sampleRate ?: 0
    override val transport get() = "direct ${stream.clientName}"
    override val profile get() = stream.profileId
    override val length = stream.contentLengthBytes?.takeIf { it > 0 } ?: fetch(0, 1).second

    override fun read(start: Long, count: Int): ByteArray {
        val end = minOf(length, start + count)
        val out = ByteArray((end - start).toInt())
        var at = 0
        while (at < out.size) {
            val piece = fetch(start + at, minOf((out.size - at).toLong(), stream.rangeChunkSizeBytes.coerceAtLeast(1024)).toInt()).first
            if (piece.isEmpty()) throw IOException("Empty answer")
            piece.copyInto(out, at)
            at += piece.size
        }
        return out
    }

    private fun fetch(start: Long, count: Int): Pair<ByteArray, Long> {
        val request = Request.Builder().url(stream.audioUrl).apply {
            stream.headers.forEach { (name, value) -> header(name, value) }
            header("Range", "bytes=$start-${start + count - 1}")
        }.build()
        web.newCall(request).execute().use { answer ->
            if (answer.code != 206) throw IOException("HTTP ${answer.code}")
            val total = answer.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: throw IOException("No length")
            val bytes = answer.body.bytes()
            return (if (bytes.size > count) bytes.copyOf(count) else bytes) to total
        }
    }
}

/** YouTube's segmented stream, written in order to a private file that can be read while it grows. */
private class SabrSong(playable: PlayableStream.Sabr, private val file: File) : Song {
    private val stream = playable.stream
    override val mime = stream.mimeType?.substringBefore(';') ?: "audio/webm"
    override val codecs = stream.codecs.orEmpty()
    override val bitrate = stream.bitrate ?: 0
    override val sampleRate = stream.sampleRate ?: 0
    override val transport get() = "segmented ${stream.clientName}"
    override val profile get() = stream.profileId
    override val length = stream.contentLengthBytes ?: playable.bootstrap.contentLengthBytes
        ?: throw IOException("No length")
    private val lock = Object()
    private val disk = RandomAccessFile(file, "rw")
    private var have = 0L
    private var failure: Throwable? = null
    private var closed = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        scope.launch {
            try {
                playable.audio(partialSegments = true).collect { chunk ->
                    synchronized(lock) {
                        if (closed) return@collect
                        if (chunk.startRange > have) throw IOException("Missing part")
                        disk.seek(chunk.startRange)
                        disk.write(chunk.data)
                        have = maxOf(have, chunk.endRangeExclusive)
                        lock.notifyAll()
                    }
                }
                if (have < length) throw IOException("Stream ended early")
            } catch (e: Throwable) {
                synchronized(lock) { failure = e; lock.notifyAll() }
                if (e is CancellationException) throw e
            }
        }
    }

    override fun read(start: Long, count: Int): ByteArray {
        val end = minOf(length, start + count)
        synchronized(lock) {
            val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (have < end) {
                if (closed) throw IOException("Closed")
                failure?.let { throw IOException("Stream stopped (${it.javaClass.simpleName})") }
                val left = TimeUnit.NANOSECONDS.toMillis(limit - System.nanoTime())
                if (left <= 0) throw IOException("Too slow")
                lock.wait(left)
            }
            if (closed) throw IOException("Closed")
            disk.seek(start)
            return ByteArray((end - start).toInt()).also { disk.readFully(it) }
        }
    }

    override fun close() {
        scope.cancel()
        synchronized(lock) {
            closed = true
            lock.notifyAll()
            disk.close()
        }
        file.delete()
    }
}
