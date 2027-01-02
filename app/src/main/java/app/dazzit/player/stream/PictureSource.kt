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
        if (size == 0) return 0
        if (position < 0 || (length >= 0 && position >= length)) return -1
        if (start < 0 || position !in start until start + bytes.size) {
            val (total, data) = fetch(position, 256 * 1024)
            if (data.isEmpty() || (length >= 0 && length != total)) throw IOException("Video changed")
            length = total
            bytes = data
            start = position
        }
        val from = (position - start).toInt()
        val count = minOf(bytes.size - from, size)
        bytes.copyInto(buffer, offset, from, from + count)
        return count
    }
}

internal class PictureSource(
    session: MusicVideoSession, maxHeight: Int, active: () -> Boolean,
) : MediaDataSource() {
    @Volatile private var closed = false
    private val format = session.format(maxHeight) ?: throw IOException("No suitable video")
    private val window = PictureWindow { position, count ->
        session.read(format.itag, position, count) { !closed && active() }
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
        if (closed) return -1
        return try {
            window.read(position, buffer, offset, size)
        } catch (failure: IOException) {
            closed = true
            throw failure
        }
    }

    override fun close() { closed = true }
}
