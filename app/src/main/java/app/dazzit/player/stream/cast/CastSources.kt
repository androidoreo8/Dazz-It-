package app.dazzit.player.stream.cast

import android.content.Context
import android.net.Uri
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.net.LanHosts
import app.dazzit.player.net.openHttp
import app.dazzit.player.ui.LibraryTrack
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** How a track can reach a renderer. */
internal enum class CastRoute {
    /** A document or media-store item on this phone. */
    CONTENT,
    /** A file path on this phone. */
    FILE,
    /** A plain media-server address on the local network that the renderer can fetch itself. */
    HANDOVER,
    /** A server stream the phone fetches and passes on, so its sign-in stays on the phone. */
    PROXY,
    NONE,
}

/** What to hand a renderer: either an item to serve, or an address it fetches itself. */
internal class CastItem(val source: CastSource?, val directUrl: String?, val metadata: CastMetadata)

internal object CastSources {
    const val NOT_CASTABLE = "This track can't be cast"

    private val SERVER_PREFIXES = listOf("subsonic:", "jellyfin:", "nas:", "upnp:")

    fun route(
        id: String,
        scheme: String?,
        host: String?,
        videoId: String?,
        cueStartMs: Long,
        cueEndMs: Long,
        localOnly: Boolean,
    ): CastRoute {
        // A renderer would play the whole file, not one cue sheet section.
        if (cueStartMs > 0 || cueEndMs > 0) return CastRoute.NONE
        if (id.startsWith("peer:") || id.startsWith("byos:")) return CastRoute.NONE
        return when (scheme?.lowercase(Locale.US)) {
            "content" -> CastRoute.CONTENT
            "file", null -> CastRoute.FILE
            "http", "https" -> when {
                localOnly || videoId != null || host.isNullOrEmpty() -> CastRoute.NONE
                SERVER_PREFIXES.none { id.startsWith(it) } -> CastRoute.NONE
                id.startsWith("upnp:") && scheme.equals("http", true) && LanHosts.usesSystemDns(host) ->
                    CastRoute.HANDOVER
                else -> CastRoute.PROXY
            }
            else -> CastRoute.NONE
        }
    }

    fun route(track: LibraryTrack, localOnly: Boolean): CastRoute {
        val uri = track.uri
        if (uri == null || track.isReferenceTone) return CastRoute.NONE
        val route = route(track.id, uri.scheme, uri.host, track.videoId, track.cueStartMs, track.cueEndMs, localOnly)
        if (route == CastRoute.HANDOVER && (uri.userInfo != null || uri.query != null)) return CastRoute.PROXY
        return route
    }

    // Google receives only an opaque LAN URL, never a server URL, cover URL or YouTube item.
    fun googleRoute(route: CastRoute, id: String, videoId: String?, localOnly: Boolean): CastRoute = when {
        localOnly || videoId != null || id.startsWith("yt:") -> CastRoute.NONE
        route == CastRoute.HANDOVER -> CastRoute.PROXY
        else -> route
    }

    /** Blocking. Throws [IOException] with a short message when the track cannot be cast. */
    fun prepare(context: Context, track: LibraryTrack, localOnly: Boolean, google: Boolean = false): CastItem {
        val base = route(track, localOnly)
        val route = if (google) googleRoute(base, track.id, track.videoId, localOnly) else base
        val uri = track.uri
        if (route == CastRoute.NONE || uri == null) throw IOException(NOT_CASTABLE)
        val source = try {
            when (route) {
                CastRoute.CONTENT -> contentSource(context, uri, track)
                CastRoute.FILE -> fileSource(File(uri.path ?: uri.toString()), track)
                CastRoute.PROXY -> proxySource(URL(uri.toString()), track)
                else -> null
            }
        } catch (e: SecurityException) {
            throw IOException("No access to this file", e)
        } catch (e: RuntimeException) {
            throw IOException(NOT_CASTABLE, e)
        }
        val mime = source?.mime ?: UpnpProtocol.mimeType(uri.lastPathSegment.orEmpty(), codecMime(track))
        if (google && (track.codec.isDsd() || track.codec == LocalCodec.ALAC ||
                !mime.startsWith("audio/"))) throw IOException(NOT_CASTABLE)
        return CastItem(
            source = source,
            directUrl = if (source == null) uri.toString() else null,
            metadata = CastMetadata(
                title = track.title,
                artist = track.artist,
                album = track.album,
                mime = mime,
                sizeBytes = source?.length ?: 0L,
                durationMs = track.durationMs,
            ),
        )
    }

    private fun codecMime(track: LibraryTrack): String? =
        UpnpProtocol.mimeType("x." + track.codec.name.lowercase(Locale.US), null)
            .takeIf { it.startsWith("audio/") }

    private fun contentSource(context: Context, uri: Uri, track: LibraryTrack): CastSource {
        val resolver = context.contentResolver
        val size = resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        if (size <= 0) throw IOException(NOT_CASTABLE)
        val name = runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull().orEmpty()
        val type = UpnpProtocol.mimeType(name, resolver.getType(uri) ?: codecMime(track))
        return object : CastSource {
            override val length = size
            override val mime = if (type.startsWith("audio/")) type else codecMime(track) ?: type
            override val fileName = name.ifEmpty { "track." + track.codec.name.lowercase(Locale.US) }

            override fun open(offset: Long): InputStream {
                val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("File is gone")
                val stream = FileInputStream(descriptor.fileDescriptor)
                try {
                    stream.channel.position(offset)
                } catch (e: IOException) {
                    stream.close()
                    descriptor.close()
                    throw e
                }
                return object : FilterInputStream(stream) {
                    override fun close() {
                        try {
                            super.close()
                        } finally {
                            descriptor.close()
                        }
                    }
                }
            }
        }
    }

    private fun fileSource(file: File, track: LibraryTrack): CastSource {
        if (!file.isFile || file.length() <= 0) throw IOException("File is gone")
        val size = file.length()
        return object : CastSource {
            override val length = size
            override val mime = UpnpProtocol.mimeType(file.name, codecMime(track))
            override val fileName = file.name

            override fun open(offset: Long): InputStream = FileInputStream(file).also {
                it.channel.position(offset)
            }
        }
    }

    private class Upstream(val status: Int, val contentRange: String?, val type: String?, val body: InputStream)

    internal fun configureUpstream(connection: HttpURLConnection, offset: Long) {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Range", "bytes=$offset-")
        connection.setRequestProperty("Accept-Encoding", "identity")
    }

    /** Fetches [url] from [offset]. https goes through the app's stack, http only to local devices. */
    private fun fetch(url: URL, offset: Long): Upstream {
        if (url.protocol.equals("https", true)) {
            val connection = openHttp(url)
            configureUpstream(connection, offset)
            val status: Int
            val body = try {
                status = connection.responseCode
                if (status !in 200..299) throw IOException(NOT_CASTABLE)
                connection.inputStream
            } catch (_: Exception) {
                connection.disconnect()
                throw IOException(NOT_CASTABLE)
            }
            val closing = object : FilterInputStream(body) {
                override fun close() {
                    // Disconnecting first avoids draining the rest of a long song.
                    connection.disconnect()
                    runCatching { super.close() }
                }
            }
            return Upstream(status, connection.getHeaderField("Content-Range"), connection.contentType, closing)
        }
        val host = url.host.removePrefix("[").removeSuffix("]")
        if (!LanHttp.isLocalAddress(InetAddress.getByName(host))) throw IOException(NOT_CASTABLE)
        val reply = LanHttp.stream(url, mapOf("Range" to "bytes=$offset-"))
        return Upstream(reply.status, reply.headers["content-range"], reply.headers["content-type"], reply.body)
    }

    private fun proxySource(url: URL, track: LibraryTrack): CastSource {
        val first = fetch(url, 0)
        first.body.close()
        // Seeking needs a server that honours byte ranges and states the full length.
        val total = first.contentRange?.substringAfter('/')?.trim()?.toLongOrNull()
        if (first.status != 206 || total == null || total <= 0) throw IOException(NOT_CASTABLE)
        val served = UpnpProtocol.mimeType("", first.type)
        val type = if (served.startsWith("audio/")) served else codecMime(track) ?: served
        return object : CastSource {
            override val length: Long = total
            override val mime = type
            override val fileName = "track." + track.codec.name.lowercase(Locale.US)

            override fun open(offset: Long): InputStream {
                val reply = fetch(url, offset)
                if (reply.status != 206 && !(reply.status == 200 && offset == 0L)) {
                    reply.body.close()
                    throw IOException("Server refused to seek")
                }
                return reply.body
            }
        }
    }
}
