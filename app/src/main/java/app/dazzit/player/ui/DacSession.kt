package app.dazzit.player.ui

import android.content.ContentResolver
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.stream.Bpa1Protocol.ControlMessage.TrackStart
import app.dazzit.player.stream.Bpa1Sender
import uniffi.dazzit_core.Bpa1FileSource
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.stream.ReadAhead
import java.io.Closeable
import java.util.concurrent.LinkedBlockingQueue

/** One transport lifetime, many source lifetimes. Only the IO worker owns the decoder. */
internal class DacSession(
    val persistent: Boolean,
    val autoAdvance: Boolean,
    val playerRoute: Boolean = false,
) : Closeable {
    data class Selection(val track: LibraryTrack, val position: Long, val reader: ReadAhead? = null)
    val sender = Bpa1Sender()
    private val requests = LinkedBlockingQueue<Any>()
    @Volatile var selection: Selection? = null
        private set
    @Volatile var closed = false
        private set
    @Volatile var idle = playerRoute
        private set

    companion object {
        fun supports(track: LibraryTrack) =
            track.uri?.scheme in listOf("content", "file") && track.cueStartMs == 0L &&
                track.cueEndMs == 0L && track.codec in listOf(LocalCodec.FLAC, LocalCodec.WAV, LocalCodec.ALAC)
    }

    @Synchronized fun select(track: LibraryTrack, position: Long = 0L, reader: ReadAhead? = null) {
        if (closed) { reader?.close(); return }
        val request = Selection(track, position, reader)
        val previous = selection
        if (previous != null) sender.next()
        selection = request
        if (previous?.reader !== reader) previous?.reader?.close()
        idle = false
        requests.clear()
        requests.offer(request)
    }

    @Synchronized private fun accept(request: Selection): Boolean {
        if (selection !== request || closed) return false
        sender.consumeSwitch()
        return true
    }

    @Synchronized private fun finish(request: Selection): Boolean {
        if (selection !== request || closed) return false
        idle = true
        return true
    }

    fun run(
        resolver: ContentResolver,
        onProgress: (Selection, Long) -> Unit,
        onFinished: (Selection) -> Unit,
        engine: () -> LocalAudioEngine,
        transfer: (Bpa1Sender, Bpa1Sender.Item?) -> Long,
    ) {
        var source: Bpa1FileSource? = null
        var feed: PlayerPcmFeed? = null
        var current: Selection? = null
        fun take(): Bpa1Sender.Item? {
            while (!closed) {
                val request = try { requests.take() as? Selection ?: return null } catch (_: InterruptedException) { return null }
                if (!accept(request)) continue
                current = request
                val track = request.track
                sender.positionBase = request.position
                var last = -500L
                sender.progress = { elapsed ->
                    if (elapsed - last >= 400 && selection === request && !sender.paused) {
                        last = elapsed
                        onProgress(request, request.position + elapsed)
                    }
                }
                val framework = playerRoute && (request.reader != null || !supports(track) ||
                    track.format.channels != 2 || track.format.bitDepth !in listOf(16, 24))
                sender.sourceKind = when {
                    !track.codec.isLossless() || track.videoId != null -> 2
                    framework -> 1
                    else -> 0
                }
                if (framework) {
                    val producer = PlayerPcmFeed(engine()) { !closed && selection === request }
                    feed = producer
                    val item = producer.open(request)
                    if (item != null && selection === request && !closed) return item
                    producer.close()
                    feed = null
                    if (selection === request && !closed) error("No audio frames")
                    continue
                }
                val native = requireNotNull(resolver.openFileDescriptor(requireNotNull(track.uri), "r")).use {
                    Bpa1FileSource(it.fd)
                }
                source = native
                val fmt = native.format()
                val rate = fmt.sampleRate.toLong()
                var left = request.position * rate / 1000
                while (left > 0 && !closed && selection === request) {
                    val skipped = native.skipFrames(minOf(left, rate).toULong()).toLong()
                    if (skipped == 0L) break
                    left -= skipped
                }
                if (closed || selection !== request) {
                    native.close()
                    source = null
                    continue
                }
                val start = TrackStart(
                    AudioFormat(rate.toInt(), fmt.bitDepth.toInt(), fmt.channels.toInt()),
                    (track.durationMs - request.position).coerceAtLeast(0), 0u, track.title, track.artist, track.album,
                )
                sender.positionBase = request.position
                return Bpa1Sender.Item(start, native::nextPacket)
            }
            return null
        }

        try {
            sender.advance = {
                feed?.close()
                feed = null
                source?.close()
                source = null
                val previous = current
                if (previous != null && finish(previous)) onFinished(previous)
                if (persistent) take() else null
            }
            val first = if (playerRoute) null else take() ?: return
            transfer(sender, first)
        } finally {
            feed?.close()
            source?.close()
            sender.close()
        }
    }

    @Synchronized override fun close() {
        closed = true
        selection?.reader?.close()
        requests.offer(this) // Wake even when no track was ever selected.
        sender.close()
    }
}
