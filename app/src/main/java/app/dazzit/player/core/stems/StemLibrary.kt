package app.dazzit.player.core.stems

import android.content.Context
import android.net.Uri
import app.dazzit.player.stream.server.ServerLinks
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal val stemNames = listOf("vocals", "drums", "bass", "other")
internal const val STEM_BYTES = 2 * 512 * 1024 * 4
internal const val BASIC_REVISION = "486643021f18a4d057d282fff1d11b89a30e9887"
internal const val BASIC_URL = "https://huggingface.co/Best-Practice/spleeter-4stems-onnx/resolve/$BASIC_REVISION"

internal data class StemGraph(val name: String, val size: Long, val sha256: String) {
    init {
        require(name in stemNames || name == "all")
        require(size in 1..(if (name == "all") 96L else 48L) * 1024 * 1024)
        require(sha256.matches(Regex("[0-9a-f]{64}")))
    }

    fun file(root: File) = File(root, "$name.onnx")

    suspend fun matches(file: File) = file.isFile && file.length() == size &&
        file.inputStream().use { digest(it) } == sha256
}

internal data class StemModel(val graphs: List<StemGraph>) {
    init {
        require(graphs.map { it.name } == stemNames || graphs.map { it.name } == listOf("all"))
    }

    val rate = 44100
    val window = 509 * 1024
    val overlap = 29 * 1024
    val fft = 4096
    val sha256 = hash(graphs.joinToString(":") { it.sha256 })
    val size = graphs.sumOf { it.size }

    suspend fun verify(root: File) = check(graphs.all { it.matches(it.file(root)) })
}

internal val basicDownload = StemModel(listOf(
    StemGraph("vocals", 19714141, "db47148ab1c52709ce694893f532c91abfe3edc4d46238939570e036a22878ca"),
    StemGraph("drums", 19714140, "7ae4002e5633634674f74dc3356d5875b0da894d59ce0f60e844bb8f9cb8aa92"),
    StemGraph("bass", 19714139, "ba4c4949a27222492cca49859901a873b4b71461dc48c7c5a51f93d31eb11f55"),
    StemGraph("other", 19714140, "3cc59116cb7195946ab9596d8ca25984d09c0f8a70db8cf85d063132f97bc61d"),
))

// Hash the exact promoted ONNX bytes independently of the download. Including
// these hashes in the model key prevents resuming an older half-precision mix.
internal val basicStemModel = StemModel(listOf(
    StemGraph("vocals", 39361599, "d3463b30f1f59814f3712c82bcf96018cd40424e39843d57c0ef9254b0756420"),
    StemGraph("drums", 39361598, "dc7333ca48ead856b214cfcc98303b51ce8735592b7e48f5b4bfa5a3e5c4eca1"),
    StemGraph("bass", 39361597, "82a666b4723c47ff1f26db1e9a5e752cd679f7757762e38e7f1af5d19f2b218d"),
    StemGraph("other", 39361598, "557b496f5bd9a1e48f3d84eae3f70ed28082b09c19dc2eedae6f4083ddc22c38"),
))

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

internal suspend fun digest(stream: InputStream): String {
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

// A content URI may be a network pipe. Only accept device storage providers.
private val localAuthorities = setOf(
    "media", "com.android.externalstorage.documents", "com.android.providers.media.documents",
    "com.android.providers.downloads.documents",
)

internal fun stemSource(id: String, scheme: String?, authority: String?, path: String?): Boolean {
    if (id.substringBefore(':') in setOf("peer", "byos", "yt", "spotify", "dl") ||
        ServerLinks.isServerTrack(id) || path.isNullOrBlank()) return false
    return when (scheme) {
        "content" -> authority in localAuthorities
        "file" -> authority.isNullOrEmpty() && path.startsWith('/') && !path.contains("/songs/.part-")
        else -> false
    }
}

internal fun stemLocal(id: String, uri: Uri) = stemSource(id, uri.scheme, uri.authority, uri.path)

internal data class StemSong(val id: String, val uri: Uri, val start: Long, val end: Long, val duration: Long) {
    suspend fun key(context: Context, model: StemModel): String {
        check(stemLocal(id, uri))
        val content = checkNotNull(context.contentResolver.openInputStream(uri)).use { digest(it) }
        return stemKey(content, start, end, model)
    }
}

internal fun stemKey(content: String, start: Long, end: Long, model: StemModel): String =
    hash("spleeter-v1:$content:$start:$end:${model.sha256}:${model.rate}:${model.window}:${model.overlap}:${model.fft}")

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
