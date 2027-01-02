package app.dazzit.player.stream

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.ParsedPlaylistLink
import app.dazzit.player.core.PlaylistLinkParser
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** Most tracks one link import will read. */
internal const val MAX_LINK_TRACKS = 1_000

/** Ids that name a song in an online catalog and need a match before they can play. */
internal fun isCatalogOnlyTrackId(id: String): Boolean = id.startsWith("spotify:") || id.startsWith("deezer:")

internal data class LinkPlaylist(val name: String, val tracks: List<LibraryTrack>, val truncated: Boolean = false)

/** A failure whose message is safe to show as is. */
internal class LinkImportException(message: String) : IOException(message)

/** First supported playlist link in pasted text, which may carry share wording around it. */
internal fun findPlaylistLink(text: String): ParsedPlaylistLink? = text.take(4_000)
    .split(Regex("\\s+"))
    .firstNotNullOfOrNull { PlaylistLinkParser.parse(it.trim('<', '>', '(', ')', '"', '\'', ',', '.')) }

// ---- Matching against the local library ----

internal data class LinkMatch(
    /** Playlist order: the local copy where one was found, otherwise the online track. */
    val entries: List<LibraryTrack>,
    val matched: Int,
    val misses: List<LibraryTrack>,
)

private val combiningAccents = Regex("[\\u0300-\\u036f]+")
private val separators = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private val editionWords = Regex("\\b(live|karaoke|cover|instrumental|remix|acoustic|demo|sped up|slowed|nightcore)\\b")
private val noiseWords = Regex(
    "\\b(feat|ft|featuring|remaster|remastered|mono|stereo|deluxe|explicit|clean|original|bonus|official|" +
        "audio|video|lyrics|radio edit|album version|single version|anniversary)\\b|^(with|from) |^(19|20)\\d\\d$",
)
private val bracketed = Regex("\\(([^()]*)\\)|\\[([^\\[\\]]*)]")
private val trailingFeature = Regex("\\s(feat\\.?|ft\\.|featuring)\\s.*$", RegexOption.IGNORE_CASE)
private val artistSplit = Regex("\\s*(?:,|;|/|&|\\s(?:feat\\.?|ft\\.?|featuring|and|with|x)\\s)\\s*", RegexOption.IGNORE_CASE)

internal fun foldMatchText(value: String): String = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
    .replace(combiningAccents, "")
    .replace(separators, " ")
    .trim()

private fun isDecoration(part: String): Boolean {
    val key = foldMatchText(part)
    return noiseWords.containsMatchIn(key) || editionWords.containsMatchIn(key)
}

internal data class TitleKey(val base: String, val editions: Set<String>)

internal fun matchTitleKey(title: String): TitleKey {
    var base = bracketed.replace(title) { match ->
        val inner = match.groupValues[1].ifEmpty { match.groupValues[2] }
        if (isDecoration(inner)) " " else match.value
    }
    val dash = base.lastIndexOf(" - ")
    if (dash > 0 && isDecoration(base.substring(dash + 3))) base = base.substring(0, dash)
    base = base.replace(trailingFeature, "")
    return TitleKey(
        base = foldMatchText(base).ifEmpty { foldMatchText(title) },
        editions = editionWords.findAll(foldMatchText(title)).map { it.value }.toSet(),
    )
}

internal fun artistKeys(artist: String): Set<String> {
    val parts = artist.split(artistSplit) + artist
    return parts.map { foldMatchText(it).removeSuffix(" topic").removePrefix("the ") }
        .filterTo(HashSet()) { it.isNotEmpty() && it != "unknown artist" }
}

/**
 * Loose title and artist matching. Editions (live, remix, …) must agree and lengths, when both are
 * known, must be within fifteen seconds.
 */
internal fun matchLinkedTracks(source: List<LibraryTrack>, library: List<LibraryTrack>): LinkMatch {
    val byTitle = HashMap<String, MutableList<Pair<LibraryTrack, TitleKey>>>()
    for (track in library) {
        val key = matchTitleKey(track.title)
        byTitle.getOrPut(key.base) { mutableListOf() }.add(track to key)
    }
    var matched = 0
    val misses = mutableListOf<LibraryTrack>()
    val entries = source.map { wanted ->
        val key = matchTitleKey(wanted.title)
        val artists = artistKeys(wanted.artist)
        val best = byTitle[key.base].orEmpty().mapNotNull { (candidate, candidateKey) ->
            if (candidateKey.editions != key.editions) return@mapNotNull null
            val delta = if (wanted.durationMs > 0 && candidate.durationMs > 0) {
                abs(wanted.durationMs - candidate.durationMs)
            } else null
            if (delta != null && delta > 15_000L) return@mapNotNull null
            if (artists.isEmpty()) {
                // No artist to compare: only accept a near-exact length.
                if (delta == null || delta > 3_000L) return@mapNotNull null
            } else {
                val theirs = artistKeys(candidate.artist) + artistKeys(candidate.albumArtist)
                if (artists.none { it in theirs }) return@mapNotNull null
            }
            var score = 0
            if (wanted.album.isNotBlank() && foldMatchText(wanted.album) == foldMatchText(candidate.album)) score += 100
            if (delta != null) score += 20 - (delta / 1_000L).toInt()
            candidate to score
        }.maxByOrNull { it.second }?.first
        if (best != null) {
            matched++
            best
        } else {
            misses += wanted
            wanted
        }
    }
    return LinkMatch(entries, matched, misses)
}

// ---- Deezer (public API) ----

internal data class DeezerPage(val tracks: List<LibraryTrack>, val rows: Int, val total: Int)

internal object DeezerPlaylistApi {
    private const val HOST = "api.deezer.com"
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val PAGE = 100
    private val playlistIdPattern = Regex("[0-9]{1,20}")

    private fun root(body: String): JsonObject {
        val parsed = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: throw LinkImportException("Deezer sent an unreadable reply.")
        // Errors arrive with HTTP 200.
        if (parsed["error"] is JsonObject) {
            throw LinkImportException("Deezer couldn't find that playlist. It may be private.")
        }
        return parsed
    }

    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()

    private fun JsonObject.number(key: String): Long = (this[key] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L

    fun parsePlaylistName(body: String): String = root(body).text("title").take(120)

    fun parsePage(body: String): DeezerPage {
        val json = root(body)
        val rows = json["data"] as? JsonArray ?: throw LinkImportException("Deezer sent an unreadable reply.")
        val tracks = rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = row.number("id")
            val title = row.text("title").ifEmpty { row.text("title_short") }
            if (id <= 0L || title.isEmpty()) return@mapNotNull null
            val album = row["album"] as? JsonObject
            LibraryTrack(
                id = "deezer:$id",
                title = title.take(300),
                artist = (row["artist"] as? JsonObject)?.text("name")?.take(300).orEmpty()
                    .ifEmpty { "Unknown Artist" },
                album = album?.text("title")?.take(300).orEmpty().ifEmpty { "Deezer" },
                codec = LocalCodec.OPUS,
                format = AudioFormat(48_000, 16, 2),
                durationMs = row.number("duration").coerceIn(0L, 86_400L) * 1_000L,
                bitrateKbps = 0,
                coverUrl = album?.text("cover_big")?.takeIf { it.startsWith("https://") }.orEmpty(),
            )
        }
        return DeezerPage(tracks, rows.size, json.number("total").toInt())
    }

    suspend fun fetch(
        playlistId: String,
        maxTracks: Int = MAX_LINK_TRACKS,
        get: suspend (String) -> String = { httpGet(it) },
    ): LinkPlaylist {
        require(playlistIdPattern.matches(playlistId))
        val base = "https://$HOST/playlist/$playlistId"
        val name = parsePlaylistName(get(base))
        val tracks = mutableListOf<LibraryTrack>()
        var index = 0
        var total = 0
        // Pages are addressed by us; the reply's `next` URL is never followed.
        while (tracks.size < maxTracks) {
            coroutineContext.ensureActive()
            val page = parsePage(get("$base/tracks?index=$index&limit=$PAGE"))
            total = maxOf(total, page.total)
            if (page.rows == 0) break
            tracks += page.tracks
            index += page.rows
            if (index >= page.total) break
        }
        return LinkPlaylist(
            name = name.ifEmpty { "Deezer playlist" },
            tracks = tracks.distinctBy { it.id }.take(maxTracks),
            truncated = total > maxTracks,
        )
    }

    private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
        val target = URL(url)
        require(target.protocol == "https" && target.host == HOST)
        val connection = app.dazzit.player.net.openHttp(target)
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode != 200) throw LinkImportException("Deezer is unavailable right now.")
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            connection.inputStream.use { input ->
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_BYTES) throw LinkImportException("That playlist reply is too large.")
                }
            }
            out.toString("UTF-8")
        } finally {
            connection.disconnect()
        }
    }
}

// ---- YouTube Music ----

internal object YoutubeMusicLinkPlaylist {
    private const val MAX_PAGES = 30
    private val headerKeys = listOf(
        "musicResponsiveHeaderRenderer",
        "musicDetailHeaderRenderer",
    )

    fun title(data: JSONObject): String = objects(data).firstNotNullOfOrNull { node ->
        headerKeys.firstNotNullOfOrNull { node.optJSONObject(it) }
            ?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")?.trim()
            ?.takeIf { it.isNotEmpty() }
    }.orEmpty()

    /** The track shelf of a first page, so suggestions below the playlist stay out. */
    fun shelf(data: JSONObject): JSONObject? =
        objects(data).firstNotNullOfOrNull { it.optJSONObject("musicPlaylistShelfRenderer") }
            ?: objects(data).firstNotNullOfOrNull { it.optJSONObject("musicShelfRenderer") }

    /** The rows of a continuation page, in either response layout. */
    fun continuationRows(data: JSONObject): JSONObject? {
        for (node in objects(data)) {
            node.optJSONObject("appendContinuationItemsAction")?.optJSONArray("continuationItems")?.let {
                return JSONObject().put("items", it)
            }
            node.optJSONObject("musicPlaylistShelfContinuation")?.let { return it }
            node.optJSONObject("musicShelfContinuation")?.let { return it }
        }
        return null
    }

    fun continuationToken(shelf: JSONObject): String? {
        for (node in objects(shelf)) {
            val command = node.optJSONObject("continuationItemRenderer")
                ?.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")
            command?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
            node.optJSONObject("nextContinuationData")?.optString("continuation")
                ?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    internal suspend fun fetch(
        listId: String,
        session: InnerTubeSession?,
        maxTracks: Int = MAX_LINK_TRACKS,
    ): LinkPlaylist = withContext(Dispatchers.IO) {
        val unreadable = "Couldn't read that playlist. Sign in to YouTube Music if it's private."
        val first = try {
            request("browse", JSONObject().put("browseId", "VL$listId"), session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw LinkImportException(unreadable)
        }
        val tracks = LinkedHashMap<String, LibraryTrack>()
        var rows: JSONObject? = shelf(first)
        var pages = 0
        var token: String? = null
        while (rows != null && pages < MAX_PAGES && tracks.size <= maxTracks) {
            ensureActive()
            val before = tracks.size
            parseTrackNodes(rows, limit = maxTracks + 1, episodes = true).forEach { tracks.putIfAbsent(it.id, it) }
            token = continuationToken(rows)
            if (token == null || tracks.size == before) break
            pages++
            rows = continuationRows(request("browse", JSONObject().put("continuation", token), session))
        }
        if (tracks.isEmpty()) throw LinkImportException(unreadable)
        LinkPlaylist(
            name = title(first).take(120).ifEmpty { "YouTube Music playlist" },
            tracks = tracks.values.take(maxTracks),
            truncated = tracks.size > maxTracks || (token != null && pages >= MAX_PAGES),
        )
    }
}
