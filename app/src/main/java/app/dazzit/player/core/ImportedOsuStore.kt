package app.dazzit.player.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persists parsed `.osu` / `.osz` beatmaps locally in app-private storage so `dazu!`
 * can actually load and play imported maps instead of discarding them after import.
 */
object ImportedOsuStore {
    private const val DIR_NAME = "imported_osu_maps"

    private fun normalizeKey(title: String, artist: String): String =
        "${artist.lowercase().trim()}__${title.lowercase().trim()}"
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(64)
            .ifBlank { "default_map" }

    private fun fileFor(context: Context, title: String, artist: String): File {
        val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
        return File(dir, "${normalizeKey(title, artist)}.json")
    }

    fun save(context: Context, map: ImportedBeatmap) {
        val obj = JSONObject()
            .put("title", map.title)
            .put("artist", map.artist)
            .put("version", map.version)
            .put("ar", map.approachRate.toDouble())
            .put("cs", map.circleSize.toDouble())
            .put("od", map.overallDifficulty.toDouble())
        val arr = JSONArray()
        map.objects.forEach { o ->
            arr.put(
                JSONObject()
                    .put("x", o.x.toDouble())
                    .put("y", o.y.toDouble())
                    .put("t", o.timeMs)
                    .put("s", o.isSlider)
                    .put("p", o.isSpinner)
                    .put("e", o.endTimeMs),
            )
        }
        obj.put("objects", arr)
        fileFor(context, map.title, map.artist).writeText(obj.toString())
    }

    fun loadForTrack(context: Context, title: String, artist: String): ImportedBeatmap? {
        val file = fileFor(context, title, artist)
        if (!file.exists()) return null
        return runCatching {
            val obj = JSONObject(file.readText())
            val arr = obj.optJSONArray("objects") ?: JSONArray()
            val objects = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ImportedBeatmapObject(
                            x = o.optDouble("x", 0.5).toFloat(),
                            y = o.optDouble("y", 0.5).toFloat(),
                            timeMs = o.optLong("t", 0L),
                            isSlider = o.optBoolean("s", false),
                            isSpinner = o.optBoolean("p", false),
                            endTimeMs = o.optLong("e", 0L),
                        ),
                    )
                }
            }
            ImportedBeatmap(
                title = obj.optString("title", title),
                artist = obj.optString("artist", artist),
                version = obj.optString("version", "Imported"),
                approachRate = obj.optDouble("ar", 8.5).toFloat(),
                circleSize = obj.optDouble("cs", 4.0).toFloat(),
                overallDifficulty = obj.optDouble("od", 7.0).toFloat(),
                objects = objects,
            )
        }.getOrNull()
    }

    fun listSavedCount(context: Context): Int =
        File(context.filesDir, DIR_NAME).listFiles()?.count { it.extension == "json" } ?: 0
}
