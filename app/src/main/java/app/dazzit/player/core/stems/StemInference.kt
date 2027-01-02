package app.dazzit.player.core.stems

import ai.onnxruntime.NodeInfo
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import app.dazzit.player.core.LocalOnnxRuntime
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val split = longArrayOf(2, 1, 512, 1024)

internal data class StemTensor(val shape: List<Long>, val float32: Boolean) {
    fun supported() = float32 && (shape == split.toList() || shape == listOf(2L, -1L, 512L, 1024L))
}

// The order returned by ONNX is not a stem order. Require labels in the graph itself.
internal fun stemLayout(
    inputs: Map<String, StemTensor>, outputs: Map<String, StemTensor>, metadata: Map<String, String>,
): String? {
    if (inputs.keys != setOf("x") || !inputs.values.single().supported() ||
        outputs.values.any { !it.supported() } || metadata["model_type"] != "spleeter" ||
        metadata["sample_rate"] != "44100" || metadata["stems"] != "4") return null
    return when (outputs.keys) {
        stemNames.toSet() -> "all"
        setOf("y") -> metadata["comment"]?.takeIf { it in stemNames }
        else -> null
    }
}

private fun Map<String, NodeInfo>.tensors() = mapValues { (_, node) ->
    val info = node.info as TensorInfo
    StemTensor(info.shape.toList(), info.type == OnnxJavaType.FLOAT)
}

private fun OrtSession.layout() = requireNotNull(
    stemLayout(inputInfo.tensors(), outputInfo.tensors(), metadata.customMetadata),
)

internal fun inspectStem(context: Context, file: File) =
    LocalOnnxRuntime.withSession(context, file, selfContained = true) { _, session ->
        session.layout()
    }.getOrThrow()

// Only one U-Net is resident at a time. Rust owns the spectrum, masks and overlap.
internal suspend fun StemModel.infer(
    context: Context, root: File, input: ByteArray, awaitPower: suspend () -> Unit, stage: (String) -> Unit,
): ByteArray {
    stage("input tensor")
    require(input.size == STEM_BYTES)
    val task = currentCoroutineContext()
    fun buffer() = ByteBuffer.allocateDirect(STEM_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    val data = buffer().apply { put(input); rewind() }
    // Give ORT concrete output shapes and storage. Reuse one buffer across the four
    // Basic sessions, avoiding a fresh native tensor and heap copy for every graph.
    val buffers = List(if (graphs.size == 1) stemNames.size else 1) { buffer() }
    val output = ByteArray(STEM_BYTES * 4)
    for (graph in graphs) {
        awaitPower()
        stage("session ${graph.name}")
        LocalOnnxRuntime.withSession(context, graph.file(root), selfContained = true) { env, session ->
            stage("layout ${graph.name}")
            check(session.layout() == graph.name)
            task.ensureActive()
            stage("tensors ${graph.name}")
            OnnxTensor.createTensor(env, data.asFloatBuffer(), split).use { tensor ->
                val pinned = mutableMapOf<String, OnnxTensor>()
                try {
                    buffers.forEachIndexed { i, bytes ->
                        val name = if (graph.name == "all") stemNames[i] else "y"
                        pinned[name] = OnnxTensor.createTensor(env, bytes.asFloatBuffer(), split)
                    }
                    stage("run ${graph.name}")
                    session.run(mapOf("x" to tensor), pinned).use { task.ensureActive() }
                    stage("output ${graph.name}")
                    buffers.forEachIndexed { i, bytes ->
                        val index = if (graph.name == "all") i else stemNames.indexOf(graph.name)
                        bytes.duplicate().get(output, index * STEM_BYTES, STEM_BYTES)
                    }
                } finally {
                    // OrtSession.Result doesn't own pinned tensors.
                    pinned.values.forEach { it.close() }
                }
            }
        }.getOrThrow()
    }
    return output
}
