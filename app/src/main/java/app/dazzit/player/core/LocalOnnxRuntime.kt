package app.dazzit.player.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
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
 * The native libraries are not in the APK. [OnnxRuntimePack] downloads and loads them.
 *
 * Strictly isolated from the real-time AudioTrack / USB DAC output thread.
 */
object LocalOnnxRuntime {
    @Volatile private var env: OrtEnvironment? = null

    /** Fails with a message fit to show when the libraries are absent, damaged or can't start. */
    fun prepare(context: Context): Result<Unit> = runCatching { OnnxRuntimePack.load(context) }

    private fun requireEnv(context: Context): OrtEnvironment = env ?: run {
        OnnxRuntimePack.load(context)
        OrtEnvironment.getEnvironment().also { env = it }
    }

    fun inspectModel(context: Context, modelFile: File): Result<OnnxModelMetadata> = runCatching {
        require(modelFile.isFile && modelFile.length() > 0L) { "Model file missing or empty." }
        val ortEnv = requireEnv(context)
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
        context: Context,
        modelFile: File,
        selfContained: Boolean = false,
        lowMemory: Boolean = false,
        block: (OrtEnvironment, OrtSession) -> T,
    ): Result<T> = runCatching {
        require(modelFile.isFile && modelFile.length() > 0L) { "Model file missing or empty." }
        val ortEnv = requireEnv(context)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(if (lowMemory) 1 else 2)
            setInterOpNumThreads(1)
            setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            if (selfContained) {
                setCPUArenaAllocator(false)
                setMemoryPatternOptimization(false)
                addConfigEntry("session.use_env_allocators", "0")
            }
        }
        opts.use { sessionOpts ->
            // Callers passing selfContained = true verify via prepareStemGraph (no external data)
            // or SHA-256 pins; path loading avoids holding a duplicate MappedByteBuffer copy (~55 MB).
            val session = ortEnv.createSession(modelFile.absolutePath, sessionOpts)
            session.use { block(ortEnv, it) }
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
        context: Context,
        modelFile: File,
        inputName: String? = null,
        inputData: FloatArray,
        inputShape: LongArray,
    ): Result<FloatArray> = withSession(context, modelFile) { ortEnv, session ->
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
