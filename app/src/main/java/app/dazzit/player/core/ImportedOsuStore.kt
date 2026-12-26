package app.dazzit.player.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class StoredOsuStoryboard(
    val storyboardTexts: Map<String, String>,
    val assetDir: File,
    val assetFilesByLowerPath: Map<String, File>,
) {
    /**
     * Resolves a storyboard image path safely inside [assetDir] (case-insensitive, with
     * extensionless stem fallback and canonical containment check).
     */
    fun resolveAsset(relativePath: String): File? {
        val safe = OsuBeatmapImporter.normalizeSafeRelativePath(relativePath) ?: return null
        val lower = safe.lowercase()
        val candidate = assetFilesByLowerPath[lower]
            ?: run {
                val stem = lower.substringBeforeLast('.', lower)
                assetFilesByLowerPath.entries.firstOrNull { (k, _) ->
                    k.substringBeforeLast('.', k) == stem
                }?.value
            }
            ?: return null
        val rootCanonical = runCatching { assetDir.canonicalFile }.getOrNull() ?: return null
        val fileCanonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        if (!fileCanonical.path.startsWith(rootCanonical.path + File.separator) || !fileCanonical.isFile) {
            return null
        }
        return fileCanonical
    }
}

/**
 * Persists parsed `.osu` / `.osz` beatmaps and associated `.osb` storyboard scripts/assets locally
 * in app-private storage so `dazu!` can load and render imported maps cleanly.
 */
object ImportedOsuStore {
    private const val DIR_NAME = "imported_osu_maps"
    private const val SCRIPTS_SUBDIR = "scripts"
    private const val ASSETS_SUBDIR = "assets"

    internal fun normalizeKey(title: String, artist: String): String =
        "${artist.lowercase().trim()}__${title.lowercase().trim()}"
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(64)
            .ifBlank { "default_map" }

    private fun rootDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun fileFor(context: Context, title: String, artist: String): File =
        File(rootDir(context), "${normalizeKey(title, artist)}.json")

    private fun storyboardDirFor(baseDir: File, key: String): File =
        File(baseDir, "${key}_sb")

    private fun safeChildFile(baseDir: File, relativePath: String): File? {
        val safe = OsuBeatmapImporter.normalizeSafeRelativePath(relativePath) ?: return null
        val baseCanonical = runCatching { baseDir.canonicalFile }.getOrNull() ?: return null
        val target = File(baseCanonical, safe)
        val targetCanonical = runCatching { target.canonicalFile }.getOrNull() ?: return null
        if (!targetCanonical.path.startsWith(baseCanonical.path + File.separator)) return null
        return targetCanonical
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

    /**
     * Saves every beatmap in [pkg] plus its bounded `.osb`/events scripts and referenced image assets.
     */
    fun savePackage(context: Context, pkg: ImportedOszPackage) {
        val baseDir = rootDir(context)
        val savedKeys = LinkedHashSet<String>()
        pkg.maps.forEach { map ->
            save(context, map)
            savedKeys.add(normalizeKey(map.title, map.artist))
        }
        if (pkg.storyboardTexts.isNotEmpty() && savedKeys.isNotEmpty()) {
            savedKeys.forEach { key ->
                saveStoryboardForKey(baseDir, key, pkg.storyboardTexts, pkg.assets)
            }
        }
    }

    internal fun saveStoryboardForKey(
        baseDir: File,
        key: String,
        storyboardTexts: Map<String, String>,
        assets: Map<String, ByteArray>,
    ) {
        val sbDir = storyboardDirFor(baseDir, key)
        if (sbDir.exists()) sbDir.deleteRecursively()
        val scriptsDir = File(sbDir, SCRIPTS_SUBDIR).apply { mkdirs() }
        val assetsDir = File(sbDir, ASSETS_SUBDIR).apply { mkdirs() }

        storyboardTexts.forEach { (rawPath, content) ->
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (bytes.size > OsuBeatmapImporter.MAX_TEXT_BYTES) return@forEach
            val dest = safeChildFile(scriptsDir, rawPath) ?: return@forEach
            dest.parentFile?.mkdirs()
            dest.writeBytes(bytes)
        }

        var count = 0
        var totalBytes = 0
        for ((rawPath, bytes) in assets) {
            if (count >= OsuBeatmapImporter.MAX_ASSET_COUNT) break
            if (bytes.isEmpty() || bytes.size > OsuBeatmapImporter.MAX_SINGLE_ASSET_BYTES) continue
            if (totalBytes + bytes.size > OsuBeatmapImporter.MAX_TOTAL_ASSET_BYTES) continue
            val safe = OsuBeatmapImporter.normalizeSafeRelativePath(rawPath) ?: continue
            if (!OsuBeatmapImporter.isAllowedAssetExtension(safe)) continue
            val dest = safeChildFile(assetsDir, safe) ?: continue
            dest.parentFile?.mkdirs()
            dest.writeBytes(bytes)
            count++
            totalBytes += bytes.size
        }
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

    fun loadStoryboardForTrack(context: Context, title: String, artist: String): StoredOsuStoryboard? =
        loadStoryboardFromDir(storyboardDirFor(rootDir(context), normalizeKey(title, artist)))

    internal fun loadStoryboardFromDir(sbDir: File): StoredOsuStoryboard? {
        if (!sbDir.isDirectory) return null
        val scriptsDir = File(sbDir, SCRIPTS_SUBDIR)
        val assetsDir = File(sbDir, ASSETS_SUBDIR)
        val texts = LinkedHashMap<String, String>()
        if (scriptsDir.isDirectory) {
            val rootCanonical = runCatching { scriptsDir.canonicalFile }.getOrNull()
            if (rootCanonical != null) {
                val prefix = rootCanonical.path + File.separator
                scriptsDir.walkTopDown().maxDepth(6).filter { it.isFile }.forEach { f ->
                    val canon = runCatching { f.canonicalFile }.getOrNull() ?: return@forEach
                    if (!canon.path.startsWith(prefix)) return@forEach
                    if (canon.length() > OsuBeatmapImporter.MAX_TEXT_BYTES) return@forEach
                    val rel = OsuBeatmapImporter.normalizeSafeRelativePath(canon.path.removePrefix(prefix)) ?: return@forEach
                    runCatching { canon.readText(Charsets.UTF_8) }.getOrNull()?.let { texts[rel] = it }
                }
            }
        }
        if (texts.isEmpty()) return null

        val assetIndex = LinkedHashMap<String, File>()
        if (assetsDir.isDirectory) {
            val rootCanonical = runCatching { assetsDir.canonicalFile }.getOrNull()
            if (rootCanonical != null) {
                val prefix = rootCanonical.path + File.separator
                assetsDir.walkTopDown().maxDepth(6).filter { it.isFile }.forEach { f ->
                    val canon = runCatching { f.canonicalFile }.getOrNull() ?: return@forEach
                    if (!canon.path.startsWith(prefix)) return@forEach
                    val rel = OsuBeatmapImporter.normalizeSafeRelativePath(canon.path.removePrefix(prefix)) ?: return@forEach
                    if (!OsuBeatmapImporter.isAllowedAssetExtension(rel)) return@forEach
                    assetIndex[rel.lowercase()] = canon
                }
            }
        }
        return StoredOsuStoryboard(
            storyboardTexts = texts,
            assetDir = assetsDir,
            assetFilesByLowerPath = assetIndex,
        )
    }

    fun listSavedCount(context: Context): Int =
        File(context.filesDir, DIR_NAME).listFiles()?.count { it.extension == "json" } ?: 0
}
