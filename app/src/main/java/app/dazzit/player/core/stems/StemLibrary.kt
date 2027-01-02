package app.dazzit.player.core.stems

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.net.Uri
import app.dazzit.player.stream.server.ServerLinks
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One graph-specific adapter per approved model. Rust supplies and consumes little-endian
 * float tensors. The adapter binds graph inputs and returns Vocals, Drums and Bass in order. */
internal fun interface StemInference {
    fun run(env: OrtEnvironment, session: OrtSession, shape: List<Long>, input: ByteArray): ByteArray
}

internal data class StemModel(
    val version: String,
    val address: String,
    val size: Long,
    val sha256: String,
    val inputShape: List<Long>,
    val rate: Int,
    val window: Int,
    val overlap: Int,
    val fft: Int,
    val licence: String,
    val inference: StemInference,
) {
    init {
        require(version.isNotBlank() && address.startsWith("https://") && '?' !in address && '@' !in address)
        require(size > 0 && sha256.matches(Regex("[0-9a-f]{64}")) && licence.isNotBlank())
        require(inputShape.isNotEmpty() && inputShape.all { it > 0 })
        require(rate in 8000..96000 && window in rate / 4..rate * 20 && overlap in rate / 100..window / 2)
        require(fft == 0 || (fft in 64..16384 && fft.countOneBits() == 1))
    }

    suspend fun installed(context: Context): File {
        val file = File(context.noBackupFilesDir, "mixxit-plus/$sha256.onnx")
        check(file.isFile && file.length() == size && file.inputStream().use { digest(it) } == sha256)
        return file
    }
}

internal val approvedStemModels: List<StemModel> = emptyList()

internal data class StemLevels(
    val values: List<Int> = List(4) { 100 },
    val muted: Int = 0,
    val solo: Int = 0,
) {
    val gains = values.mapIndexed { index, level ->
        val bit = 1 shl index
        if (muted and bit != 0 || (solo != 0 && solo and bit == 0)) 0f else level / 100f
    }
    val bypass = gains.all { it == 1f }

    fun encode() = (values + muted + solo).joinToString(",")

    companion object {
        fun decode(raw: String?): StemLevels {
            val numbers = raw?.split(',')?.map { it.toIntOrNull() ?: return StemLevels() } ?: return StemLevels()
            if (numbers.size != 6 || numbers.take(4).any { it !in 0..100 } ||
                numbers.drop(4).any { it !in 0..15 }) return StemLevels()
            return StemLevels(numbers.take(4), numbers[4], numbers[5])
        }
    }
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).hex()

private suspend fun digest(stream: InputStream): String {
    val sha = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = stream.read(buffer)
        if (count < 0) break
        sha.update(buffer, 0, count)
    }
    return sha.digest().hex()
}

internal fun stemLocal(id: String, uri: Uri) =
    (uri.scheme == "content" || uri.scheme == "file") && !id.startsWith("peer:") &&
        !id.startsWith("byos:") && !ServerLinks.isServerTrack(id)

internal data class StemSong(val id: String, val uri: Uri, val start: Long, val end: Long, val duration: Long) {
    suspend fun key(context: Context, model: StemModel): String {
        check(stemLocal(id, uri))
        val content = checkNotNull(context.contentResolver.openInputStream(uri)).use { digest(it) }
        return stemKey(content, start, end, model)
    }
}

internal fun stemKey(content: String, start: Long, end: Long, model: StemModel): String =
    hash("v1:$content:$start:$end:${model.version}:${model.sha256}:${model.rate}:${model.window}:${model.overlap}:${model.fft}")

internal fun stemRoot(context: Context) = File(context.cacheDir, "mixxit-plus")

/** Hints choose a playback route. Every new reader still verifies the actual song bytes. */
internal object StemLibrary {
    private val levels = ConcurrentHashMap<String, StemLevels>()
    private val keys = ConcurrentHashMap<String, String>()
    @Volatile var original: String? = null
    @Volatile var hearingMix: String? = null

    private fun prefs(context: Context) = context.getSharedPreferences("mixxit-plus", Context.MODE_PRIVATE)

    fun lookup(context: Context, id: String): String? {
        keys[id]?.let { return it }
        val store = prefs(context)
        val key = store.getString(hash(id), null) ?: return null
        levels.putIfAbsent(key, StemLevels.decode(store.getString(key, null)))
        keys[id] = key
        return key
    }

    fun remember(context: Context, id: String, key: String, mix: StemLevels) {
        levels[key] = mix
        keys[id] = key
        prefs(context).edit().putString(hash(id), key).putString(key, mix.encode()).apply()
    }

    fun levelsFor(context: Context, key: String) =
        levels[key] ?: StemLevels.decode(prefs(context).getString(key, null))

    fun active(key: String): StemLevels? =
        if (!app.dazzit.player.core.dsp.PureModeGate.allowsProcessing) null
        else levels[key]?.takeUnless { it.bypass || key == original }
}
