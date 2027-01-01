package app.dazzit.player.stream

import android.media.MediaCodecList
import android.media.MediaFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlin.coroutines.cancellation.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

internal typealias StreamConnection = (String) -> HttpURLConnection

internal fun connect(url: String): HttpURLConnection {
    require(URL(url).protocol == "https" || YoutubeAddOn.owns(url))
    return app.dazzit.player.net.openHttp(URL(url)).apply {
        connectTimeout = 4500
        readTimeout = 10000
        setRequestProperty("Connection", "keep-alive")
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
    }
}

private val GOOGLE_USERCONTENT_SIZE_REGEX = Regex("=w\\d+-h\\d+[^/?&]*|=s\\d+[^/?&]*")
private val YTIMG_THUMB_REGEX = Regex("/(default|mqdefault|hqdefault|sddefault)\\.(jpg|webp)(\\?.*)?$", RegexOption.IGNORE_CASE)

/**
 * Rewrites YouTube Music / Google artwork thumbnail URLs to request maximum available resolution.
 */
fun upgradeYouTubeArtworkUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) return trimmed
    val normalized = if (trimmed.startsWith("http://")) "https://${trimmed.removePrefix("http://")}" else trimmed
    val host = runCatching { URL(normalized).host.lowercase() }.getOrDefault("")
    if (host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com")) {
        return if (GOOGLE_USERCONTENT_SIZE_REGEX.containsMatchIn(normalized)) {
            GOOGLE_USERCONTENT_SIZE_REGEX.replace(normalized, "=w1200-h1200-l90-rj")
        } else if ('=' in normalized.substringAfterLast('/')) {
            normalized.substringBeforeLast('=') + "=w1200-h1200-l90-rj"
        } else {
            "$normalized=w1200-h1200-l90-rj"
        }
    }
    if (host.endsWith("ytimg.com")) {
        return YTIMG_THUMB_REGEX.replace(normalized, "/maxresdefault.jpg")
    }
    return normalized
}

private fun fetch(
    url: String,
    body: JSONObject? = null,
    session: InnerTubeSession? = null,
    origin: String = InnerTubeAuthInterceptor.MUSIC_ORIGIN,
    open: StreamConnection,
): JSONObject {
    val c = open(url)
    try {
        (open as? StreamAttempt)?.checkCurrent()
        // The Cookie header is set by hand, so a redirect must not carry it to another host.
        if (session?.hasValidAuth == true) c.instanceFollowRedirects = false
        InnerTubeAuthInterceptor.apply(c, session, origin = origin)
        if (body != null) {
            c.setRequestProperty("Content-Type", "application/json")
            c.doOutput = true
            (open as? StreamAttempt)?.checkCurrent()
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        (open as? StreamAttempt)?.checkCurrent()
        val code = c.responseCode
        if (code == 401 && session?.hasValidAuth == true) throw InnerTubeSessionExpiredException(code)
        if (code.isYouTubeDenial()) throw YouTubeAccessDenied(code, session?.hasValidAuth == true)
        if (code >= 300) {
            throw IOException("InnerTube HTTP $code")
        }
        if (session?.hasValidAuth == true) {
            val setCookies = c.headerFields.orEmpty()
                .filterKeys { "Set-Cookie".equals(it, ignoreCase = true) }.values.flatten()
            session.rotated.accept(session.cookieHeader, setCookies)
        }
        val response = providerResponse(c.inputStream.bufferedReader().use { it.readText() })
        (open as? StreamAttempt)?.checkCurrent()
        return response
    } finally {
        c.disconnect()
    }
}

// Some JSON parsers include the input in the exception text.
private fun providerResponse(raw: String): JSONObject = try {
    JSONObject(raw)
} catch (_: org.json.JSONException) {
    throw IOException("Invalid YouTube response")
}

private val WEB_REMIX_VERSIONS = listOf("1.20250915.01.00", "1.20241118.01.00")

private fun cloneArgs(args: JSONObject): JSONObject = JSONObject(args.toString())

internal fun request(
    endpoint: String,
    args: JSONObject,
    session: InnerTubeSession? = null,
    open: StreamConnection = ::connect,
): JSONObject {
    val (hl, gl) = InnerTubeLocaleContext.resolve()
    val url = "https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false"
    val isReadOnly = endpoint in setOf("search", "browse", "player", "next")
    val attempts = mutableListOf<Triple<InnerTubeSession?, String, String>>()
    if (session != null && session.hasValidAuth) {
        attempts += Triple(session, InnerTubeAuthInterceptor.MUSIC_ORIGIN, WEB_REMIX_VERSIONS[0])
        attempts += Triple(session, InnerTubeAuthInterceptor.YOUTUBE_ORIGIN, WEB_REMIX_VERSIONS[0])
        attempts += Triple(session, InnerTubeAuthInterceptor.MUSIC_ORIGIN, WEB_REMIX_VERSIONS[1])
        if (isReadOnly) {
            attempts += Triple(null, InnerTubeAuthInterceptor.MUSIC_ORIGIN, WEB_REMIX_VERSIONS[0])
        }
    } else {
        attempts += Triple(null, InnerTubeAuthInterceptor.MUSIC_ORIGIN, WEB_REMIX_VERSIONS[0])
        attempts += Triple(null, InnerTubeAuthInterceptor.MUSIC_ORIGIN, WEB_REMIX_VERSIONS[1])
    }

    var lastError: Exception? = null
    for ((attemptSession, origin, clientVersion) in attempts) {
        val client = JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", clientVersion)
            .put("hl", hl)
            .put("gl", gl)
        val payload = cloneArgs(args).put("context", JSONObject().put("client", client))
        try {
            val response = fetch(url, payload, attemptSession, origin, open)
            if (endpoint == "player") {
                playerPlayabilityError(response, attemptSession?.hasValidAuth == true)?.let { throw it }
            }
            return response
        } catch (e: IOException) {
            if (e.isTerminalProviderRefusal()) throw e
            lastError = e
            val msg = e.message.orEmpty()
            val retryable = msg.contains("HTTP 400") || msg.contains("HTTP 5")
            if (!retryable) throw e
        }
    }
    throw lastError ?: IOException("InnerTube request failed")
}

internal fun objects(value: Any?): Sequence<JSONObject> = sequence {
    when (value) {
        is JSONObject -> {
            yield(value)
            for (k in value.keys()) yieldAll(objects(value.opt(k)))
        }
        is JSONArray -> for (i in 0 until value.length()) yieldAll(objects(value.opt(i)))
    }
}

data class YoutubeArtistResult(
    val browseId: String,
    val name: String,
    val subtitle: String = "Artist",
    val avatarUrl: String = "",
)

data class YoutubeSearchResult(
    val primaryArtist: YoutubeArtistResult? = null,
    val tracks: List<LibraryTrack> = emptyList(),
)

private fun JSONObject.runs() = optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
private fun duration(text: String): Long = if (text.matches(Regex("(?:[0-9]+:){1,2}[0-9]{2}")))
    text.split(':').fold(0L) { a, b -> a * 60 + b.toLong() } * 1000 else 0L

private fun song(id: String, title: String, artist: String, album: String, ms: Long, art: String): LibraryTrack? {
    if (!id.matches(Regex("[A-Za-z0-9_-]{11}")) || title.isBlank()) return null
    val highResArt = upgradeYouTubeArtworkUrl(art)
    return LibraryTrack(
        id = "yt:$id",
        title = title,
        artist = artist,
        album = album,
        codec = LocalCodec.OPUS,
        format = AudioFormat(48000, 16, 2),
        durationMs = ms,
        bitrateKbps = 0,
        videoId = id,
        coverUrl = highResArt,
    )
}

private val playCount = Regex("""[\d.,]+\s?[KMB]? (?:plays|views)""")

private val ROW_KINDS = setOf("Song", "Video", "Episode")

/** The album's own link text. Menu rows link to the album too, but hold their text in an object. */
private fun JSONObject.albumName(): String? = objects(this).firstOrNull {
    it.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
        ?.startsWith("MPRE") == true && (it.opt("text") as? String)?.isNotBlank() == true
}?.optString("text")

/** YouTube's own station for a song, without the song itself. */
internal fun stationTracks(
    videoId: String, session: InnerTubeSession? = null, open: StreamConnection = ::connect,
    forDraw: Boolean = false,
): List<LibraryTrack> = parseStation(
    request(
        "next",
        JSONObject().put("videoId", videoId).put("playlistId", "RDAMVM$videoId").put("isAudioOnly", true),
        session, open,
    ),
    forDraw,
).filter { it.videoId != videoId && DiscoveryFilter.visible(it) }

internal fun parseStation(data: JSONObject, forDraw: Boolean = false): List<LibraryTrack> = objects(data).mapNotNull { node ->
    val row = node.optJSONObject("playlistPanelVideoRenderer") ?: return@mapNotNull null
    if (forDraw && !row.allowedForDraw()) return@mapNotNull null
    val byline = row.optJSONObject("longBylineText")?.optJSONArray("runs")
    // "Artist & Artist • Album • Year"
    val artist = (0 until (byline?.length() ?: 0)).map { byline?.optJSONObject(it)?.optString("text").orEmpty() }
        .takeWhile { it.trim() != "•" }.joinToString("")
    val art = row.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
    song(
        id = row.optString("videoId"),
        title = row.optJSONObject("title")?.runs().orEmpty(),
        artist = artist,
        album = row.albumName().orEmpty(),
        ms = duration(row.optJSONObject("lengthText")?.runs().orEmpty()),
        art = art?.optJSONObject(art.length() - 1)?.optString("url").orEmpty(),
    )
}.distinctBy { it.id }.toList()

/** [episodes] keeps podcast rows, which only a playlist's own contents should show. */
internal fun parseTrackNodes(
    data: JSONObject, limit: Int = 50, episodes: Boolean = false, forDraw: Boolean = false,
): List<LibraryTrack> {
    // Songs inside an artist's top card leave the name out, because the card already shows it.
    val cardArtists = java.util.IdentityHashMap<JSONObject, String>()
    for (card in objects(data).mapNotNull { it.optJSONObject("musicCardShelfRenderer") }) {
        val title = card.optJSONObject("title")
        if (objects(title).none { it.optString("browseId").startsWith("UC") }) continue
        for (item in objects(card)) {
            item.optJSONObject("musicResponsiveListItemRenderer")?.let { cardArtists[it] = title?.runs().orEmpty() }
        }
    }
    return objects(data).mapNotNull { node ->
        val row = node.optJSONObject("musicResponsiveListItemRenderer")
            ?: node.optJSONObject("musicTwoRowItemRenderer") ?: return@mapNotNull null
        if (forDraw && !row.allowedForDraw()) return@mapNotNull null
        fun column(i: Int) = row.optJSONArray("flexColumns")?.optJSONObject(i)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        val id = row.optJSONObject("playlistItemData")?.optString("videoId").orEmpty().ifBlank {
            objects(row).mapNotNull { it.optJSONObject("watchEndpoint")?.optString("videoId") }.firstOrNull().orEmpty()
        }
        // Mixed results lead with the kind of row: "Song • Artist • Album • 3:21". The linked name is
        // the artist in any language. An upload without a link falls back to its plain text.
        fun JSONObject.maker(): String {
            val runs = optJSONArray("runs")
            val parts = (0 until (runs?.length() ?: 0)).mapNotNull { runs?.optJSONObject(it) }
            parts.firstOrNull {
                it.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    ?.optString("browseId")?.startsWith("UC") == true
            }?.let { return it.optString("text") }
            val words = parts.map { it.optString("text").trim() }.filter { it.isNotEmpty() && it != "•" && it != "·" }
            return words.dropWhile { it in ROW_KINDS }
                .firstOrNull { duration(it) == 0L && !it.matches(playCount) }.orEmpty()
        }
        if (!episodes && (objects(row).any { it.optString("musicVideoType").endsWith("PODCAST_EPISODE") } ||
                (column(1) ?: row.optJSONObject("subtitle"))?.runs()?.trim() == "Episode")
        ) return@mapNotNull null
        val artist = column(1)?.maker().orEmpty().ifBlank { row.optJSONObject("subtitle")?.maker().orEmpty() }
            .ifBlank { cardArtists[row].orEmpty() }
        val art = objects(row).map { it.optString("url") }.lastOrNull { it.startsWith("https://") }.orEmpty()
        song(
            id = id,
            title = column(0)?.runs().orEmpty().ifBlank { row.optJSONObject("title")?.runs().orEmpty() },
            artist = artist,
            album = row.albumName() ?: column(2)?.runs().orEmpty().takeUnless { it.matches(playCount) }.orEmpty(),
            ms = objects(row).map { duration(it.optString("text")) }.firstOrNull { it > 0 } ?: 0,
            art = art,
        )
    }.distinctBy { it.id }.take(limit).toList()
}

internal fun parsePrimaryArtist(query: String, data: JSONObject): YoutubeArtistResult? {
    val cleanQuery = query.trim().lowercase()
    if (cleanQuery.isBlank()) return null
    val candidates = mutableListOf<YoutubeArtistResult>()

    for (node in objects(data)) {
        val card = node.optJSONObject("musicCardShelfRenderer")
        if (card != null) {
            val navBrowse = card.optJSONObject("title")
                ?.optJSONArray("runs")?.optJSONObject(0)
                ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
            val browseId = navBrowse?.optString("browseId").orEmpty()
            val pageType = navBrowse?.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType").orEmpty()
            val name = card.optJSONObject("title")?.runs().orEmpty().trim()
            val subtitle = card.optJSONObject("subtitle")?.runs().orEmpty().trim()
            if (browseId.startsWith("UC") && name.isNotBlank() &&
                (pageType.contains("ARTIST", ignoreCase = true) || subtitle.contains("Artist", ignoreCase = true))
            ) {
                val art = objects(card).map { it.optString("url") }.lastOrNull { it.startsWith("https://") }.orEmpty()
                candidates += YoutubeArtistResult(
                    browseId = browseId,
                    name = name,
                    subtitle = subtitle.ifBlank { "Artist" },
                    avatarUrl = upgradeYouTubeArtworkUrl(art),
                )
            }
        }
        val row = node.optJSONObject("musicResponsiveListItemRenderer") ?: continue
        val navBrowse = row.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
            ?: continue
        val browseId = navBrowse.optString("browseId").orEmpty()
        val pageType = navBrowse.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType").orEmpty()
        if (!browseId.startsWith("UC") && !pageType.contains("ARTIST", ignoreCase = true)) continue
        val name = row.optJSONArray("flexColumns")?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.runs().orEmpty().trim()
        val sub = row.optJSONArray("flexColumns")?.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.runs().orEmpty().trim()
        if (name.isBlank()) continue
        val art = objects(row).map { it.optString("url") }.lastOrNull { it.startsWith("https://") }.orEmpty()
        candidates += YoutubeArtistResult(
            browseId = browseId,
            name = name,
            subtitle = sub.ifBlank { "Artist" },
            avatarUrl = upgradeYouTubeArtworkUrl(art),
        )
    }

    if (candidates.isEmpty()) return null
    val ranked = candidates.distinctBy { it.browseId }.sortedByDescending { artist ->
        val norm = artist.name.trim().lowercase()
        when {
            norm == cleanQuery -> 100
            norm.startsWith(cleanQuery) -> 80
            norm.contains(cleanQuery) -> 60
            cleanQuery.contains(norm) && norm.length >= 3 -> 45
            else -> 10
        }
    }
    val top = ranked.firstOrNull() ?: return null
    val topNorm = top.name.trim().lowercase()
    return if (
        topNorm == cleanQuery ||
        topNorm.startsWith(cleanQuery) ||
        topNorm.contains(cleanQuery) ||
        (cleanQuery.contains(topNorm) && topNorm.length >= 3)
    ) {
        top
    } else {
        null
    }
}

internal fun searchCatalogueRanked(
    query: String,
    session: InnerTubeSession? = null,
    failures: MatchFailures? = null,
    open: StreamConnection = ::connect,
): YoutubeSearchResult {
    val attempts = failures ?: MatchFailures()
    val clean = query.trim()
    if (clean.isBlank()) {
        val home = request("browse", JSONObject().put("browseId", "FEmusic_home"), session, open)
        return YoutubeSearchResult(tracks = parseTrackNodes(home).filter(DiscoveryFilter::visible))
    }

    fun attemptUnfiltered(): YoutubeSearchResult {
        val data = request(
            endpoint = "search",
            args = JSONObject().put("query", clean),
            session = session,
            open = open,
        )
        return YoutubeSearchResult(
            primaryArtist = parsePrimaryArtist(clean, data),
            tracks = parseTrackNodes(data),
        )
    }

    var result = runCatching { attemptUnfiltered() }.onFailure(attempts::record).getOrElse { YoutubeSearchResult() }
    if (result.tracks.isEmpty()) {
        // Cold-launch retry: fall back to songs-filtered search once (and unauthenticated if needed)
        val filtered = runCatching {
            val data = request(
                endpoint = "search",
                args = JSONObject().put("query", clean).put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
                session = session,
                open = open,
            )
            parseTrackNodes(data)
        }.onFailure(attempts::record).getOrDefault(emptyList())
        if (filtered.isNotEmpty()) {
            result = result.copy(tracks = filtered)
        } else if (session != null) {
            val anonTracks = runCatching {
                val data = request(
                    endpoint = "search",
                    args = JSONObject().put("query", clean),
                    session = null,
                    open = open,
                )
                YoutubeSearchResult(
                    primaryArtist = parsePrimaryArtist(clean, data),
                    tracks = parseTrackNodes(data),
                )
            }.onFailure(attempts::record).getOrNull()
            if (anonTracks != null && (anonTracks.tracks.isNotEmpty() || anonTracks.primaryArtist != null)) {
                result = anonTracks
            }
        }
    }

    // Final fallback: search broader YouTube Music / video uploads without music-only params
    if (result.tracks.isEmpty()) {
        val ytVideos = runCatching {
            val data = request("search", JSONObject().put("query", clean), open = open)
            parseTrackNodes(data, limit = 8)
        }.onFailure(attempts::record).getOrDefault(emptyList())
        if (ytVideos.isNotEmpty()) {
            result = result.copy(tracks = ytVideos)
        }
    }
    return result.copy(tracks = result.tracks.filter(DiscoveryFilter::visible))
}

internal fun catalogue(query: String, session: InnerTubeSession? = null): List<LibraryTrack> =
    searchCatalogueRanked(query, session).tracks

internal fun likedMusic(session: InnerTubeSession, open: StreamConnection = ::connect): List<LibraryTrack> {
    val data = request("browse", JSONObject().put("browseId", "FEmusic_liked_videos"), session, open)
    return parseTrackNodes(data)
}

internal fun fetchYouTubeHomeShelves(
    session: InnerTubeSession? = null,
    continuation: String? = null,
): YouTubeHomeBrowseResult {
    val args = if (!continuation.isNullOrBlank()) {
        JSONObject().put("continuation", continuation)
    } else {
        JSONObject().put("browseId", "FEmusic_home")
    }
    val data = request("browse", args, session)
    val pages = mutableListOf<HomeRecommendationPage>()
    objects(data).forEachIndexed { idx, node ->
        val shelf = node.optJSONObject("musicCarouselShelfRenderer")
            ?: node.optJSONObject("musicShelfRenderer")
            ?: return@forEachIndexed
        val headerTitle = shelf.optJSONObject("header")
            ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
            ?.optJSONObject("title")
            ?.runs()
            ?.takeIf { it.isNotBlank() }
            ?: shelf.optJSONObject("title")?.runs()?.takeIf { it.isNotBlank() }
            ?: "YouTube Mix"
        val tracks = parseTrackNodes(shelf).filter(DiscoveryFilter::visible)
        if (tracks.isNotEmpty()) {
            val cover = tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
            val isRecap = headerTitle.contains("recap", ignoreCase = true) ||
                headerTitle.contains("rewind", ignoreCase = true)
            pages += HomeRecommendationPage(
                id = "yt_shelf_${headerTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_$idx",
                title = headerTitle,
                sourceTag = if (isRecap) "YouTube Rewind" else "YouTube Music",
                tracks = tracks,
                coverUrl = cover,
                isYouTubeRewind = isRecap,
            )
        }
    }
    val nextToken = objects(data)
        .mapNotNull { it.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { c -> c.isNotBlank() } }
        .firstOrNull()
    return YouTubeHomeBrowseResult(
        pages = pages.distinctBy { it.id },
        nextContinuation = nextToken,
    )
}

internal fun fetchYouTubeRewind(session: InnerTubeSession? = null): HomeRecommendationPage? {
    if (session == null || !session.hasValidAuth) return null
    return try {
        val data = request("browse", JSONObject().put("browseId", "FEmusic_listening_overview"), session)
        val tracks = parseTrackNodes(data)
        if (tracks.isNotEmpty()) {
            HomeRecommendationPage(
                id = "yt_rewind",
                title = "Your Recap",
                sourceTag = "YouTube Rewind",
                tracks = tracks,
                coverUrl = tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty(),
                isYouTubeRewind = true,
            )
        } else {
            fetchYouTubeHomeShelves(session = session).pages.firstOrNull { it.isYouTubeRewind }
        }
    } catch (e: Exception) {
        e.throwIfCancelledOrRefused()
        runCatching {
            fetchYouTubeHomeShelves(session = session).pages.firstOrNull { it.isYouTubeRewind }
        }.onFailure { it.throwIfCancelledOrRefused() }.getOrNull()
    }
}

internal fun fetchAccountProfile(session: InnerTubeSession): InnerTubeAccountProfile {
    val menuJson = request("account/account_menu", JSONObject(), session)
    return InnerTubeCookieParser.extractAccountProfile(menuJson)
}

data class Stream(
    val url: String, val codec: LocalCodec, val kbps: Int, val rate: Int,
    val itag: Int = 0, val length: Long = 0,
) {
    override fun toString() = "Stream(codec=$codec, kbps=$kbps, rate=$rate)"
}

// Round up for selection so a stream just above a whole-kbps limit cannot slip under it.
private fun cappedKbps(bps: Int) = ((bps.coerceAtLeast(0) + 999L) / 1000L).toInt()

internal object InnerTubeMedia {
    private val CLIENTS = listOf("ANDROID_MUSIC", "IOS_MUSIC", "WEB_REMIX")
    private const val GUEST_MS = 6 * 60 * 60 * 1000L

    /** YouTube's ID for an anonymous visitor. Kept in memory only and never tied to an account. */
    private class Guest(val id: String, val at: Long)
    @Volatile private var guest: Guest? = null

    private fun guestId(open: StreamConnection): String {
        val now = System.currentTimeMillis()
        guest?.takeIf { now - it.at in 0 until GUEST_MS }?.let { return it.id }
        val id = uniffi.dazzit_core.rustYtParseVisitor(post(uniffi.dazzit_core.rustYtBuildVisitorRequest(), open))
            ?: throw IOException("YouTube gave no guest ID")
        guest = Guest(id, now)
        return id
    }

    /** The next request asks for a new guest ID. */
    fun forgetGuest() { guest = null }

    /** The player answer for a guest. One refused as a robot is asked again with a new guest ID. */
    fun guestAnswer(id: String, open: StreamConnection, retry: Boolean = true): String {
        val spec = { uniffi.dazzit_core.rustYtBuildPlayerRequest(id, "VISIONOS", guestId(open)) }
        val raw = post(spec(), open)
        if (!retry || playerPlayabilityError(providerResponse(raw), false)?.message?.endsWith("Not a bot") != true) return raw
        guest = null
        return post(spec(), open)
    }

    private fun postRustSpec(id: String, client: String, open: StreamConnection): String =
        post(uniffi.dazzit_core.rustYtBuildPlayerRequest(id, client, null), open)

    private fun post(request: String, open: StreamConnection): String {
        val spec = JSONObject(request)
        val url = spec.getString("url")
        val body = spec.getString("body_json")
        val c = open(url)
        try {
            c.requestMethod = "POST"
            val headers = spec.optJSONArray("headers")
            if (headers != null) {
                for (i in 0 until headers.length()) {
                    val pair = headers.optJSONArray(i) ?: continue
                    if (pair.length() >= 2) {
                        c.setRequestProperty(pair.getString(0), pair.getString(1))
                    }
                }
            }
            c.doOutput = true
            (open as? StreamAttempt)?.checkCurrent()
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            // This resolver sends no saved session; refusals are guest refusals.
            if (code.isYouTubeDenial()) throw YouTubeAccessDenied(code, usedSavedSession = false)
            if (code >= 400) throw IOException("InnerTube player HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Not synchronized: a slow picture must never hold up the sound. */
    suspend fun pictureUrl(
        id: String,
        awaitProbe: suspend () -> Boolean,
        post: (String, String) -> String = { video, _ -> guestAnswer(video, ::connect) },
    ): String? {
        for (client in listOf("VISIONOS")) {
            if (!awaitProbe()) return null
            val raw = try {
                post(id, client)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.isTerminalProviderRefusal()) return null
                null
            } ?: continue
            val response = try { JSONObject(raw) } catch (_: org.json.JSONException) { continue }
            if (playerPlayabilityError(response, false) != null) return null
            val adaptive = response.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: continue
            val byItag = mutableMapOf<Int, String>()
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val u = f.optString("url")
                if (u.startsWith("https://")) {
                    byItag[f.optInt("itag")] = u
                }
            }
            val found = listOf(135, 134, 133).firstNotNullOfOrNull { byItag[it] }
            if (found != null) return found
        }
        return null
    }

    fun formats(
        id: String, preferOpus: Boolean, open: StreamConnection = ::connect,
        direct: Boolean = false, maxKbps: Int = 0,
    ): List<Stream> {
        var lastErr: Exception? = null
        for (client in if (direct) listOf("VISIONOS") else CLIENTS) {
            try {
                val raw = if (direct) guestAnswer(id, open) else postRustSpec(id, client, open)
                // A playability refusal is terminal across clients; this
                // resolver sends no saved session, so it is a guest refusal.
                playerPlayabilityError(providerResponse(raw), false)?.let { throw it }
                val parsed = providerResponse(uniffi.dazzit_core.rustYtParsePlayerStreams(raw, preferOpus, maxKbps.toUInt() * 1000u))
                val arr = parsed.optJSONArray("streams") ?: continue
                val out = mutableListOf<Stream>()
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    if (!s.optBoolean("is_audio_only", false)) continue
                    val codec = when {
                        s.optBoolean("is_opus", false) -> LocalCodec.OPUS
                        s.optBoolean("is_aac", false) -> LocalCodec.AAC
                        else -> continue
                    }
                    val u = s.optString("url")
                    if (u.isBlank()) continue
                    val rate = s.optInt("sample_rate_hz", if (codec == LocalCodec.OPUS) 48000 else 44100)
                    out += Stream(
                        url = u,
                        itag = s.optInt("itag"),
                        length = s.optLong("content_length"),
                        codec = codec,
                        kbps = cappedKbps(s.optInt("bitrate_bps")),
                        rate = rate.takeIf { it > 0 } ?: if (codec == LocalCodec.OPUS) 48000 else 44100,
                    )
                }
                if (out.isNotEmpty()) return out
            } catch (e: CancellationException) {
                throw e
            } catch (e: LinkageError) {
                throw IOException("Rust InnerTube resolver unavailable", e)
            } catch (e: Exception) {
                // Explicit refusals (typed, or a sign-in/age refusal the Rust
                // parser reports) stop here; no other client is tried.
                if (e.isTerminalProviderRefusal()) throw e
                if (streamFailureAction(e) == StreamFailureAction.SIGN_IN_REQUIRED)
                    throw PlayerRefusal("YouTube player: LOGIN_REQUIRED", usedSavedSession = false)
                lastErr = e
            }
        }
        throw lastErr ?: IOException("No direct audio streams returned by InnerTube")
    }
}

/** A small, silent picture stream of the artist's own upload, or null. */
internal suspend fun youtubeMusicVideoUrl(
    title: String, artist: String, awaitProbe: suspend () -> Boolean,
): String? {
    if (title.isBlank() || artist.isBlank()) return null
    val found = request(
        endpoint = "search",
        args = JSONObject().put("query", "$artist $title").put("params", "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"),
    )
    val id = parseTrackNodes(found, limit = 12).firstOrNull { video ->
        app.dazzit.player.hardware.sameVersion(title, video.title) &&
            app.dazzit.player.hardware.LyricsResolver.evaluateMetadataMatch(
                expectedTitle = app.dazzit.player.hardware.plainVideoTitle(title),
                expectedArtist = artist,
                expectedDurationSec = null,
                candidateTitle = app.dazzit.player.hardware.plainVideoTitle(video.title),
                candidateArtist = video.artist,
                candidateDurationSec = null,
            ).matched
    }?.videoId ?: return null
    return InnerTubeMedia.pictureUrl(id, awaitProbe)?.takeIf { url ->
        url.startsWith("https://") && URL(url).host.endsWith(".googlevideo.com")
    }
}

internal fun Int.isYouTubeDenial() = this == 401 || this == 403 || this == 429

internal class YouTubeAccessDenied(
    val statusCode: Int = 403,
    /** True when the failing request sent a saved session, false for guest, null when unknown. */
    val usedSavedSession: Boolean? = null,
) : IOException("YouTube access denied (HTTP $statusCode)")

internal class PlayerRefusal(
    message: String,
    val usedSavedSession: Boolean? = null,
) : IOException(message)

private class CachedResolvedStream(
    val scope: Any?,
    val stream: Stream,
    val expiresAtMs: Long,
)

private const val STREAM_URL_CACHE_TTL_MS = 12 * 60 * 1000L
@Volatile private var resolvedStreamCache = ConcurrentHashMap<String, CachedResolvedStream>()

internal fun resetResolvedStreams() {
    // A request that finishes after sign-out can only publish into its old map.
    resolvedStreamCache = ConcurrentHashMap()
}

private val deviceSupportsOpus: Boolean by lazy {
    runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS)
            .findDecoderForFormat(MediaFormat.createAudioFormat("audio/opus", 48000, 2)) != null
    }.getOrDefault(true)
}

internal fun invalidateResolvedStreamCache(id: String, stream: Stream? = null) {
    val cache = resolvedStreamCache
    for ((key, value) in cache) {
        if (key.startsWith("$id:") && (stream == null || value.stream === stream)) cache.remove(key, value)
    }
}

/** Map untrusted provider text to fixed labels. Never include the raw response in an exception. */
internal fun playerPlayabilityError(response: JSONObject, usedSavedSession: Boolean? = null): PlayerRefusal? {
    val playability = response.optJSONObject("playabilityStatus") ?: return null
    val status = playability.optString("status").trim().uppercase()
    if (status.isEmpty() || status == "OK") return null
    val label = when (status) {
        "LOGIN_REQUIRED", "UNPLAYABLE", "AGE_RESTRICTED", "ERROR", "CONTENT_CHECK_REQUIRED" -> status
        else -> "UNPLAYABLE"
    }
    val reason = playability.optString("reason").lowercase()
    val detail = when {
        "confirm your age" in reason || "age verification" in reason || "age-restricted" in reason -> "Age verification"
        "not a bot" in reason || "automated" in reason && "traffic" in reason -> "Not a bot"
        "video is private" in reason -> "Video is private"
        "sign in" in reason || "sign-in required" in reason -> "Please sign in"
        "video unavailable" in reason -> "Video unavailable"
        else -> ""
    }
    return PlayerRefusal("YouTube player: $label $detail".trimEnd(), usedSavedSession)
}

internal fun Stream.expired(nowMs: Long): Boolean =
    (url.toHttpUrlOrNull()?.linkExpiryMs() ?: 0L) <= nowMs

private fun okhttp3.HttpUrl.linkExpiryMs(): Long {
    return queryParameterValues("expire").mapNotNull { it?.toLongOrNull() }
        .minOrNull()?.coerceIn(0L, Long.MAX_VALUE / 1000L)?.times(1000L) ?: Long.MAX_VALUE
}

internal fun resolveStream(
    id: String,
    resolver: Resolver,
    session: InnerTubeSession? = null,
    open: StreamConnection = ::connect,
    maxKbps: Int = 0,
    nowMs: () -> Long = System::currentTimeMillis,
): Stream {
    require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
    // The add-on keeps its own songs, and its addresses end with its process. Nothing to cache here.
    if (resolver == Resolver.AddOn) return YoutubeAddOn.open(id)
    val cache = resolvedStreamCache
    (open as? StreamAttempt)?.checkCache()
    val cacheKey = "$id:${resolver.name}:$maxKbps"
    val scope = session?.playbackScope
    val now = nowMs()
    cache[cacheKey]?.let { cached ->
        if (cached.scope === scope && cached.expiresAtMs > now) return cached.stream
        cache.remove(cacheKey, cached)
    }
    var sawCipherOnly = false
    val formats = if (resolver == Resolver.InnerTubeAlt || resolver == Resolver.Direct) {
        InnerTubeMedia.formats(id, deviceSupportsOpus, open, direct = resolver == Resolver.Direct, maxKbps = maxKbps)
    } else {
        val response = request("player", JSONObject().put("videoId", id), session, open)
        val streamingData = response.optJSONObject("streamingData")
            ?: throw IOException("No playable stream (no streamingData)")
        val list = streamingData.optJSONArray("adaptiveFormats") ?: throw IOException("No playable stream")
        (0 until list.length()).mapNotNull {
            val f = list.optJSONObject(it) ?: return@mapNotNull null
            val mime = f.optString("mimeType")
            if (f.optString("url").isBlank() &&
                (f.optString("signatureCipher").isNotBlank() || f.optString("cipher").isNotBlank()) &&
                mime.startsWith("audio/")
            ) {
                // Remembered for the error below; captured var, single-threaded map.
                sawCipherOnly = true
            }
            val codec = when {
                mime.startsWith("audio/webm") && mime.contains("opus") -> LocalCodec.OPUS
                mime.startsWith("audio/mp4") -> LocalCodec.AAC
                else -> return@mapNotNull null
            }
            Stream(
                url = f.optString("url"),
                itag = f.optInt("itag"),
                length = f.optLong("contentLength"),
                codec = codec,
                kbps = cappedKbps(f.optInt("bitrate")),
                rate = f.optInt("audioSampleRate", if (codec == LocalCodec.OPUS) 48000 else 44100),
            )
        }
    }
    val opus = deviceSupportsOpus
    val resolvedAt = nowMs()
    val eligible = formats.mapNotNull { stream ->
        if (!opus && stream.codec == LocalCodec.OPUS) return@mapNotNull null
        val link = stream.url.toHttpUrlOrNull() ?: return@mapNotNull null
        if (!link.isHttps || !link.host.endsWith(".googlevideo.com")) return@mapNotNull null
        val expires = minOf(link.linkExpiryMs(), resolvedAt + STREAM_URL_CACHE_TTL_MS)
        if (expires <= resolvedAt) return@mapNotNull null
        CachedResolvedStream(scope, stream, expires)
    }
    // As in Rust, use the lowest available bitrate when none fits the requested limit.
    val selected = eligible.filter { maxKbps <= 0 || it.stream.kbps in 1..maxKbps }
        .maxByOrNull { it.stream.kbps }
        ?: eligible.minByOrNull { it.stream.kbps.takeIf { rate -> rate > 0 } ?: Int.MAX_VALUE }
        ?: throw IOException(
            if (sawCipherOnly) "No playable stream (cipher-protected formats only)" else "No playable stream",
        )
    if (cache.size > 48) {
        cache.entries.removeIf { it.value.expiresAtMs <= now }
    }
    (open as? StreamAttempt)?.checkCache()
    cache[cacheKey] = selected
    return selected.stream
}
