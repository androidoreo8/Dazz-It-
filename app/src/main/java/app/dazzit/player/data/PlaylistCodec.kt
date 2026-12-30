package app.dazzit.player.data

import app.dazzit.player.ui.LibraryTrack
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

enum class PlaylistFormat(
    val extension: String,
    val label: String,
    val mimeType: String,
) {
    M3U("m3u", "M3U", "audio/x-mpegurl"),
    M3U8("m3u8", "M3U8 (UTF-8)", "application/vnd.apple.mpegurl"),
    PLS("pls", "PLS (Shoutcast)", "audio/x-scpls"),
    XSPF("xspf", "XSPF (XML Shareable)", "application/xspf+xml"),
    WPL("wpl", "WPL playlist", "application/vnd.ms-wpl"),
    ASX("asx", "ASX (Advanced Stream)", "video/x-ms-asf"),
    JSPF("jspf", "JSPF (JSON Playlist)", "application/json"),
    CUE("cue", "CUE Sheet", "application/x-cue"),
    ;

    companion object {
        fun fromFilename(name: String?): PlaylistFormat? {
            val ext = name?.substringAfterLast('.', "")?.lowercase(Locale.US)?.trim() ?: return null
            return entries.firstOrNull { it.extension == ext }
        }
    }
}

data class PlaylistEntrySpec(
    val location: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long = 0L,
    val cueStartMs: Long = 0L,
    val cueEndMs: Long = 0L,
    val trackNumber: Int? = null,
)

data class ParsedPlaylist(
    val name: String,
    val format: PlaylistFormat,
    val entries: List<PlaylistEntrySpec>,
)

/**
 * Clean-room parser & serializer covering M3U, M3U8, PLS, XSPF, WPL, ASX, JSPF, and CUE (75 fps).
 */
object PlaylistCodec {
    private val XML_OPTS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val XML_ENTITIES = listOf("&" to "&amp;", "<" to "&lt;", ">" to "&gt;", "\"" to "&quot;", "'" to "&apos;")
    private val CUE_HINT_RE = Regex("""(?m)^\s*(FILE|TRACK\s+\d+\s+AUDIO|INDEX\s+01)\b""", RegexOption.IGNORE_CASE)
    private val PLS_KEY_RE = Regex("""^(File|Title|Length)(\d+)\s*=\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val XSPF_TRACK_RE = Regex("""<track\b[^>]*>(.*?)</track>""", XML_OPTS)
    private val WPL_MEDIA_RE = Regex("""<media\b([^>]*)/>|<media\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val ASX_ENTRY_RE = Regex("""<entry\b[^>]*>(.*?)</entry>""", XML_OPTS)
    private val ASX_REF_RE = Regex("""<ref\b([^>]*)""", RegexOption.IGNORE_CASE)
    private val CUE_FILE_RE = Regex("""^FILE\s+(?:"([^"]+)"|(\S+))\s+\S+""", RegexOption.IGNORE_CASE)
    private val CUE_TRACK_RE = Regex("""^TRACK\s+(\d+)\s+AUDIO""", RegexOption.IGNORE_CASE)
    private val CUE_INDEX_RE = Regex("""^INDEX\s+(\d+)\s+(\d+:\d+:\d+)""", RegexOption.IGNORE_CASE)

    fun detectFormat(fileName: String?, content: String): PlaylistFormat {
        PlaylistFormat.fromFilename(fileName)?.let { return it }
        val trimmed = content.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val lower = trimmed.take(512).lowercase(Locale.US)
        return when {
            lower.startsWith("{") && lower.contains("\"playlist\"") -> PlaylistFormat.JSPF
            lower.startsWith("[playlist]") -> PlaylistFormat.PLS
            lower.contains("<playlist") && (lower.contains("xspf") || lower.contains("<tracklist")) -> PlaylistFormat.XSPF
            lower.contains("<?wpl") || lower.contains("<smil") -> PlaylistFormat.WPL
            lower.contains("<asx") -> PlaylistFormat.ASX
            CUE_HINT_RE.containsMatchIn(trimmed) -> PlaylistFormat.CUE
            else -> PlaylistFormat.M3U8
        }
    }

    fun parse(content: String, fileName: String? = null, formatOverride: PlaylistFormat? = null): ParsedPlaylist {
        val clean = content.removePrefix("\uFEFF")
        val format = formatOverride ?: detectFormat(fileName, clean)
        val fallbackName = fileName?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imported Playlist"
        return when (format) {
            PlaylistFormat.M3U, PlaylistFormat.M3U8 -> parseM3u(clean, fallbackName, format)
            PlaylistFormat.PLS -> parsePls(clean, fallbackName)
            PlaylistFormat.XSPF -> parseXspf(clean, fallbackName)
            PlaylistFormat.WPL -> parseWpl(clean, fallbackName)
            PlaylistFormat.ASX -> parseAsx(clean, fallbackName)
            PlaylistFormat.JSPF -> parseJspf(clean, fallbackName)
            PlaylistFormat.CUE -> parseCue(clean, fallbackName)
        }
    }

    fun export(name: String, tracks: List<LibraryTrack>, format: PlaylistFormat): String {
        val safeName = name.ifBlank { "Dazz It! Playlist" }
        return when (format) {
            PlaylistFormat.M3U, PlaylistFormat.M3U8 -> exportM3u(safeName, tracks)
            PlaylistFormat.PLS -> exportPls(tracks)
            PlaylistFormat.XSPF -> exportXspf(safeName, tracks)
            PlaylistFormat.WPL -> exportWpl(safeName, tracks)
            PlaylistFormat.ASX -> exportAsx(safeName, tracks)
            PlaylistFormat.JSPF -> exportJspf(safeName, tracks)
            PlaylistFormat.CUE -> exportCue(safeName, tracks)
        }
    }

    /** Parses CUE timestamp `MM:SS:FF` (75 fps) to milliseconds. */
    fun parseCueTimeToMs(timestamp: String): Long {
        val p = timestamp.trim().split(':').map { it.toLongOrNull() ?: return 0L }
        return if (p.size == 3) p[0] * 60_000L + p[1] * 1_000L + (p[2] * 1_000L) / 75L else 0L
    }

    fun formatMsToCueTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSec = clamped / 1000L
        val frames = (((clamped % 1000L) * 75L) / 1000L).coerceIn(0L, 74L)
        return String.format(Locale.US, "%02d:%02d:%02d", totalSec / 60L, totalSec % 60L, frames)
    }

    fun matchPlaylistTracks(parsed: ParsedPlaylist, libraryTracks: List<LibraryTrack>): List<LibraryTrack> {
        if (parsed.entries.isEmpty() || libraryTracks.isEmpty()) return emptyList()
        if (parsed.format == PlaylistFormat.M3U || parsed.format == PlaylistFormat.M3U8) {
            val lookup = libraryTracks.associateBy { it.id }
            return importM3u(parsed, libraryTracks).rows.mapNotNull { lookup[it.trackId] }
        }
        return parsed.entries.mapIndexedNotNull { index, entry ->
            val matched = findBestLibraryMatch(entry, libraryTracks) ?: return@mapIndexedNotNull null
            if (parsed.format != PlaylistFormat.CUE) return@mapIndexedNotNull matched
            val startMs = entry.cueStartMs.coerceAtLeast(0L)
            val endMs = when {
                entry.cueEndMs > startMs -> entry.cueEndMs
                matched.durationMs > startMs -> matched.durationMs
                else -> 0L
            }
            val trackNum = entry.trackNumber ?: (index + 1)
            matched.copy(
                id = "${matched.id}#cue_${trackNum}_$startMs",
                title = entry.title?.takeIf { it.isNotBlank() } ?: matched.title,
                artist = entry.artist?.takeIf { it.isNotBlank() } ?: matched.artist,
                album = entry.album?.takeIf { it.isNotBlank() } ?: matched.album,
                durationMs = if (endMs > startMs) endMs - startMs else matched.durationMs.coerceAtLeast(0L),
                cueStartMs = startMs,
                cueEndMs = endMs,
            )
        }
    }

    private fun findBestLibraryMatch(entry: PlaylistEntrySpec, library: List<LibraryTrack>): LibraryTrack? {
        val rawLoc = entry.location.trim()
        val decodedLoc = decodeLocation(rawLoc)
        val fileName = extractFileName(decodedLoc)
        val stem = fileName.substringBeforeLast('.').lowercase(Locale.US)

        library.firstOrNull { t ->
            val u = t.uri?.toString()
            u.equals(rawLoc, true) || u.equals(decodedLoc, true) || t.id.equals(rawLoc, true)
        }?.let { return it }

        if (fileName.isNotBlank()) {
            library.firstOrNull { t ->
                val f = extractFileName(decodeLocation(t.uri?.toString().orEmpty()))
                f.equals(fileName, true) || (stem.isNotBlank() && f.substringBeforeLast('.').equals(stem, true))
            }?.let { return it }
        }

        val wantTitle = entry.title?.trim().orEmpty()
        val wantArtist = entry.artist?.trim().orEmpty()
        if (wantTitle.isNotBlank()) {
            library.firstOrNull { t ->
                t.title.trim().equals(wantTitle, true) && (wantArtist.isBlank() || t.artist.trim().equals(wantArtist, true))
            }?.let { return it }
        }

        return if (stem.isNotBlank()) library.firstOrNull { it.title.trim().lowercase(Locale.US) == stem } else null
    }

    private fun decodeLocation(raw: String): String {
        val noScheme = if (raw.startsWith("file://", true)) {
            runCatching { URI(raw).path }.getOrNull() ?: raw.removePrefix("file://")
        } else raw
        return runCatching { URLDecoder.decode(noScheme, "UTF-8") }.getOrDefault(noScheme)
    }

    private fun extractFileName(path: String): String =
        path.replace('\\', '/').trimEnd('/').substringAfterLast('/')

    private fun parseM3u(content: String, fallbackName: String, format: PlaylistFormat): ParsedPlaylist {
        var name = fallbackName
        var title: String? = null
        var artist: String? = null
        var durationMs = 0L
        val entries = mutableListOf<PlaylistEntrySpec>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#PLAYLIST:", true) ->
                    line.substringAfter(':').trim().takeIf { it.isNotBlank() }?.let { name = it }
                line.startsWith("#EXTINF:", true) -> {
                    val body = line.substringAfter(':')
                    val sec = body.substringBefore(',').trim().substringBefore(' ').toLongOrNull() ?: 0L
                    durationMs = if (sec > 0) sec * 1000L else 0L
                    val (a, t) = splitArtistTitle(body.substringAfter(',', ""))
                    artist = a
                    title = t
                }
                line.startsWith("#") -> Unit
                else -> {
                    entries += PlaylistEntrySpec(location = line, title = title, artist = artist, durationMs = durationMs)
                    title = null; artist = null; durationMs = 0L
                }
            }
        }
        return ParsedPlaylist(name, format, entries)
    }

    private fun parsePls(content: String, fallbackName: String): ParsedPlaylist {
        val files = linkedMapOf<Int, String>()
        val titles = mutableMapOf<Int, String>()
        val lengths = mutableMapOf<Int, Long>()
        for (rawLine in content.lineSequence()) {
            val m = PLS_KEY_RE.matchEntire(rawLine.trim()) ?: continue
            val idx = m.groupValues[2].toIntOrNull() ?: continue
            val v = m.groupValues[3].trim()
            when (m.groupValues[1].lowercase(Locale.US)) {
                "file" -> files[idx] = v
                "title" -> titles[idx] = v
                "length" -> lengths[idx] = (v.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 1000L
            }
        }
        val entries = files.entries.sortedBy { it.key }.map { (idx, loc) ->
            val (artist, title) = splitArtistTitle(titles[idx])
            PlaylistEntrySpec(location = loc, title = title, artist = artist, durationMs = lengths[idx] ?: 0L)
        }
        return ParsedPlaylist(fallbackName, PlaylistFormat.PLS, entries)
    }

    private fun parseXspf(content: String, fallbackName: String): ParsedPlaylist {
        val title = extractXmlTag(content.substringBefore("<trackList", content), "title") ?: fallbackName
        val entries = XSPF_TRACK_RE.findAll(content).mapNotNull { m ->
            val block = m.groupValues[1]
            val loc = extractXmlTag(block, "location") ?: return@mapNotNull null
            PlaylistEntrySpec(
                location = loc,
                title = extractXmlTag(block, "title"),
                artist = extractXmlTag(block, "creator"),
                album = extractXmlTag(block, "album"),
                durationMs = extractXmlTag(block, "duration")?.toLongOrNull() ?: 0L,
            )
        }.toList()
        return ParsedPlaylist(title, PlaylistFormat.XSPF, entries)
    }

    private fun parseWpl(content: String, fallbackName: String): ParsedPlaylist {
        val title = extractXmlTag(content, "title") ?: fallbackName
        val entries = WPL_MEDIA_RE.findAll(content).mapNotNull { m ->
            val attrs = m.groupValues[1].ifBlank { m.groupValues[2] }
            val src = extractXmlAttr(attrs, "src") ?: return@mapNotNull null
            PlaylistEntrySpec(
                location = src,
                title = extractXmlAttr(attrs, "trackTitle"),
                artist = extractXmlAttr(attrs, "trackArtist"),
                album = extractXmlAttr(attrs, "albumTitle"),
            )
        }.toList()
        return ParsedPlaylist(title, PlaylistFormat.WPL, entries)
    }

    private fun parseAsx(content: String, fallbackName: String): ParsedPlaylist {
        val title = extractXmlTag(content.substringBefore("<entry", content).substringBefore("<ENTRY", content), "title") ?: fallbackName
        val entries = ASX_ENTRY_RE.findAll(content).mapNotNull { m ->
            val block = m.groupValues[1]
            val ref = ASX_REF_RE.find(block) ?: return@mapNotNull null
            val href = extractXmlAttr(ref.groupValues[1], "href") ?: return@mapNotNull null
            PlaylistEntrySpec(location = href, title = extractXmlTag(block, "title"), artist = extractXmlTag(block, "author"))
        }.toList()
        return ParsedPlaylist(title, PlaylistFormat.ASX, entries)
    }

    private fun parseJspf(content: String, fallbackName: String): ParsedPlaylist {
        val root = runCatching { JSONObject(content) }.getOrNull() ?: return ParsedPlaylist(fallbackName, PlaylistFormat.JSPF, emptyList())
        val obj = root.optJSONObject("playlist") ?: root
        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: fallbackName
        val arr = obj.optJSONArray("track") ?: JSONArray()
        val entries = (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val locArr = t.optJSONArray("location")
            val loc = (if (locArr != null && locArr.length() > 0) locArr.optString(0) else t.optString("location")).trim()
            if (loc.isEmpty()) return@mapNotNull null
            PlaylistEntrySpec(
                location = loc,
                title = t.optString("title").takeIf { it.isNotBlank() },
                artist = t.optString("creator").takeIf { it.isNotBlank() },
                album = t.optString("album").takeIf { it.isNotBlank() },
                durationMs = t.optLong("duration", 0L).coerceAtLeast(0L),
            )
        }
        return ParsedPlaylist(title, PlaylistFormat.JSPF, entries)
    }

    private fun parseCue(content: String, fallbackName: String): ParsedPlaylist {
        data class CueTrack(val number: Int, val file: String, var title: String? = null, var performer: String? = null, var index01Ms: Long = 0L)
        var discTitle: String? = null
        var discPerformer: String? = null
        var currentFile = ""
        val tracks = mutableListOf<CueTrack>()
        var active: CueTrack? = null

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("REM ", true)) continue
            CUE_FILE_RE.find(line)?.let { currentFile = it.groupValues[1].ifBlank { it.groupValues[2] }; continue }
            CUE_TRACK_RE.find(line)?.let {
                active = CueTrack(it.groupValues[1].toIntOrNull() ?: (tracks.size + 1), currentFile).also(tracks::add)
                continue
            }
            when {
                line.startsWith("TITLE ", true) -> unquoteCue(line.substring(6)).let { if (active == null) discTitle = it else active.title = it }
                line.startsWith("PERFORMER ", true) -> unquoteCue(line.substring(10)).let { if (active == null) discPerformer = it else active.performer = it }
                else -> CUE_INDEX_RE.find(line)?.takeIf { it.groupValues[1].toIntOrNull() == 1 }?.let {
                    active?.index01Ms = parseCueTimeToMs(it.groupValues[2])
                }
            }
        }
        val entries = tracks.mapIndexed { i, t ->
            val endMs = tracks.getOrNull(i + 1)?.takeIf { it.file == t.file }?.index01Ms ?: 0L
            PlaylistEntrySpec(
                location = t.file,
                title = t.title,
                artist = t.performer ?: discPerformer,
                album = discTitle,
                durationMs = if (endMs > t.index01Ms) endMs - t.index01Ms else 0L,
                cueStartMs = t.index01Ms,
                cueEndMs = endMs,
                trackNumber = t.number,
            )
        }
        return ParsedPlaylist(discTitle?.takeIf { it.isNotBlank() } ?: fallbackName, PlaylistFormat.CUE, entries)
    }

    private fun unquoteCue(raw: String): String =
        raw.trim().let { if (it.length >= 2 && it.startsWith('"') && it.endsWith('"')) it.substring(1, it.length - 1) else it }

    private fun splitArtistTitle(raw: String?): Pair<String?, String?> {
        val t = raw?.trim().orEmpty()
        return when {
            t.isEmpty() -> null to null
            " - " in t -> t.substringBefore(" - ").trim() to t.substringAfter(" - ").trim()
            else -> null to t
        }
    }

    private fun extractXmlTag(source: String, tag: String): String? =
        Regex("""<$tag\b[^>]*>(.*?)</$tag>""", XML_OPTS).find(source)?.groupValues?.getOrNull(1)?.trim()
            ?.let(::unescapeXml)?.takeIf { it.isNotBlank() }

    private fun extractXmlAttr(attrs: String, attr: String): String? =
        Regex("""\b$attr\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE).find(attrs)
            ?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            ?.let(::unescapeXml)?.takeIf { it.isNotBlank() }

    private fun escapeXml(text: String): String = XML_ENTITIES.fold(text) { acc, (raw, ent) -> acc.replace(raw, ent) }
    private fun unescapeXml(text: String): String = XML_ENTITIES.asReversed().fold(text) { acc, (raw, ent) -> acc.replace(ent, raw) }

    private fun trackLocation(t: LibraryTrack): String =
        if (app.dazzit.player.stream.server.ServerLinks.isServerTrack(t.id)) t.id else t.uri?.toString()
            ?: t.videoId?.let { "https://music.youtube.com/watch?v=$it" }
            ?: "${t.artist} - ${t.title}.${t.codec.name.lowercase(Locale.US)}"

    private fun exportM3u(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:$name")
        for (t in tracks) {
            appendLine("#EXTINF:${(t.durationMs / 1000L).coerceAtLeast(0L)},${t.artist} - ${t.title}")
            appendLine(trackLocation(t))
        }
    }

    private fun exportPls(tracks: List<LibraryTrack>): String = buildString {
        appendLine("[playlist]")
        tracks.forEachIndexed { idx, t ->
            val n = idx + 1
            appendLine("File$n=${trackLocation(t)}")
            appendLine("Title$n=${t.artist} - ${t.title}")
            appendLine("Length$n=${(t.durationMs / 1000L).coerceAtLeast(-1L)}")
        }
        appendLine("NumberOfEntries=${tracks.size}")
        appendLine("Version=2")
    }

    private fun exportXspf(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<playlist version="1" xmlns="http://xspf.org/ns/0/">""")
        appendLine("  <title>${escapeXml(name)}</title>")
        appendLine("  <trackList>")
        for (t in tracks) {
            appendLine("    <track>")
            appendLine("      <location>${escapeXml(trackLocation(t))}</location>")
            appendLine("      <title>${escapeXml(t.title)}</title>")
            appendLine("      <creator>${escapeXml(t.artist)}</creator>")
            if (t.album.isNotBlank()) appendLine("      <album>${escapeXml(t.album)}</album>")
            if (t.durationMs > 0L) appendLine("      <duration>${t.durationMs}</duration>")
            appendLine("    </track>")
        }
        appendLine("  </trackList>")
        appendLine("</playlist>")
    }

    private fun exportWpl(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("""<?wpl version="1.0"?>""")
        appendLine("<smil>\n  <head>\n    <title>${escapeXml(name)}</title>\n  </head>\n  <body>\n    <seq>")
        for (t in tracks) {
            appendLine("""      <media src="${escapeXml(trackLocation(t))}" trackTitle="${escapeXml(t.title)}" trackArtist="${escapeXml(t.artist)}" albumTitle="${escapeXml(t.album)}"/>""")
        }
        appendLine("    </seq>\n  </body>\n</smil>")
    }

    private fun exportAsx(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("""<asx version="3.0">""")
        appendLine("  <title>${escapeXml(name)}</title>")
        for (t in tracks) {
            appendLine("  <entry>\n    <title>${escapeXml(t.title)}</title>\n    <author>${escapeXml(t.artist)}</author>\n    <ref href=\"${escapeXml(trackLocation(t))}\"/>\n  </entry>")
        }
        appendLine("</asx>")
    }

    private fun exportJspf(name: String, tracks: List<LibraryTrack>): String {
        val arr = JSONArray()
        for (t in tracks) {
            arr.put(
                JSONObject()
                    .put("location", JSONArray().put(trackLocation(t)))
                    .put("title", t.title)
                    .put("creator", t.artist)
                    .put("album", t.album)
                    .put("duration", t.durationMs),
            )
        }
        return JSONObject().put("playlist", JSONObject().put("title", name).put("track", arr)).toString(2)
    }

    private fun exportCue(name: String, tracks: List<LibraryTrack>): String = buildString {
        fun q(s: String) = s.replace("\"", "'")
        fun appendTrack(idx: Int, t: LibraryTrack, startMs: Long) {
            appendLine("  TRACK ${String.format(Locale.US, "%02d", idx + 1)} AUDIO")
            appendLine("""    TITLE "${q(t.title)}"""")
            appendLine("""    PERFORMER "${q(t.artist)}"""")
            appendLine("    INDEX 01 ${formatMsToCueTime(startMs)}")
        }
        appendLine("""TITLE "${q(name)}"""")
        if (tracks.isNotEmpty() && tracks.all { trackLocation(it) == trackLocation(tracks.first()) }) {
            appendLine("""FILE "${trackLocation(tracks.first())}" WAVE""")
            var offset = 0L
            tracks.forEachIndexed { i, t ->
                val start = if (t.cueStartMs > 0L) t.cueStartMs else offset
                appendTrack(i, t, start)
                offset = start + t.durationMs.coerceAtLeast(0L)
            }
        } else {
            tracks.forEachIndexed { i, t ->
                val type = if (t.codec.name.equals("MP3", true)) "MP3" else "WAVE"
                appendLine("""FILE "${trackLocation(t)}" $type""")
                appendTrack(i, t, t.cueStartMs)
            }
        }
    }
}
