package app.dazzit.player.data

import app.dazzit.player.net.openHttp
import app.dazzit.player.net.withCancellableHttp
import android.content.Context
import app.dazzit.player.core.LocalOnnxRuntime
import app.dazzit.player.core.OnnxPackException
import app.dazzit.player.core.OnnxRuntimePack
import app.dazzit.player.hardware.ArtworkVideo
import app.dazzit.player.hardware.VideoNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.security.MessageDigest

/** What the pack needs next. */
enum class VocalPackStage { NO_MODEL, DOWNLOADING, NEEDS_ENGINE, READY }

/** What to do about a missing engine when a song wants it and nobody tapped anything. */
internal enum class EngineFetch { NONE, ASK, START }

/** A model request is always for a whole file, never a range. */
internal fun completeModelResponse(code: Int, received: Long, expected: Long): Boolean =
    code == 200 && received > 0L && (expected < 0L || received == expected)

/** Only unmetered connections are used unasked, and only once per run. */
internal fun engineFetch(stage: VocalPackStage, online: Boolean, unmetered: Boolean, tried: Boolean): EngineFetch = when {
    stage != VocalPackStage.NEEDS_ENGINE -> EngineFetch.NONE
    !online || !unmetered -> EngineFetch.ASK
    tried -> EngineFetch.NONE
    else -> EngineFetch.START
}

/** One bar for the model and the engine. The model's size can be unknown until it is saved. */
internal fun packProgress(modelBytes: Long, modelTotal: Long, engineBytes: Long, engineTotal: Long): Float {
    if (modelTotal <= 0L && engineBytes <= 0L) return 0f
    val total = modelTotal.coerceAtLeast(0L) + engineTotal
    return if (total <= 0L) 0f else ((modelBytes + engineBytes).toDouble() / total).toFloat().coerceIn(0f, 1f)
}

data class VocalStemPackState(
    val enabled: Boolean = false,
    val modelInstalled: Boolean = false,
    val engineInstalled: Boolean = false,
    val modelSizeBytes: Long = 0L,
    val modelSha256Short: String? = null,
    val modelUrl: String = "",
    val isDownloading: Boolean = false,
    val downloadProgress01: Float = 0f,
    val statusNote: String = NO_MODEL_NOTE,
) {
    val stage: VocalPackStage
        get() = when {
            isDownloading -> VocalPackStage.DOWNLOADING
            !modelInstalled -> VocalPackStage.NO_MODEL
            !engineInstalled -> VocalPackStage.NEEDS_ENGINE
            else -> VocalPackStage.READY
        }
}

private const val NO_MODEL_NOTE = "Uses lightweight Mid-band ducking until a model pack is installed."

/**
 * Optional on-demand vocal-separation model pack manager (0 MB added to base APK).
 * Stores downloaded `.onnx` model weights in `filesDir/vocal_models/` and caps the
 * pre-rendered 12 s outro/intro stem cache at 48 MB inside `cacheDir/vocal_stems/`.
 * The ONNX libraries that run the model ([OnnxRuntimePack]) are shared with Mixxit+.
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastJob: Job? = null
    private var download: Job? = null
    @Volatile private var online = false
    private var engineTried = false
    private var engineAsked = false

    fun modelFile(context: Context): File =
        File(File(context.applicationContext.filesDir, MODEL_DIR), MODEL_FILE)

    fun stemCacheDir(context: Context): File =
        File(context.applicationContext.cacheDir, STEM_CACHE_DIR)

    fun ensureLoaded(context: Context): VocalStemPackState {
        if (loaded) return _state.value
        val snap = read(context.applicationContext, null)
        _state.value = snap
        loaded = true
        return snap
    }

    private fun read(app: Context, note: String?): VocalStemPackState {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val bytes = modelFile(app).length()
        val installed = bytes > 0L
        val engine = OnnxRuntimePack.isInstalled(app)
        return VocalStemPackState(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            modelInstalled = installed,
            engineInstalled = engine,
            modelSizeBytes = bytes,
            modelSha256Short = if (installed) prefs.getString(KEY_SHA, null) else null,
            modelUrl = prefs.getString(KEY_URL, "").orEmpty(),
            statusNote = note ?: when {
                !installed -> NO_MODEL_NOTE
                !engine -> "Model saved. Needs one more download (${engineSize()})."
                else -> "Model pack ready (${formatMb(bytes)})."
            },
        )
    }

    /** Size of the one-time engine download, ready to show. */
    fun engineSize(): String = formatMb(OnnxRuntimePack.downloadBytes)

    fun setEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.update { it.copy(enabled = enabled) }
    }

    /** Local mode refuses new downloads and stops a running one. */
    fun setOnline(allowed: Boolean) {
        online = allowed
        if (!allowed) cancelDownload()
    }

    @Synchronized
    fun cancelDownload() {
        if (download?.isActive == true) engineTried = true
        download?.cancel()
    }

    @Synchronized
    fun removeModel(context: Context) {
        val app = context.applicationContext
        engineTried = true
        download?.cancel()
        val before = lastJob
        lastJob = scope.launch {
            before?.join()
            modelFile(app).delete()
            stemCacheDir(app).deleteRecursively()
            OnnxRuntimePack.removeIfUnused(app)
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_SHA).apply()
            _state.value = read(app, "Model removed. Using lightweight Mid-band vocal ducking.")
        }
    }

    /** Downloads the model, then the engine if it is missing. */
    fun downloadModel(context: Context, rawUrl: String) = startDownload(context) { app ->
        val url = rawUrl.trim()
        if (!url.startsWith("https://", ignoreCase = true)) throw OnnxPackException("Model URL must use HTTPS.")
        fetchModel(app, url)
        fetchEngine(app)
    }

    /** Continues a partial engine download when there is one. */
    fun downloadEngine(context: Context) = startDownload(context) { app -> fetchEngine(app) }

    /**
     * For a model saved before the engine became a download. Starts it on an unmetered connection.
     * Returns a message for the listener, or null when there is nothing to say.
     */
    @Synchronized
    fun fetchMissingEngine(context: Context, unmetered: Boolean): String? =
        when (engineFetch(ensureLoaded(context).stage, online, unmetered, engineTried)) {
            EngineFetch.NONE -> null
            EngineFetch.ASK -> if (engineAsked) null else {
                engineAsked = true
                "Vocal clearing needs a ${engineSize()} download. Open MixxIt! to get it."
            }
            EngineFetch.START -> {
                engineTried = true
                startDownload(context) { app -> fetchEngine(app, automatic = true) }
                "Downloading vocal clearing (${engineSize()})"
            }
        }

    @Synchronized
    internal fun refreshEngine(app: Context) {
        if (loaded && download?.isActive != true) _state.value = read(app, null)
    }

    /** A damaged engine is deleted when it fails its check. Show that it is needed again. */
    @Synchronized
    fun noticeLostEngine(context: Context) {
        val app = context.applicationContext
        if (download?.isActive == true || !ensureLoaded(app).engineInstalled) return
        if (!OnnxRuntimePack.isInstalled(app)) _state.value = read(app, null)
    }

    @Synchronized
    private fun startDownload(context: Context, work: suspend (Context) -> Unit) {
        val app = context.applicationContext
        ensureLoaded(app)
        if (!online) {
            _state.update { it.copy(statusNote = "Switch to Mixed to download.") }
            return
        }
        if (download?.isActive == true) return
        val before = lastJob
        val job = scope.launch {
            before?.join()
            _state.update { it.copy(isDownloading = true, downloadProgress01 = 0f, statusNote = "Connecting…") }
            val note = try {
                work(app)
                null
            } catch (_: CancellationException) {
                "Download stopped."
            } catch (e: Exception) {
                (e as? OnnxPackException)?.message ?: "Download failed. Check the connection and try again."
            }
            _state.value = read(app, note ?: checkModel(app))
        }
        lastJob = job
        download = job
    }

    /** A plain sentence about whether the saved model opens. */
    private fun checkModel(app: Context): String {
        LocalOnnxRuntime.prepare(app).onFailure {
            return (it as? OnnxPackException)?.message ?: "The vocal engine can't start on this device."
        }
        val file = modelFile(app)
        return LocalOnnxRuntime.inspectModel(app, file).fold(
            onSuccess = { "Model pack ready (${formatMb(file.length())})." },
            onFailure = { "This file is not a usable ONNX model." },
        )
    }

    private suspend fun fetchModel(app: Context, url: String) {
        val target = modelFile(app)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "$MODEL_FILE.part")
        val engineTotal = if (OnnxRuntimePack.isInstalled(app)) 0L else OnnxRuntimePack.downloadBytes
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            withCancellableHttp {
                val conn = openHttp(URL(url)).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                try {
                    val code = conn.responseCode
                    if (code != 200) throw OnnxPackException("Model download failed (HTTP $code).")
                    val total = conn.contentLengthLong
                    var saved = 0L
                    conn.inputStream.use { input ->
                        FileOutputStream(tmp).use { out ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                saved += n
                                showProgress(saved, total, 0L, engineTotal)
                            }
                        }
                    }
                    if (!completeModelResponse(code, saved, total)) {
                        throw OnnxPackException("The model download was incomplete.")
                    }
                } finally {
                    conn.disconnect()
                }
            }
            currentCoroutineContext().ensureActive()
            // Keep the previous model and URL if the new link returned HTML or an unusable file.
            if (target.isFile) {
                LocalOnnxRuntime.inspectModel(app, tmp).getOrElse {
                    throw OnnxPackException("Could not open the new model. Kept the previous one.", it)
                }
                currentCoroutineContext().ensureActive()
            }
            if (!tmp.renameTo(target)) throw OnnxPackException("Could not save the model.")
            val shortSha = digest.digest().take(6).joinToString("") { "%02x".format(it) }
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_URL, url).putString(KEY_SHA, shortSha).apply()
            trimStemCache(app)
        } catch (e: Exception) {
            // A cancelled request can surface as a network error.
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            tmp.delete()
        }
    }

    private suspend fun fetchEngine(app: Context, automatic: Boolean = false) {
        if (OnnxRuntimePack.isInstalled(app)) return
        val model = modelFile(app).length()
        if (model == 0L || (automatic && !_state.value.enabled)) throw CancellationException("No active model")
        // Called before connecting (including after a queued job) and throughout the range transfer.
        var nextNetworkCheck = 0L
        OnnxRuntimePack.download(app) { saved ->
            if (automatic && saved >= nextNetworkCheck) {
                if (ArtworkVideo.network(app) != VideoNetwork.WIFI) throw CancellationException("Metered network")
                nextNetworkCheck = saved + 256 * 1024
            }
            showProgress(model, model, saved, OnnxRuntimePack.downloadBytes)
        }
        // Prepared while the engine was missing, so without the model.
        stemCacheDir(app).deleteRecursively()
    }

    private fun showProgress(modelBytes: Long, modelTotal: Long, engineBytes: Long, engineTotal: Long) {
        val progress = packProgress(modelBytes, modelTotal, engineBytes, engineTotal)
        val done = formatMb(modelBytes + engineBytes)
        val note = if (modelTotal > 0L) "$done of ${formatMb(modelTotal + engineTotal)}" else "$done downloaded"
        _state.update { if (it.statusNote == note) it else it.copy(downloadProgress01 = progress, statusNote = note) }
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
