package app.dazzit.player.stream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class TidalTrackInfo(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val audioQuality: String,
    val explicit: Boolean,
    val coverUrl: String?,
)

data class TidalSessionStatus(
    val valid: Boolean,
    val displayName: String = "",
    val countryCode: String = "",
    val error: String? = null,
)

/**
 * Clean-room TIDAL client using public HTTPS REST endpoints with a user-supplied bearer token.
 * Supports LOSSLESS and HI_RES_LOSSLESS playback quality requests without hardcoded credentials.
 */
object TidalClient {
    const val WEB_SIGN_IN_URL = "https://listen.tidal.com/"
    private const val API_BASE = "https://api.tidal.com/v1"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(app.dazzit.player.net.SecureDns)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun verifyToken(bearerToken: String): TidalSessionStatus = withContext(Dispatchers.IO) {
        val token = bearerToken.trim().removePrefix("Bearer ").trim()
        if (token.isBlank()) {
            return@withContext TidalSessionStatus(
                valid = false,
                error = "Enter a TIDAL access token to verify your session.",
            )
        }
        runCatching {
            val req = Request.Builder()
                .url("$API_BASE/sessions")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext TidalSessionStatus(
                        valid = false,
                        error = "TIDAL token rejected (HTTP ${resp.code}).",
                    )
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                TidalSessionStatus(
                    valid = true,
                    displayName = json.optString("username", "TIDAL Member"),
                    countryCode = json.optString("countryCode", "US"),
                )
            }
        }.getOrElse { err ->
            TidalSessionStatus(
                valid = false,
                error = err.message ?: "Unable to reach TIDAL.",
            )
        }
    }

    suspend fun searchTracks(
        query: String,
        bearerToken: String,
        countryCode: String = "US",
        limit: Int = 20,
    ): Result<List<TidalTrackInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val token = bearerToken.trim().removePrefix("Bearer ").trim()
            require(token.isNotBlank()) { "TIDAL access token not configured." }
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val req = Request.Builder()
                .url("$API_BASE/search/tracks?query=$encoded&limit=${limit.coerceIn(1, 50)}&countryCode=$countryCode")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "TIDAL search failed (HTTP ${resp.code})" }
                val items = JSONObject(resp.body?.string().orEmpty())
                    .optJSONArray("items") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val album = o.optJSONObject("album")
                        val coverId = album?.optString("cover").orEmpty()
                        val coverUrl = if (coverId.isNotBlank()) {
                            "https://resources.tidal.com/images/${coverId.replace('-', '/')}/640x640.jpg"
                        } else null
                        add(
                            TidalTrackInfo(
                                id = o.optString("id"),
                                title = o.optString("title", "Untitled"),
                                artist = o.optJSONObject("artist")?.optString("name").orEmpty(),
                                album = album?.optString("title").orEmpty(),
                                durationSec = o.optInt("duration", 0),
                                audioQuality = o.optString("audioQuality", "LOSSLESS"),
                                explicit = o.optBoolean("explicit", false),
                                coverUrl = coverUrl,
                            ),
                        )
                    }
                }
            }
        }
    }

    suspend fun resolveStreamUrl(
        trackId: String,
        bearerToken: String,
        countryCode: String = "US",
        audioQuality: String = "HI_RES_LOSSLESS",
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = bearerToken.trim().removePrefix("Bearer ").trim()
            require(token.isNotBlank()) { "TIDAL access token not configured." }
            val req = Request.Builder()
                .url("$API_BASE/tracks/$trackId/playbackinfo?audioquality=$audioQuality&playbackmode=STREAM&assetpresentation=FULL&countryCode=$countryCode")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "TIDAL stream request failed (HTTP ${resp.code})" }
                val body = resp.body?.string().orEmpty()
                val manifestB64 = JSONObject(body).optString("manifest")
                check(manifestB64.isNotBlank()) { "TIDAL returned an empty playback manifest." }
                val decoded = String(android.util.Base64.decode(manifestB64, android.util.Base64.DEFAULT))
                val urls = JSONObject(decoded).optJSONArray("urls")
                val url = urls?.optString(0).orEmpty()
                check(url.startsWith("http")) { "TIDAL manifest did not contain a playable URL." }
                url
            }
        }
    }
}
