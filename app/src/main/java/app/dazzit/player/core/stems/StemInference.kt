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
    context: Context, root: File, input: ByteArray, awaitPower: suspend () -> Unit,
): ByteArray {
    require(input.size == STEM_BYTES)
    val task = currentCoroutineContext()
    val output = ByteArray(STEM_BYTES * 4)
    for (graph in graphs) {
        awaitPower()
        LocalOnnxRuntime.withSession(context, graph.file(root), selfContained = true) { env, session ->
            check(session.layout() == graph.name)
            task.ensureActive()
            val floats = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            OnnxTensor.createTensor(env, floats, split).use { tensor ->
                session.run(mapOf("x" to tensor)).use { results ->
                    task.ensureActive()
                    stemNames.forEachIndexed { index, name ->
                        if (graph.name == "all" || graph.name == name) {
                            val key = if (graph.name == "all") name else "y"
                            val part = results.get(key).get() as OnnxTensor
                            check(part.info.shape.contentEquals(split))
                            part.byteBuffer.get(output, index * STEM_BYTES, STEM_BYTES)
                        }
                    }
                }
            }
        }.getOrThrow()
    }
    return output
}
