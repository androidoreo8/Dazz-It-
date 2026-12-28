package app.dazzit.player.stream.server

import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.UserSettings
import app.dazzit.player.stream.JellyfinClient
import app.dazzit.player.stream.JellyfinServerConfig
import app.dazzit.player.stream.SubsonicClient
import app.dazzit.player.stream.SubsonicServerConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/** Only this opaque reference travels through the player, playlists and exports. */
internal object ServerLinks {
    data class Ref(val kind: ServerKind, val serverId: String, val songId: String)

    private val url = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val signIn = Regex("""[?&](?:u|s|t|p|api_key|apikey|access_token|x-emby-token|password|token)=""", RegexOption.IGNORE_CASE)

    fun redact(text: String): String {
        if ("://" !in text) return text
        return url.replace(text) { match ->
            val address = match.value
            if (signIn.containsMatchIn(address) || '@' in address.substringAfter("://").substringBefore('/'))
                "[private link]" else address
        }
    }

    fun isServerTrack(id: String) = id.startsWith("subsonic:") || id.startsWith("jellyfin:")

    fun trackId(kind: ServerKind, serverId: String, songId: String) = "${kind.prefix}:$serverId:$songId"

    fun parse(id: String): Ref? {
        if (!isServerTrack(id) || "://" in id || signIn.containsMatchIn(id)) return null
        val parts = id.split(':', limit = 3)
        if (parts.size != 3 || parts[1].isBlank() || parts[2].isBlank()) return null
        val kind = ServerKind.entries.first { it.prefix == parts[0] }
        return Ref(kind, parts[1], parts[2])
    }
}

private val json = Json { ignoreUnknownKeys = true }

internal fun UserSettings.savedMusicServer(kind: ServerKind): MusicServer? = runCatching {
    when (kind) {
        ServerKind.SUBSONIC -> json.decodeFromString<List<SubsonicServerConfig>>(subsonicServersJson)
            .firstOrNull()?.let { SubsonicServer(it) }
        ServerKind.JELLYFIN -> json.decodeFromString<List<JellyfinServerConfig>>(jellyfinServersJson)
            .firstOrNull()?.takeIf { it.accessToken.isNotBlank() && it.userId.isNotBlank() }
            ?.let { JellyfinServer(it) }
    }
}.getOrNull()

internal fun UserSettings.resolveServer(ref: ServerLinks.Ref): MusicServer? {
    if (homeFeedMode == HomeFeedMode.LOCAL) return null
    return savedMusicServer(ref.kind)?.takeIf { it.serverId == ref.serverId }
}

internal fun serverAddress(raw: String, kind: ServerKind): String {
    val normalized = try {
        SubsonicClient.normalizeBaseUrl(raw)
    } catch (_: IllegalArgumentException) {
        throw ServerError("Enter an HTTPS address without sign-in details or a query")
    }
    if (kind == ServerKind.SUBSONIC) return normalized
    // A Jellyfin reverse proxy may itself use /rest as a path prefix.
    return raw.trim().trimEnd('/')
}

/** Reuse references after a password change, never across accounts or hosts. */
internal suspend fun connectMusicServer(
    kind: ServerKind,
    previous: MusicServer?,
    address: String,
    user: String,
    password: String,
): String {
    val url = serverAddress(address, kind)
    val username = user.trim()
    val id = previous?.takeIf {
        it.kind == kind && serverAddress(it.baseUrl, kind) == url && it.username == username
    }?.serverId ?: UUID.randomUUID().toString()
    return when (kind) {
        ServerKind.SUBSONIC -> {
            val config = SubsonicServerConfig(id, kind.label, url, username, password)
            SubsonicServer(config).ping()
            json.encodeToString(listOf(config))
        }
        ServerKind.JELLYFIN -> {
            val body = buildJsonObject {
                put("Username", username)
                put("Pw", password)
            }
            val raw = fetchServerText("$url/Users/AuthenticateByName",
                mapOf("Authorization" to JellyfinClient.CLIENT_HEADER), body.toString())
            val reply = json.parseToJsonElement(raw) as? JsonObject
            val token = reply?.text("AccessToken")
            val userId = reply?.obj("User")?.text("Id")
            if (token == null || userId == null) throw ServerError("Jellyfin sign-in failed")
            json.encodeToString(listOf(JellyfinServerConfig(id, kind.label, url, username, token, userId)))
        }
    }
}
