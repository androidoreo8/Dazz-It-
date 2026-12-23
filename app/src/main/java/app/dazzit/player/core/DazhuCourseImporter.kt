package app.dazzit.player.core

import android.content.Context
import app.dazzit.player.ui.screens.DazhuFeatureKind
import app.dazzit.player.ui.screens.DazhuLevelElement
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Clean-room open format importer & local store for custom user-authored `dazhu` rhythm-runner courses.
 * Supports plain JSON arrays (`[{"timeMs":2000,"kind":"SPIKE","elevation":0,"widthMs":0},...]`)
 * and CSV rows (`timeMs,kind,elevation,widthMs`).
 * Does NOT decrypt or scrape proprietary third-party level servers.
 */
object DazhuCourseImporter {
    private const val DIR_NAME = "imported_dazhu_courses"

    private fun normalizeKey(title: String, artist: String): String =
        "${artist.lowercase().trim()}__${title.lowercase().trim()}"
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(64)
            .ifBlank { "default_course" }

    fun saveForTrack(context: Context, title: String, artist: String, raw: String): Int {
        val parsed = parseCourse(raw)
        if (parsed.isEmpty()) return 0
        val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
        File(dir, "${normalizeKey(title, artist)}.txt").writeText(raw)
        return parsed.size
    }

    fun loadForTrack(context: Context, title: String, artist: String): List<DazhuLevelElement>? {
        val file = File(File(context.filesDir, DIR_NAME), "${normalizeKey(title, artist)}.txt")
        if (!file.exists()) return null
        return runCatching { parseCourse(file.readText()).takeIf { it.isNotEmpty() } }.getOrNull()
    }

    fun parseCourse(raw: String): List<DazhuLevelElement> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            parseJson(trimmed)
        } else {
            parseCsv(trimmed)
        }.sortedBy { it.timeMs }
    }

    fun parseJson(jsonText: String): List<DazhuLevelElement> {
        val arr = if (jsonText.trimStart().startsWith("[")) {
            JSONArray(jsonText)
        } else {
            JSONObject(jsonText).optJSONArray("elements") ?: JSONArray()
        }
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val kindName = obj.optString("kind", "").uppercase().trim()
                val kind = DazhuFeatureKind.entries.firstOrNull { it.name == kindName } ?: continue
                val timeMs = obj.optLong("timeMs", -1L)
                if (timeMs < 0L) continue
                val elev = obj.optDouble("elevation", obj.optDouble("elevationNorm", 0.0))
                    .toFloat()
                    .coerceIn(0f, 1f)
                val widthMs = obj.optLong("widthMs", 0L).coerceAtLeast(0L)
                add(DazhuLevelElement(id = i, timeMs = timeMs, kind = kind, elevationNorm = elev, widthMs = widthMs))
            }
        }
    }

    fun parseCsv(csvText: String): List<DazhuLevelElement> {
        var nextId = 0
        return buildList {
            csvText.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("timeMs", ignoreCase = true)) return@forEach
                val parts = line.split(',').map { it.trim() }
                if (parts.size < 2) return@forEach
                val timeMs = parts[0].toLongOrNull() ?: return@forEach
                if (timeMs < 0L) return@forEach
                val kind = DazhuFeatureKind.entries.firstOrNull { it.name.equals(parts[1], ignoreCase = true) } ?: return@forEach
                val elev = parts.getOrNull(2)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
                val widthMs = parts.getOrNull(3)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                add(DazhuLevelElement(id = nextId++, timeMs = timeMs, kind = kind, elevationNorm = elev, widthMs = widthMs))
            }
        }
    }
}
