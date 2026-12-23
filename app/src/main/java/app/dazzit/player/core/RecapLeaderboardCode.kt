package app.dazzit.player.core

import android.util.Base64
import org.json.JSONObject

/**
 * Zero-server, privacy-first recap comparison code for local Friends Leaderboards.
 * Encodes only anonymized summary stats (no file paths, no full listening history).
 */
data class RecapLeaderboardEntry(
    val handle: String,
    val totalMinutes: Int,
    val streakDays: Int,
    val losslessPct: Int,
    val topArtist: String,
    val topTrack: String,
    val isSelf: Boolean = false,
)

object RecapLeaderboardCode {
    private const val PREFIX = "DAZZ1:"

    fun encode(entry: RecapLeaderboardEntry): String {
        val json = JSONObject()
            .put("h", entry.handle.take(24).ifBlank { "Listener" })
            .put("m", entry.totalMinutes.coerceAtLeast(0))
            .put("s", entry.streakDays.coerceAtLeast(0))
            .put("l", entry.losslessPct.coerceIn(0, 100))
            .put("a", entry.topArtist.take(40))
            .put("t", entry.topTrack.take(48))
            .toString()
        val b64 = Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
        return "$PREFIX$b64"
    }

    fun decode(raw: String): RecapLeaderboardEntry? {
        val cleaned = raw.trim()
        if (!cleaned.startsWith(PREFIX, ignoreCase = true)) return null
        val payload = cleaned.substring(PREFIX.length).trim()
        if (payload.isEmpty()) return null
        return runCatching {
            val bytes = Base64.decode(payload, Base64.NO_WRAP or Base64.URL_SAFE)
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            RecapLeaderboardEntry(
                handle = json.optString("h", "Friend").take(24).ifBlank { "Friend" },
                totalMinutes = json.optInt("m", 0).coerceAtLeast(0),
                streakDays = json.optInt("s", 0).coerceAtLeast(0),
                losslessPct = json.optInt("l", 0).coerceIn(0, 100),
                topArtist = json.optString("a", "—").take(40),
                topTrack = json.optString("t", "—").take(48),
                isSelf = false,
            )
        }.getOrNull()
    }
}
