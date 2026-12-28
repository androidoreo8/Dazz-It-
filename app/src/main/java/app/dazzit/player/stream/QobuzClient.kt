package app.dazzit.player.stream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class QobuzTrackInfo(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val maxBitDepth: Int,
    val maxSampleRateKhz: Double,
    val explicit: Boolean,
    val coverUrl: String?,
)

data class QobuzSessionStatus(
    val valid: Boolean,
    val displayName: String = "",
    val subscriptionLabel: String = "",
    val regionNotice: String? = null,
    val error: String? = null,
)

/**
 * Clean-room Qobuz client using public HTTP REST endpoints for user-supplied auth tokens.
 * Supports up to 24-bit / 192 kHz Hi-Res streaming via format_id=27 (or graceful fallback to
 * 96 kHz / CD FLAC) and regional-restriction detection.
 */
object QobuzClient {
    const val WEB_SIGN_IN_URL = "https://play.qobuz.com/login"
    private const val API_BASE = "https://www.qobuz.com/api.json/0.2"
    private const val DEFAULT_FORMAT_HI_RES_192 = 27

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(app.dazzit.player.net.SecureDns)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun verifyAuthToken(authToken: String): QobuzSessionStatus = withContext(Dispatchers.IO) {
        val token = authToken.trim()
        if (token.isBlank()) {
            return@withContext QobuzSessionStatus(
                valid = false,
                error = "Enter a Qobuz user auth token or sign in via web.",
            )
        }
        runCatching {
            val req = Request.Builder()
                .url("$API_BASE/user/get?user_auth_token=$token")
                .header("X-User-Auth-Token", token)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 403 || resp.code == 451) {
                    return@withContext QobuzSessionStatus(
                        valid = false,
                        regionNotice = "Qobuz may be regionally restricted on this network (HTTP ${resp.code}).",
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext QobuzSessionStatus(
                        valid = false,
                        error = "Qobuz token rejected (HTTP ${resp.code}).",
                    )
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val displayName = json.optString("display_name", json.optString("login", "Qobuz Member"))
                val sub = json.optJSONObject("credential")?.optString("label").orEmpty().ifBlank { "Hi-Res" }
                QobuzSessionStatus(
                    valid = true,
                    displayName = displayName,
                    subscriptionLabel = sub,
                )
            }
        }.getOrElse { err ->
            QobuzSessionStatus(
                valid = false,
                error = err.message ?: "Unable to reach Qobuz.",
            )
        }
    }

    suspend fun searchTracks(
        query: String,
        authToken: String,
        limit: Int = 20,
    ): Result<List<QobuzTrackInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val token = authToken.trim()
            require(token.isNotBlank()) { "Qobuz auth token not configured." }
            val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
            val req = Request.Builder()
                .url("$API_BASE/track/search?query=$encoded&limit=${limit.coerceIn(1, 50)}")
                .header("X-User-Auth-Token", token)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Qobuz search failed (HTTP ${resp.code})" }
                val root = JSONObject(resp.body?.string().orEmpty())
                val items = root.optJSONObject("tracks")?.optJSONArray("items") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val album = o.optJSONObject("album")
                        add(
                            QobuzTrackInfo(
                                id = o.optString("id"),
                                title = o.optString("title", "Untitled"),
                                artist = o.optJSONObject("performer")?.optString("name").orEmpty()
                                    .ifBlank { album?.optJSONObject("artist")?.optString("name").orEmpty() },
                                album = album?.optString("title").orEmpty(),
                                durationSec = o.optInt("duration", 0),
                                maxBitDepth = o.optInt("maximum_bit_depth", 16),
                                maxSampleRateKhz = o.optDouble("maximum_sampling_rate", 44.1),
                                explicit = o.optBoolean("parental_warning", false),
                                coverUrl = album?.optJSONObject("image")?.optString("large")?.ifBlank { null },
                            ),
                        )
                    }
                }
            }
        }
    }

    suspend fun resolveStreamUrl(
        trackId: String,
        authToken: String,
        formatId: Int = DEFAULT_FORMAT_HI_RES_192,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = authToken.trim()
            require(token.isNotBlank()) { "Qobuz auth token not configured." }
            val req = Request.Builder()
                .url("$API_BASE/track/getFileUrl?track_id=$trackId&format_id=$formatId&intent=stream")
                .header("X-User-Auth-Token", token)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Qobuz stream URL failed (HTTP ${resp.code})" }
                val url = JSONObject(resp.body?.string().orEmpty()).optString("url")
                check(url.startsWith("http")) { "Qobuz did not return a playable stream URL." }
                url
            }
        }
    }
}
