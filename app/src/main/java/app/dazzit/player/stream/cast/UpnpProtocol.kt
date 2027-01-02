package app.dazzit.player.stream.cast

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.URL
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** A UPnP AV MediaRenderer that can be told what to play. */
data class MediaRenderer(
    val udn: String,
    val name: String,
    val transportType: String,
    val transportUrl: URL,
    val renderingType: String?,
    val renderingUrl: URL?,
    val address: InetAddress? = null,
)

/** What the renderer needs to know about one item. */
data class CastMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val mime: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val artUrl: String? = null,
    val artWidth: Int = 0,
    val artHeight: Int = 0,
)

internal fun isWebImageUrl(url: String?): Boolean =
    !url.isNullOrBlank() && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))

/** Public UPnP AV 1.0 message formats: SSDP, device descriptions, SOAP and DIDL-Lite. */
object UpnpProtocol {
    const val SSDP_ADDRESS = "239.255.255.250"
    const val SSDP_PORT = 1900
    const val RENDERER_DEVICE = "urn:schemas-upnp-org:device:MediaRenderer:1"
    const val TRANSPORT_PREFIX = "urn:schemas-upnp-org:service:AVTransport:"
    const val RENDERING_PREFIX = "urn:schemas-upnp-org:service:RenderingControl:"

    /** Byte-range seeking allowed, not transcoded. */
    const val DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

    private const val MAX_XML_CHARS = 256 * 1024

    fun searchRequest(target: String): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: $target\r\n\r\n"

    /** Returns the description address from a successful SSDP search reply. */
    fun ssdpLocation(reply: String): String? {
        val lines = reply.split('\n').map { it.trim() }
        val status = lines.firstOrNull().orEmpty()
        if (!status.startsWith("HTTP/1.") || " 200" !in status) return null
        val location = lines.drop(1)
            .firstOrNull { it.startsWith("location:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()
        return location?.takeIf { it.startsWith("http://", ignoreCase = true) }
    }

    private fun speakerName(raw: String): String {
        val name = raw.trim()
        val suffix = name.substringAfterLast('(', "").removeSuffix(")")
        val ipv4 = suffix.split('.').let { parts -> parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 } }
        val ipv6 = ':' in suffix && suffix.all { it in "0123456789abcdefABCDEF:." }
        val clean = if (name.endsWith(')') && (ipv4 || ipv6)) name.substringBeforeLast('(').trimEnd() else name
        return clean.ifBlank { "Speaker" }
    }

    fun parseDescription(xml: String, location: URL): MediaRenderer? {
        val root = parseXml(xml) ?: return null
        val base = root.child("URLBase")?.text()?.takeIf { it.isNotBlank() }
            ?.let { runCatching { URL(it) }.getOrNull() } ?: location
        // A renderer is often embedded inside another root device.
        for (device in root.descendants("device")) {
            val services = device.child("serviceList")?.children("service").orEmpty()
            fun service(prefix: String): Pair<String, URL>? = services.firstNotNullOfOrNull { entry ->
                val type = entry.child("serviceType")?.text().orEmpty()
                val control = entry.child("controlURL")?.text().orEmpty()
                if (!type.startsWith(prefix) || control.isBlank()) return@firstNotNullOfOrNull null
                runCatching { type to URL(base, control) }.getOrNull()
            }
            val transport = service(TRANSPORT_PREFIX) ?: continue
            val rendering = service(RENDERING_PREFIX)
            val udn = device.child("UDN")?.text().orEmpty()
            return MediaRenderer(
                udn = udn.ifBlank { location.toString() },
                name = speakerName(device.child("friendlyName")?.text().orEmpty()),
                transportType = transport.first,
                transportUrl = transport.second,
                renderingType = rendering?.first,
                renderingUrl = rendering?.second,
            )
        }
        return null
    }

    fun escapeXml(text: String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            i += Character.charCount(code)
            when {
                code == '&'.code -> append("&amp;")
                code == '<'.code -> append("&lt;")
                code == '>'.code -> append("&gt;")
                code == '"'.code -> append("&quot;")
                code == '\''.code -> append("&apos;")
                // Characters XML 1.0 cannot carry at all are dropped.
                code < 0x20 && code != 9 && code != 10 && code != 13 -> Unit
                code in 0xD800..0xDFFF || code == 0xFFFE || code == 0xFFFF -> Unit
                else -> appendCodePoint(code)
            }
        }
    }

    fun soapEnvelope(serviceType: String, action: String, arguments: List<Pair<String, String>>): String =
        buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
            append("<u:").append(action).append(" xmlns:u=\"").append(escapeXml(serviceType)).append("\">")
            arguments.forEach { (name, value) ->
                append('<').append(name).append('>').append(escapeXml(value)).append("</").append(name).append('>')
            }
            append("</u:").append(action).append("></s:Body></s:Envelope>")
        }

    /** Text of the first element called [name] in a SOAP reply, ignoring prefixes. */
    fun soapValue(reply: String, name: String): String? =
        parseXml(reply)?.descendants(name)?.firstOrNull()?.text()

    fun didlLite(url: String, item: CastMetadata): String = buildString {
        append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
        append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
        append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
        append("<item id=\"0\" parentID=\"-1\" restricted=\"1\">")
        append("<dc:title>").append(escapeXml(item.title)).append("</dc:title>")
        append("<dc:creator>").append(escapeXml(item.artist)).append("</dc:creator>")
        append("<upnp:artist>").append(escapeXml(item.artist)).append("</upnp:artist>")
        append("<upnp:album>").append(escapeXml(item.album)).append("</upnp:album>")
        append("<upnp:class>object.item.audioItem.musicTrack</upnp:class>")
        item.artUrl?.takeIf(::isWebImageUrl)?.let { art ->
            append("<upnp:albumArtURI>").append(escapeXml(art)).append("</upnp:albumArtURI>")
        }
        append("<res protocolInfo=\"http-get:*:").append(escapeXml(item.mime)).append(':')
        append(DLNA_FEATURES).append('"')
        if (item.sizeBytes > 0) append(" size=\"").append(item.sizeBytes).append('"')
        if (item.durationMs > 0) {
            append(" duration=\"").append(formatTime(item.durationMs))
            append(String.format(Locale.US, ".%03d", item.durationMs % 1000)).append('"')
        }
        append('>').append(escapeXml(url)).append("</res></item></DIDL-Lite>")
    }

    fun formatTime(ms: Long): String {
        val total = ms.coerceAtLeast(0L) / 1000
        return String.format(Locale.US, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    }

    /** Reads H:MM:SS(.fff). Returns null for NOT_IMPLEMENTED and other non-times. */
    fun parseTime(text: String?): Long? {
        val parts = text?.trim()?.split(':') ?: return null
        if (parts.size != 3) return null
        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val seconds = parts[2].toDoubleOrNull() ?: return null
        if (hours < 0 || minutes !in 0..59 || seconds < 0.0 || seconds >= 60.0) return null
        return (hours * 3600 + minutes * 60) * 1000 + (seconds * 1000).toLong()
    }

    fun mimeType(fileName: String, fallback: String?): String =
        when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "mp3" -> "audio/mpeg"
            "m4a", "mp4", "alac" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg", "oga", "opus" -> "audio/ogg"
            "webm" -> "audio/webm"
            "aif", "aiff" -> "audio/aiff"
            "dsf" -> "audio/x-dsf"
            "dff" -> "audio/x-dff"
            "wma" -> "audio/x-ms-wma"
            else -> fallback?.substringBefore(';')?.trim()?.takeIf { it.startsWith("audio/") }
                ?: "application/octet-stream"
        }

    internal data class MediaServerDescription(
        val friendlyName: String,
        val manufacturer: String,
        val controlUrl: URL,
    )

    internal fun parseMediaServerDescription(xml: String, location: URL): MediaServerDescription? {
        val root = parseXml(xml) ?: return null
        val contentDirPrefix = "urn:schemas-upnp-org:service:ContentDirectory:"
        for (device in root.descendants("device")) {
            val services = device.child("serviceList")?.children("service").orEmpty()
            val control = services.firstNotNullOfOrNull { entry ->
                val type = entry.child("serviceType")?.text().orEmpty()
                val rawControl = entry.child("controlURL")?.text().orEmpty()
                if (!type.startsWith(contentDirPrefix) || rawControl.isBlank()) return@firstNotNullOfOrNull null
                runCatching { URL(location, rawControl) }.getOrNull()
            } ?: continue
            return MediaServerDescription(
                friendlyName = device.child("friendlyName")?.text()?.takeIf { it.isNotBlank() } ?: "DLNA Media Server",
                manufacturer = device.child("manufacturer")?.text()?.takeIf { it.isNotBlank() } ?: "UPnP",
                controlUrl = control,
            )
        }
        return null
    }

    internal fun parseXml(xml: String): Element? {
        // Refusing DOCTYPE rules out entity expansion and external references.
        if (xml.length > MAX_XML_CHARS || app.dazzit.player.stream.containsForbiddenXmlDecl(xml)) return null
        return runCatching {
            DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.trim().toByteArray(Charsets.UTF_8)))
                .documentElement
        }.getOrNull()
    }

    private val Element.localTag: String get() = tagName.substringAfter(':')

    private fun Element.children(name: String): List<Element> {
        val found = ArrayList<Element>()
        var node: Node? = firstChild
        while (node != null) {
            if (node is Element && node.localTag == name) found += node
            node = node.nextSibling
        }
        return found
    }

    private fun Element.child(name: String): Element? = children(name).firstOrNull()

    private fun Element.descendants(name: String): List<Element> {
        val all = getElementsByTagName("*")
        return (0 until all.length).mapNotNull { all.item(it) as? Element }.filter { it.localTag == name }
    }

    private fun Element.text(): String = textContent.orEmpty().trim()
}
