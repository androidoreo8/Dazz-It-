package app.dazzit.player.ui

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.stream.Bpa1Protocol
import app.dazzit.player.stream.Bpa1Sender
import app.dazzit.player.stream.RangeSource
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Bounded handoff from the player's existing decoder. No AudioTrack on the sender. */
internal class PlayerPcmFeed(
    private val engine: LocalAudioEngine,
    private val current: () -> Boolean,
) : Closeable {
    private data class Chunk(val rate: Int, val bytes: ByteArray, val error: String? = null)
    private val queue = ArrayBlockingQueue<Chunk>(6)
    @Volatile private var closed = false

    private fun emit(chunk: Chunk) {
        while (!closed && current()) {
            if (queue.offer(chunk, 50, TimeUnit.MILLISECONDS)) return
        }
        throw IOException("Route changed")
    }

    private fun read(): Chunk? {
        while (!closed && current()) {
            val next = queue.poll(50, TimeUnit.MILLISECONDS) ?: continue
            next.error?.let { throw IOException(it) }
            return next.takeUnless { it.bytes.isEmpty() }
        }
        return null
    }

    fun open(request: DacSession.Selection): Bpa1Sender.Item? {
        val track = request.track
        engine.playUri(
            uri = requireNotNull(track.uri),
            trackId = track.id,
            sourceCodec = track.codec,
            sourceFormat = track.format,
            streamSource = request.reader?.let { RangeSource(it, false) },
            startPositionMs = track.cueStartMs + request.position,
            endPositionMs = track.cueEndMs,
            remotePcm = { rate, channels, width, data ->
                val pcm = uniffi.dazzit_core.playerStereo(data, width.toUByte(), channels.toUByte())
                if (pcm.isNotEmpty()) emit(Chunk(rate, pcm))
            },
            onPosition = { _, _ -> },
            onCompleted = { if (current() && !closed) runCatching { emit(Chunk(0, byteArrayOf())) } },
            onError = { failure -> runCatching { emit(Chunk(0, byteArrayOf(), failure.message)) } },
        )
        val first = read() ?: return null
        val format = AudioFormat(first.rate, 24, 2)
        var chunk = first
        var offset = 0
        var sequence = 0u
        val start = Bpa1Protocol.ControlMessage.TrackStart(format,
            (track.durationMs - request.position).coerceAtLeast(0), 0u, track.title, track.artist, track.album)
        return Bpa1Sender.Item(start) packet@{ credit ->
            if (!current() || closed) return@packet null
            if (offset == chunk.bytes.size) {
                chunk = read() ?: return@packet null
                check(chunk.rate == first.rate) { "Stream format changed" }
                offset = 0
            }
            val size = minOf(chunk.bytes.size - offset, credit.toInt(), first.rate / 40 * 6) / 6 * 6
            require(size > 0)
            val header = Bpa1Protocol.Bpa1Header(first.rate, 24, 2, size, sequence++)
            val packet = header.encode().copyOf(16 + size)
            chunk.bytes.copyInto(packet, 16, offset, offset + size)
            offset += size
            packet
        }
    }

    override fun close() {
        closed = true
        engine.stop()
        queue.clear()
    }
}
