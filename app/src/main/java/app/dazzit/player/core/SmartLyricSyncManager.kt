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
    val sizeBytes: Long = 0L,
)

/**
 * Deduplicated model catalog, automatic Silero VAD sidecar lifecycle, SHA-256 verification,
 * mixed-language Unicode script router (mirror of `rust-core/src/lyric_sync/mod.rs`),
 * and local `.lrc` cache keyed by file hash or YouTube Music track ID.
 */
object SmartLyricSyncCatalog {
    // No engine turns these downloaded models into words yet.
    const val LYRIC_MODELS_AVAILABLE = false

    const val SILERO_VAD_MODEL_ID = "ggml-silero-v5.1.2.bin"
    const val SENSE_VOICE_MODEL_ID = "sensevoice-small-int8"
    const val ENGLISH_BEST_FALLBACK_ID = "ggml-small.en-q5_1"

    const val SILERO_VAD_URL = "https://huggingface.co/ggml-org/whisper-vad/resolve/main/ggml-silero-v5.1.2.bin"

    val entries: List<SmartLyricModelInfo> = listOf(
        // Multilingual (Global Fallback)
        SmartLyricModelInfo(
            "ggml-tiny-q5_1", SmartLyricLanguage.MULTILINGUAL, SmartLyricTier.FASTEST, "ggml-tiny-q5_1", 31,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "ggml-base-q5_1", SmartLyricLanguage.MULTILINGUAL, SmartLyricTier.BALANCED, "ggml-base-q5_1", 57,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "ggml-small-q5_1", SmartLyricLanguage.MULTILINGUAL, SmartLyricTier.BEST, "ggml-small-q5_1", 182,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin",
        ),
        // English
        SmartLyricModelInfo(
            "ggml-tiny.en-q5_1", SmartLyricLanguage.ENGLISH, SmartLyricTier.FASTEST, "ggml-tiny.en-q5_1", 31,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "ggml-base.en-q5_1", SmartLyricLanguage.ENGLISH, SmartLyricTier.BALANCED, "ggml-base.en-q5_1", 57,
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "parakeet-tdt-0.6b-v2-int8",
            SmartLyricLanguage.ENGLISH,
            SmartLyricTier.BEST,
            "ggml-small.en-q5_1 (Parakeet import supported)",
            182,
            isOnnx = false,
            sharedNote = "Downloads ggml-small.en-q5_1 (~182 MB) or import local ONNX",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small.en-q5_1.bin",
        ),
        // Japanese
        SmartLyricModelInfo(
            "whisper-tiny-ja-q5_1", SmartLyricLanguage.JAPANESE, SmartLyricTier.FASTEST, "ggml-tiny-q5_1 (Japanese pack)", 31,
            sharedNote = "Multilingual GGML tiny or import custom JA .bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "whisper-base-ja-q5_1", SmartLyricLanguage.JAPANESE, SmartLyricTier.BALANCED, "ggml-base-q5_1 (Japanese pack)", 57,
            sharedNote = "Multilingual GGML base or import custom JA .bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "kotoba-whisper-v2.0-q5_1", SmartLyricLanguage.JAPANESE, SmartLyricTier.BEST, "kotoba-whisper-v2.0-q5_0", 280,
            downloadUrl = "https://huggingface.co/kotoba-tech/kotoba-whisper-v2.0-ggml/resolve/main/ggml-kotoba-whisper-v2.0-q5_0.bin",
        ),
        // Korean
        SmartLyricModelInfo(
            "whisper-tiny-ko-q5_1", SmartLyricLanguage.KOREAN, SmartLyricTier.FASTEST, "ggml-tiny-q5_1 (Korean pack)", 31,
            sharedNote = "Multilingual GGML tiny or import custom KO .bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "whisper-base-ko-q5_1", SmartLyricLanguage.KOREAN, SmartLyricTier.BALANCED, "ggml-base-q5_1 (Korean pack)", 57,
            sharedNote = "Multilingual GGML base or import custom KO .bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        ),
        SmartLyricModelInfo(
            SENSE_VOICE_MODEL_ID,
            SmartLyricLanguage.KOREAN,
            SmartLyricTier.BEST,
            "SenseVoice-Small-int8 ONNX",
            230,
            isOnnx = true,
            sharedNote = "Shared with Mandarin Best (stored once)",
            downloadUrl = "https://huggingface.co/lovemefan/SenseVoice-onnx/resolve/main/sense-voice-encoder.int8.onnx",
        ),
        // Mandarin / Chinese
        SmartLyricModelInfo(
            "whisper-tiny-zh-q5_1", SmartLyricLanguage.MANDARIN, SmartLyricTier.FASTEST, "ggml-tiny-q5_1 (Mandarin pack)", 31,
            sharedNote = "Multilingual GGML tiny or import custom ZH .bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
        ),
        SmartLyricModelInfo(
            "paraformer-zh-int8",
            SmartLyricLanguage.MANDARIN,
            SmartLyricTier.BALANCED,
            "ggml-base-q5_1 (Paraformer import supported)",
            57,
            isOnnx = false,
            sharedNote = "Downloads ggml-base-q5_1 or import local Paraformer ONNX",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        ),
        SmartLyricModelInfo(
            SENSE_VOICE_MODEL_ID,
            SmartLyricLanguage.MANDARIN,
            SmartLyricTier.BEST,
            "SenseVoice-Small-int8 ONNX",
            230,
            isOnnx = true,
            sharedNote = "Shared with Korean Best (stored once)",
            downloadUrl = "https://huggingface.co/lovemefan/SenseVoice-onnx/resolve/main/sense-voice-encoder.int8.onnx",
        ),
    )

    fun sileroVadInfo(): SmartLyricModelInfo = SmartLyricModelInfo(
        modelId = SILERO_VAD_MODEL_ID,
        language = SmartLyricLanguage.MULTILINGUAL,
        tier = SmartLyricTier.FASTEST,
        displayName = "Silero VAD v5.1.2",
        sizeMb = 2,
        downloadUrl = SILERO_VAD_URL,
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

    const val AUTO_LYRICS_LRC_TAG = "[by:DazzIt-AutoLyrics-v1]"
    /** Conservative intro hold before unsynced or envelope-less Smart Sync lyrics start advancing. */
    const val DEFAULT_VOCAL_INTRO_GUARD_MS = 12_000L

    /** Returns how long non-timestamped / unmeasured lyrics should hold during the opening melody. */
    fun vocalIntroGuardMs(durationMs: Long): Long = when {
        durationMs <= 0L -> DEFAULT_VOCAL_INTRO_GUARD_MS
        durationMs < 45_000L -> (durationMs * 0.12f).toLong().coerceIn(3_000L, 6_000L)
        else -> (durationMs * 0.10f).toLong().coerceIn(DEFAULT_VOCAL_INTRO_GUARD_MS, 25_000L)
    }

    fun tagAutoGeneratedLrc(lrcBody: String, modelId: String? = null): String {
        val header = buildString {
            appendLine(AUTO_LYRICS_LRC_TAG)
            if (!modelId.isNullOrBlank()) appendLine("[re:DazzIt Auto-Lyrics ($modelId)]")
        }
        return if (isAutoGeneratedLrc(lrcBody)) lrcBody else header + lrcBody.trimStart()
    }

    /**
     * Returns true when an `.lrc` payload carries the [AUTO_LYRICS_LRC_TAG] marker,
     * allowing real plain or synced lyrics discovered later to safely replace it.
     */
    fun isAutoGeneratedLrc(rawLrc: String?): Boolean {
        if (rawLrc.isNullOrBlank()) return false
        return rawLrc.contains(AUTO_LYRICS_LRC_TAG, ignoreCase = true)
    }

    private val LRC_TIMESTAMP_REGEX = Regex("""\[\d{1,3}:\d{2}(?:\.\d{1,3})?]""")
    private val LRC_META_TAG_REGEX = Regex("""^\[[a-zA-Z]{2,}:.*]$""")
    private val NOTE_ONLY_CHARS = setOf('♪', '♫', '♩', '♬')

    /**
     * Returns true when an `.lrc` payload contains only music-note placeholder lines (`♪`).
     */
    fun isNoteOnlyLrc(rawLrc: String?): Boolean {
        if (rawLrc.isNullOrBlank()) return false
        var hasNoteLine = false
        for (raw in rawLrc.lineSequence()) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || LRC_META_TAG_REGEX.matches(trimmed)) continue
            val text = LRC_TIMESTAMP_REGEX.replace(trimmed, "").trim()
            if (text.isEmpty()) continue
            if (text.any { !it.isWhitespace() && it !in NOTE_ONLY_CHARS }) return false
            hasNoteLine = true
        }
        return hasNoteLine
    }

    /**
     * Returns the download completion status label and whether an expected SHA-256 existed and matched.
     */
    fun downloadStatusText(expectedSha256: String?, actualSha256: String?): Pair<String, Boolean> {
        val expected = expectedSha256?.trim()?.lowercase(Locale.US)
        val actual = actualSha256?.trim()?.lowercase(Locale.US)
        return if (!expected.isNullOrEmpty() && actual == expected) {
            "Ready (SHA-256 verified)" to true
        } else {
            "Downloaded" to false
        }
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
            val exists = f.exists() && f.length() > 0L
            map[id] = SmartLyricDownloadState(
                modelId = id,
                installed = exists,
                statusText = if (exists) "Ready" else "",
                verifiedSha256 = false,
                sizeBytes = if (exists) f.length() else 0L,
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
     * Download a model via HTTPS (following cross-host CDN redirects such as Hugging Face Xet/LFS)
     * with progress updates and optional SHA-256 validation.
     */
    suspend fun downloadModel(info: SmartLyricModelInfo): Result<File> = withContext(Dispatchers.IO) {
        if (info.downloadUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Model download URL not configured."))
        }
        val target = modelFile(info.modelId)
        val tmp = File(modelsDir, "${info.modelId}.part")
        updateState(info.modelId) { it.copy(downloading = true, progress = 0f, statusText = "Connecting…") }
        runCatching {
            var currentUrl = info.downloadUrl
            var conn: HttpURLConnection? = null
            var redirects = 0
            while (redirects < 8) {
                require(currentUrl.startsWith("https://", ignoreCase = true)) {
                    "Only HTTPS model downloads are allowed."
                }
                val candidate = app.dazzit.player.net.openHttp(URL(currentUrl)).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 45_000
                    setRequestProperty("User-Agent", "DazzIt/1.0")
                }
                candidate.connect()
                val code = candidate.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = candidate.getHeaderField("Location").orEmpty()
                    candidate.disconnect()
                    require(location.isNotBlank()) { "Redirect missing Location header (HTTP $code)." }
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    candidate.disconnect()
                    error("Download failed (HTTP $code). You can import a local model file instead.")
                }
                conn = candidate
                break
            }
            val activeConn = conn ?: error("Too many redirects while downloading ${info.displayName}.")
            val total = activeConn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            activeConn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        val frac = if (activeConn.contentLengthLong > 0L) {
                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            (downloaded.toFloat() / (info.sizeMb.coerceAtLeast(1) * 1_048_576f)).coerceIn(0f, 0.99f)
                        }
                        val mbDone = downloaded / (1024L * 1024L)
                        updateState(info.modelId) {
                            it.copy(
                                downloading = true,
                                progress = frac,
                                statusText = "${(frac * 100).toInt()}% (${mbDone} MB)",
                            )
                        }
                    }
                }
            }
            activeConn.disconnect()
            if (downloaded <= 0L) {
                tmp.delete()
                error("Downloaded file was empty.")
            }
            val hash = computeSha256(tmp)
            val expected = info.expectedSha256?.lowercase(Locale.US)
            if (!expected.isNullOrBlank() && hash != expected) {
                tmp.delete()
                error("SHA-256 verification failed for ${info.displayName}.")
            }
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "Could not save model file to app storage." }
            val (doneStatus, verified) = SmartLyricSyncCatalog.downloadStatusText(info.expectedSha256, hash)
            updateState(info.modelId) {
                it.copy(
                    installed = true,
                    downloading = false,
                    progress = 1f,
                    statusText = doneStatus,
                    verifiedSha256 = verified,
                    sizeBytes = target.length(),
                )
            }
            target
        }.onFailure { err ->
            tmp.delete()
            updateState(info.modelId) {
                it.copy(downloading = false, progress = 0f, statusText = err.message ?: "Download failed")
            }
        }
    }

    /**
     * Import a user-provided local `.bin` or `.onnx` model file into private app storage
     * via the Android document picker, computing its SHA-256 digest after copy.
     */
    suspend fun importLocalModel(modelId: String, uri: android.net.Uri): Result<File> = withContext(Dispatchers.IO) {
        val target = modelFile(modelId)
        val tmp = File(modelsDir, "${modelId}.import.part")
        updateState(modelId) { it.copy(downloading = true, progress = 0.1f, statusText = "Importing local file…") }
        runCatching {
            var copied = 0L
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Unable to open selected model file.")
            input.use { src ->
                tmp.outputStream().use { dst ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        dst.write(buf, 0, n)
                        copied += n
                    }
                }
            }
            require(copied > 0L) { "Selected model file is empty." }
            val sha = computeSha256(tmp)
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "Failed to store imported model file." }
            val shortSha = sha.take(8)
            updateState(modelId) {
                it.copy(
                    installed = true,
                    downloading = false,
                    progress = 1f,
                    statusText = "Imported · SHA-256 $shortSha…",
                    verifiedSha256 = false,
                    sizeBytes = target.length(),
                )
            }
            target
        }.onFailure { err ->
            tmp.delete()
            updateState(modelId) {
                it.copy(downloading = false, progress = 0f, statusText = err.message ?: "Import failed")
            }
        }
    }

    fun getCachedLrc(cacheKey: String): String? {
        val f = File(lrcCacheDir, "${safeHashKey(cacheKey)}.lrc")
        if (!f.exists() || f.length() <= 0L) return null
        val text = f.readText()
        if (SmartLyricSyncCatalog.isNoteOnlyLrc(text) ||
            (!SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE && SmartLyricSyncCatalog.isAutoGeneratedLrc(text))
        ) {
            return null
        }
        return text
    }

    fun putCachedLrc(cacheKey: String, lrcContent: String) {
        if (lrcContent.isBlank()) return
        runCatching {
            File(lrcCacheDir, "${safeHashKey(cacheKey)}.lrc").writeText(lrcContent)
        }
    }

    /**
     * Aligns unsynced lyric lines to monotonic timestamps using cached Smart Sync LRC when
     * present, otherwise computing energy/VAD-bounded character-weighted vocal pacing across
     * the track duration so Smart Sync takes over scrolling immediately.
     */
    fun smartAlignTrackLyrics(
        cacheKey: String,
        lines: List<String>,
        durationMs: Long,
        selectedModelIds: Set<String> = emptySet(),
        energyEnvelope: FloatArray? = null,
    ): List<Pair<Long, String>> {
        if (lines.isEmpty()) return emptyList()
        val cached = getCachedLrc(cacheKey)
        if (!cached.isNullOrBlank()) {
            val parsed = parseSimpleLrc(cached)
            if (parsed.isNotEmpty()) return parsed
        }
        val aligned = SmartLyricSyncCatalog.alignLinesToTimestamps(
            lines = lines,
            durationMs = durationMs,
            energyEnvelope = energyEnvelope,
        )
        if (aligned.isNotEmpty()) {
            val lrcText = buildString {
                for ((ts, text) in aligned) {
                    append(SmartLyricSyncCatalog.formatLrcTimestamp(ts))
                    append(text)
                    append('\n')
                }
            }
            putCachedLrc(cacheKey, lrcText)
        }
        return aligned
    }

    fun hasInstalledModel(selectedModelIds: Set<String>): Boolean =
        selectedModelIds.any { id ->
            id != SmartLyricSyncCatalog.SILERO_VAD_MODEL_ID && modelFile(id).let { it.exists() && it.length() > 0L }
        }

    private fun parseSimpleLrc(lrc: String): List<Pair<Long, String>> {
        val regex = Regex("""\[(\d{2}):(\d{2})(?:\.(\d{2,3}))?](.*)""")
        val out = ArrayList<Pair<Long, String>>()
        for (raw in lrc.lineSequence()) {
            val m = regex.matchEntire(raw.trim()) ?: continue
            val min = m.groupValues[1].toLongOrNull() ?: continue
            val sec = m.groupValues[2].toLongOrNull() ?: continue
            val fracRaw = m.groupValues[3]
            val fracMs = when (fracRaw.length) {
                2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                3 -> fracRaw.toLongOrNull() ?: 0L
                else -> 0L
            }
            val text = m.groupValues[4].trim()
            if (text.isNotEmpty()) {
                out.add((min * 60_000L + sec * 1000L + fracMs) to text)
            }
        }
        return out.sortedBy { it.first }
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

/**
 * Pure cadence & optional VAD energy-envelope timestamp aligner for Smart Sync fallback.
 */
fun SmartLyricSyncCatalog.alignLinesToTimestamps(
    lines: List<String>,
    durationMs: Long,
    energyEnvelope: FloatArray? = null,
): List<Pair<Long, String>> {
    val nonEmpty = lines.map { it.trim() }.filter { it.isNotEmpty() }
    if (nonEmpty.isEmpty()) return emptyList()
    val safeDur = durationMs.coerceAtLeast(nonEmpty.size * 1_500L)

    // Hold lyrics through the opening intro melody when no envelope is available, and require
    // sustained energy (2 consecutive bins) when an envelope IS provided so drum hits/intros
    // don't prematurely trigger scrolling before vocals enter.
    val minSpanMs = (nonEmpty.size * 400L).coerceAtMost(safeDur)
    var startMs = vocalIntroGuardMs(safeDur).coerceAtMost((safeDur - minSpanMs).coerceAtLeast(0L))
    var endMs = (safeDur * 0.92f).toLong().coerceIn((startMs + minSpanMs).coerceAtMost(safeDur), safeDur)
    if (energyEnvelope != null && energyEnvelope.size >= 8) {
        val peak = energyEnvelope.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
        val threshold = peak * 0.28f
        val firstSustained = (0 until energyEnvelope.lastIndex).firstOrNull { i ->
            energyEnvelope[i] >= threshold && energyEnvelope[i + 1] >= threshold
        } ?: energyEnvelope.indexOfFirst { it >= threshold }
        val lastActive = energyEnvelope.indexOfLast { it >= threshold }
        if (firstSustained >= 0 && lastActive > firstSustained) {
            val n = energyEnvelope.size.toFloat()
            startMs = ((firstSustained / n) * safeDur).toLong().coerceIn(0L, safeDur / 3L)
            endMs = (((lastActive + 1) / n) * safeDur).toLong().coerceIn((startMs + minSpanMs).coerceAtMost(safeDur), safeDur)
        }
    }
    val spanMs = (endMs - startMs).coerceAtLeast(nonEmpty.size * 400L)
    val weights = nonEmpty.map { line ->
        val words = line.split(Regex("\\s+")).count { it.isNotBlank() }.coerceAtLeast(1)
        (words * 1.4f + line.length * 0.18f).coerceAtLeast(1.5f)
    }
    val totalWeight = weights.sum().coerceAtLeast(1f)
    var cursor = startMs.toDouble()
    return nonEmpty.mapIndexed { idx, text ->
        val ts = cursor.toLong().coerceIn(0L, safeDur - 100L)
        val step = (weights[idx] / totalWeight) * spanMs.toDouble()
        cursor += step
        ts to text
    }
}
