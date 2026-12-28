package app.dazzit.player.core

import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class TripRouteEstimate(
    val originLabel: String,
    val destinationLabel: String,
    val distanceKm: Double,
    val durationMinutes: Int,
)

/**
 * Builds route-duration-matched playlists using free OpenStreetMap Nominatim + OSRM
 * (zero API keys, zero Google Maps scraping), with a clean offline manual-minutes fallback.
 */
object TripPlaylistEngine {
    private val client = OkHttpClient.Builder()
        .dns(app.dazzit.player.net.SecureDns)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun estimateRoute(origin: String, destination: String): TripRouteEstimate? =
        withContext(Dispatchers.IO) {
            val from = geocode(origin) ?: return@withContext null
            val to = geocode(destination) ?: return@withContext null
            val url = "https://router.project-osrm.org/route/v1/driving/${from.second},${from.first};${to.second},${to.first}?overview=false"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "DazzItPlayer/1.0")
                .build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val routes = json.optJSONArray("routes") ?: return@use null
                    if (routes.length() == 0) return@use null
                    val first = routes.getJSONObject(0)
                    val distanceKm = first.optDouble("distance", 0.0) / 1000.0
                    val durationMinutes = (first.optDouble("duration", 0.0) / 60.0).toInt().coerceAtLeast(1)
                    TripRouteEstimate(
                        originLabel = origin.trim(),
                        destinationLabel = destination.trim(),
                        distanceKm = distanceKm,
                        durationMinutes = durationMinutes,
                    )
                }
            }.getOrNull()
        }

    private fun geocode(query: String): Pair<Double, Double>? {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "DazzItPlayer/1.0")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val arr = JSONArray(resp.body?.string().orEmpty())
                if (arr.length() == 0) return@use null
                val obj = arr.getJSONObject(0)
                val lat = obj.optString("lat").toDoubleOrNull() ?: return@use null
                val lon = obj.optString("lon").toDoubleOrNull() ?: return@use null
                lat to lon
            }
        }.getOrNull()
    }

    fun buildPlaylistForDuration(
        library: List<LibraryTrack>,
        targetMinutes: Int,
        shuffle: Boolean = true,
    ): List<LibraryTrack> {
        val targetMs = targetMinutes.coerceIn(5, 600) * 60_000L
        val pool = if (shuffle) library.shuffled() else library
        val result = mutableListOf<LibraryTrack>()
        var accumulatedMs = 0L
        for (track in pool) {
            val dur = track.durationMs.coerceAtLeast(1_000L)
            if (accumulatedMs >= targetMs) break
            result.add(track)
            accumulatedMs += dur
        }
        return result
    }
}
