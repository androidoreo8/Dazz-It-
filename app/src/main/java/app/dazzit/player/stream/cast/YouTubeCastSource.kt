package app.dazzit.player.stream.cast

import app.dazzit.player.core.LocalCodec
import app.dazzit.player.net.openTrackHttp
import app.dazzit.player.stream.InnerTubeMedia
import app.dazzit.player.stream.RenewingLink
import app.dazzit.player.stream.Stream
import app.dazzit.player.stream.StreamConnection
import app.dazzit.player.stream.range
import app.dazzit.player.ui.LibraryTrack
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import uniffi.dazzit_core.rustYtCastStream

/** Guest only. Neither a signed URL nor a resolved track is passed back to the queue. */
internal fun prepareYouTubeCast(
    track: LibraryTrack, google: Boolean, maxKbps: Int, signal: Job, localOnly: () -> Boolean,
): CastItem {
    val id = track.videoId ?: track.id.removePrefix("yt:")
    require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
    require(track.cueStartMs == 0L && track.cueEndMs == 0L && !track.isReferenceTone)
    require(!track.id.startsWith("peer:") && !track.id.startsWith("byos:"))
    val open: StreamConnection = { url ->
        signal.ensureActive()
        check(!localOnly())
        val upstream = URL(url)
        require(upstream.protocol == "https")
        openTrackHttp(upstream, signal).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 4500
            readTimeout = 10000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
        }
    }
    fun resolve(itag: Int): Stream {
        val selected = try {
            val raw = InnerTubeMedia.guestAnswer(id, open, retry = false)
            rustYtCastStream(raw, id, google, itag.toUInt(), maxKbps.toUInt() * 1000u,
                (System.currentTimeMillis() / 1000).toULong())
        } catch (_: LinkageError) {
            null
        } ?: throw IOException(CastSources.NOT_CASTABLE)
        val item = JSONObject(selected)
        val url = item.getString("url").toHttpUrl()
        require(url.isHttps && url.host.endsWith(".googlevideo.com") && url.port == 443)
        return Stream(
            url = url.toString(), itag = item.getInt("itag"), length = item.getLong("content_length"),
            codec = if (item.getBoolean("is_aac")) LocalCodec.AAC else LocalCodec.OPUS,
            kbps = item.optInt("bitrate_bps") / 1000, rate = item.optInt("sample_rate_hz"),
        )
    }
    val first = resolve(0)
    val source = YouTubeCastSource(first, open) {
        signal.ensureActive()
        check(!localOnly())
        InnerTubeMedia.forgetGuest()
        resolve(first.itag)
    }
    return CastItem(source, null, CastMetadata(
        // The speaker shows the same names as for songs on this phone.
        track.title, track.artist, track.album, source.mime, source.length, track.durationMs,
        artUrl = CastSources.publicYouTubeCoverUrl(track.coverUrl),
    ))
}

/** Bounded reads, with one serialized renewal budget across concurrent seeks and probes. */
internal class YouTubeCastSource(
    private val first: Stream, private val upstream: StreamConnection, renew: () -> Stream,
) : CastSource {
    private val link = RenewingLink(first, renew)
    override val length = first.length
    override val mime = if (first.codec == LocalCodec.AAC) "audio/mp4" else "audio/webm"
    override val fileName = if (first.codec == LocalCodec.AAC) "track.m4a" else "track.webm"
    private var refused = false

    @Synchronized
    private fun block(start: Long, count: Int): ByteArray {
        if (refused) throw IOException(CastSources.NOT_CASTABLE)
        try {
            return link.use(resetOnSuccess = false) { stream ->
                if (stream.itag != first.itag || stream.codec != first.codec || stream.length != length) {
                    throw IOException("Stream changed")
                }
                val reply = range(stream, start, count, upstream, System.currentTimeMillis(), mime)
                if (reply == null || reply.first != length) throw IOException("Range unavailable")
                reply.second
            }
        } catch (_: Exception) {
            // A receiver may retry independently. Never turn a refusal into another resolution.
            refused = true
            throw IOException(CastSources.NOT_CASTABLE)
        }
    }

    override fun open(offset: Long) = open(offset, length - offset)

    override fun open(offset: Long, count: Long): InputStream {
        require(offset in 0L until length && count in 1L..(length - offset))
        return object : InputStream() {
            private var position = offset
            private var chunk = ByteArrayInputStream(ByteArray(0))
            private fun availableChunk(): Boolean {
                if (chunk.available() > 0) return true
                val left = offset + count - position
                if (left == 0L) return false
                val bytes = block(position, minOf(left, 256 * 1024L).toInt())
                position += bytes.size
                chunk = ByteArrayInputStream(bytes)
                return true
            }

            override fun read() = if (availableChunk()) chunk.read() else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int = when {
                len == 0 -> 0
                availableChunk() -> chunk.read(b, off, len)
                else -> -1
            }
        }
    }
}
