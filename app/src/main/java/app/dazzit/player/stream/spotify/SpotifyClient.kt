package app.dazzit.player.stream.spotify

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.Locale
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Serializable
data class SpotifyTrackItem(
    val spotifyId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val coverUrl: String = "",
    val previewUrl: String? = null,
) {
    fun toLibraryTrack(): LibraryTrack = LibraryTrack(
        id = "spotify:$spotifyId",
        title = title.ifBlank { "Untitled Track" },
        artist = artist.ifBlank { "Unknown Artist" },
        album = album.ifBlank { "Spotify" },
        codec = LocalCodec.OGG,
        format = AudioFormat(sampleRate = 44_100, bitDepth = 16, channels = 2),
        durationMs = durationMs.coerceAtLeast(0L),
        bitrateKbps = 160,
        uri = null,
        videoId = null,
        coverUrl = coverUrl,
    )
}

@Serializable
data class SpotifySyncedPlaylist(
    val id: String,
    val name: String,
    val ownerName: String = "",
    val coverUrl: String = "",
    val totalTracks: Int = 0,
    val isLikedSongs: Boolean = false,
    val tracks: List<SpotifyTrackItem> = emptyList(),
)

internal data class SpotifyImportedPlaylist(
    val name: String,
    val tracks: List<SpotifyTrackItem>,
    val truncated: Boolean,
)

internal data class SpotifyProfile(
    val userId: String? = null,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val product: String? = null,
)

internal data class SpotifyAccessTokenResult(
    val accessToken: String,
    val clientId: String,
    val expiresAtMs: Long,
    val isAnonymous: Boolean,
) {
    override fun toString(): String =
        "SpotifyAccessTokenResult(accessToken=[REDACTED], expiresAtMs=$expiresAtMs, isAnonymous=$isAnonymous)"
}

internal data class SpotifyClientTokenResult(
    val clientToken: String,
    val expiresAtMs: Long,
) {
    override fun toString(): String =
        "SpotifyClientTokenResult(clientToken=[REDACTED], expiresAtMs=$expiresAtMs)"
}

internal data class SpotifyCanvasResult(
    val entityUri: String,
    val canvasUrl: String,
    val canvasId: String = "",
)

internal class SpotifySessionExpiredException(
    val statusCode: Int,
    message: String = "Spotify session expired (HTTP $statusCode)",
) : IOException(message)

/**
 * Clean-room Spotify Web Player client isolated inside `app.dazzit.player.stream.spotify`.
 *
 * Security notes:
 * - Gated by Settings toggle (`spotifyUnofficialEnabled`, default OFF, "Unofficial, may break").
 * - All outbound requests enforce HTTPS and a strict Spotify domain allowlist.
 * - Tokens and `sp_dc` cookies are NEVER written to logs or exposed in `toString()`.
 */
internal object SpotifyClient {

    private const val WEB_PLAYER_ORIGIN = "https://open.spotify.com"
    private const val WEB_PLAYER_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val WEB_PLAYER_VERSION = "1.2.52.442.g01583f3a"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    private const val PATHFINDER_ENDPOINT = "https://api-partner.spotify.com/pathfinder/v1/query"
    private const val CLIENT_TOKEN_ENDPOINT = "https://clienttoken.spotify.com/v1/clienttoken"
    private const val CANVAZ_CACHE_ENDPOINT = "https://spclient.wg.spotify.com/canvaz-cache/v0/canvases"

    private const val HASH_LIBRARY_V3 = "17d801ba80f3a3d7405966641818c334fe36158f979325d5f64352329590927c"
    private const val HASH_FETCH_PLAYLIST = "bb67e0af06e8d6f52b531f97468ee4acd44cd0f82b988e15c2ea47b1148efc77"
    private const val HASH_GET_CANVAS = "575138ab27cd5c1b3e54da54d0a7cc8d85485402de26340c2145f0f6bb5e7a9f"

    private val ALLOWED_API_HOSTS = setOf(
        "open.spotify.com",
        "clienttoken.spotify.com",
        "api-partner.spotify.com",
        "api.spotify.com",
        "spclient.wg.spotify.com",
    )

    private val ALLOWED_LOGIN_HOSTS = setOf(
        "accounts.spotify.com",
        "open.spotify.com",
        "www.spotify.com",
        "spotify.com",
        "challenge.spotify.com",
        "login5.spotify.com",
        "accounts.google.com",
        "appleid.apple.com",
        "www.facebook.com",
        "m.facebook.com",
        "www.google.com",
        "recaptcha.net",
        "www.recaptcha.net",
        "hcaptcha.com",
        "newassets.hcaptcha.com",
    )

    private val TOTP_CIPHER_V5 = intArrayOf(
        12, 56, 76, 33, 88, 44, 88, 33, 78, 78, 11, 66, 22, 22, 55, 69, 54,
    )

    fun isAllowedSpotifyApiUrl(rawUrl: String?): Boolean {
        val uri = runCatching { URI(rawUrl ?: return false) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return host in ALLOWED_API_HOSTS
    }

    fun isAllowedSpotifyLoginUrl(rawUrl: String?): Boolean {
        val uri = runCatching { URI(rawUrl ?: return false) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return host in ALLOWED_LOGIN_HOSTS ||
            host.endsWith(".spotify.com") ||
            host.endsWith(".scdn.co") ||
            host.endsWith(".spotifycdn.com") ||
            host.endsWith(".google.com") ||
            host.endsWith(".googleusercontent.com") ||
            host.endsWith(".gstatic.com") ||
            host.endsWith(".hcaptcha.com") ||
            host.endsWith(".recaptcha.net")
    }

    /**
     * Keeps Spotify login strictly inside the embedded WebView by intercepting external-app
     * schemes (`intent://`, `spotify://`, `spotify:`) and extracting their HTTPS fallback URL
     * (defaulting to `https://open.spotify.com/`). Returns null if the URL must be blocked.
     */
    fun resolveInWebViewLoginUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("spotify://") || lower.startsWith("spotify:")) {
            return "https://open.spotify.com/"
        }
        if (lower.startsWith("intent://")) {
            val fallbackMatch = Regex("S\\.browser_fallback_url=([^;#]+)").find(trimmed)
            val decoded = fallbackMatch?.groupValues?.getOrNull(1)?.let { enc ->
                runCatching { java.net.URLDecoder.decode(enc, "UTF-8") }.getOrNull()
            }
            if (decoded != null && isAllowedSpotifyLoginUrl(decoded)) return decoded
            return "https://open.spotify.com/"
        }
        if (isAllowedSpotifyLoginUrl(trimmed)) return trimmed
        return null
    }

    fun isAllowedSpotifyCanvasUrl(rawUrl: String?): Boolean {
        val uri = runCatching { URI(rawUrl ?: return false) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return host == "canvaz.scdn.co" ||
            host == "canvaz.spotifycdn.com" ||
            host.endsWith(".scdn.co") ||
            host.endsWith(".spotifycdn.com")
    }

    internal fun generateTotp(
        secretBytes: ByteArray,
        timestampSeconds: Long,
        periodSeconds: Long = 30L,
        digits: Int = 6,
    ): String {
        val counter = timestampSeconds / periodSeconds
        val msg = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secretBytes, "HmacSHA1"))
        val hash = mac.doFinal(msg)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        var mod = 1
        repeat(digits) { mod *= 10 }
        val otp = binary % mod
        return otp.toString().padStart(digits, '0')
    }

    private fun deriveTotpSecretBytes(): ByteArray {
        val transformed = TOTP_CIPHER_V5.mapIndexed { idx, v -> v xor ((idx % 33) + 9) }
        val joined = transformed.joinToString("")
        return joined.toByteArray(Charsets.UTF_8)
    }

    private fun fetchServerTimeSeconds(): Long {
        val url = "https://open.spotify.com/api/server-time"
        val response = runCatching {
            openJsonGet(url, headers = mapOf("Origin" to WEB_PLAYER_ORIGIN))
        }.getOrNull()
        val serverTime = response?.optLong("serverTime", 0L) ?: 0L
        return if (serverTime > 1_600_000_000L) serverTime else System.currentTimeMillis() / 1000L
    }

    fun exchangeSpDcForAccessToken(spDc: String): SpotifyAccessTokenResult {
        val nowSec = fetchServerTimeSeconds()
        val totpCode = generateTotp(deriveTotpSecretBytes(), nowSec)
        val candidateUrls = listOf(
            "https://open.spotify.com/get_access_token?reason=transport&productType=web_player&totp=$totpCode&totpServer=$totpCode&totpVer=5&ts=${nowSec * 1000L}",
            "https://open.spotify.com/get_access_token?reason=transport&productType=web_player",
        )
        var lastError: Exception? = null
        for (url in candidateUrls) {
            try {
                val json = openJsonGet(
                    rawUrl = url,
                    headers = mapOf(
                        "Cookie" to "sp_dc=$spDc",
                        "Origin" to WEB_PLAYER_ORIGIN,
                        "Referer" to "$WEB_PLAYER_ORIGIN/",
                        "app-platform" to "WebPlayer",
                        "spotify-app-version" to WEB_PLAYER_VERSION,
                    ),
                )
                val parsed = parseAccessTokenJson(json)
                if (parsed != null && !parsed.isAnonymous) {
                    return parsed
                }
            } catch (e: SpotifySessionExpiredException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Could not obtain Spotify access token from session")
    }

    internal fun parseAccessTokenJson(json: JSONObject): SpotifyAccessTokenResult? {
        val token = json.optString("accessToken").trim()
        if (token.isEmpty()) return null
        val clientId = json.optString("clientId").trim()
        val expiresAt = json.optLong("accessTokenExpirationTimestampMs", System.currentTimeMillis() + 3_300_000L)
        val isAnon = json.optBoolean("isAnonymous", false)
        return SpotifyAccessTokenResult(
            accessToken = token,
            clientId = clientId,
            expiresAtMs = expiresAt,
            isAnonymous = isAnon,
        )
    }

    fun fetchClientToken(
        clientId: String,
        deviceId: String = UUID.randomUUID().toString().replace("-", ""),
    ): SpotifyClientTokenResult {
        val payload = JSONObject().put(
            "client_data",
            JSONObject()
                .put("client_version", WEB_PLAYER_VERSION)
                .put("client_id", clientId.ifBlank { "d8a5ed958d274c2e8ee717e6a4b0971d" })
                .put(
                    "js_sdk_data",
                    JSONObject()
                        .put("device_brand", "unknown")
                        .put("device_id", deviceId)
                        .put("device_model", "unknown")
                        .put("device_type", "computer")
                        .put("os", "android")
                        .put("os_version", "14"),
                ),
        )
        val json = openJsonWrite(
            rawUrl = CLIENT_TOKEN_ENDPOINT,
            body = payload.toString(),
            headers = mapOf(
                "Accept" to "application/json",
                "Origin" to WEB_PLAYER_ORIGIN,
            ),
        )
        return parseClientTokenJson(json)
            ?: throw IOException("Spotify client-token response missing granted_token")
    }

    internal fun parseClientTokenJson(
        json: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
    ): SpotifyClientTokenResult? {
        val granted = json.optJSONObject("granted_token") ?: return null
        val token = granted.optString("token").trim()
        if (token.isEmpty()) return null
        val expiresAfterSec = granted.optLong("expires_after_seconds", 3600L).coerceAtLeast(300L)
        return SpotifyClientTokenResult(
            clientToken = token,
            expiresAtMs = nowMs + expiresAfterSec * 1000L,
        )
    }

    fun executePathfinderQuery(
        accessToken: String,
        clientToken: String?,
        operationName: String,
        sha256Hash: String,
        variables: JSONObject,
    ): JSONObject {
        val body = JSONObject()
            .put("operationName", operationName)
            .put("variables", variables)
            .put(
                "extensions",
                JSONObject().put(
                    "persistedQuery",
                    JSONObject()
                        .put("version", 1)
                        .put("sha256Hash", sha256Hash),
                ),
            )
        return openJsonWrite(
            rawUrl = PATHFINDER_ENDPOINT,
            body = body.toString(),
            headers = buildSpotifyAuthHeaders(accessToken, clientToken),
        )
    }

    fun fetchUserProfile(accessToken: String, clientToken: String?): SpotifyProfile {
        val json = openJsonGet(
            rawUrl = "https://api.spotify.com/v1/me",
            headers = buildSpotifyAuthHeaders(accessToken, clientToken),
        )
        return parseUserProfileJson(json)
    }

    internal fun parseUserProfileJson(json: JSONObject): SpotifyProfile {
        val images = json.optJSONArray("images")
        val avatar = (0 until (images?.length() ?: 0))
            .mapNotNull { images?.optJSONObject(it)?.optString("url")?.takeIf { u -> u.startsWith("https://") } }
            .firstOrNull()
        return SpotifyProfile(
            userId = json.optString("id").takeIf { it.isNotBlank() },
            displayName = json.optString("display_name").takeIf { it.isNotBlank() }
                ?: json.optString("id").takeIf { it.isNotBlank() },
            avatarUrl = avatar,
            product = json.optString("product").takeIf { it.isNotBlank() },
        )
    }

    fun fetchUserPlaylistsAndTracks(
        accessToken: String,
        clientToken: String?,
        maxPlaylists: Int = 25,
        maxTracksPerPlaylist: Int = 100,
    ): List<SpotifySyncedPlaylist> {
        val results = mutableListOf<SpotifySyncedPlaylist>()

        runCatching {
            val likedJson = openJsonGet(
                rawUrl = "https://api.spotify.com/v1/me/tracks?limit=${maxTracksPerPlaylist.coerceAtMost(50)}",
                headers = buildSpotifyAuthHeaders(accessToken, clientToken),
            )
            val likedTracks = parseWebApiPlaylistTracksJson(likedJson)
            if (likedTracks.isNotEmpty()) {
                results += SpotifySyncedPlaylist(
                    id = "liked_songs",
                    name = "Spotify Liked Songs",
                    ownerName = "Spotify",
                    coverUrl = likedTracks.firstOrNull()?.coverUrl.orEmpty(),
                    totalTracks = likedJson.optInt("total", likedTracks.size),
                    isLikedSongs = true,
                    tracks = likedTracks,
                )
            }
        }

        val rawHeaders = runCatching {
            val pfJson = executePathfinderQuery(
                accessToken = accessToken,
                clientToken = clientToken,
                operationName = "libraryV3",
                sha256Hash = HASH_LIBRARY_V3,
                variables = JSONObject()
                    .put("filters", JSONArray().put("Playlists"))
                    .put("order", JSONObject.NULL)
                    .put("textFilter", "")
                    .put("features", JSONArray().put("LIKED_SONGS").put("YOUR_EPISODES"))
                    .put("limit", maxPlaylists)
                    .put("offset", 0)
                    .put("flatten", false)
                    .put("expandedFolders", JSONArray())
                    .put("folderUri", JSONObject.NULL)
                    .put("includeFoldersWhenFlattening", true),
            )
            parsePathfinderLibraryPlaylistsJson(pfJson)
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: run {
            val webJson = openJsonGet(
                rawUrl = "https://api.spotify.com/v1/me/playlists?limit=${maxPlaylists.coerceAtMost(50)}",
                headers = buildSpotifyAuthHeaders(accessToken, clientToken),
            )
            parseWebApiPlaylistsJson(webJson)
        }

        val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
        try {
            val jobs = rawHeaders.distinctBy { it.id }.take(maxPlaylists).map { stub ->
                pool.submit<SpotifySyncedPlaylist> {
                    val tracks = fetchPlaylistTracks(accessToken, clientToken, stub.id, maxTracksPerPlaylist)
                    stub.copy(
                        tracks = tracks,
                        totalTracks = maxOf(stub.totalTracks, tracks.size),
                        coverUrl = stub.coverUrl.ifBlank { tracks.firstOrNull()?.coverUrl.orEmpty() },
                    )
                }
            }
            jobs.forEach { results += it.get() }
        } finally {
            pool.shutdownNow()
        }
        return results
    }

    private fun fetchPlaylistTracks(
        accessToken: String,
        clientToken: String?,
        playlistId: String,
        limit: Int,
    ): List<SpotifyTrackItem> {
        val safeId = playlistId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        if (safeId.isEmpty()) return emptyList()

        val pfTracks = runCatching {
            val pfJson = executePathfinderQuery(
                accessToken = accessToken,
                clientToken = clientToken,
                operationName = "fetchPlaylist",
                sha256Hash = HASH_FETCH_PLAYLIST,
                variables = JSONObject()
                    .put("uri", "spotify:playlist:$safeId")
                    .put("offset", 0)
                    .put("limit", limit.coerceIn(1, 100))
                    .put("enableWatchFeedEntrypoint", false),
            )
            parsePathfinderPlaylistTracksJson(pfJson)
        }.getOrNull().orEmpty()
        if (pfTracks.isNotEmpty()) return pfTracks

        return runCatching {
            val url = "https://api.spotify.com/v1/playlists/$safeId/items?limit=${limit.coerceIn(1, 100)}"
            val webJson = openJsonGet(url, headers = buildSpotifyAuthHeaders(accessToken, clientToken))
            parseWebApiPlaylistTracksJson(webJson)
        }.getOrDefault(emptyList())
    }

    /**
     * One playlist by id, all pages, for link import. Unlike account sync this reports failures
     * instead of returning an empty list.
     */
    fun fetchPlaylistForImport(
        accessToken: String,
        clientToken: String?,
        playlistId: String,
        maxTracks: Int,
        checkActive: () -> Unit,
    ): SpotifyImportedPlaylist {
        require(playlistId.matches(Regex("[A-Za-z0-9]{1,64}"))) { "Bad Spotify playlist id" }
        var name = ""
        var total = 0
        val tracks = mutableListOf<SpotifyTrackItem>()
        try {
            var offset = 0
            while (tracks.size < maxTracks) {
                checkActive()
                val playlist = executePathfinderQuery(
                    accessToken = accessToken,
                    clientToken = clientToken,
                    operationName = "fetchPlaylist",
                    sha256Hash = HASH_FETCH_PLAYLIST,
                    variables = JSONObject()
                        .put("uri", "spotify:playlist:$playlistId")
                        .put("offset", offset)
                        .put("limit", 100)
                        .put("enableWatchFeedEntrypoint", false),
                )
                val content = playlist.optJSONObject("data")?.optJSONObject("playlistV2")
                    ?.also { name = name.ifBlank { it.optString("name") } }
                    ?.optJSONObject("content") ?: break
                val rows = content.optJSONArray("items")?.length() ?: 0
                if (rows == 0) break
                total = content.optInt("totalCount", offset + rows)
                tracks += parsePathfinderPlaylistTracksJson(playlist)
                offset += rows
                if (offset >= total) break
            }
        } catch (e: SpotifySessionExpiredException) {
            throw e
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (_: Exception) {
            tracks.clear()
        }
        if (tracks.isEmpty()) {
            val base = "https://api.spotify.com/v1/playlists/$playlistId"
            val headers = buildSpotifyAuthHeaders(accessToken, clientToken)
            checkActive()
            name = name.ifBlank { openJsonGet("$base?fields=name", headers).optString("name") }
            var offset = 0
            while (tracks.size < maxTracks) {
                checkActive()
                val page = openJsonGet("$base/items?offset=$offset&limit=100", headers)
                val rows = page.optJSONArray("items")?.length() ?: 0
                if (rows == 0) break
                total = page.optInt("total", offset + rows)
                tracks += parseWebApiPlaylistTracksJson(page)
                offset += rows
                if (offset >= total) break
            }
        }
        return SpotifyImportedPlaylist(
            name = name,
            tracks = tracks.distinctBy { it.spotifyId }.take(maxTracks),
            truncated = total > maxTracks,
        )
    }

    internal fun parseWebApiPlaylistsJson(json: JSONObject): List<SpotifySyncedPlaylist> {
        val items = json.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<SpotifySyncedPlaylist>()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val name = obj.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val owner = obj.optJSONObject("owner")?.optString("display_name").orEmpty()
            val images = obj.optJSONArray("images")
            val cover = images?.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("https://") }.orEmpty()
            val total = (obj.optJSONObject("items") ?: obj.optJSONObject("tracks"))?.optInt("total", 0) ?: 0
            out += SpotifySyncedPlaylist(
                id = id,
                name = name,
                ownerName = owner,
                coverUrl = cover,
                totalTracks = total,
            )
        }
        return out
    }

    internal fun parsePathfinderLibraryPlaylistsJson(json: JSONObject): List<SpotifySyncedPlaylist> {
        val items = json.optJSONObject("data")
            ?.optJSONObject("me")
            ?.optJSONObject("libraryV3")
            ?.optJSONArray("items")
            ?: return emptyList()
        val out = mutableListOf<SpotifySyncedPlaylist>()
        for (i in 0 until items.length()) {
            val entry = items.optJSONObject(i)?.optJSONObject("item") ?: continue
            val uri = entry.optString("_uri").ifBlank { entry.optString("uri") }
            if (!uri.startsWith("spotify:playlist:")) continue
            val id = uri.substringAfter("spotify:playlist:").trim()
            val data = entry.optJSONObject("data") ?: continue
            val name = data.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val owner = data.optJSONObject("ownerV2")?.optJSONObject("data")?.optString("name").orEmpty()
            val cover = data.optJSONObject("images")
                ?.optJSONArray("items")?.optJSONObject(0)
                ?.optJSONArray("sources")?.optJSONObject(0)
                ?.optString("url")
                ?.takeIf { it.startsWith("https://") }
                .orEmpty()
            out += SpotifySyncedPlaylist(
                id = id,
                name = name,
                ownerName = owner,
                coverUrl = cover,
            )
        }
        return out
    }

    internal fun parseWebApiPlaylistTracksJson(json: JSONObject): List<SpotifyTrackItem> {
        val items = json.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<SpotifyTrackItem>()
        for (i in 0 until items.length()) {
            val row = items.optJSONObject(i) ?: continue
            val track = row.optJSONObject("item") ?: row.optJSONObject("track") ?: continue
            parseWebApiTrackObject(track)?.let(out::add)
        }
        return out
    }

    internal fun parsePathfinderPlaylistTracksJson(json: JSONObject): List<SpotifyTrackItem> {
        val items = json.optJSONObject("data")
            ?.optJSONObject("playlistV2")
            ?.optJSONObject("content")
            ?.optJSONArray("items")
            ?: return emptyList()
        val out = mutableListOf<SpotifyTrackItem>()
        for (i in 0 until items.length()) {
            val itemV2 = items.optJSONObject(i)?.optJSONObject("itemV2") ?: continue
            val data = itemV2.optJSONObject("data") ?: continue
            val uri = data.optString("uri")
            if (!uri.startsWith("spotify:track:")) continue
            val id = uri.substringAfter("spotify:track:").trim()
            val title = data.optString("name").trim()
            if (id.isEmpty() || title.isEmpty()) continue
            val artistsArr = data.optJSONObject("artists")?.optJSONArray("items")
            val artistNames = buildList {
                for (a in 0 until (artistsArr?.length() ?: 0)) {
                    val n = artistsArr?.optJSONObject(a)?.optJSONObject("profile")?.optString("name")?.trim()
                    if (!n.isNullOrEmpty()) add(n)
                }
            }.joinToString(", ")
            val albumObj = data.optJSONObject("albumOfTrack")
            val album = albumObj?.optString("name").orEmpty()
            val cover = albumObj?.optJSONObject("coverArt")
                ?.optJSONArray("sources")?.optJSONObject(0)
                ?.optString("url")
                ?.takeIf { it.startsWith("https://") }
                .orEmpty()
            val durationMs = data.optJSONObject("trackDuration")?.optLong("totalMilliseconds", 0L) ?: 0L
            out += SpotifyTrackItem(
                spotifyId = id,
                title = title,
                artist = artistNames.ifBlank { "Unknown Artist" },
                album = album,
                durationMs = durationMs,
                coverUrl = cover,
            )
        }
        return out
    }

    private fun parseWebApiTrackObject(track: JSONObject): SpotifyTrackItem? {
        val id = track.optString("id").trim()
        val title = track.optString("name").trim()
        if (id.isEmpty() || title.isEmpty()) return null
        val artistsArr = track.optJSONArray("artists")
        val artistNames = buildList {
            for (a in 0 until (artistsArr?.length() ?: 0)) {
                val n = artistsArr?.optJSONObject(a)?.optString("name")?.trim()
                if (!n.isNullOrEmpty()) add(n)
            }
        }.joinToString(", ")
        val albumObj = track.optJSONObject("album")
        val album = albumObj?.optString("name").orEmpty()
        val cover = albumObj?.optJSONArray("images")
            ?.optJSONObject(0)
            ?.optString("url")
            ?.takeIf { it.startsWith("https://") }
            .orEmpty()
        val preview = track.optString("preview_url").takeIf { it.startsWith("https://") }
        return SpotifyTrackItem(
            spotifyId = id,
            title = title,
            artist = artistNames.ifBlank { "Unknown Artist" },
            album = album,
            durationMs = track.optLong("duration_ms", 0L),
            coverUrl = cover,
            previewUrl = preview,
        )
    }

    fun searchTrackId(
        accessToken: String,
        clientToken: String?,
        title: String,
        artist: String,
    ): String? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty()) return null
        val query = if (cleanArtist.isNotEmpty() && !cleanArtist.equals("Unknown Artist", ignoreCase = true)) {
            "track:$cleanTitle artist:$cleanArtist"
        } else {
            cleanTitle
        }
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = openJsonGet(
            rawUrl = "https://api.spotify.com/v1/search?type=track&limit=5&q=$encoded",
            headers = buildSpotifyAuthHeaders(accessToken, clientToken),
        )
        val items = json.optJSONObject("tracks")?.optJSONArray("items") ?: return null
        val normTitle = normalizeForMatch(cleanTitle)
        val normArtist = normalizeForMatch(cleanArtist)
        for (i in 0 until items.length()) {
            val candidate = parseWebApiTrackObject(items.optJSONObject(i) ?: continue) ?: continue
            val candTitle = normalizeForMatch(candidate.title)
            val candArtist = normalizeForMatch(candidate.artist)
            val titleMatch = candTitle == normTitle || candTitle.contains(normTitle) || normTitle.contains(candTitle)
            val artistMatch = normArtist.isEmpty() ||
                candArtist.contains(normArtist) ||
                normArtist.contains(candArtist.substringBefore(',').trim())
            if (titleMatch && artistMatch) {
                return candidate.spotifyId
            }
        }
        return null
    }

    internal fun planExportSpotifyUris(
        candidateTrackIds: List<String>,
        existingTrackIds: Set<String>,
    ): List<String> {
        val seen = existingTrackIds.toMutableSet()
        val uris = mutableListOf<String>()
        for (raw in candidateTrackIds) {
            val clean = raw.substringAfterLast(':').filter { it.isLetterOrDigit() }
            if (clean.isNotEmpty() && seen.add(clean)) {
                uris += "spotify:track:$clean"
            }
        }
        return uris
    }

    fun createPlaylist(
        accessToken: String,
        clientToken: String?,
        name: String,
        description: String = "Synced from Dazzit",
    ): String? {
        val payload = JSONObject()
            .put("name", name.trim().ifBlank { "Dazzit Playlist" })
            .put("description", description)
            .put("public", false)
        val resp = openJsonWrite(
            rawUrl = "https://api.spotify.com/v1/me/playlists",
            body = payload.toString(),
            headers = buildSpotifyAuthHeaders(accessToken, clientToken),
        )
        return resp.optString("id").trim().takeIf { it.isNotEmpty() }
    }

    fun editPlaylist(
        accessToken: String,
        clientToken: String?,
        edit: SpotifyPlaylistEdit,
        canEdit: () -> Boolean,
    ): SpotifySyncedPlaylist {
        val url = "https://api.spotify.com/v1/playlists/${edit.playlist.id}"
        val headers = buildSpotifyAuthHeaders(accessToken, clientToken)
        fun read(path: String): JSONObject {
            check(canEdit())
            return openJsonGet(url + path, headers)
        }
        return edit.execute(
            snapshot = { read("?fields=snapshot_id").getString("snapshot_id") },
            readIds = { spotifyPlaylistIds { offset -> read(playlistItemsPath(offset)) } },
            write = { method, body ->
                check(canEdit())
                openJsonWrite("$url/items", body.toString(), headers, method).getString("snapshot_id")
            },
        )
    }

    private fun playlistItemsPath(offset: Int) =
        "/items?offset=$offset&limit=100&fields=offset,total,items(is_local,item(uri,is_local,linked_from))"

    suspend fun addTracksToPlaylist(
        accessToken: String,
        clientToken: String?,
        playlistId: String,
        trackUris: List<String>,
        canAdd: () -> Boolean = { true },
    ): Int {
        require(playlistId.matches(Regex("[A-Za-z0-9]{22}")))
        val url = "https://api.spotify.com/v1/playlists/$playlistId"
        val headers = buildSpotifyAuthHeaders(accessToken, clientToken)
        return addMissingTracks(trackUris, canAdd, page = { offset ->
            openJsonGet(url + playlistItemsPath(offset), headers)
        }) { chunk ->
            openJsonWrite(
                rawUrl = "$url/items",
                body = JSONObject().put("uris", JSONArray(chunk)).toString(),
                headers = headers,
            )
        }
    }

    // Both direct adds and bulk exports can have only a preview of the playlist.
    internal suspend fun addMissingTracks(
        trackUris: List<String>,
        canAdd: () -> Boolean,
        page: (Int) -> JSONObject,
        write: (List<String>) -> Unit,
    ): Int {
        if (trackUris.isEmpty()) return 0
        val context = currentCoroutineContext()
        fun beforeRequest() {
            context.ensureActive()
            check(canAdd()) { "Spotify export stopped." }
        }
        val existing = spotifyPlaylistIds { offset ->
            beforeRequest()
            page(offset)
        }
        var added = 0
        planExportSpotifyUris(trackUris, existing.toSet()).chunked(100).forEach { chunk ->
            beforeRequest()
            write(chunk)
            added += chunk.size
        }
        return added
    }

    private fun normalizeForMatch(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("[^a-z0-9\\u3040-\\u30ff\\u4e00-\\u9fff\\uac00-\\ud7af]+"), " ")
            .trim()

    internal fun encodeEntityCanvazRequest(trackUri: String): ByteArray {
        val uriBytes = trackUri.toByteArray(Charsets.UTF_8)
        val entityMsg = ByteArrayOutputStream().apply {
            write(0x0A)
            writeVarint(this, uriBytes.size)
            write(uriBytes)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            write(0x0A)
            writeVarint(this, entityMsg.size)
            write(entityMsg)
        }.toByteArray()
    }

    internal fun decodeEntityCanvazResponse(bytes: ByteArray): List<SpotifyCanvasResult> {
        val results = mutableListOf<SpotifyCanvasResult>()
        var offset = 0
        while (offset < bytes.size) {
            val (tag, nextOffset) = readVarint(bytes, offset) ?: break
            offset = nextOffset
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (wireType) {
                0 -> {
                    val (_, afterVarint) = readVarint(bytes, offset) ?: break
                    offset = afterVarint
                }
                1 -> offset = (offset + 8).coerceAtMost(bytes.size)
                2 -> {
                    val (lenLong, afterLen) = readVarint(bytes, offset) ?: break
                    val len = lenLong.toInt()
                    if (len < 0 || afterLen + len > bytes.size) break
                    if (fieldNumber == 1) {
                        val sub = bytes.copyOfRange(afterLen, afterLen + len)
                        parseCanvazSubmessage(sub)?.let(results::add)
                    }
                    offset = afterLen + len
                }
                5 -> offset = (offset + 4).coerceAtMost(bytes.size)
                else -> break
            }
        }
        return results
    }

    private fun parseCanvazSubmessage(sub: ByteArray): SpotifyCanvasResult? {
        var id = ""
        var url = ""
        var entityUri = ""
        var offset = 0
        while (offset < sub.size) {
            val (tag, nextOffset) = readVarint(sub, offset) ?: break
            offset = nextOffset
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (wireType) {
                0 -> {
                    val (_, after) = readVarint(sub, offset) ?: break
                    offset = after
                }
                1 -> offset = (offset + 8).coerceAtMost(sub.size)
                2 -> {
                    val (lenLong, afterLen) = readVarint(sub, offset) ?: break
                    val len = lenLong.toInt()
                    if (len < 0 || afterLen + len > sub.size) break
                    val str = String(sub, afterLen, len, Charsets.UTF_8).trim()
                    when (fieldNumber) {
                        1 -> if (id.isEmpty()) id = str
                        2 -> if (isAllowedSpotifyCanvasUrl(str)) url = str
                        5 -> if (str.startsWith("spotify:")) entityUri = str
                        else -> {
                            if (url.isEmpty() && isAllowedSpotifyCanvasUrl(str)) url = str
                            if (entityUri.isEmpty() && str.startsWith("spotify:track:")) entityUri = str
                        }
                    }
                    offset = afterLen + len
                }
                5 -> offset = (offset + 4).coerceAtMost(sub.size)
                else -> break
            }
        }
        return if (url.isNotEmpty() && isAllowedSpotifyCanvasUrl(url)) {
            SpotifyCanvasResult(entityUri = entityUri, canvasUrl = url, canvasId = id)
        } else {
            null
        }
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (v and 0x7F.inv() != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v and 0x7F)
    }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var idx = start
        while (idx < data.size && shift < 64) {
            val b = data[idx++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to idx
            shift += 7
        }
        return null
    }

    fun fetchCanvasForTrackId(
        accessToken: String,
        clientToken: String?,
        spotifyTrackId: String,
    ): SpotifyCanvasResult? {
        val cleanId = spotifyTrackId.substringAfterLast(':').filter { it.isLetterOrDigit() }
        if (cleanId.isEmpty()) return null
        val trackUri = "spotify:track:$cleanId"

        val protoResult = runCatching {
            val reqBytes = encodeEntityCanvazRequest(trackUri)
            val respBytes = openBinaryPost(
                rawUrl = CANVAZ_CACHE_ENDPOINT,
                body = reqBytes,
                contentType = "application/x-protobuf",
                accept = "application/x-protobuf",
                headers = buildSpotifyAuthHeaders(accessToken, clientToken),
            )
            decodeEntityCanvazResponse(respBytes).firstOrNull()
        }.getOrNull()
        if (protoResult != null) return protoResult

        return runCatching {
            val pfJson = executePathfinderQuery(
                accessToken = accessToken,
                clientToken = clientToken,
                operationName = "getCanvas",
                sha256Hash = HASH_GET_CANVAS,
                variables = JSONObject().put("trackUri", trackUri),
            )
            extractCanvasUrlFromPathfinderJson(pfJson, trackUri)
        }.getOrNull()
    }

    internal fun extractCanvasUrlFromPathfinderJson(
        json: JSONObject,
        trackUri: String,
    ): SpotifyCanvasResult? {
        var foundUrl: String? = null
        fun walk(node: Any?) {
            if (foundUrl != null) return
            when (node) {
                is JSONObject -> {
                    val direct = node.optString("url").takeIf { isAllowedSpotifyCanvasUrl(it) }
                    if (direct != null) {
                        foundUrl = direct
                        return
                    }
                    for (key in node.keys()) {
                        walk(node.opt(key))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        walk(node.opt(i))
                    }
                }
            }
        }
        walk(json)
        return foundUrl?.let { SpotifyCanvasResult(entityUri = trackUri, canvasUrl = it) }
    }

    private fun buildSpotifyAuthHeaders(accessToken: String, clientToken: String?): Map<String, String> {
        val headers = linkedMapOf(
            "Authorization" to "Bearer $accessToken",
            "Origin" to WEB_PLAYER_ORIGIN,
            "Referer" to "$WEB_PLAYER_ORIGIN/",
            "app-platform" to "WebPlayer",
            "spotify-app-version" to WEB_PLAYER_VERSION,
        )
        if (!clientToken.isNullOrBlank()) {
            headers["client-token"] = clientToken
        }
        return headers
    }

    private fun openJsonGet(rawUrl: String, headers: Map<String, String>): JSONObject {
        require(isAllowedSpotifyApiUrl(rawUrl)) { "Blocked non-allowlisted Spotify endpoint" }
        val conn = app.dazzit.player.net.openHttp(URL(rawUrl)).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", WEB_PLAYER_UA)
            setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            val code = conn.responseCode
            if (code == 401 || code == 403) throw SpotifySessionExpiredException(code)
            if (code !in 200..299) throw IOException("Spotify HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun openJsonWrite(
        rawUrl: String,
        body: String,
        headers: Map<String, String>,
        method: String = "POST",
    ): JSONObject {
        require(isAllowedSpotifyApiUrl(rawUrl)) { "Blocked non-allowlisted Spotify endpoint" }
        val payloadBytes = body.toByteArray(Charsets.UTF_8)
        val conn = app.dazzit.player.net.openHttp(URL(rawUrl)).apply {
            requestMethod = method
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", WEB_PLAYER_UA)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(payloadBytes) }
            val code = conn.responseCode
            if (code == 401 || code == 403) throw SpotifySessionExpiredException(code)
            if (code !in 200..299) throw IOException("Spotify HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun openBinaryPost(
        rawUrl: String,
        body: ByteArray,
        contentType: String,
        accept: String,
        headers: Map<String, String>,
    ): ByteArray {
        require(isAllowedSpotifyApiUrl(rawUrl)) { "Blocked non-allowlisted Spotify endpoint" }
        val conn = app.dazzit.player.net.openHttp(URL(rawUrl)).apply {
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", WEB_PLAYER_UA)
            setRequestProperty("Content-Type", contentType)
            setRequestProperty("Accept", accept)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            if (code == 401 || code == 403) throw SpotifySessionExpiredException(code)
            if (code !in 200..299) throw IOException("Spotify HTTP $code")
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
