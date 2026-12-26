package app.dazzit.player.core

import java.io.ByteArrayOutputStream
import java.io.File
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

data class ImportedOszPackage(
    val maps: List<ImportedBeatmap>,
    val storyboardTexts: Map<String, String> = emptyMap(),
    val assets: Map<String, ByteArray> = emptyMap(),
)

/**
 * Clean-room parser for plain-text .osu beatmap files, .osb storyboards, and .osz archives.
 */
object OsuBeatmapImporter {
    const val MAX_TEXT_BYTES = 2 * 1024 * 1024
    const val MAX_SINGLE_ASSET_BYTES = 4 * 1024 * 1024
    const val MAX_TOTAL_ASSET_BYTES = 16 * 1024 * 1024
    const val MAX_ASSET_COUNT = 128
    private const val MAX_FOLDER_DEPTH = 4
    private const val MAX_FOLDER_FILES = 1024
    private const val MAX_ANIMATION_FRAMES = 256
    private const val MAX_PATH_LENGTH = 240
    private val ALLOWED_ASSET_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp")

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

    /**
     * Normalizes a relative archive/storyboard asset path using forward slashes and rejects
     * traversal segments, absolute paths, drive letters, NUL/control chars, and oversized paths.
     */
    fun normalizeSafeRelativePath(raw: String): String? {
        val cleaned = raw.trim().removeSurrounding("\"").trim().replace('\\', '/')
        if (cleaned.isEmpty() || cleaned.length > MAX_PATH_LENGTH) return null
        if (cleaned.startsWith('/') || cleaned.startsWith('~') || cleaned.contains('\u0000') || cleaned.contains(':')) {
            return null
        }
        val parts = ArrayList<String>()
        for (segment in cleaned.split('/')) {
            if (segment.isEmpty() || segment == ".") continue
            if (segment == "..") return null
            if (segment.any { it.code < 0x20 }) return null
            parts.add(segment)
        }
        if (parts.isEmpty()) return null
        return parts.joinToString("/")
    }

    internal fun isAllowedAssetExtension(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in ALLOWED_ASSET_EXTENSIONS
    }

    internal fun parseOsuEventsSection(text: String): String? {
        val kept = StringBuilder()
        var section = ""
        var hasContent = false
        text.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed
                if (section.equals("[Events]", ignoreCase = true) || section.equals("[Variables]", ignoreCase = true)) {
                    kept.append(section).append('\n')
                }
                return@forEach
            }
            if (trimmed.isEmpty() || trimmed.startsWith("//")) return@forEach
            if (section.equals("[Variables]", ignoreCase = true)) {
                kept.append(rawLine.trimEnd('\r')).append('\n')
            } else if (section.equals("[Events]", ignoreCase = true)) {
                kept.append(rawLine.trimEnd('\r')).append('\n')
                if (
                    trimmed.startsWith("Sprite,", ignoreCase = true) ||
                    trimmed.startsWith("Animation,", ignoreCase = true) ||
                    trimmed.startsWith("4,") ||
                    trimmed.startsWith("6,") ||
                    trimmed.startsWith("0,")
                ) {
                    hasContent = true
                }
            }
        }
        return if (hasContent) kept.toString() else null
    }

    private data class StoryboardAssetRefs(
        val exactLower: Set<String>,
        val stemsLower: Set<String>,
    ) {
        fun matches(normalizedPath: String): Boolean {
            val lower = normalizedPath.lowercase()
            if (lower in exactLower) return true
            val stem = lower.substringBeforeLast('.', lower)
            return stem in stemsLower
        }
    }

    private fun extractAssetRefs(texts: Collection<String>): StoryboardAssetRefs {
        val exact = HashSet<String>()
        val stems = HashSet<String>()
        fun addRef(path: String) {
            val safe = normalizeSafeRelativePath(path) ?: return
            val lower = safe.lowercase()
            if (lower.substringAfterLast('.', "") in ALLOWED_ASSET_EXTENSIONS) {
                exact.add(lower)
            } else if (!lower.substringAfterLast('/').contains('.')) {
                stems.add(lower)
            }
        }

        for (text in texts) {
            val sb = runCatching { OsuStoryboard.parseOsb(text) }.getOrNull() ?: continue
            sb.background?.filePath?.let(::addRef)
            for (sprite in sb.sprites) {
                val safeBase = normalizeSafeRelativePath(sprite.filePath) ?: continue
                addRef(safeBase)
                if (sprite.isAnimation) {
                    val count = sprite.frameCount.coerceIn(1, MAX_ANIMATION_FRAMES)
                    val dot = safeBase.lastIndexOf('.')
                    val slash = safeBase.lastIndexOf('/')
                    val hasExt = dot > slash
                    val prefix = if (hasExt) safeBase.substring(0, dot) else safeBase
                    val ext = if (hasExt) safeBase.substring(dot) else ""
                    for (i in 0 until count) {
                        addRef("$prefix$i$ext")
                    }
                }
            }
        }
        return StoryboardAssetRefs(exact, stems)
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
        if (maxBytes <= 0) return null
        val out = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    fun parseOszArchive(stream: InputStream): List<ImportedBeatmap> {
        val maps = mutableListOf<ImportedBeatmap>()
        ZipInputStream(stream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val safeName = normalizeSafeRelativePath(entry.name)
                    if (safeName != null && safeName.endsWith(".osu", ignoreCase = true)) {
                        val bytes = readBoundedBytes(zis, MAX_TEXT_BYTES)
                        if (bytes != null) {
                            val parsed = parseOsuText(bytes.toString(Charsets.UTF_8))
                            if (parsed.objects.isNotEmpty()) {
                                maps.add(parsed)
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return maps
    }

    /**
     * Parses a `.osz` zip archive preserving beatmaps, `.osb` scripts, inline `.osu` `[Events]`
     * storyboard lines, and referenced storyboard image assets within strict size/count bounds.
     */
    fun parseOszPackage(stream: InputStream): ImportedOszPackage {
        val maps = mutableListOf<ImportedBeatmap>()
        val storyboardTexts = LinkedHashMap<String, String>()
        val candidateAssets = LinkedHashMap<String, ByteArray>()
        var totalAssetBytes = 0

        ZipInputStream(stream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val safePath = normalizeSafeRelativePath(entry.name)
                    if (safePath != null) {
                        when {
                            safePath.endsWith(".osu", ignoreCase = true) -> {
                                val bytes = readBoundedBytes(zis, MAX_TEXT_BYTES)
                                if (bytes != null) {
                                    val text = bytes.toString(Charsets.UTF_8)
                                    val parsed = parseOsuText(text)
                                    if (parsed.objects.isNotEmpty()) {
                                        maps.add(parsed)
                                    }
                                    parseOsuEventsSection(text)?.let { events ->
                                        storyboardTexts[safePath] = events
                                    }
                                }
                            }
                            safePath.endsWith(".osb", ignoreCase = true) -> {
                                val bytes = readBoundedBytes(zis, MAX_TEXT_BYTES)
                                if (bytes != null) {
                                    storyboardTexts[safePath] = bytes.toString(Charsets.UTF_8)
                                }
                            }
                            isAllowedAssetExtension(safePath) -> {
                                val remaining = MAX_TOTAL_ASSET_BYTES - totalAssetBytes
                                if (candidateAssets.size < MAX_ASSET_COUNT && remaining > 0) {
                                    val cap = minOf(MAX_SINGLE_ASSET_BYTES, remaining)
                                    val bytes = readBoundedBytes(zis, cap)
                                    if (bytes != null && bytes.isNotEmpty()) {
                                        candidateAssets[safePath] = bytes
                                        totalAssetBytes += bytes.size
                                    }
                                }
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val refs = extractAssetRefs(storyboardTexts.values)
        val keptAssets = candidateAssets.filterKeys { refs.matches(it) }
        return ImportedOszPackage(
            maps = maps,
            storyboardTexts = storyboardTexts,
            assets = keptAssets,
        )
    }

    /**
     * Imports a local beatmap folder, preserving `.osu` beatmaps, `.osb` scripts, inline `[Events]`,
     * and referenced storyboard image assets with symlink/traversal checks and size bounds.
     */
    fun importBeatmapFolder(folder: File): ImportedOszPackage {
        if (!folder.isDirectory) return ImportedOszPackage(emptyList())
        val canonicalRoot = runCatching { folder.canonicalFile }.getOrNull() ?: return ImportedOszPackage(emptyList())
        val rootPrefix = canonicalRoot.path + File.separator

        val maps = mutableListOf<ImportedBeatmap>()
        val storyboardTexts = LinkedHashMap<String, String>()
        val candidateAssets = LinkedHashMap<String, File>()
        var visited = 0

        fun walk(dir: File, depth: Int) {
            if (depth > MAX_FOLDER_DEPTH || visited >= MAX_FOLDER_FILES) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (visited >= MAX_FOLDER_FILES) return
                visited++
                val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (!canonical.path.startsWith(rootPrefix)) continue
                if (canonical.isDirectory) {
                    walk(canonical, depth + 1)
                } else if (canonical.isFile) {
                    val relRaw = canonical.path.removePrefix(rootPrefix)
                    val safePath = normalizeSafeRelativePath(relRaw) ?: continue
                    when {
                        safePath.endsWith(".osu", ignoreCase = true) -> {
                            val bytes = canonical.inputStream().use { readBoundedBytes(it, MAX_TEXT_BYTES) } ?: continue
                            val text = bytes.toString(Charsets.UTF_8)
                            val parsed = parseOsuText(text)
                            if (parsed.objects.isNotEmpty()) {
                                maps.add(parsed)
                            }
                            parseOsuEventsSection(text)?.let { events ->
                                storyboardTexts[safePath] = events
                            }
                        }
                        safePath.endsWith(".osb", ignoreCase = true) -> {
                            val bytes = canonical.inputStream().use { readBoundedBytes(it, MAX_TEXT_BYTES) } ?: continue
                            storyboardTexts[safePath] = bytes.toString(Charsets.UTF_8)
                        }
                        isAllowedAssetExtension(safePath) -> {
                            candidateAssets[safePath] = canonical
                        }
                    }
                }
            }
        }

        walk(canonicalRoot, 0)

        val refs = extractAssetRefs(storyboardTexts.values)
        val keptAssets = LinkedHashMap<String, ByteArray>()
        var totalAssetBytes = 0
        for ((safePath, file) in candidateAssets) {
            if (!refs.matches(safePath)) continue
            if (keptAssets.size >= MAX_ASSET_COUNT) break
            val remaining = MAX_TOTAL_ASSET_BYTES - totalAssetBytes
            if (remaining <= 0) break
            val cap = minOf(MAX_SINGLE_ASSET_BYTES, remaining)
            val bytes = runCatching { file.inputStream().use { readBoundedBytes(it, cap) } }.getOrNull() ?: continue
            if (bytes.isNotEmpty()) {
                keptAssets[safePath] = bytes
                totalAssetBytes += bytes.size
            }
        }

        return ImportedOszPackage(
            maps = maps,
            storyboardTexts = storyboardTexts,
            assets = keptAssets,
        )
    }
}
