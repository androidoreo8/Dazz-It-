package app.dazzit.player.stream

import android.media.MediaCodecList
import android.media.MediaDataSource
import android.media.MediaFormat
import android.os.Build
import java.io.IOException

/** One small range in RAM. Seeking replaces it, closing discards it. */
internal class PictureWindow(private val fetch: (Long, Int) -> Pair<Long, ByteArray>) {
    private var start = -1L
    private var bytes = ByteArray(0)
    var length = -1L
        private set

    fun read(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (offset < 0 || size < 0 || size > buffer.size - offset) throw IOException("Invalid video read")
        if (size == 0) return 0
        if (position < 0 || (length >= 0 && position >= length)) return -1
        // The MP4 extractor can ask for a sample spanning two windows. A short
        // read here can be mistaken for EOF even though the next byte exists.
        var copied = 0
        while (copied < size && (length < 0 || position + copied < length)) {
            val cursor = position + copied
            if (start < 0 || cursor !in start until start + bytes.size) {
                val limit = 256 * 1024
                val (total, data) = fetch(cursor, limit)
                if (total <= cursor || (length >= 0 && length != total) ||
                    data.size.toLong() != minOf(limit.toLong(), total - cursor)
                ) throw IOException("Invalid video range")
                length = total
                bytes = data
                start = cursor
            }
            val from = (cursor - start).toInt()
            val count = minOf(bytes.size - from, size - copied)
            bytes.copyInto(buffer, offset + copied, from, from + count)
            copied += count
        }
        return copied
    }
}

internal class PictureSource(
    session: MusicVideoSession, maxHeight: Int, private val signal: kotlinx.coroutines.Job,
    private val onReadFailure: () -> Unit,
) : MediaDataSource() {
    @Volatile private var closed = false
    private val format = session.format(maxHeight) ?: throw IOException("No suitable video")
    private val window = PictureWindow { position, count ->
        session.read(format.itag, position, count, signal) { !closed && signal.isActive }
    }

    init {
        // Android 8 and 9 do not expose isHardwareAccelerated.
        val codec = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull {
            !it.isEncoder && it.supportedTypes.any { type -> type.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }
        }
        if (codec == null || if (Build.VERSION.SDK_INT >= 29) !codec.isHardwareAccelerated
            else codec.name.startsWith("OMX.google.", true) || codec.name.startsWith("c2.android.", true)
        ) throw IOException("No hardware video decoder")
        window.read(0L, ByteArray(1), 0, 1)
    }

    @Synchronized override fun getSize() = window.length

    @Synchronized override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed || !signal.isActive) return -1
        return try {
            window.read(position, buffer, offset, size)
        } catch (failure: IOException) {
            if (!closed && signal.isActive) onReadFailure()
            close()
            throw failure
        }
    }

    override fun close() {
        closed = true
        signal.cancel()
    }
}
