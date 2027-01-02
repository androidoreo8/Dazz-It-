package app.dazzit.player.core.stems

import android.content.Context
import android.net.Uri
import app.dazzit.player.core.LocalOnnxRuntime
import app.dazzit.player.core.OnnxPackException
import app.dazzit.player.core.OnnxRuntimePack
import app.dazzit.player.data.VocalStemPackStore
import app.dazzit.player.net.openHttp
import app.dazzit.player.net.withCancellableHttp
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URL
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.dazzit_core.prepareStemGraph

internal data class StemPackState(
    val model: StemModel? = null,
    val busy: Boolean = false,
    val removing: Boolean = false,
    val cachedBasic: Boolean = false,
    val note: String? = null,
)

internal suspend fun copyStem(
    input: InputStream, target: File, limit: Long, offset: Long = 0L, progress: (Long) -> Unit = {},
): Long {
    var count = offset
    val buffer = ByteArray(64 * 1024)
    FileOutputStream(target, offset > 0).use { out ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            require(count <= limit)
            out.write(buffer, 0, n)
            progress(count)
        }
    }
    return count
}

private suspend fun downloadGraph(graph: StemGraph, partial: File, progress: (Long) -> Unit) {
    val saved = OnnxRuntimePack.resumeAt(partial.length(), graph.size)
    if (saved < graph.size) withCancellableHttp {
        val connection = openHttp(URL("$BASIC_URL/${graph.name}.fp16.onnx")).apply {
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("Accept-Encoding", "identity")
            if (saved > 0L) setRequestProperty("Range", "bytes=$saved-")
        }
        try {
            val code = connection.responseCode
            val offset = if (code == 200) 0L else {
                val range = connection.getHeaderField("Content-Range")
                check(code == 206 && range == "bytes $saved-${graph.size - 1}/${graph.size}")
                saved
            }
            connection.inputStream.use { check(copyStem(it, partial, graph.size, offset, progress) == graph.size) }
        } finally {
            connection.disconnect()
        }
    }
    if (!graph.matches(partial)) {
        partial.delete()
        throw OnnxPackException("The download was damaged. Try again.")
    }
    progress(graph.size)
}

internal object StemPacks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow(StemPackState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var online = false
    private var networkJob = false
    private var initialized = false

    internal fun directory(context: Context) = File(context.noBackupFilesDir, "mixxit-plus/installed")

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        val pack = StemInstall(directory(app))
        start(app, pack) {
            pack.recover()
            when (val model = pack.installed()) {
                basicDownload -> installFiles(app, pack, null, allowDownload = false)
                null -> StemPackState(cachedBasic = pack.cachedBasic())
                basicStemModel -> StemPackState(model)
                else -> {
                    // Also check packs imported before the precision guard existed.
                    model.graphs.forEach { requireFp32(it.file(pack.root)) }
                    ensureActive()
                    StemPackState(model)
                }
            }
        }
    }

    @Synchronized
    fun setOnline(allowed: Boolean) {
        online = allowed
        if (!allowed && networkJob) cancel()
    }

    @Synchronized
    fun cancel() {
        if (mutable.value.busy && !mutable.value.removing) job?.cancel()
    }

    private fun note(text: String) {
        if (mutable.value.note != text) mutable.value = mutable.value.copy(note = text)
    }

    @Synchronized
    fun install(context: Context, files: List<Uri>? = null) {
        if (job?.isCompleted == false || mutable.value.model != null) return
        val app = context.applicationContext
        val needsDownload = (files == null && !mutable.value.cachedBasic) || !OnnxRuntimePack.isInstalled(app)
        if (needsDownload && !online) {
            note("Leave Local mode to download.")
            return
        }
        val pack = StemInstall(directory(app))
        start(app, pack, needsDownload, files == null) {
            installFiles(app, pack, files, needsDownload)
        }
    }

    private fun start(
        app: Context, pack: StemInstall, network: Boolean = false, basic: Boolean = true,
        action: suspend CoroutineScope.() -> StemPackState,
    ) {
        networkJob = network
        mutable.value = mutable.value.copy(busy = true, note = "Checking files")
        job = scope.launch {
            var error: String? = null
            try {
                mutable.value = action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (isActive) error = when {
                    failure is OnnxPackException -> failure.message
                    basic -> "Couldn't install Basic. Try again."
                    else -> "Choose a compatible four-part Spleeter model."
                }
            } catch (_: LinkageError) {
                error = "The engine can't start on this device."
            } finally {
                if (mutable.value.busy) mutable.value = StemPackState(note = error, cachedBasic = pack.cachedBasic())
                VocalStemPackStore.refreshEngine(app)
            }
        }.also { task ->
            task.invokeOnCompletion {
                if (task.isCancelled && mutable.value.busy) mutable.value = StemPackState(cachedBasic = pack.cachedBasic())
            }
        }
    }

    private suspend fun installFiles(
        app: Context, pack: StemInstall, files: List<Uri>?, allowDownload: Boolean,
    ): StemPackState {
        val engine = if (OnnxRuntimePack.isInstalled(app)) 0L else OnnxRuntimePack.downloadBytes
        val source = if (files == null && pack.installed() == basicDownload) pack.root else pack.download
        val fetch = files == null && source == pack.download && allowDownload
        val modelSize = if (fetch) basicDownload.size else 0L
        fun progress(bytes: Long) {
            val total = modelSize + engine
            if (total > 0) note("Downloading ${bytes * 100 / total}%")
        }
        if (files == null) {
            if (fetch) {
                source.mkdirs()
                val remaining = basicDownload.graphs.sumOf {
                    it.size - OnnxRuntimePack.resumeAt(it.file(source).length(), it.size)
                }
                if (source.usableSpace < remaining + basicStemModel.size) {
                    throw OnnxPackException("Not enough space for Basic.")
                }
                var saved = 0L
                for (graph in basicDownload.graphs) {
                    currentCoroutineContext().ensureActive()
                    downloadGraph(graph, graph.file(source)) { progress(saved + it) }
                    saved += graph.size
                }
            } else {
                pack.verifyBasic(source)
            }
        }
        lateinit var installed: StemModel
        OnnxRuntimePack.installForModel(app, { progress(modelSize + it) }, allowDownload) {
            note("Checking model")
            LocalOnnxRuntime.prepare(app).getOrThrow()
            installed = pack.publish { stage ->
                if (files == null) {
                    note("Converting Basic to FP32")
                    convertBasic(source, stage,
                        convert = { input, output -> prepareStemGraph(input.absolutePath, output.absolutePath) },
                        inspect = { inspectStem(app, it) },
                    )
                } else importGraphs(app, files, stage)
            }
        }
        return StemPackState(installed)
    }

    private const val FP32_REQUIRED = "Choose an FP32 Spleeter model."

    private fun requireFp32(file: File) {
        val half = try {
            prepareStemGraph(file.absolutePath, null)
        } catch (_: uniffi.dazzit_core.PlayerException.Decode) {
            throw OnnxPackException("Choose a self-contained FP32 Spleeter model.")
        }
        if (half) throw OnnxPackException(FP32_REQUIRED)
    }

    private suspend fun importGraphs(app: Context, files: List<Uri>, stage: File): StemModel {
        require(files.size == 1 || files.size == 4)
        val limit = (if (files.size == 1) 96L else 48L) * 1024 * 1024
        val graphs = files.map { uri ->
            require(uri.scheme == "content")
            val copy = File(stage, "checking")
            val size = checkNotNull(app.contentResolver.openInputStream(uri)).use { copyStem(it, copy, limit) }
            currentCoroutineContext().ensureActive()
            requireFp32(copy)
            val name = inspectStem(app, copy)
            require((name == "all") == (files.size == 1))
            val graph = StemGraph(name, size, copy.inputStream().use { digest(it) })
            val target = graph.file(stage)
            check(!target.exists() && copy.renameTo(target))
            graph
        }
        return StemModel(graphs.sortedBy { stemNames.indexOf(it.name) })
    }

    @Synchronized
    fun remove(context: Context) {
        if (job?.isCompleted == false) return
        val app = context.applicationContext
        networkJob = false
        mutable.value = StemPackState(busy = true, removing = true, note = "Removing model")
        job = scope.launch {
            val pack = StemInstall(directory(app))
            pack.recover()
            pack.root.deleteRecursively()
            pack.download.deleteRecursively()
            OnnxRuntimePack.removeIfUnused(app)
            VocalStemPackStore.refreshEngine(app)
            mutable.value = StemPackState()
        }
    }
}
