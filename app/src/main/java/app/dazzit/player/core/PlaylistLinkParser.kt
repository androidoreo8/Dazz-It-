package app.dazzit.player.core

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class PlaylistProvider {
    SPOTIFY,
    APPLE_MUSIC,
    QOBUZ,
    DEEZER,
    YOUTUBE_MUSIC,
}

data class ParsedPlaylistLink(
    val provider: PlaylistProvider,
    val playlistId: String,
    val normalizedUrl: String,
)

/**
 * Clean-room, pure-JVM parser for playlist URLs from Spotify, Apple Music,
 * Qobuz, Deezer, and YouTube Music.
 */
object PlaylistLinkParser {
    private val SPOTIFY_ID_REGEX = Regex("""^[A-Za-z0-9]+$""")
    private val SPOTIFY_INTL_REGEX = Regex("""^intl-[a-z]{2}(?:-[a-z]{2})?$""", RegexOption.IGNORE_CASE)
    private val APPLE_ID_REGEX = Regex("""^pl\.[A-Za-z0-9][A-Za-z0-9._-]*$""", RegexOption.IGNORE_CASE)
    private val APPLE_STOREFRONT_REGEX = Regex("""^[a-z]{2}$""", RegexOption.IGNORE_CASE)
    private val NUMERIC_ID_REGEX = Regex("""^[0-9]+$""")
    private val LOCALE_REGEX = Regex("""^[a-z]{2}(?:-[a-z]{2})?$""", RegexOption.IGNORE_CASE)
    private val YOUTUBE_LIST_ID_REGEX = Regex("""^[A-Za-z0-9_-]{2,}$""")

    /**
     * Parses [raw] into a [ParsedPlaylistLink], or returns `null` if it is malformed,
     * non-http(s), not a playlist URL, or from an unsupported provider.
     */
    fun parse(raw: String?): ParsedPlaylistLink? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.any { it.isWhitespace() || it.isISOControl() }) return null

        val uri = try {
            URI(text)
        } catch (_: URISyntaxException) {
            return null
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null

        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val segments = splitPathSegments(uri.rawPath) ?: return null

        return when (host) {
            "open.spotify.com", "play.spotify.com" -> parseSpotify(segments)
            "music.apple.com", "embed.music.apple.com" -> parseAppleMusic(segments)
            "open.qobuz.com", "play.qobuz.com", "www.qobuz.com", "qobuz.com" -> parseQobuz(segments)
            "deezer.com", "www.deezer.com" -> parseDeezer(segments)
            "music.youtube.com" -> parseYouTubeMusic(segments, uri.rawQuery)
            else -> null
        }
    }

    private fun parseSpotify(segments: List<String>): ParsedPlaylistLink? {
        val id = when (segments.size) {
            2 -> if (segments[0].equals("playlist", ignoreCase = true)) segments[1] else return null
            3 -> if (
                (segments[0].equals("embed", ignoreCase = true) || SPOTIFY_INTL_REGEX.matches(segments[0])) &&
                segments[1].equals("playlist", ignoreCase = true)
            ) {
                segments[2]
            } else {
                return null
            }
            4 -> if (
                segments[0].equals("user", ignoreCase = true) &&
                segments[2].equals("playlist", ignoreCase = true)
            ) {
                segments[3]
            } else {
                return null
            }
            else -> return null
        }
        if (!SPOTIFY_ID_REGEX.matches(id)) return null
        return ParsedPlaylistLink(
            provider = PlaylistProvider.SPOTIFY,
            playlistId = id,
            normalizedUrl = "https://open.spotify.com/playlist/$id",
        )
    }

    private fun parseAppleMusic(segments: List<String>): ParsedPlaylistLink? {
        val storefront: String?
        val id: String
        when (segments.size) {
            2 -> {
                if (!segments[0].equals("playlist", ignoreCase = true)) return null
                storefront = null
                id = segments[1]
            }
            3 -> {
                if (segments[0].equals("playlist", ignoreCase = true)) {
                    storefront = null
                    id = segments[2]
                } else if (
                    APPLE_STOREFRONT_REGEX.matches(segments[0]) &&
                    segments[1].equals("playlist", ignoreCase = true)
                ) {
                    storefront = segments[0].lowercase(Locale.ROOT)
                    id = segments[2]
                } else {
                    return null
                }
            }
            4 -> {
                if (
                    !APPLE_STOREFRONT_REGEX.matches(segments[0]) ||
                    !segments[1].equals("playlist", ignoreCase = true)
                ) {
                    return null
                }
                storefront = segments[0].lowercase(Locale.ROOT)
                id = segments[3]
            }
            else -> return null
        }
        if (!APPLE_ID_REGEX.matches(id)) return null
        val normalized = if (storefront != null) {
            "https://music.apple.com/$storefront/playlist/$id"
        } else {
            "https://music.apple.com/playlist/$id"
        }
        return ParsedPlaylistLink(
            provider = PlaylistProvider.APPLE_MUSIC,
            playlistId = id,
            normalizedUrl = normalized,
        )
    }

    private fun parseQobuz(segments: List<String>): ParsedPlaylistLink? {
        val id = when (segments.size) {
            2 -> if (segments[0].equals("playlist", ignoreCase = true)) segments[1] else return null
            3 -> if (
                LOCALE_REGEX.matches(segments[0]) &&
                segments[1].equals("playlist", ignoreCase = true)
            ) {
                segments[2]
            } else {
                return null
            }
            4 -> if (
                LOCALE_REGEX.matches(segments[0]) &&
                segments[1].equals("playlist", ignoreCase = true)
            ) {
                segments[3]
            } else {
                return null
            }
            else -> return null
        }
        if (!NUMERIC_ID_REGEX.matches(id)) return null
        return ParsedPlaylistLink(
            provider = PlaylistProvider.QOBUZ,
            playlistId = id,
            normalizedUrl = "https://open.qobuz.com/playlist/$id",
        )
    }

    private fun parseDeezer(segments: List<String>): ParsedPlaylistLink? {
        val id = when (segments.size) {
            2 -> if (segments[0].equals("playlist", ignoreCase = true)) segments[1] else return null
            3 -> if (
                LOCALE_REGEX.matches(segments[0]) &&
                segments[1].equals("playlist", ignoreCase = true)
            ) {
                segments[2]
            } else {
                return null
            }
            else -> return null
        }
        if (!NUMERIC_ID_REGEX.matches(id)) return null
        return ParsedPlaylistLink(
            provider = PlaylistProvider.DEEZER,
            playlistId = id,
            normalizedUrl = "https://www.deezer.com/playlist/$id",
        )
    }

    private fun parseYouTubeMusic(segments: List<String>, rawQuery: String?): ParsedPlaylistLink? {
        if (segments.size != 1 || !segments[0].equals("playlist", ignoreCase = true)) return null
        val listId = extractSingleQueryParam(rawQuery, "list") ?: return null
        if (!YOUTUBE_LIST_ID_REGEX.matches(listId)) return null
        return ParsedPlaylistLink(
            provider = PlaylistProvider.YOUTUBE_MUSIC,
            playlistId = listId,
            normalizedUrl = "https://music.youtube.com/playlist?list=$listId",
        )
    }

    private fun splitPathSegments(rawPath: String?): List<String>? {
        val trimmed = rawPath?.removePrefix("/")?.removeSuffix("/").orEmpty()
        if (trimmed.isEmpty()) return emptyList()
        val parts = trimmed.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        return parts
    }

    private fun extractSingleQueryParam(rawQuery: String?, name: String): String? {
        if (rawQuery.isNullOrEmpty()) return null
        var found: String? = null
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val rawKey = if (eq == -1) pair else pair.substring(0, eq)
            val key = decodeQueryComponent(rawKey) ?: return null
            if (key != name) continue
            if (eq == -1) return null
            val value = decodeQueryComponent(pair.substring(eq + 1)) ?: return null
            if (value.isEmpty()) return null
            if (found != null && found != value) return null
            found = value
        }
        return found
    }

    private fun decodeQueryComponent(raw: String): String? = try {
        URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
    } catch (_: IllegalArgumentException) {
        null
    }
}
