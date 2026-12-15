package app.dazzit.player.data

import app.dazzit.player.ui.LibraryTrack
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    WPL("wpl", "WPL (Windows Media)", "application/vnd.ms-wpl"),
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
 * Clean-room parser & serializer covering all 8 standard playlist/cue formats:
 * M3U, M3U8, PLS, XSPF, WPL, ASX, JSPF, and CUE sheets (with MM:SS:FF 75-fps offsets).
 */
object PlaylistCodec {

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
            Regex("""(?m)^\s*(FILE|TRACK\s+\d+\s+AUDIO|INDEX\s+01)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) -> PlaylistFormat.CUE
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

    /**
     * Parses CUE timestamp in MM:SS:FF (75 frames per second) to milliseconds.
     */
    fun parseCueTimeToMs(timestamp: String): Long {
        val parts = timestamp.trim().split(':')
        if (parts.size != 3) return 0L
        val minutes = parts[0].toLongOrNull() ?: return 0L
        val seconds = parts[1].toLongOrNull() ?: return 0L
        val frames = parts[2].toLongOrNull() ?: return 0L
        return (minutes * 60_000L) + (seconds * 1_000L) + ((frames * 1_000L) / 75L)
    }

    fun formatMsToCueTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val frames = (((clamped % 1000L) * 75L) / 1000L).coerceIn(0L, 74L)
        return String.format(Locale.US, "%02d:%02d:%02d", minutes, seconds, frames)
    }

    /**
     * Matches parsed entries against the user's indexed library tracks.
     * For CUE sheets referencing a single audio image with multiple TRACK/INDEX ranges,
     * produces individual CUE-sliced LibraryTrack instances pointing at the matched source URI.
     */
    fun matchPlaylistTracks(
        parsed: ParsedPlaylist,
        libraryTracks: List<LibraryTrack>,
    ): List<LibraryTrack> {
        if (parsed.entries.isEmpty() || libraryTracks.isEmpty()) return emptyList()
        val results = mutableListOf<LibraryTrack>()

        for ((index, entry) in parsed.entries.withIndex()) {
            val matched = findBestLibraryMatch(entry, libraryTracks) ?: continue
            if (parsed.format == PlaylistFormat.CUE) {
                val startMs = entry.cueStartMs.coerceAtLeast(0L)
                val endMs = if (entry.cueEndMs > startMs) {
                    entry.cueEndMs
                } else if (matched.durationMs > startMs) {
                    matched.durationMs
                } else {
                    0L
                }
                val sliceDuration = if (endMs > startMs) endMs - startMs else matched.durationMs
                val trackNum = entry.trackNumber ?: (index + 1)
                results += matched.copy(
                    id = "${matched.id}#cue_${trackNum}_$startMs",
                    title = entry.title?.takeIf { it.isNotBlank() } ?: matched.title,
                    artist = entry.artist?.takeIf { it.isNotBlank() } ?: matched.artist,
                    album = entry.album?.takeIf { it.isNotBlank() } ?: matched.album,
                    durationMs = sliceDuration.coerceAtLeast(0L),
                    cueStartMs = startMs,
                    cueEndMs = endMs,
                )
            } else {
                results += matched
            }
        }
        return results
    }

    private fun findBestLibraryMatch(entry: PlaylistEntrySpec, library: List<LibraryTrack>): LibraryTrack? {
        val rawLoc = entry.location.trim()
        val decodedLoc = decodeLocation(rawLoc)
        val fileName = extractFileName(decodedLoc)
        val stem = fileName.substringBeforeLast('.').lowercase(Locale.US)

        // 1. Exact URI or ID match
        library.firstOrNull { track ->
            val u = track.uri?.toString()
            u.equals(rawLoc, ignoreCase = true) ||
                u.equals(decodedLoc, ignoreCase = true) ||
                track.id.equals(rawLoc, ignoreCase = true)
        }?.let { return it }

        // 2. Filename or stem match against track URI / ID
        if (fileName.isNotBlank()) {
            library.firstOrNull { track ->
                val uriDecoded = decodeLocation(track.uri?.toString().orEmpty())
                val trackFile = extractFileName(uriDecoded)
                trackFile.equals(fileName, ignoreCase = true) ||
                    (stem.isNotBlank() && trackFile.substringBeforeLast('.').equals(stem, ignoreCase = true))
            }?.let { return it }
        }

        // 3. Title + Artist metadata match
        val wantTitle = entry.title?.trim()?.lowercase(Locale.US).orEmpty()
        val wantArtist = entry.artist?.trim()?.lowercase(Locale.US).orEmpty()
        if (wantTitle.isNotBlank()) {
            library.firstOrNull { track ->
                track.title.trim().equals(wantTitle, ignoreCase = true) &&
                    (wantArtist.isBlank() || track.artist.trim().equals(wantArtist, ignoreCase = true))
            }?.let { return it }
        }

        // 4. Stem matched against track title
        if (stem.isNotBlank()) {
            library.firstOrNull { track ->
                track.title.trim().lowercase(Locale.US) == stem
            }?.let { return it }
        }
        return null
    }

    private fun decodeLocation(raw: String): String {
        val noScheme = if (raw.startsWith("file://", ignoreCase = true)) {
            runCatching { URI(raw).path }.getOrNull() ?: raw.removePrefix("file://")
        } else {
            raw
        }
        return runCatching { URLDecoder.decode(noScheme, "UTF-8") }.getOrDefault(noScheme)
    }

    private fun extractFileName(path: String): String {
        val cleaned = path.replace('\\', '/').trimEnd('/')
        return cleaned.substringAfterLast('/')
    }

    // ---- Parsers ----

    private fun parseM3u(content: String, fallbackName: String, format: PlaylistFormat): ParsedPlaylist {
        var name = fallbackName
        var pendingTitle: String? = null
        var pendingArtist: String? = null
        var pendingDurationMs = 0L
        val entries = mutableListOf<PlaylistEntrySpec>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                    line.substringAfter(':').trim().takeIf { it.isNotBlank() }?.let { name = it }
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val body = line.substringAfter(':')
                    val commaIdx = body.indexOf(',')
                    val durPart = if (commaIdx >= 0) body.substring(0, commaIdx) else body
                    val sec = durPart.trim().substringBefore(' ').toLongOrNull() ?: 0L
                    pendingDurationMs = if (sec > 0) sec * 1000L else 0L
                    val label = if (commaIdx >= 0) body.substring(commaIdx + 1).trim() else ""
                    if (label.contains(" - ")) {
                        pendingArtist = label.substringBefore(" - ").trim()
                        pendingTitle = label.substringAfter(" - ").trim()
                    } else if (label.isNotBlank()) {
                        pendingTitle = label
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    entries += PlaylistEntrySpec(
                        location = line,
                        title = pendingTitle,
                        artist = pendingArtist,
                        durationMs = pendingDurationMs,
                    )
                    pendingTitle = null
                    pendingArtist = null
                    pendingDurationMs = 0L
                }
            }
        }
        return ParsedPlaylist(name = name, format = format, entries = entries)
    }

    private fun parsePls(content: String, fallbackName: String): ParsedPlaylist {
        val files = linkedMapOf<Int, String>()
        val titles = mutableMapOf<Int, String>()
        val lengths = mutableMapOf<Int, Long>()
        val keyRegex = Regex("""^(File|Title|Length)(\d+)\s*=\s*(.+)$""", RegexOption.IGNORE_CASE)

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            val match = keyRegex.matchEntire(line) ?: continue
            val kind = match.groupValues[1].lowercase(Locale.US)
            val idx = match.groupValues[2].toIntOrNull() ?: continue
            val value = match.groupValues[3].trim()
            when (kind) {
                "file" -> files[idx] = value
                "title" -> titles[idx] = value
                "length" -> lengths[idx] = (value.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 1000L
            }
        }

        val entries = files.entries.sortedBy { it.key }.map { (idx, loc) ->
            val rawTitle = titles[idx]
            val (artist, title) = splitArtistTitle(rawTitle)
            PlaylistEntrySpec(
                location = loc,
                title = title,
                artist = artist,
                durationMs = lengths[idx] ?: 0L,
            )
        }
        return ParsedPlaylist(name = fallbackName, format = PlaylistFormat.PLS, entries = entries)
    }

    private fun parseXspf(content: String, fallbackName: String): ParsedPlaylist {
        val headerSection = content.substringBefore("<trackList", content)
        val playlistTitle = extractXmlTag(headerSection, "title") ?: fallbackName
        val trackRegex = Regex("""<track\b[^>]*>(.*?)</track>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val entries = trackRegex.findAll(content).mapNotNull { m ->
            val block = m.groupValues[1]
            val location = extractXmlTag(block, "location") ?: return@mapNotNull null
            PlaylistEntrySpec(
                location = location,
                title = extractXmlTag(block, "title"),
                artist = extractXmlTag(block, "creator"),
                album = extractXmlTag(block, "album"),
                durationMs = extractXmlTag(block, "duration")?.toLongOrNull() ?: 0L,
            )
        }.toList()
        return ParsedPlaylist(name = playlistTitle, format = PlaylistFormat.XSPF, entries = entries)
    }

    private fun parseWpl(content: String, fallbackName: String): ParsedPlaylist {
        val title = extractXmlTag(content, "title") ?: fallbackName
        val mediaRegex = Regex("""<media\b([^>]*)/>|<media\b([^>]*)>""", RegexOption.IGNORE_CASE)
        val entries = mediaRegex.findAll(content).mapNotNull { m ->
            val attrs = m.groupValues[1].ifBlank { m.groupValues[2] }
            val src = extractXmlAttr(attrs, "src") ?: return@mapNotNull null
            PlaylistEntrySpec(
                location = src,
                title = extractXmlAttr(attrs, "trackTitle"),
                artist = extractXmlAttr(attrs, "trackArtist"),
                album = extractXmlAttr(attrs, "albumTitle"),
            )
        }.toList()
        return ParsedPlaylist(name = title, format = PlaylistFormat.WPL, entries = entries)
    }

    private fun parseAsx(content: String, fallbackName: String): ParsedPlaylist {
        val header = content.substringBefore("<entry", content).substringBefore("<ENTRY", content)
        val title = extractXmlTag(header, "title") ?: fallbackName
        val entryRegex = Regex("""<entry\b[^>]*>(.*?)</entry>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val entries = entryRegex.findAll(content).mapNotNull { m ->
            val block = m.groupValues[1]
            val refMatch = Regex("""<ref\b([^>]*)""", RegexOption.IGNORE_CASE).find(block) ?: return@mapNotNull null
            val href = extractXmlAttr(refMatch.groupValues[1], "href") ?: return@mapNotNull null
            PlaylistEntrySpec(
                location = href,
                title = extractXmlTag(block, "title"),
                artist = extractXmlTag(block, "author"),
            )
        }.toList()
        return ParsedPlaylist(name = title, format = PlaylistFormat.ASX, entries = entries)
    }

    private fun parseJspf(content: String, fallbackName: String): ParsedPlaylist {
        val root = runCatching { JSONObject(content) }.getOrNull() ?: return ParsedPlaylist(fallbackName, PlaylistFormat.JSPF, emptyList())
        val playlistObj = root.optJSONObject("playlist") ?: root
        val title = playlistObj.optString("title").takeIf { it.isNotBlank() } ?: fallbackName
        val trackArray = playlistObj.optJSONArray("track") ?: JSONArray()
        val entries = mutableListOf<PlaylistEntrySpec>()
        for (i in 0 until trackArray.length()) {
            val obj = trackArray.optJSONObject(i) ?: continue
            val locArr = obj.optJSONArray("location")
            val loc = when {
                locArr != null && locArr.length() > 0 -> locArr.optString(0)
                else -> obj.optString("location")
            }.trim()
            if (loc.isEmpty()) continue
            entries += PlaylistEntrySpec(
                location = loc,
                title = obj.optString("title").takeIf { it.isNotBlank() },
                artist = obj.optString("creator").takeIf { it.isNotBlank() },
                album = obj.optString("album").takeIf { it.isNotBlank() },
                durationMs = obj.optLong("duration", 0L).coerceAtLeast(0L),
            )
        }
        return ParsedPlaylist(name = title, format = PlaylistFormat.JSPF, entries = entries)
    }

    private fun parseCue(content: String, fallbackName: String): ParsedPlaylist {
        var discTitle: String? = null
        var discPerformer: String? = null
        var currentFile = ""

        data class MutableCueTrack(
            val number: Int,
            val file: String,
            var title: String? = null,
            var performer: String? = null,
            var index01Ms: Long = 0L,
        )

        val tracks = mutableListOf<MutableCueTrack>()
        var activeTrack: MutableCueTrack? = null

        val fileRegex = Regex("""^FILE\s+(?:"([^"]+)"|(\S+))\s+\S+""", RegexOption.IGNORE_CASE)
        val trackRegex = Regex("""^TRACK\s+(\d+)\s+AUDIO""", RegexOption.IGNORE_CASE)
        val indexRegex = Regex("""^INDEX\s+(\d+)\s+(\d+:\d+:\d+)""", RegexOption.IGNORE_CASE)

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("REM ", ignoreCase = true)) continue
            fileRegex.find(line)?.let { m ->
                currentFile = m.groupValues[1].ifBlank { m.groupValues[2] }
                return@let
            }
            if (fileRegex.containsMatchIn(line)) continue

            trackRegex.find(line)?.let { m ->
                val num = m.groupValues[1].toIntOrNull() ?: (tracks.size + 1)
                val t = MutableCueTrack(number = num, file = currentFile)
                tracks += t
                activeTrack = t
                return@let
            }
            if (trackRegex.containsMatchIn(line)) continue

            if (line.startsWith("TITLE ", ignoreCase = true)) {
                val value = unquoteCue(line.substring(6))
                if (activeTrack == null) discTitle = value else activeTrack?.title = value
                continue
            }
            if (line.startsWith("PERFORMER ", ignoreCase = true)) {
                val value = unquoteCue(line.substring(10))
                if (activeTrack == null) discPerformer = value else activeTrack?.performer = value
                continue
            }
            indexRegex.find(line)?.let { m ->
                val idxNum = m.groupValues[1].toIntOrNull() ?: -1
                if (idxNum == 1) {
                    activeTrack?.index01Ms = parseCueTimeToMs(m.groupValues[2])
                }
            }
        }

        val entries = tracks.mapIndexed { idx, t ->
            val nextSameFile = tracks.getOrNull(idx + 1)?.takeIf { it.file == t.file }
            val endMs = nextSameFile?.index01Ms ?: 0L
            val durMs = if (endMs > t.index01Ms) endMs - t.index01Ms else 0L
            PlaylistEntrySpec(
                location = t.file,
                title = t.title,
                artist = t.performer ?: discPerformer,
                album = discTitle,
                durationMs = durMs,
                cueStartMs = t.index01Ms,
                cueEndMs = endMs,
                trackNumber = t.number,
            )
        }
        return ParsedPlaylist(
            name = discTitle?.takeIf { it.isNotBlank() } ?: fallbackName,
            format = PlaylistFormat.CUE,
            entries = entries,
        )
    }

    private fun unquoteCue(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
    }

    private fun splitArtistTitle(raw: String?): Pair<String?, String?> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null to null
        return if (trimmed.contains(" - ")) {
            trimmed.substringBefore(" - ").trim() to trimmed.substringAfter(" - ").trim()
        } else {
            null to trimmed
        }
    }

    private fun extractXmlTag(source: String, tag: String): String? {
        val regex = Regex("""<$tag\b[^>]*>(.*?)</$tag>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val raw = regex.find(source)?.groupValues?.getOrNull(1)?.trim() ?: return null
        return unescapeXml(raw).takeIf { it.isNotBlank() }
    }

    private fun extractXmlAttr(attrs: String, attr: String): String? {
        val regex = Regex("""\b$attr\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
        val match = regex.find(attrs) ?: return null
        val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
        return unescapeXml(raw).takeIf { it.isNotBlank() }
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun unescapeXml(text: String): String = text
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

    private fun trackLocation(track: LibraryTrack): String {
        return track.uri?.toString()
            ?: track.videoId?.let { "https://music.youtube.com/watch?v=$it" }
            ?: "${track.artist} - ${track.title}.${track.codec.name.lowercase(Locale.US)}"
    }

    // ---- Exporters ----

    private fun exportM3u(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:$name")
        for (track in tracks) {
            val sec = (track.durationMs / 1000L).coerceAtLeast(0L)
            appendLine("#EXTINF:$sec,${track.artist} - ${track.title}")
            appendLine(trackLocation(track))
        }
    }

    private fun exportPls(tracks: List<LibraryTrack>): String = buildString {
        appendLine("[playlist]")
        tracks.forEachIndexed { idx, track ->
            val n = idx + 1
            appendLine("File$n=${trackLocation(track)}")
            appendLine("Title$n=${track.artist} - ${track.title}")
            appendLine("Length$n=${(track.durationMs / 1000L).coerceAtLeast(-1L)}")
        }
        appendLine("NumberOfEntries=${tracks.size}")
        appendLine("Version=2")
    }

    private fun exportXspf(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<playlist version="1" xmlns="http://xspf.org/ns/0/">""")
        appendLine("  <title>${escapeXml(name)}</title>")
        appendLine("  <trackList>")
        for (track in tracks) {
            appendLine("    <track>")
            appendLine("      <location>${escapeXml(trackLocation(track))}</location>")
            appendLine("      <title>${escapeXml(track.title)}</title>")
            appendLine("      <creator>${escapeXml(track.artist)}</creator>")
            if (track.album.isNotBlank()) {
                appendLine("      <album>${escapeXml(track.album)}</album>")
            }
            if (track.durationMs > 0L) {
                appendLine("      <duration>${track.durationMs}</duration>")
            }
            appendLine("    </track>")
        }
        appendLine("  </trackList>")
        appendLine("</playlist>")
    }

    private fun exportWpl(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("""<?wpl version="1.0"?>""")
        appendLine("<smil>")
        appendLine("  <head>")
        appendLine("    <title>${escapeXml(name)}</title>")
        appendLine("  </head>")
        appendLine("  <body>")
        appendLine("    <seq>")
        for (track in tracks) {
            appendLine("""      <media src="${escapeXml(trackLocation(track))}" trackTitle="${escapeXml(track.title)}" trackArtist="${escapeXml(track.artist)}" albumTitle="${escapeXml(track.album)}"/>""")
        }
        appendLine("    </seq>")
        appendLine("  </body>")
        appendLine("</smil>")
    }

    private fun exportAsx(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("""<asx version="3.0">""")
        appendLine("  <title>${escapeXml(name)}</title>")
        for (track in tracks) {
            appendLine("  <entry>")
            appendLine("    <title>${escapeXml(track.title)}</title>")
            appendLine("    <author>${escapeXml(track.artist)}</author>")
            appendLine("""    <ref href="${escapeXml(trackLocation(track))}"/>""")
            appendLine("  </entry>")
        }
        appendLine("</asx>")
    }

    private fun exportJspf(name: String, tracks: List<LibraryTrack>): String {
        val trackArr = JSONArray()
        for (track in tracks) {
            trackArr.put(
                JSONObject()
                    .put("location", JSONArray().put(trackLocation(track)))
                    .put("title", track.title)
                    .put("creator", track.artist)
                    .put("album", track.album)
                    .put("duration", track.durationMs),
            )
        }
        val playlistObj = JSONObject()
            .put("title", name)
            .put("track", trackArr)
        return JSONObject().put("playlist", playlistObj).toString(2)
    }

    private fun exportCue(name: String, tracks: List<LibraryTrack>): String = buildString {
        appendLine("""TITLE "${name.replace("\"", "'")}"""")
        val sameSource = tracks.isNotEmpty() && tracks.all { trackLocation(it) == trackLocation(tracks.first()) }
        if (sameSource) {
            val fileLoc = trackLocation(tracks.first())
            appendLine("""FILE "$fileLoc" WAVE""")
            var runningOffset = 0L
            tracks.forEachIndexed { idx, track ->
                val startMs = if (track.cueStartMs > 0L) track.cueStartMs else runningOffset
                appendLine("  TRACK ${String.format(Locale.US, "%02d", idx + 1)} AUDIO")
                appendLine("""    TITLE "${track.title.replace("\"", "'")}"""")
                appendLine("""    PERFORMER "${track.artist.replace("\"", "'")}"""")
                appendLine("    INDEX 01 ${formatMsToCueTime(startMs)}")
                runningOffset = startMs + track.durationMs.coerceAtLeast(0L)
            }
        } else {
            tracks.forEachIndexed { idx, track ->
                val loc = trackLocation(track)
                val fileType = when (track.codec.name.uppercase(Locale.US)) {
                    "MP3" -> "MP3"
                    else -> "WAVE"
                }
                appendLine("""FILE "$loc" $fileType""")
                appendLine("  TRACK ${String.format(Locale.US, "%02d", idx + 1)} AUDIO")
                appendLine("""    TITLE "${track.title.replace("\"", "'")}"""")
                appendLine("""    PERFORMER "${track.artist.replace("\"", "'")}"""")
                appendLine("    INDEX 01 ${formatMsToCueTime(track.cueStartMs)}")
            }
        }
    }
}
