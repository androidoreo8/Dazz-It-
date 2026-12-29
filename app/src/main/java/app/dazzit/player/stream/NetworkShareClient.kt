package app.dazzit.player.stream

import android.net.Uri
import android.util.Base64
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLDecoder

enum class NetworkShareProtocol(val label: String, val defaultPort: Int) {
    SMB("SMB / CIFS", 445),
    NFS("NFS", 2049),
    WEBDAV("WebDAV / NAS HTTP", 5005),
}

@Serializable
data class NetworkShareConfig(
    val id: String,
    val name: String,
    val protocol: NetworkShareProtocol = NetworkShareProtocol.SMB,
    val host: String,
    val port: Int = 445,
    val sharePath: String = "/music",
    val username: String = "",
    val password: String = "",
    val useHttps: Boolean = false,
)

data class NetworkShareEntry(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val streamUrl: String? = null,
) {
    fun toLibraryTrack(shareName: String): LibraryTrack? {
        if (isDirectory) return null
        val url = streamUrl ?: return null
        val codec = LocalCodec.fromMimeOrExtension(null, name)
        return LibraryTrack(
            id = "nas:$shareName:${fullPath.hashCode()}",
            title = name.substringBeforeLast('.').ifBlank { name },
            artist = shareName,
            album = fullPath.substringBeforeLast('/').substringAfterLast('/').ifBlank { shareName },
            codec = codec,
            format = AudioFormat(
                sampleRate = 44_100,
                bitDepth = if (codec.isLossless()) 24 else 16,
                channels = 2,
            ),
            durationMs = 0L,
            bitrateKbps = 0,
            uri = Uri.parse(url),
        )
    }
}

/**
 * Clean-room home NAS client supporting SMB/CIFS reachability, NFS mount profiles,
 * and WebDAV (`PROPFIND`) direct lossless browsing & streaming.
 */
object NetworkShareClient {
    private val AUDIO_EXTS = setOf("flac", "wav", "aiff", "alac", "m4a", "mp3", "ogg", "opus", "dsf", "dff")
    private const val MAX_PROPFIND_BYTES = 2 * 1024 * 1024
    private const val MAX_REDIRECTS = 3

    suspend fun testConnection(config: NetworkShareConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val host = config.host.trim()
            require(host.isNotBlank()) { "Host is required" }
            val port = if (config.port > 0) config.port else config.protocol.defaultPort
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), 3_500)
            }
            when (config.protocol) {
                NetworkShareProtocol.SMB -> "SMB host reachable on $host:$port"
                NetworkShareProtocol.NFS -> "NFS export reachable on $host:$port"
                NetworkShareProtocol.WEBDAV -> "WebDAV server reachable on $host:$port"
            }
        }
    }

    suspend fun listEntries(
        config: NetworkShareConfig,
        relativePath: String = config.sharePath,
    ): Result<List<NetworkShareEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            when (config.protocol) {
                NetworkShareProtocol.WEBDAV -> listWebDavEntries(config, relativePath)
                NetworkShareProtocol.SMB, NetworkShareProtocol.NFS -> {
                    // Verify LAN TCP socket reachability; for SMB/NFS direct shares, expose HTTP bridge if configured
                    testConnection(config).getOrThrow()
                    emptyList()
                }
            }
        }
    }

    private fun listWebDavEntries(config: NetworkShareConfig, path: String): List<NetworkShareEntry> {
        val scheme = if (config.useHttps) "https" else "http"
        val cleanPath = "/" + path.trim('/')
        val origin = "$scheme://${config.host.trim()}:${config.port}"
        var currentUrl = URL("$origin$cleanPath")
        val authHeader = if (config.username.isNotBlank()) {
            val creds = Base64.encodeToString(
                "${config.username}:${config.password}".toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP,
            )
            "Basic $creds"
        } else {
            null
        }
        var redirects = 0
        while (true) {
            val conn = app.dazzit.player.net.openHttp(currentUrl).apply {
                instanceFollowRedirects = false
                requestMethod = "PROPFIND"
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("Depth", "1")
                if (authHeader != null) {
                    setRequestProperty("Authorization", authHeader)
                }
            }
            val xml = try {
                val code = conn.responseCode
                if (code in 301..303 || code == 307 || code == 308) {
                    val location = conn.getHeaderField("Location")?.trim().orEmpty()
                    if (location.isEmpty() || redirects >= MAX_REDIRECTS) {
                        throw IOException("WebDAV redirect rejected (HTTP $code)")
                    }
                    val nextUrl = URL(currentUrl, location)
                    if (!isSameOriginUrl(currentUrl, nextUrl)) {
                        throw IOException("Blocked cross-origin WebDAV redirect")
                    }
                    redirects++
                    currentUrl = nextUrl
                    continue
                }
                if (code !in 200..299 && code != 207) error("WebDAV HTTP $code")
                readUtf8Capped(conn.inputStream, MAX_PROPFIND_BYTES)
            } finally {
                conn.disconnect()
            }
            if (containsForbiddenXmlDecl(xml)) {
                throw IOException("WebDAV reply rejected")
            }
            return parseWebDavPropfind(xml, origin, currentUrl.path.ifBlank { cleanPath })
        }
    }

    internal fun parseWebDavPropfind(
        xml: String,
        originUrl: String,
        requestedPath: String,
    ): List<NetworkShareEntry> {
        if (xml.length > MAX_PROPFIND_BYTES || containsForbiddenXmlDecl(xml)) return emptyList()
        val out = mutableListOf<NetworkShareEntry>()
        val respRe = Regex("""<(?:\w+:)?response\b[^>]*>(.*?)</(?:\w+:)?response>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val hrefRe = Regex("""<(?:\w+:)?href[^>]*>(.*?)</(?:\w+:)?href>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val colRe = Regex("""<(?:\w+:)?collection\s*/?>""", RegexOption.IGNORE_CASE)

        respRe.findAll(xml).forEach { m ->
            val block = m.groupValues[1]
            val rawHref = hrefRe.find(block)?.groupValues?.getOrNull(1)?.trim() ?: return@forEach
            val resolvedUrl = resolveSameOriginUrl(originUrl, requestedPath, rawHref) ?: return@forEach
            val resolvedPath = runCatching { URL(resolvedUrl).path }.getOrDefault(rawHref)
            val decodedHref = runCatching { URLDecoder.decode(resolvedPath, "UTF-8") }.getOrDefault(resolvedPath)
            val normHref = "/" + decodedHref.trim('/')
            if (normHref.equals(requestedPath.trimEnd('/'), ignoreCase = true)) return@forEach
            val isDir = colRe.containsMatchIn(block) || rawHref.endsWith("/")
            val name = decodedHref.trimEnd('/').substringAfterLast('/')
            if (name.isBlank()) return@forEach
            val ext = name.substringAfterLast('.', "").lowercase()
            if (!isDir && ext !in AUDIO_EXTS) return@forEach
            out += NetworkShareEntry(
                name = name,
                fullPath = normHref,
                isDirectory = isDir,
                streamUrl = if (isDir) null else resolvedUrl,
            )
        }
        return out.sortedWith(compareByDescending<NetworkShareEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }
}
