package app.dazzit.player.ui

import android.content.ContentResolver
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.stream.Bpa1Protocol.ControlMessage.TrackStart
import app.dazzit.player.stream.Bpa1Sender
import uniffi.dazzit_core.Bpa1FileSource
import java.io.Closeable
import java.util.concurrent.LinkedBlockingQueue

/** One transport lifetime, many source lifetimes. Only the IO worker owns the decoder. */
internal class DacSession(
    val persistent: Boolean,
    val autoAdvance: Boolean,
) : Closeable {
    data class Selection(val track: LibraryTrack, val position: Long)
    val sender = Bpa1Sender()
    private val requests = LinkedBlockingQueue<Selection>()
    @Volatile var selection: Selection? = null
        private set
    @Volatile var closed = false
        private set
    @Volatile var idle = false
        private set

    companion object {
        fun supports(track: LibraryTrack) =
            track.uri?.scheme in listOf("content", "file") && track.cueStartMs == 0L &&
                track.cueEndMs == 0L && track.codec in listOf(LocalCodec.FLAC, LocalCodec.WAV, LocalCodec.ALAC)
    }

    @Synchronized fun select(track: LibraryTrack, position: Long = 0L) {
        if (closed) return
        val request = Selection(track, position)
        if (selection != null) sender.next()
        selection = request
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
        transfer: (Bpa1Sender, Bpa1Sender.Item) -> Long,
    ) {
        var source: Bpa1FileSource? = null
        var current: Selection? = null
        fun take(): Bpa1Sender.Item? {
            while (!closed) {
                val request = try { requests.take() } catch (_: InterruptedException) { return null }
                if (!accept(request)) continue
                current = request
                val track = request.track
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
                var last = -500L
                sender.progress = { elapsed ->
                    if (elapsed - last >= 400 && selection === request && !sender.paused) {
                        last = elapsed
                        onProgress(request, request.position + elapsed)
                    }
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
                source?.close()
                source = null
                val previous = requireNotNull(current)
                if (finish(previous)) onFinished(previous)
                if (persistent) take() else null
            }
            val first = take() ?: return
            transfer(sender, first)
        } finally {
            source?.close()
            sender.close()
        }
    }

    @Synchronized override fun close() {
        closed = true
        selection?.let { requests.offer(it) } // wake an idle IO worker
        sender.close()
    }
}
