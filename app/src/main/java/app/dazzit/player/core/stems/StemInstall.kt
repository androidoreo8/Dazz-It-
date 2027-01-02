package app.dazzit.player.core.stems

import app.dazzit.player.core.OnnxPackException
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Keep all writes on the same filesystem. The original remains usable for an
// offline retry until every replacement graph and the manifest are complete.
internal class StemInstall(val root: File) {
    val download = File(root.parentFile, BASIC_REVISION)
    private val stage = File(root.parentFile, "import")
    private val previous = File(root.parentFile, "previous")

    fun recover() {
        if (!root.exists() && previous.exists()) check(previous.renameTo(root))
        previous.deleteRecursively()
        stage.deleteRecursively()
    }

    fun installed(): StemModel? = runCatching {
        val graphs = File(root, "manifest").readLines().map {
            val (name, size, digest) = it.split(' ')
            StemGraph(name, size.toLong(), digest)
        }
        StemModel(graphs).also { model ->
            check(model.graphs.all { it.file(root).length() == it.size })
        }
    }.getOrNull()

    // Size only decides whether a network connection is needed. Hash checks
    // still run before any conversion, including after a cancelled install.
    fun cachedBasic() = installed() == basicDownload ||
        basicDownload.graphs.all { it.file(download).length() == it.size }

    suspend fun verifyBasic(source: File) {
        for (graph in basicDownload.graphs) {
            val file = graph.file(source)
            if (!graph.matches(file)) {
                // Retain good files for the next explicit download.
                if (source == root) {
                    download.deleteRecursively()
                    check(root.renameTo(download))
                }
                graph.file(download).delete()
                throw OnnxPackException("Basic is damaged. Download it again.")
            }
        }
    }

    suspend fun publish(build: suspend (File) -> StemModel): StemModel {
        recover()
        check(stage.mkdirs())
        try {
            val model = build(stage)
            currentCoroutineContext().ensureActive()
            File(stage, "manifest").writeText(model.graphs.joinToString("\n") {
                "${it.name} ${it.size} ${it.sha256}"
            })
            currentCoroutineContext().ensureActive()
            // No suspensions during the swap. A process death between renames
            // is recovered on the next launch.
            if (root.exists()) check(root.renameTo(previous))
            if (!stage.renameTo(root)) {
                recover()
                throw OnnxPackException("Couldn't save the model.")
            }
            previous.deleteRecursively()
            download.deleteRecursively()
            return model
        } finally {
            stage.deleteRecursively()
        }
    }
}

internal suspend fun convertBasic(
    source: File, stage: File, convert: (File, File) -> Boolean, inspect: (File) -> String,
    output: StemModel = basicStemModel, free: Long = stage.usableSpace,
): StemModel {
    if (free < output.size) throw OnnxPackException("Free 160 MB to install Basic.")
    for (graph in output.graphs) {
        currentCoroutineContext().ensureActive()
        val target = graph.file(stage)
        check(convert(graph.file(source), target))
        check(graph.matches(target))
        check(inspect(target) == graph.name)
    }
    return output
}
