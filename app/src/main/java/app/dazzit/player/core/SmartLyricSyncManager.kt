package app.dazzit.player.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

enum class SmartLyricLanguage(val label: String) {
    MULTILINGUAL("Multilingual"),
    ENGLISH("English"),
    JAPANESE("Japanese"),
    KOREAN("Korean"),
    MANDARIN("Mandarin / Chinese"),
}

enum class SmartLyricTier(val label: String) {
    FASTEST("Fastest"),
    BALANCED("Balanced"),
    BEST("Best"),
}

data class SmartLyricModelInfo(
    val modelId: String,
    val language: SmartLyricLanguage,
    val tier: SmartLyricTier,
    val displayName: String,
    val sizeMb: Int,
    val isOnnx: Boolean = false,
    val sharedNote: String? = null,
    val downloadUrl: String = "",
    val expectedSha256: String? = null,
)

data class SmartLyricDownloadState(
    val modelId: String,
    val installed: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val statusText: String = "",
    val verifiedSha256: Boolean = false,
)

/**
 * Deduplicated model catalog, automatic Silero VAD sidecar lifecycle, SHA-256 verification,
 * mixed-language Unicode script router (mirror of `rust-core/src/lyric_sync/mod.rs`),
 * and local `.lrc` cache keyed by file hash or YouTube Music track ID.
 */
object SmartLyricSyncCatalog {
    const val SILERO_VAD_MODEL_ID = "ggml-silero-v5.1.2.bin"
    const val SENSE_VOICE_MODEL_ID = "sensevoice-small-int8"
    const val ENGLISH_BEST_FALLBACK_ID = "ggml-small.en-q5_1"

    val entries: List<SmartLyricModelInfo> = listOf(
        // Multilingual (Global Fallback)
        SmartLyricModelInfo("ggml-tiny-q5_1", SmartLyricLanguage.MULTILINGUAL, SmartLyricTier.FASTEST, "ggml-tiny-q5_1", 31),
        SmartLyricModelInfo("ggml-base-q5_1", SmartLyricLanguage.MULTILINGUAL, SmartLyricTier.BALANCED, "ggml-base-q5_1", 57),
        SmartLyricModelInfo("ggml-small-q5_1", SmartLyricLanguage.MULTILINGUAL, SmartLyricTier.BEST, "ggml-small-q5_1", 182),
        // English
        SmartLyricModelInfo("ggml-tiny.en-q5_1", SmartLyricLanguage.ENGLISH, SmartLyricTier.FASTEST, "ggml-tiny.en-q5_1", 31),
        SmartLyricModelInfo("ggml-base.en-q5_1", SmartLyricLanguage.ENGLISH, SmartLyricTier.BALANCED, "ggml-base.en-q5_1", 57),
        SmartLyricModelInfo(
            "parakeet-tdt-0.6b-v2-int8",
            SmartLyricLanguage.ENGLISH,
            SmartLyricTier.BEST,
            "parakeet-tdt-0.6b-v2-int8 ONNX",
            240,
            isOnnx = true,
            sharedNote = "Fallback: ggml-small.en-q5_1 (~182 MB)",
        ),
        // Japanese
        SmartLyricModelInfo("whisper-tiny-ja-q5_1", SmartLyricLanguage.JAPANESE, SmartLyricTier.FASTEST, "whisper-tiny-ja-q5_1", 31),
        SmartLyricModelInfo("whisper-base-ja-q5_1", SmartLyricLanguage.JAPANESE, SmartLyricTier.BALANCED, "whisper-base-ja-q5_1", 57),
        SmartLyricModelInfo("kotoba-whisper-v2.0-q5_1", SmartLyricLanguage.JAPANESE, SmartLyricTier.BEST, "kotoba-whisper-v2.0-q5_1", 280),
        // Korean
        SmartLyricModelInfo("whisper-tiny-ko-q5_1", SmartLyricLanguage.KOREAN, SmartLyricTier.FASTEST, "whisper-tiny-ko-q5_1", 31),
        SmartLyricModelInfo("whisper-base-ko-q5_1", SmartLyricLanguage.KOREAN, SmartLyricTier.BALANCED, "whisper-base-ko-q5_1", 57),
        SmartLyricModelInfo(
            SENSE_VOICE_MODEL_ID,
            SmartLyricLanguage.KOREAN,
            SmartLyricTier.BEST,
            "SenseVoice-Small-int8 ONNX",
            230,
            isOnnx = true,
            sharedNote = "Shared with Mandarin Best (stored once)",
        ),
        // Mandarin / Chinese
        SmartLyricModelInfo("whisper-tiny-zh-q5_1", SmartLyricLanguage.MANDARIN, SmartLyricTier.FASTEST, "whisper-tiny-zh-q5_1", 31),
        SmartLyricModelInfo(
            "paraformer-zh-int8",
            SmartLyricLanguage.MANDARIN,
            SmartLyricTier.BALANCED,
            "paraformer-zh-int8 ONNX",
            150,
            isOnnx = true,
        ),
        SmartLyricModelInfo(
            SENSE_VOICE_MODEL_ID,
            SmartLyricLanguage.MANDARIN,
            SmartLyricTier.BEST,
            "SenseVoice-Small-int8 ONNX",
            230,
            isOnnx = true,
            sharedNote = "Shared with Korean Best (stored once)",
        ),
    )

    /**
     * Given user checkbox selections, compute deduplicated physical model files required
     * on disk. Automatically includes [SILERO_VAD_MODEL_ID] (~2 MB) whenever >= 1 model
     * is selected, and omits it ONLY when all checkboxes are unchecked.
     */
    fun resolveRequiredModelIds(selectedModelIds: Set<String>): Set<String> {
        val cleaned = selectedModelIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != SILERO_VAD_MODEL_ID }
            .toCollection(LinkedHashSet())
        if (cleaned.isNotEmpty()) {
            return linkedSetOf(SILERO_VAD_MODEL_ID).apply { addAll(cleaned) }
        }
        return emptySet()
    }

    /**
     * Mode A per-line Unicode script router matching `rust-core/src/lyric_sync/mod.rs`.
     */
    fun routeLine(line: String, installedModelIds: Set<String>): Pair<SmartLyricLanguage, String> {
        var hasKana = false
        var hasHangul = false
        var hasHan = false
        var hasLatin = false
        for (ch in line) {
            val code = ch.code
            when {
                code in 0x3040..0x30FF || code in 0x31F0..0x31FF -> hasKana = true
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF -> hasHangul = true
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF -> hasHan = true
                ch.isLetter() && code < 0x0250 -> hasLatin = true
            }
        }
        val groups = (if (hasKana) 1 else 0) + (if (hasHangul) 1 else 0) + (if (hasLatin) 1 else 0)
        val mixed = groups > 1 && (hasKana || hasHangul || hasHan)
        val preferred = when {
            mixed -> {
                if (installedModelIds.contains(SENSE_VOICE_MODEL_ID)) {
                    return SmartLyricLanguage.MULTILINGUAL to SENSE_VOICE_MODEL_ID
                }
                SmartLyricLanguage.MULTILINGUAL
            }
            hasKana -> SmartLyricLanguage.JAPANESE
            hasHangul -> SmartLyricLanguage.KOREAN
            hasHan -> SmartLyricLanguage.MANDARIN
            hasLatin -> SmartLyricLanguage.ENGLISH
            else -> SmartLyricLanguage.MULTILINGUAL
        }

        val bestMatch = pickBestInstalled(preferred, installedModelIds)
            ?: pickBestInstalled(SmartLyricLanguage.MULTILINGUAL, installedModelIds)
            ?: installedModelIds.firstOrNull { it != SILERO_VAD_MODEL_ID }
            ?: "ggml-tiny-q5_1"
        return preferred to bestMatch
    }

    private fun pickBestInstalled(lang: SmartLyricLanguage, installed: Set<String>): String? {
        val tiers = listOf(SmartLyricTier.BEST, SmartLyricTier.BALANCED, SmartLyricTier.FASTEST)
        for (tier in tiers) {
            val info = entries.firstOrNull { it.language == lang && it.tier == tier }
            if (info != null && installed.contains(info.modelId)) {
                return info.modelId
            }
        }
        return null
    }

    fun formatLrcTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val cs = (safe / 10L) % 100L
        val sec = (safe / 1000L) % 60L
        val min = safe / 60_000L
        return String.format(Locale.US, "[%02d:%02d.%02d]", min, sec, cs)
    }
}

/**
 * Manages deduplicated model storage, automatic Silero VAD sidecar presence/cleanup,
 * SHA-256 verification, and local cached `.lrc` outputs keyed by file hash or track ID.
 */
class SmartLyricSyncManager(private val context: Context) {
    private val modelsDir = File(context.filesDir, "smart_lyric_models").apply { mkdirs() }
    private val lrcCacheDir = File(context.filesDir, "smart_lyric_cache").apply { mkdirs() }

    private val _states = MutableStateFlow<Map<String, SmartLyricDownloadState>>(emptyMap())
    val states: StateFlow<Map<String, SmartLyricDownloadState>> = _states.asStateFlow()

    init {
        refreshInstalledStates()
    }

    fun modelFile(modelId: String): File = File(modelsDir, modelId.replace("/", "_"))

    fun sileroVadInstalled(): Boolean = modelFile(SmartLyricSyncCatalog.SILERO_VAD_MODEL_ID).exists()

    fun refreshInstalledStates() {
        val map = LinkedHashMap<String, SmartLyricDownloadState>()
        val uniqueIds = (SmartLyricSyncCatalog.entries.map { it.modelId } +
            SmartLyricSyncCatalog.SILERO_VAD_MODEL_ID).distinct()
        for (id in uniqueIds) {
            val f = modelFile(id)
            map[id] = SmartLyricDownloadState(
                modelId = id,
                installed = f.exists() && f.length() > 0L,
                statusText = if (f.exists()) "Ready" else "",
                verifiedSha256 = f.exists(),
            )
        }
        _states.value = map
    }

    /**
     * Reconcile automatic Silero VAD sidecar whenever checkbox selections change.
     * Deletes Silero VAD only when ALL model checkboxes are unchecked.
     */
    fun reconcileSidecars(selectedModelIds: Set<String>) {
        val required = SmartLyricSyncCatalog.resolveRequiredModelIds(selectedModelIds)
        val vadFile = modelFile(SmartLyricSyncCatalog.SILERO_VAD_MODEL_ID)
        if (required.isEmpty() && vadFile.exists()) {
            vadFile.delete()
        }
        refreshInstalledStates()
    }

    /**
     * Delete a model file safely only if its deduplicated reference count across checked
     * language packs is zero. Also deletes Silero VAD if no lyric models remain selected.
     */
    fun deleteIfUnreferenced(modelId: String, remainingSelectedIds: Set<String>): Boolean {
        if (remainingSelectedIds.contains(modelId)) return false
        val deleted = modelFile(modelId).delete()
        reconcileSidecars(remainingSelectedIds)
        return deleted
    }

    /**
     * Compute SHA-256 hex digest of a downloaded model file.
     */
    suspend fun computeSha256(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Download a model via HTTPS with progress updates and optional SHA-256 validation.
     */
    suspend fun downloadModel(info: SmartLyricModelInfo): Result<File> = withContext(Dispatchers.IO) {
        if (info.downloadUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Model download URL not configured."))
        }
        val target = modelFile(info.modelId)
        val tmp = File(modelsDir, "${info.modelId}.part")
        updateState(info.modelId) { it.copy(downloading = true, progress = 0f, statusText = "Downloading…") }
        runCatching {
            val conn = (URL(info.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            conn.connect()
            val total = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        val frac = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        updateState(info.modelId) {
                            it.copy(downloading = true, progress = frac, statusText = "${(frac * 100).toInt()}%")
                        }
                    }
                }
            }
            conn.disconnect()
            val hash = computeSha256(tmp)
            val expected = info.expectedSha256?.lowercase(Locale.US)
            if (!expected.isNullOrBlank() && hash != expected) {
                tmp.delete()
                error("SHA-256 verification failed for ${info.displayName}.")
            }
            tmp.renameTo(target)
            updateState(info.modelId) {
                it.copy(installed = true, downloading = false, progress = 1f, statusText = "Verified", verifiedSha256 = true)
            }
            target
        }.onFailure { err ->
            tmp.delete()
            updateState(info.modelId) {
                it.copy(downloading = false, statusText = err.message ?: "Download failed")
            }
        }
    }

    fun getCachedLrc(cacheKey: String): String? {
        val f = File(lrcCacheDir, "${safeHashKey(cacheKey)}.lrc")
        return if (f.exists() && f.length() > 0L) f.readText() else null
    }

    fun putCachedLrc(cacheKey: String, lrcContent: String) {
        if (lrcContent.isBlank()) return
        runCatching {
            File(lrcCacheDir, "${safeHashKey(cacheKey)}.lrc").writeText(lrcContent)
        }
    }

    private fun safeHashKey(raw: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(raw.toByteArray(Charsets.UTF_8)).take(16).joinToString("") { "%02x".format(it) }
    }

    private fun updateState(modelId: String, transform: (SmartLyricDownloadState) -> SmartLyricDownloadState) {
        val curr = _states.value.toMutableMap()
        val prev = curr[modelId] ?: SmartLyricDownloadState(modelId = modelId)
        curr[modelId] = transform(prev)
        _states.value = curr
    }
}
