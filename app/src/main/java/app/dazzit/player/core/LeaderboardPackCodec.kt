package app.dazzit.player.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Compact serverless group-leaderboard snapshot (`DAZZL1:` / `DAZZC1:`) with CRDT max-merge.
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
    val izDazzItGrade: String = "—",
)

object LeaderboardPackCodec {
    private const val PREFIX = "DAZZL1:"
    private const val COMPACT_PREFIX = "DAZZC1:"
    private const val B64_FLAGS = Base64.NO_WRAP or Base64.URL_SAFE
    const val QR_MAX_ENTRIES = 100
    const val FILE_MAX_ENTRIES = 5_000

    fun encodeCompactQr(entries: List<LeaderboardPackEntry>): String =
        encodePayload(
            COMPACT_PREFIX,
            entries.take(QR_MAX_ENTRIES).joinToString("\n") { e ->
                val h = e.handle.replace('\t', ' ').replace('\n', ' ').take(20).ifBlank { "Listener" }
                listOf(
                    h,
                    e.totalMinutes.coerceAtLeast(0),
                    e.streakDays.coerceAtLeast(0),
                    e.losslessPct.coerceIn(0, 100),
                    e.abxBestPct.coerceIn(0, 100),
                    e.abxXp.coerceAtLeast(0),
                    e.dazuHighScore.coerceAtLeast(0),
                    e.dazhuHighScore.coerceAtLeast(0),
                ).joinToString("\t")
            },
        )

    fun encode(entries: List<LeaderboardPackEntry>): String {
        val arr = JSONArray()
        entries.take(FILE_MAX_ENTRIES).forEach { e ->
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
        return encodePayload(PREFIX, arr.toString())
    }

    fun decode(raw: String): List<LeaderboardPackEntry> {
        val cleaned = raw.trim()
        decodePayload(cleaned, COMPACT_PREFIX)?.let { csv ->
            return csv.lineSequence()
                .filter { it.isNotBlank() }
                .take(FILE_MAX_ENTRIES)
                .mapNotNull { line ->
                    val p = line.split('\t')
                    if (p.size < 8) null else clampedEntry(
                        p[0],
                        p[1].toIntOrNull() ?: 0,
                        p[2].toIntOrNull() ?: 0,
                        p[3].toIntOrNull() ?: 0,
                        p[4].toIntOrNull() ?: 0,
                        p[5].toIntOrNull() ?: 0,
                        p[6].toIntOrNull() ?: 0,
                        p[7].toIntOrNull() ?: 0,
                    )
                }.toList()
        }
        val json = decodePayload(cleaned, PREFIX) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length().coerceAtMost(FILE_MAX_ENTRIES)).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                clampedEntry(
                    o.optString("h", "Friend"),
                    o.optInt("m", 0),
                    o.optInt("s", 0),
                    o.optInt("l", 0),
                    o.optInt("x", 0),
                    o.optInt("p", 0),
                    o.optInt("o", 0),
                    o.optInt("g", 0),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun merge(
        existing: List<LeaderboardPackEntry>,
        incoming: List<LeaderboardPackEntry>,
    ): List<LeaderboardPackEntry> {
        val byHandle = LinkedHashMap<String, LeaderboardPackEntry>()
        for (entry in existing + incoming) {
            val key = entry.handle.trim().lowercase().ifBlank { "friend" }
            val prev = byHandle[key]
            byHandle[key] = if (prev == null) entry else LeaderboardPackEntry(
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
        return byHandle.values.take(FILE_MAX_ENTRIES)
    }

    private fun clampedEntry(
        handle: String,
        minutes: Int,
        streak: Int,
        lossless: Int,
        abxBest: Int,
        abxXp: Int,
        dazu: Int,
        dazhu: Int,
    ) = LeaderboardPackEntry(
        handle = handle.take(20).ifBlank { "Friend" },
        totalMinutes = minutes.coerceAtLeast(0),
        streakDays = streak.coerceAtLeast(0),
        losslessPct = lossless.coerceIn(0, 100),
        abxBestPct = abxBest.coerceIn(0, 100),
        abxXp = abxXp.coerceAtLeast(0),
        dazuHighScore = dazu.coerceAtLeast(0),
        dazhuHighScore = dazhu.coerceAtLeast(0),
    )

    private fun encodePayload(prefix: String, text: String): String {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        try {
            deflater.setInput(text.toByteArray(Charsets.UTF_8))
            deflater.finish()
            while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        } finally {
            deflater.end()
        }
        return prefix + Base64.encodeToString(out.toByteArray(), B64_FLAGS)
    }

    private fun decodePayload(cleaned: String, prefix: String): String? {
        if (!cleaned.startsWith(prefix, ignoreCase = true)) return null
        val payload = cleaned.substring(prefix.length).trim().ifEmpty { return null }
        return runCatching {
            val inflater = Inflater()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            try {
                inflater.setInput(Base64.decode(payload, B64_FLAGS))
                while (!inflater.finished() && out.size() < 64_000) {
                    val count = inflater.inflate(buf)
                    if (count == 0) break
                    out.write(buf, 0, count)
                }
            } finally {
                inflater.end()
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }.getOrNull()
    }
}
