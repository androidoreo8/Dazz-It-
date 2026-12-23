package app.dazzit.player.core

import java.io.InputStream
import java.util.zip.ZipInputStream

data class ImportedBeatmapObject(
    val x: Float,
    val y: Float,
    val timeMs: Long,
    val isSlider: Boolean,
    val isSpinner: Boolean,
    val endTimeMs: Long,
)

data class ImportedBeatmap(
    val title: String,
    val artist: String,
    val version: String,
    val approachRate: Float,
    val circleSize: Float,
    val overallDifficulty: Float,
    val objects: List<ImportedBeatmapObject>,
)

/**
 * Clean-room parser for plain-text .osu beatmap files and .osz zip archives.
 */
object OsuBeatmapImporter {
    fun parseOsuText(text: String): ImportedBeatmap {
        var section = ""
        var title = "Imported Map"
        var artist = "Unknown"
        var version = "Normal"
        var ar = 8.5f
        var cs = 4.0f
        var od = 7.0f
        val objects = mutableListOf<ImportedBeatmapObject>()

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("//")) return@forEach
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line
                return@forEach
            }
            when (section) {
                "[Metadata]" -> {
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val key = line.substring(0, idx).trim()
                        val value = line.substring(idx + 1).trim()
                        when (key) {
                            "Title" -> if (value.isNotEmpty()) title = value
                            "Artist" -> if (value.isNotEmpty()) artist = value
                            "Version" -> if (value.isNotEmpty()) version = value
                        }
                    }
                }
                "[Difficulty]" -> {
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val key = line.substring(0, idx).trim()
                        val value = line.substring(idx + 1).trim().toFloatOrNull() ?: return@forEach
                        when (key) {
                            "ApproachRate" -> ar = value.coerceIn(0f, 11f)
                            "CircleSize" -> cs = value.coerceIn(0f, 10f)
                            "OverallDifficulty" -> od = value.coerceIn(0f, 10f)
                        }
                    }
                }
                "[HitObjects]" -> {
                    val parts = line.split(',')
                    if (parts.size >= 4) {
                        val x = parts[0].trim().toFloatOrNull() ?: return@forEach
                        val y = parts[1].trim().toFloatOrNull() ?: return@forEach
                        val timeMs = parts[2].trim().toLongOrNull() ?: return@forEach
                        val type = parts[3].trim().toIntOrNull() ?: 1
                        val isSlider = (type and 2) != 0
                        val isSpinner = (type and 8) != 0
                        val endTimeMs = if (isSpinner && parts.size >= 6) {
                            parts[5].trim().toLongOrNull() ?: timeMs
                        } else {
                            timeMs
                        }
                        objects.add(
                            ImportedBeatmapObject(
                                x = x.coerceIn(0f, 512f),
                                y = y.coerceIn(0f, 384f),
                                timeMs = timeMs,
                                isSlider = isSlider,
                                isSpinner = isSpinner,
                                endTimeMs = endTimeMs,
                            ),
                        )
                    }
                }
            }
        }
        return ImportedBeatmap(
            title = title,
            artist = artist,
            version = version,
            approachRate = ar,
            circleSize = cs,
            overallDifficulty = od,
            objects = objects,
        )
    }

    fun parseOszArchive(stream: InputStream): List<ImportedBeatmap> {
        val maps = mutableListOf<ImportedBeatmap>()
        ZipInputStream(stream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".osu", ignoreCase = true)) {
                    val content = zis.bufferedReader(Charsets.UTF_8).readText()
                    val parsed = parseOsuText(content)
                    if (parsed.objects.isNotEmpty()) {
                        maps.add(parsed)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return maps
    }
}
