package app.dazzit.player.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer

data class OnnxModelMetadata(
    val inputNames: List<String>,
    val outputNames: List<String>,
    val fileSizeBytes: Long,
)

/**
 * Shared on-device ONNX Runtime wrapper backing:
 * - Mixxit! optional ML Vocal Clearing model packs
 * - Smart Lyric Sync (SenseVoice-onnx / Silero VAD)
 * - Auto-Lyrics last-resort transcription pipeline
 *
 * Strictly isolated from the real-time AudioTrack / USB DAC output thread.
 */
object LocalOnnxRuntime {
    @Volatile private var env: OrtEnvironment? = null

    fun isAvailable(): Boolean = runCatching {
        if (env == null) env = OrtEnvironment.getEnvironment()
        env != null
    }.getOrDefault(false)

    private fun requireEnv(): OrtEnvironment =
        env ?: OrtEnvironment.getEnvironment().also { env = it }

    fun inspectModel(modelFile: File): Result<OnnxModelMetadata> = runCatching {
        require(modelFile.isFile && modelFile.length() > 0L) { "Model file missing or empty." }
        val ortEnv = requireEnv()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }
        opts.use { sessionOpts ->
            ortEnv.createSession(modelFile.absolutePath, sessionOpts).use { session ->
                OnnxModelMetadata(
                    inputNames = session.inputNames.toList(),
                    outputNames = session.outputNames.toList(),
                    fileSizeBytes = modelFile.length(),
                )
            }
        }
    }

    /**
     * Opens one reusable [OrtSession] for [modelFile] so multi-frame STFT or multi-segment ASR
     * pipelines avoid reloading the model graph on every frame (100x faster & lower battery).
     */
    fun <T> withSession(
        modelFile: File,
        block: (OrtEnvironment, OrtSession) -> T,
    ): Result<T> = runCatching {
        require(modelFile.isFile && modelFile.length() > 0L) { "Model file missing or empty." }
        val ortEnv = requireEnv()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }
        opts.use { sessionOpts ->
            ortEnv.createSession(modelFile.absolutePath, sessionOpts).use { session ->
                block(ortEnv, session)
            }
        }
    }

    fun runOnSession(
        ortEnv: OrtEnvironment,
        session: OrtSession,
        inputName: String? = null,
        inputData: FloatArray,
        inputShape: LongArray,
    ): Result<FloatArray> = runCatching {
        val resolvedInput = inputName ?: session.inputNames.firstOrNull()
            ?: error("Model has no inputs.")
        OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(inputData), inputShape).use { tensor ->
            session.run(mapOf(resolvedInput to tensor)).use { results ->
                val outVal = results[0].value
                when (outVal) {
                    is FloatArray -> outVal
                    is Array<*> -> flattenFloatArray(outVal)
                    else -> error("Unsupported ONNX output type: ${outVal?.javaClass?.simpleName}")
                }
            }
        }
    }

    /**
     * Runs a single float32 tensor through an installed `.onnx` model on a background thread
     * and returns the flattened output float array.
     */
    fun runFloatModel(
        modelFile: File,
        inputName: String? = null,
        inputData: FloatArray,
        inputShape: LongArray,
    ): Result<FloatArray> = withSession(modelFile) { ortEnv, session ->
        runOnSession(ortEnv, session, inputName, inputData, inputShape).getOrThrow()
    }

    private fun flattenFloatArray(arr: Array<*>): FloatArray {
        val out = ArrayList<Float>()
        fun walk(node: Any?) {
            when (node) {
                is FloatArray -> node.forEach { out.add(it) }
                is Array<*> -> node.forEach { walk(it) }
            }
        }
        walk(arr)
        return out.toFloatArray()
    }
}
