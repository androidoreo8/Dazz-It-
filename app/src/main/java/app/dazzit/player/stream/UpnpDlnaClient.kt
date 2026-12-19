package app.dazzit.player.stream

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

data class UpnpMediaServer(
    val usn: String,
    val locationUrl: String,
    val friendlyName: String,
    val manufacturer: String,
    val contentDirectoryControlUrl: String,
)

data class UpnpBrowseNode(
    val id: String,
    val parentId: String,
    val title: String,
    val isContainer: Boolean,
    val artist: String = "",
    val album: String = "",
    val streamUrl: String? = null,
    val coverArtUrl: String? = null,
    val mimeType: String? = null,
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 44_100,
    val bitDepth: Int = 16,
    val channels: Int = 2,
    val bitrateKbps: Int = 0,
) {
    fun toLibraryTrack(serverName: String): LibraryTrack? {
        val url = streamUrl?.takeIf { it.isNotBlank() } ?: return null
        val codec = LocalCodec.fromMimeOrExtension(mimeType, url.substringAfterLast('/'))
        return LibraryTrack(
            id = "upnp:$id:${url.hashCode()}",
            title = title.ifBlank { "UPnP Track" },
            artist = artist.ifBlank { serverName },
            album = album.ifBlank { serverName },
            codec = codec,
            format = AudioFormat(
                sampleRate = sampleRateHz.coerceAtLeast(44_100),
                bitDepth = bitDepth.coerceIn(16, 32),
                channels = channels.coerceIn(1, 2),
            ),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            uri = Uri.parse(url),
            coverUrl = coverArtUrl.orEmpty(),
        )
    }
}

/**
 * Clean-room UPnP / DLNA MediaServer discovery (SSDP M-SEARCH) and
 * ContentDirectory:1 SOAP Browse client for Plex, Jellyfin, MinimServer, and home NAS devices.
 */
object UpnpDlnaClient {
    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val CONTENT_DIR_SERVICE = "urn:schemas-upnp-org:service:ContentDirectory:1"

    suspend fun discoverMediaServers(timeoutMs: Int = 2_400): List<UpnpMediaServer> = withContext(Dispatchers.IO) {
        val locations = LinkedHashMap<String, String>() // location -> usn
        val mSearch = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)

        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 400
                val packet = DatagramPacket(mSearch, mSearch.size, InetAddress.getByName(SSDP_ADDR), SSDP_PORT)
                socket.send(packet)
                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val resp = DatagramPacket(buf, buf.size)
                        socket.receive(resp)
                        val text = String(resp.data, 0, resp.length, Charsets.UTF_8)
                        var loc: String? = null
                        var usn: String? = null
                        text.lineSequence().forEach { line ->
                            if (line.startsWith("LOCATION:", ignoreCase = true)) {
                                loc = line.substringAfter(':').trim()
                            } else if (line.startsWith("USN:", ignoreCase = true)) {
                                usn = line.substringAfter(':').trim()
                            }
                        }
                        if (!loc.isNullOrBlank()) {
                            locations.putIfAbsent(loc!!, usn ?: loc!!)
                        }
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        }

        locations.entries.mapNotNull { (location, usn) ->
            runCatching { fetchDeviceDescription(location, usn) }.getOrNull()
        }
    }

    private fun fetchDeviceDescription(locationUrl: String, usn: String): UpnpMediaServer? {
        val conn = (URL(locationUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4_000
            readTimeout = 4_000
        }
        val xml = try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val friendlyName = extractTag(xml, "friendlyName") ?: "DLNA Media Server"
        val manufacturer = extractTag(xml, "manufacturer") ?: "UPnP"
        val serviceBlock = Regex(
            """<service>.*?ContentDirectory:1.*?</service>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        ).find(xml)?.value ?: return null
        val relControl = extractTag(serviceBlock, "controlURL") ?: return null
        val controlUrl = URL(URL(locationUrl), relControl).toString()
        return UpnpMediaServer(
            usn = usn,
            locationUrl = locationUrl,
            friendlyName = friendlyName,
            manufacturer = manufacturer,
            contentDirectoryControlUrl = controlUrl,
        )
    }

    suspend fun browse(
        server: UpnpMediaServer,
        objectId: String = "0",
        startingIndex: Int = 0,
        requestedCount: Int = 60,
    ): Result<List<UpnpBrowseNode>> = withContext(Dispatchers.IO) {
        runCatching {
            val soapBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:Browse xmlns:u="$CONTENT_DIR_SERVICE">
                      <ObjectID>${escapeXml(objectId)}</ObjectID>
                      <BrowseFlag>BrowseDirectChildren</BrowseFlag>
                      <Filter>*</Filter>
                      <StartingIndex>$startingIndex</StartingIndex>
                      <RequestedCount>$requestedCount</RequestedCount>
                      <SortCriteria></SortCriteria>
                    </u:Browse>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()

            val conn = (URL(server.contentDirectoryControlUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                setRequestProperty("SOAPACTION", "\"$CONTENT_DIR_SERVICE#Browse\"")
            }
            val xml = try {
                conn.outputStream.use { it.write(soapBody.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) error("SOAP HTTP ${conn.responseCode}")
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val rawResult = extractTag(xml, "Result").orEmpty()
            val didl = unescapeXml(rawResult)
            parseDidlLite(didl)
        }
    }

    /**
     * Parses UPnP DIDL-Lite XML containing `<container>` folders and `<item>` audio tracks.
     */
    fun parseDidlLite(didlXml: String): List<UpnpBrowseNode> {
        val nodes = mutableListOf<UpnpBrowseNode>()

        val containerRe = Regex("""<container\b([^>]*)>(.*?)</container>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        containerRe.findAll(didlXml).forEach { match ->
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val id = extractAttr(attrs, "id") ?: return@forEach
            val parentId = extractAttr(attrs, "parentID") ?: "0"
            val title = unescapeXml(extractTag(body, "dc:title") ?: extractTag(body, "title") ?: "Folder")
            nodes += UpnpBrowseNode(
                id = id,
                parentId = parentId,
                title = title,
                isContainer = true,
            )
        }

        val itemRe = Regex("""<item\b([^>]*)>(.*?)</item>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        itemRe.findAll(didlXml).forEach { match ->
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val id = extractAttr(attrs, "id") ?: return@forEach
            val parentId = extractAttr(attrs, "parentID") ?: "0"
            val title = unescapeXml(extractTag(body, "dc:title") ?: extractTag(body, "title") ?: "Audio Item")
            val artist = unescapeXml(extractTag(body, "upnp:artist") ?: extractTag(body, "dc:creator") ?: "")
            val album = unescapeXml(extractTag(body, "upnp:album") ?: "")
            val art = unescapeXml(extractTag(body, "upnp:albumArtURI") ?: "").takeIf { it.isNotBlank() }

            val resMatch = Regex("""<res\b([^>]*)>(.*?)</res>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(body)
            val resAttrs = resMatch?.groupValues?.getOrNull(1).orEmpty()
            val resUrl = unescapeXml(resMatch?.groupValues?.getOrNull(2).orEmpty()).trim().takeIf { it.isNotBlank() }
            val protocolInfo = extractAttr(resAttrs, "protocolInfo").orEmpty()
            val mime = protocolInfo.split(':').getOrNull(2)?.takeIf { it.isNotBlank() }
            val sr = extractAttr(resAttrs, "sampleFrequency")?.toIntOrNull() ?: 44_100
            val bits = extractAttr(resAttrs, "bitsPerSample")?.toIntOrNull() ?: 16
            val ch = extractAttr(resAttrs, "nrAudioChannels")?.toIntOrNull() ?: 2
            val bitrateBps = extractAttr(resAttrs, "bitrate")?.toIntOrNull() ?: 0
            val durMs = parseUpnpDurationMs(extractAttr(resAttrs, "duration"))

            nodes += UpnpBrowseNode(
                id = id,
                parentId = parentId,
                title = title,
                isContainer = false,
                artist = artist,
                album = album,
                streamUrl = resUrl,
                coverArtUrl = art,
                mimeType = mime,
                durationMs = durMs,
                sampleRateHz = sr,
                bitDepth = bits,
                channels = ch,
                bitrateKbps = if (bitrateBps > 0) (bitrateBps * 8) / 1000 else 0,
            )
        }

        return nodes
    }

    internal fun parseUpnpDurationMs(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val parts = raw.trim().split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: 0L
        val m = parts[1].toLongOrNull() ?: 0L
        val sFloat = parts[2].toDoubleOrNull() ?: 0.0
        return ((h * 3600L + m * 60L) * 1000L) + (sFloat * 1000.0).toLong()
    }

    private fun extractTag(xml: String, tagName: String): String? {
        val escaped = Regex.escape(tagName)
        val re = Regex("""<$escaped(?:\s[^>]*)?>(.*?)</$escaped>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return re.find(xml)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractAttr(attrs: String, name: String): String? {
        val re = Regex("""\b${Regex.escape(name)}\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return re.find(attrs)?.groupValues?.getOrNull(1)
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun unescapeXml(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
