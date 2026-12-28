package app.dazzit.player.stream.server

import java.net.URLDecoder

/**
 * Rules for songs that live on a Subsonic or Jellyfin server. Their addresses carry sign-in values,
 * so anything that is saved, shared or logged has to go through here first.
 */
object ServerLinks {
    private val PREFIXES = listOf("subsonic:", "jellyfin:")
    private val SIGN_IN_VALUE =
        Regex("""([?&](?:u|t|s|p|api_key|apikey|x-emby-token|access_token)=)[^&#\s"']*""", RegexOption.IGNORE_CASE)
    private val QUERY_ID = Regex("""[?&]id=([^&#]*)""")
    private val ITEM_IMAGE = Regex("""/Items/([^/?#]+)/Images/""", RegexOption.IGNORE_CASE)

    /** A server song is identified by its saved server and the song's id there, never by address. */
    data class Ref(val kind: ServerKind, val serverId: String, val songId: String)

    fun isServerTrack(id: String): Boolean = PREFIXES.any { id.startsWith(it) }

    fun trackId(kind: ServerKind, serverId: String, songId: String): String =
        "${kind.prefix}:$serverId:$songId"

    fun parse(trackId: String): Ref? {
        val parts = trackId.split(':', limit = 3)
        if (parts.size != 3 || parts[1].isBlank() || parts[2].isBlank()) return null
        val kind = ServerKind.entries.firstOrNull { it.prefix == parts[0] } ?: return null
        return Ref(kind, parts[1], parts[2])
    }

    /** Removes sign-in values from any address inside [text]. */
    fun redact(text: String): String =
        if ('=' !in text) text else SIGN_IN_VALUE.replace(text) { it.groupValues[1] + "***" }

    /** A cover address that may leave the app. Server covers may not. */
    fun shareableCover(trackId: String, coverUrl: String): String =
        if (isServerTrack(trackId)) "" else coverUrl

    /** The cover's id on the server, taken out of a cover address. Safe to save. */
    fun coverRef(coverUrl: String): String? {
        val raw = ITEM_IMAGE.find(coverUrl)?.groupValues?.get(1)
            ?: QUERY_ID.find(coverUrl)?.groupValues?.get(1)
            ?: return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
