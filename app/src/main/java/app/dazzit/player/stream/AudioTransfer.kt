package app.dazzit.player.stream

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

internal fun StreamAttempt.renewStream(id: String, resolver: Resolver, maxKbps: Int = 0): Stream {
    checkCache()
    InnerTubeMedia.forgetGuest()
    return resolveStream(id, resolver, session, this, maxKbps)
}

private const val PART_BYTES = 1_048_576L

/** One renewal budget for the entire file, including all successfully written ranges. */
internal fun transferAudio(
    id: String, first: Stream, file: File, max: Long, open: StreamConnection,
    renew: () -> Stream, checkActive: () -> Unit,
): Stream {
    var previous = first
    var offset = 0L
    var total = 0L
    return RenewingLink(first, renew).use(id, reader = false) { stream ->
        if (stream !== previous && (stream.itag <= 0 || stream.itag != previous.itag ||
                stream.length <= 0 || stream.length != total)) {
            offset = 0L
            total = 0L
        }
        previous = stream
        do {
            checkActive()
            if (stream.expired(System.currentTimeMillis())) throw ExpiredStreamLink()
            val c = open(stream.url)
            try {
                val end = offset + PART_BYTES - 1
                c.setRequestProperty("Range", "bytes=$offset-$end")
                c.setRequestProperty("Accept-Encoding", "identity")
                val code = c.responseCode
                if (code.isYouTubeDenial()) throw YouTubeAccessDenied(code, false)
                val range = c.getHeaderField("Content-Range")
                val size = when (code) {
                    206 -> range?.substringAfterLast('/')?.toLongOrNull() ?: throw IOException("Missing range")
                    200 -> c.contentLengthLong.takeIf { it >= 0 } ?: stream.length
                    else -> throw IOException("Stream HTTP $code")
                }
                if (size !in 1L..max || (stream.length > 0 && size != stream.length) ||
                    (total > 0 && total != size)) throw IOException("Invalid stream length")
                total = size
                val last = if (code == 200) {
                    if (range != null) throw IOException("Unexpected range")
                    offset = 0L // The server ignored Range and sent the whole file.
                    size - 1
                } else {
                    val last = minOf(end, size - 1)
                    if (range != "bytes $offset-$last/$size") throw IOException("Incomplete range")
                    last
                }
                val count = last + 1 - offset
                if (c.contentLengthLong >= 0 && c.contentLengthLong != count) throw IOException("Invalid body length")
                c.inputStream.use { src -> copyAudio(src, file, offset, count, c.contentType, checkActive) }
                offset = last + 1
            } finally {
                c.disconnect()
            }
        } while (offset < total)
        stream
    }
}

internal fun copyAudio(
    src: InputStream, file: File, offset: Long, count: Long, type: String?, checkActive: () -> Unit,
) {
    val mime = type.orEmpty().substringBefore(';').trim().lowercase()
    if (mime.startsWith("text/") || mime == "application/json") throw IOException("Non-audio response")
    FileOutputStream(file, offset > 0).use { dst ->
        val buf = ByteArray(65536)
        var written = 0L
        while (true) {
            checkActive()
            val n = src.read(buf)
            if (n == -1) break
            written += n
            if (written > count) throw IOException("Oversized audio response")
            dst.write(buf, 0, n)
        }
        if (written != count || written == 0L) throw IOException("Incomplete audio response")
    }
}
