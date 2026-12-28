package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Lightweight client for the Dazz It! Cloudflare Workers + D1 global leaderboard.
 * Falls back cleanly to local `DAZZC1:` / `DAZZL1:` QR & file packs whenever no
 * Worker URL is configured or the device is offline.
 */
object CloudflareLeaderboardClient {
    const val DEFAULT_ENDPOINT_URL = "https://dazzit-leaderboards.jjjbal123-323.workers.dev"
    private const val PREFS = "dazzit_cf_leaderboard"
    private const val KEY_ENDPOINT = "worker_endpoint_url"
    private const val KEY_DEVICE_ID = "anonymous_device_id"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(app.dazzit.player.net.SecureDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun getOrCreateDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit { putString(KEY_DEVICE_ID, created) }
        return created
    }

    fun getEndpointUrl(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ENDPOINT, DEFAULT_ENDPOINT_URL)
            ?.trim()
            ?.trimEnd('/')
            ?.ifBlank { DEFAULT_ENDPOINT_URL }
            ?: DEFAULT_ENDPOINT_URL

    fun setEndpointUrl(context: Context, url: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_ENDPOINT, url.trim().trimEnd('/'))
        }
    }

    suspend fun submit(context: Context, entry: LeaderboardPackEntry): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = getEndpointUrl(context)
                require(base.startsWith("https://")) { "Configure your Cloudflare Worker https:// URL first." }
                val payload = JSONObject()
                    .put("deviceId", getOrCreateDeviceId(context))
                    .put("handle", entry.handle.take(20))
                    .put("totalMinutes", entry.totalMinutes)
                    .put("streakDays", entry.streakDays)
                    .put("losslessPct", entry.losslessPct)
                    .put("abxBestPct", entry.abxBestPct)
                    .put("abxXp", entry.abxXp)
                    .put("dazuHighScore", entry.dazuHighScore)
                    .put("dazhuHighScore", entry.dazhuHighScore)
                    .toString()
                val req = Request.Builder()
                    .url("$base/submit")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
                client.newCall(req).execute().use { resp ->
                    check(resp.isSuccessful) { "Submit failed (HTTP ${resp.code})" }
                }
            }
        }

    suspend fun fetchBoard(
        context: Context,
        metric: String = "minutes",
        limit: Int = 100,
    ): Result<List<LeaderboardPackEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = getEndpointUrl(context)
            require(base.startsWith("https://")) { "Configure your Cloudflare Worker https:// URL first." }
            val safeMetric = metric.lowercase().replace(Regex("[^a-z_]"), "")
            val req = Request.Builder()
                .url("$base/board?metric=$safeMetric&limit=${limit.coerceIn(1, 200)}")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Board fetch failed (HTTP ${resp.code})" }
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("entries") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            LeaderboardPackEntry(
                                handle = o.optString("handle", "Listener").take(20),
                                totalMinutes = o.optInt("total_minutes", 0),
                                streakDays = o.optInt("streak_days", 0),
                                losslessPct = o.optInt("lossless_pct", 0),
                                abxBestPct = o.optInt("abx_best_pct", 0),
                                abxXp = o.optInt("abx_xp", 0),
                                dazuHighScore = o.optInt("dazu_high_score", 0),
                                dazhuHighScore = o.optInt("dazhu_high_score", 0),
                            ),
                        )
                    }
                }
            }
        }
    }
}
