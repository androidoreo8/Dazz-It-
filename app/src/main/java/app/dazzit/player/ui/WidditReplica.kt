package app.dazzit.player.ui

import app.dazzit.player.stream.Bpa1Sender
import app.dazzit.player.stream.dacit.ParsedMetaPayload
import java.io.Closeable
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*

/** Decode a guest-owned source only while its track generation is current. */
internal class WidditReplica(
    val epoch: Long,
    val origin: Long,
    open: suspend (Long, () -> Boolean) -> Source?,
) : Closeable {
    class Source(val item: Bpa1Sender.Item, val label: String, val release: () -> Unit) : Closeable {
        override fun close() = release()
    }
    private val ready = AtomicReference<Source?>()
    @Volatile private var closed = false
    @Volatile var position = origin
    private var frames = 0L
    private val job = CoroutineScope(Dispatchers.IO).launch {
        val source = runCatching { open(origin) { !closed } }.getOrNull() ?: return@launch
        ready.set(source)
        if (closed) ready.getAndSet(null)?.close()
    }

    fun source() = ready.get()

    // Consume whole frames to an absolute media deadline. Fractional frames
    // remain in the next deadline, so 44.1 kHz never accumulates rounding drift.
    fun render(to: Long, emit: (ByteArray) -> Unit) {
        val item = ready.get()?.item ?: return
        val fmt = item.start.format
        val stride = fmt.channels * (fmt.bitDepth / 8)
        val target = (to - origin).coerceAtLeast(0) * fmt.sampleRate / 1000
        val start = ((position - origin).coerceAtLeast(0) * fmt.sampleRate / 1000).coerceAtMost(target)
        while (frames < target && !closed) {
            val skip = frames < start
            val count = minOf((if (skip) start else target) - frames, 16000L / stride)
            val packet = item.packet((count * stride).toUInt()) ?: error("Guest source ended")
            val bytes = packet.size - 16
            check(bytes > 0 && bytes % stride == 0 && bytes <= count * stride)
            frames += bytes / stride
            if (!skip) emit(packet.copyOfRange(16, packet.size))
        }
        position = to
    }
    override fun close() {
        closed = true
        job.cancel()
        ready.getAndSet(null)?.close()
    }
}
