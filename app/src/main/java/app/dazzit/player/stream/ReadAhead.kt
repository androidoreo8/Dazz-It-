package app.dazzit.player.stream

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.concurrent.thread

enum class CacheMode(val label: String, val hint: String) {
    AUTO("Auto", "Adapts buffer up to 60s on slow links."),
    AHEAD("Ahead", "Buffers your chosen window ahead."),
    FULL("Full Song", "Downloads full track first."),
}

internal const val BLOCK = 64 * 1024

internal class BufferWindow(
    private val mode: CacheMode,
    kbps: Int,
    targetBufferSeconds: Int = DEFAULT_STREAM_BUFFER_SECONDS,
) {
    private val bytesPerSecond = kbps.coerceIn(32, 1024) * 125
    private val baseSeconds = targetBufferSeconds.coerceIn(MIN_STREAM_BUFFER_SECONDS, MAX_STREAM_BUFFER_SECONDS)
    private var speed = 0.0
    fun sample(count: Int, elapsedMs: Long) {
        val ratio = count * 1000.0 / elapsedMs.coerceAtLeast(1) / bytesPerSecond
        speed = if (speed == 0.0 || ratio < speed) ratio else 0.75 * speed + 0.25 * ratio
    }
    val seconds: Int get() = when {
        mode == CacheMode.AHEAD -> baseSeconds
        speed < 1.5 -> MAX_STREAM_BUFFER_SECONDS
        speed < 3 -> (baseSeconds * 2).coerceAtMost(MAX_STREAM_BUFFER_SECONDS)
        else -> baseSeconds
    }
    val blocks: Int get() = (seconds * bytesPerSecond + BLOCK - 1) / BLOCK
}

/** One writer, random-access extractor reads. Missing blocks always take priority over prefetch. */
internal class ReadAhead(
    file: File,
    val length: Long,
    private val window: BufferWindow,
    first: ByteArray,
    private val fetch: (Long, Int) -> ByteArray,
    private val discard: () -> Unit,
) : Closeable {
    var introCueMs: Long = 0L
    private val lock = Object()
    private val diskLock = Any()
    // Only immutable complete blocks are published. Retain recently read blocks even
    // when prefetch is already far ahead of the extractor.
    private val hot = LinkedHashMap<Int, ByteArray>(4, 1f, true)
    private fun remember(index: Int, bytes: ByteArray) {
        hot[index] = bytes
        if (hot.size > 3) hot.remove(hot.keys.first())
    }
    private val disk = RandomAccessFile(file, "rw")
    private val ready = BooleanArray(((length + BLOCK - 1) / BLOCK).toInt())
    private var filled = 1
    private var cursor = 0
    private var requested = -1
    @Volatile private var closed = false
    private var failure: Exception? = null
    private var refusalListener: ((Exception) -> Unit)? = null

    fun refusal(): Exception? = synchronized(lock) { failure?.takeIf { it.isTerminalProviderRefusal() } }

    // The worker starts in init and may already have failed by the time a listener attaches.
    fun onRefusal(listener: (Exception) -> Unit) {
        val past = synchronized(lock) {
            if (failure == null) refusalListener = listener
            failure
        }
        if (past?.isTerminalProviderRefusal() == true) listener(past)
    }

    private var publish: (() -> Unit)? = null

    init {
        require(first.isNotEmpty() && first.size <= length &&
            (first.size.toLong() == length || first.size % BLOCK == 0))
        disk.setLength(0)
        disk.write(first)
        filled = (first.size - 1) / BLOCK + 1
        ready.fill(true, 0, filled)
        for (index in 0 until minOf(filled, 3)) {
            hot[index] = first.copyOfRange(index * BLOCK, minOf(first.size, (index + 1) * BLOCK))
        }
        thread(name = "Song prefetch", isDaemon = true) { download() }
    }

    fun commitWhenComplete(action: () -> Unit) = synchronized(lock) {
        failure?.let { throw IOException("Buffer unavailable", it) }
        publish = action
        lock.notifyAll()
    }

    fun read(position: Long, target: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position !in 0 until length) return -1
        val index = (position / BLOCK).toInt()
        val within = (position % BLOCK).toInt()
        val count = minOf(size.toLong(), (BLOCK - within).toLong(), length - position).toInt()
        val cached = synchronized(lock) {
            cursor = index
            lock.notifyAll()
            while (!closed && !ready[index]) {
                failure?.let { throw IOException("Buffer unavailable", it) }
                requested = index
                lock.notifyAll()
                lock.wait()
            }
            if (closed) return -1
            hot[index]
        }
        // Keep a missed block for the extractor's next small read, even when
        // prefetch is already many blocks ahead or the cache is complete.
        val block = cached ?: readBlock(index) ?: return -1
        block.copyInto(target, offset, within, within + count)
        return count
    }

    private fun readBlock(index: Int): ByteArray? {
        val start = index.toLong() * BLOCK
        val bytes = ByteArray(minOf(BLOCK.toLong(), length - start).toInt())
        synchronized(diskLock) {
            if (closed) return null
            disk.seek(start)
            disk.readFully(bytes)
        }
        synchronized(lock) {
            if (closed) return null
            remember(index, bytes)
        }
        return bytes
    }

    private fun next(): Int {
        if (requested >= 0 && !ready[requested]) return requested
        return (cursor until minOf(ready.size, cursor + window.blocks + 1)).firstOrNull { !ready[it] } ?: -1
    }

    private fun download() {
        try {
            while (true) {
                val index = synchronized(lock) {
                    while (!closed && next() < 0 && !(filled == ready.size && publish != null)) lock.wait()
                    if (closed || filled == ready.size) return
                    next()
                }
                val start = index.toLong() * BLOCK
                val count = minOf(BLOCK.toLong(), length - start).toInt()
                val before = System.nanoTime()
                val bytes = try {
                    fetch(start, count)
                } catch (e: IOException) {
                    // Explicit provider refusals are terminal: no range retry.
                    if (e.isTerminalProviderRefusal() || e is ExpiredStreamLink) throw e
                    synchronized(lock) { if (closed) return }
                    fetch(start, count)
                }
                if (bytes.size != count) throw IOException("Short range")
                synchronized(diskLock) {
                    if (closed) return
                    disk.seek(start)
                    disk.write(bytes)
                }
                synchronized(lock) {
                    if (closed) return
                    window.sample(count, (System.nanoTime() - before) / 1_000_000)
                    if (index in cursor..cursor + 2) remember(index, bytes)
                    ready[index] = true
                    filled++
                    lock.notifyAll()
                }
            }
        } catch (e: Exception) {
            val listener = synchronized(lock) {
                failure = e
                lock.notifyAll()
                refusalListener.also { refusalListener = null }
            }
            if (e.isTerminalProviderRefusal()) listener?.invoke(e)
        } finally {
            val commit = synchronized(lock) {
                refusalListener = null
                if (filled == ready.size) publish else null
            }
            try {
                commit?.invoke()
            } catch (_: Exception) {
                // Cache eviction or storage failure must not interrupt an open file.
            } finally {
                discard()
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            hot.clear()
            lock.notifyAll()
        }
        synchronized(diskLock) { disk.close() }
    }
}
