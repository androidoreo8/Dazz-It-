package app.dazzit.player.data

import app.dazzit.player.net.openHttp
import android.content.Context
import app.dazzit.player.core.LocalOnnxRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class VocalStemPackState(
    val enabled: Boolean = false,
    val modelInstalled: Boolean = false,
    val modelSizeBytes: Long = 0L,
    val modelSha256Short: String? = null,
    val modelUrl: String = "",
    val isDownloading: Boolean = false,
    val downloadProgress01: Float = 0f,
    val statusNote: String = "Uses lightweight Mid-band ducking until a model pack is installed.",
)

/**
 * Optional on-demand vocal-separation model pack manager (0 MB added to base APK).
 * Stores downloaded `.onnx` model weights in `filesDir/vocal_models/` and caps the
 * pre-rendered 12 s outro/intro stem cache at 48 MB inside `cacheDir/vocal_stems/`.
 */
object VocalStemPackStore {
    private const val PREFS = "dazzit_vocal_stem_pack"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_URL = "model_url"
    private const val KEY_SHA = "model_sha256_short"
    private const val MODEL_DIR = "vocal_models"
    private const val MODEL_FILE = "vocal_sep.onnx"
    private const val STEM_CACHE_DIR = "vocal_stems"
    private const val MAX_CACHE_BYTES = 48L * 1024L * 1024L

    private val _state = MutableStateFlow(VocalStemPackState())
    val state: StateFlow<VocalStemPackState> = _state.asStateFlow()
    @Volatile private var loaded = false

    fun modelFile(context: Context): File =
        File(File(context.applicationContext.filesDir, MODEL_DIR), MODEL_FILE)

    fun stemCacheDir(context: Context): File =
        File(context.applicationContext.cacheDir, STEM_CACHE_DIR)

    fun ensureLoaded(context: Context): VocalStemPackState {
        if (loaded) return _state.value
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val file = modelFile(app)
        val installed = file.isFile && file.length() > 0L
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val url = prefs.getString(KEY_URL, "").orEmpty()
        val sha = prefs.getString(KEY_SHA, null)
        val snap = VocalStemPackState(
            enabled = enabled,
            modelInstalled = installed,
            modelSizeBytes = if (installed) file.length() else 0L,
            modelSha256Short = if (installed) sha else null,
            modelUrl = url,
            statusNote = if (installed) {
                "Model pack stored (${formatMb(file.length())}). Pre-render runtime pending."
            } else {
                "Uses lightweight Mid-band ducking until a model pack is installed."
            },
        )
        _state.value = snap
        loaded = true
        return snap
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.value = _state.value.copy(enabled = enabled)
    }

    fun removeModel(context: Context) {
        val app = context.applicationContext
        runCatching { modelFile(app).delete() }
        runCatching { stemCacheDir(app).deleteRecursively() }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_SHA).apply()
        _state.value = _state.value.copy(
            modelInstalled = false,
            modelSizeBytes = 0L,
            modelSha256Short = null,
            isDownloading = false,
            downloadProgress01 = 0f,
            statusNote = "Model removed. Using lightweight Mid-band vocal ducking.",
        )
    }

    suspend fun downloadModel(context: Context, rawUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val cleanUrl = rawUrl.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("Model URL must use HTTPS."))
        }
        ensureLoaded(app)
        _state.value = _state.value.copy(
            modelUrl = cleanUrl,
            isDownloading = true,
            downloadProgress01 = 0f,
            statusNote = "Downloading model pack…",
        )
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_URL, cleanUrl).apply()

        val target = modelFile(app)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "$MODEL_FILE.part")
        return@withContext runCatching {
            val conn = openHttp(URL(cleanUrl)).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            try {
                val code = conn.responseCode
                require(code in 200..299) { "Server returned HTTP $code" }
                val total = conn.contentLengthLong.coerceAtLeast(-1L)
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            downloaded += n
                            if (total > 0L) {
                                _state.value = _state.value.copy(
                                    downloadProgress01 = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                )
                            }
                        }
                    }
                }
                check(tmp.renameTo(target)) { "Failed to save model file." }
                trimStemCache(app)
                val shortSha = digest.digest().take(6).joinToString("") { "%02x".format(it) }
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_SHA, shortSha).apply()
                val metaNote = LocalOnnxRuntime.inspectModel(target)
                    .fold(
                        onSuccess = { m -> "ONNX ready (${m.inputNames.size} in / ${m.outputNames.size} out)" },
                        onFailure = { "Stored (invalid ONNX: ${it.message ?: "check model"})" },
                    )
                _state.value = _state.value.copy(
                    modelInstalled = true,
                    modelSizeBytes = target.length(),
                    modelSha256Short = shortSha,
                    isDownloading = false,
                    downloadProgress01 = 1f,
                    statusNote = "${formatMb(target.length())} · $shortSha · $metaNote",
                )
            } finally {
                conn.disconnect()
            }
        }.onFailure { err ->
            runCatching { tmp.delete() }
            _state.value = _state.value.copy(
                isDownloading = false,
                downloadProgress01 = 0f,
                statusNote = "Download failed: ${err.message ?: "unknown error"}",
            )
        }
    }

    fun trimStemCache(context: Context) {
        val dir = stemCacheDir(context)
        if (!dir.isDirectory) return
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }.orEmpty()
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= MAX_CACHE_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun formatMb(bytes: Long): String = "%.1f MB".format(bytes / (1024f * 1024f))
}
