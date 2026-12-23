package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class LeaderboardMetric(val label: String) {
    MINUTES("Minutes"),
    STREAK("Streak"),
    LOSSLESS("Lossless %"),
    ABX_ACCURACY("ABX %"),
}

/**
 * Local, zero-server persistence for imported friend [RecapLeaderboardEntry] codes (`DAZZ1:...`).
 * Competitors are strictly local — no backend sync or account upload required.
 */
object RecapLeaderboardStore {
    private const val PREFS_NAME = "dazzit_recap_leaderboard"
    private const val KEY_COMPETITORS = "competitors_json"
    private const val KEY_SELF_HANDLE = "self_handle"

    fun loadSelfHandle(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELF_HANDLE, "You")
            ?.trim()
            ?.ifBlank { "You" }
            ?: "You"

    fun saveSelfHandle(context: Context, handle: String) {
        val clean = handle.trim().take(24).ifBlank { "You" }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_SELF_HANDLE, clean)
        }
    }

    fun loadCompetitors(context: Context): List<RecapLeaderboardEntry> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_COMPETITORS, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        RecapLeaderboardEntry(
                            handle = obj.optString("h", "Friend").take(24).ifBlank { "Friend" },
                            totalMinutes = obj.optInt("m", 0).coerceAtLeast(0),
                            streakDays = obj.optInt("s", 0).coerceAtLeast(0),
                            losslessPct = obj.optInt("l", 0).coerceIn(0, 100),
                            topArtist = obj.optString("a", "—").take(40),
                            topTrack = obj.optString("t", "—").take(48),
                            isSelf = false,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCompetitors(context: Context, list: List<RecapLeaderboardEntry>) {
        val arr = JSONArray()
        list.forEach { entry ->
            arr.put(
                JSONObject()
                    .put("h", entry.handle.take(24))
                    .put("m", entry.totalMinutes.coerceAtLeast(0))
                    .put("s", entry.streakDays.coerceAtLeast(0))
                    .put("l", entry.losslessPct.coerceIn(0, 100))
                    .put("a", entry.topArtist.take(40))
                    .put("t", entry.topTrack.take(48)),
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_COMPETITORS, arr.toString())
        }
    }

    /**
     * Decodes and stores a friend's `DAZZ1:...` code. Replaces any existing entry with the same handle.
     */
    fun addCode(context: Context, rawCode: String): RecapLeaderboardEntry? {
        val decoded = RecapLeaderboardCode.decode(rawCode) ?: return null
        val existing = loadCompetitors(context).filterNot {
            it.handle.equals(decoded.handle, ignoreCase = true)
        }
        saveCompetitors(context, existing + decoded)
        return decoded
    }

    fun removeCompetitor(context: Context, handle: String) {
        val filtered = loadCompetitors(context).filterNot {
            it.handle.equals(handle, ignoreCase = true)
        }
        saveCompetitors(context, filtered)
    }

    fun metricValue(entry: RecapLeaderboardEntry, metric: LeaderboardMetric): Int = when (metric) {
        LeaderboardMetric.MINUTES -> entry.totalMinutes
        LeaderboardMetric.STREAK -> entry.streakDays
        LeaderboardMetric.LOSSLESS -> entry.losslessPct
        LeaderboardMetric.ABX_ACCURACY -> loadAbxBestPct(entry.handle)
    }

    fun formatMetricValue(entry: RecapLeaderboardEntry, metric: LeaderboardMetric): String = when (metric) {
        LeaderboardMetric.MINUTES -> "${entry.totalMinutes} min"
        LeaderboardMetric.STREAK -> "${entry.streakDays}d"
        LeaderboardMetric.LOSSLESS -> "${entry.losslessPct}%"
        LeaderboardMetric.ABX_ACCURACY -> "${loadAbxBestPct(entry.handle)}%"
    }

    private val cachedAbxScores = mutableMapOf<String, Int>()

    fun recordAbxScore(context: Context, handle: String, accuracyPercent: Int) {
        val key = handle.trim().lowercase().ifBlank { "you" }
        val prev = cachedAbxScores[key] ?: context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt("abx_best_$key", 0)
        val best = maxOf(prev, accuracyPercent.coerceIn(0, 100))
        cachedAbxScores[key] = best
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt("abx_best_$key", best)
        }
    }

    fun loadAbxBestPct(handle: String): Int =
        cachedAbxScores[handle.trim().lowercase().ifBlank { "you" }] ?: 0

    fun ranked(
        self: RecapLeaderboardEntry,
        competitors: List<RecapLeaderboardEntry>,
        metric: LeaderboardMetric,
    ): List<RecapLeaderboardEntry> =
        (listOf(self.copy(isSelf = true)) + competitors.map { it.copy(isSelf = false) })
            .sortedByDescending { metricValue(it, metric) }

    /**
     * Returns the user's percentile fraction in `0.01f..1.0f` where smaller = higher rank
     * (e.g., `0.10f` means `"Top 10.0% Listener"`).
     */
    fun topPercentile(
        self: RecapLeaderboardEntry,
        competitors: List<RecapLeaderboardEntry>,
        metric: LeaderboardMetric,
    ): Float {
        val board = ranked(self, competitors, metric)
        if (board.isEmpty()) return 100f
        val rank = (board.indexOfFirst { it.isSelf }.takeIf { it >= 0 } ?: 0) + 1
        return ((rank.toFloat() / board.size.toFloat()) * 100f).coerceIn(0.1f, 100f)
    }

    fun formatTopPercentileLabel(topPct: Float): String =
        String.format(Locale.US, "Top %.1f%% Listener", topPct.coerceIn(0.1f, 100f))
}
