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
    val izDazzItGrade: String = "—",
)

object LeaderboardPackCodec {
    private const val PREFIX = "DAZZL1:"
    private const val COMPACT_PREFIX = "DAZZC1:"
    /** Single QR keeps a crisp scan density (~100 friends with compact CSV + deflate). */
    const val QR_MAX_ENTRIES = 100
    /** `.dazzl` file / text share comfortably handles thousands of friends (~25 KB / 1,000 friends). */
    const val FILE_MAX_ENTRIES = 5_000
    private const val MAX_ENTRIES = FILE_MAX_ENTRIES

    /** Ultra-compact CSV + deflate format (`DAZZC1:`) ideal for single QR codes (~80–100 friends). */
    fun encodeCompactQr(entries: List<LeaderboardPackEntry>): String {
        val csv = buildString {
            entries.take(QR_MAX_ENTRIES).forEachIndexed { idx, e ->
                if (idx > 0) append('\n')
                val cleanHandle = e.handle.replace('\t', ' ').replace('\n', ' ').take(20).ifBlank { "Listener" }
                append(cleanHandle).append('\t')
                append(e.totalMinutes.coerceAtLeast(0)).append('\t')
                append(e.streakDays.coerceAtLeast(0)).append('\t')
                append(e.losslessPct.coerceIn(0, 100)).append('\t')
                append(e.abxBestPct.coerceIn(0, 100)).append('\t')
                append(e.abxXp.coerceAtLeast(0)).append('\t')
                append(e.dazuHighScore.coerceAtLeast(0)).append('\t')
                append(e.dazhuHighScore.coerceAtLeast(0))
            }
        }
        val compressed = deflate(csv.toByteArray(Charsets.UTF_8))
        val b64 = Base64.encodeToString(compressed, Base64.NO_WRAP or Base64.URL_SAFE)
        return "$COMPACT_PREFIX$b64"
    }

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
        if (cleaned.startsWith(COMPACT_PREFIX, ignoreCase = true)) {
            val payload = cleaned.substring(COMPACT_PREFIX.length).trim()
            if (payload.isEmpty()) return emptyList()
            return runCatching {
                val compressed = Base64.decode(payload, Base64.NO_WRAP or Base64.URL_SAFE)
                val csv = String(inflate(compressed), Charsets.UTF_8)
                csv.lineSequence()
                    .filter { it.isNotBlank() }
                    .take(MAX_ENTRIES)
                    .mapNotNull { line ->
                        val p = line.split('\t')
                        if (p.size < 8) return@mapNotNull null
                        LeaderboardPackEntry(
                            handle = p[0].take(20).ifBlank { "Friend" },
                            totalMinutes = p[1].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            streakDays = p[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            losslessPct = p[3].toIntOrNull()?.coerceIn(0, 100) ?: 0,
                            abxBestPct = p[4].toIntOrNull()?.coerceIn(0, 100) ?: 0,
                            abxXp = p[5].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            dazuHighScore = p[6].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            dazhuHighScore = p[7].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        )
                    }.toList()
            }.getOrDefault(emptyList())
        }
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
