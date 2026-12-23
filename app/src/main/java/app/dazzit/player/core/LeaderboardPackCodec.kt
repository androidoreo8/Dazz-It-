package app.dazzit.player.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Compact serverless group-leaderboard snapshot (`DAZZL1:`) that fits ~25–40 friends
 * inside a single QR code or shareable text block.
 * Covers `Dazz Wazzit!`, `A/B & ABX`, `dazu!`, and `dazhu` scores with CRDT max-merge.
 */
data class LeaderboardPackEntry(
    val handle: String,
    val totalMinutes: Int = 0,
    val streakDays: Int = 0,
    val losslessPct: Int = 0,
    val abxBestPct: Int = 0,
    val abxXp: Int = 0,
    val dazuHighScore: Int = 0,
    val dazhuHighScore: Int = 0,
)

object LeaderboardPackCodec {
    private const val PREFIX = "DAZZL1:"
    private const val MAX_ENTRIES = 40

    fun encode(entries: List<LeaderboardPackEntry>): String {
        val arr = JSONArray()
        entries.take(MAX_ENTRIES).forEach { e ->
            arr.put(
                JSONObject()
                    .put("h", e.handle.take(20).ifBlank { "Listener" })
                    .put("m", e.totalMinutes.coerceAtLeast(0))
                    .put("s", e.streakDays.coerceAtLeast(0))
                    .put("l", e.losslessPct.coerceIn(0, 100))
                    .put("x", e.abxBestPct.coerceIn(0, 100))
                    .put("p", e.abxXp.coerceAtLeast(0))
                    .put("o", e.dazuHighScore.coerceAtLeast(0))
                    .put("g", e.dazhuHighScore.coerceAtLeast(0)),
            )
        }
        val rawBytes = arr.toString().toByteArray(Charsets.UTF_8)
        val compressed = deflate(rawBytes)
        val b64 = Base64.encodeToString(compressed, Base64.NO_WRAP or Base64.URL_SAFE)
        return "$PREFIX$b64"
    }

    fun decode(raw: String): List<LeaderboardPackEntry> {
        val cleaned = raw.trim()
        if (!cleaned.startsWith(PREFIX, ignoreCase = true)) return emptyList()
        val payload = cleaned.substring(PREFIX.length).trim()
        if (payload.isEmpty()) return emptyList()
        return runCatching {
            val compressed = Base64.decode(payload, Base64.NO_WRAP or Base64.URL_SAFE)
            val json = String(inflate(compressed), Charsets.UTF_8)
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length().coerceAtMost(MAX_ENTRIES)) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        LeaderboardPackEntry(
                            handle = o.optString("h", "Friend").take(20).ifBlank { "Friend" },
                            totalMinutes = o.optInt("m", 0).coerceAtLeast(0),
                            streakDays = o.optInt("s", 0).coerceAtLeast(0),
                            losslessPct = o.optInt("l", 0).coerceIn(0, 100),
                            abxBestPct = o.optInt("x", 0).coerceIn(0, 100),
                            abxXp = o.optInt("p", 0).coerceAtLeast(0),
                            dazuHighScore = o.optInt("o", 0).coerceAtLeast(0),
                            dazhuHighScore = o.optInt("g", 0).coerceAtLeast(0),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Order-independent CRDT merge keeping the highest verified score per normalized handle.
     */
    fun merge(
        existing: List<LeaderboardPackEntry>,
        incoming: List<LeaderboardPackEntry>,
    ): List<LeaderboardPackEntry> {
        val byHandle = LinkedHashMap<String, LeaderboardPackEntry>()
        (existing + incoming).forEach { entry ->
            val key = entry.handle.trim().lowercase().ifBlank { "friend" }
            val prev = byHandle[key]
            byHandle[key] = if (prev == null) {
                entry
            } else {
                LeaderboardPackEntry(
                    handle = prev.handle,
                    totalMinutes = maxOf(prev.totalMinutes, entry.totalMinutes),
                    streakDays = maxOf(prev.streakDays, entry.streakDays),
                    losslessPct = maxOf(prev.losslessPct, entry.losslessPct),
                    abxBestPct = maxOf(prev.abxBestPct, entry.abxBestPct),
                    abxXp = maxOf(prev.abxXp, entry.abxXp),
                    dazuHighScore = maxOf(prev.dazuHighScore, entry.dazuHighScore),
                    dazhuHighScore = maxOf(prev.dazhuHighScore, entry.dazhuHighScore),
                )
            }
        }
        return byHandle.values.take(MAX_ENTRIES)
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            out.write(buf, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun inflate(input: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(input)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!inflater.finished() && out.size() < 64_000) {
            val count = inflater.inflate(buf)
            if (count == 0) break
            out.write(buf, 0, count)
        }
        inflater.end()
        return out.toByteArray()
    }
}
