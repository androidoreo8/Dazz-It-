package app.dazzit.player.stream

import kotlinx.serialization.Serializable
import java.net.URLEncoder

@Serializable
data class JellyfinServerConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String,
    val accessToken: String = "",
    val userId: String = "",
) {
    override fun toString() = "JellyfinServerConfig(id=$id)"
}

/**
 * Clean-room Jellyfin REST client using the public Jellyfin OpenAPI specification.
 * Streams original audio via `/Audio/{id}/stream?static=true` to avoid server transcoding.
 */
object JellyfinClient {
    internal const val CLIENT_HEADER =
        """MediaBrowser Client="Dazzit", Device="Android", DeviceId="dazzit-android", Version="1.0.1""""

    fun buildStreamUrl(config: JellyfinServerConfig, itemId: String): String {
        val root = config.baseUrl.trim().trimEnd('/')
        val token = URLEncoder.encode(config.accessToken, "UTF-8")
        val id = URLEncoder.encode(itemId, "UTF-8")
        return "$root/Audio/$id/stream?static=true&api_key=$token"
    }
}
