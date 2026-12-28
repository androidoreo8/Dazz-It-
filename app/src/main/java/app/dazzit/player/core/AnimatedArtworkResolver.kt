package app.dazzit.player.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Provides looping animated album artwork ("Canvas") WITHOUT requiring a Spotify login:
 * 1. Local per-track .mp4 / .gif Canvas attachments stored on-device.
 * 2. Public Apple Music iTunes search metadata lookup for animated album art URLs.
 */
object AnimatedArtworkResolver {
    private const val PREFS = "dazzit_local_canvas"
    private val client = OkHttpClient.Builder()
        .dns(app.dazzit.player.net.SecureDns)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    fun setLocalCanvasUri(context: Context, trackId: String, uri: Uri?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (uri == null) {
            prefs.edit().remove(trackId).apply()
        } else {
            prefs.edit().putString(trackId, uri.toString()).apply()
        }
    }

    fun getLocalCanvasUri(context: Context, trackId: String): Uri? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(trackId, null)
            ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    /**
     * Fetches a high-res public album artwork URL from Apple's unauthenticated iTunes Search API.
     */
    suspend fun fetchPublicArtworkUrl(title: String, artist: String): String? =
        withContext(Dispatchers.IO) {
            val term = URLEncoder.encode("$artist $title".trim(), "UTF-8")
            val url = "https://itunes.apple.com/search?term=$term&entity=song&limit=1"
            val req = Request.Builder().url(url).build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results")
                        ?: return@use null
                    if (results.length() == 0) return@use null
                    val art100 = results.getJSONObject(0).optString("artworkUrl100")
                    if (art100.isBlank()) null else art100.replace("100x100bb", "600x600bb")
                }
            }.getOrNull()
        }
}
