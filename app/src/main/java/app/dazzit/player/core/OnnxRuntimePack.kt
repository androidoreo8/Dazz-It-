package app.dazzit.player.core

import android.content.Context
import android.os.Build
import android.os.Process
import app.dazzit.player.net.openHttp
import app.dazzit.player.net.withCancellableHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import app.dazzit.player.core.stems.StemPacks
import app.dazzit.player.data.VocalStemPackStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** One library inside the downloaded range. [offset] counts from the start of that range. */
internal data class OnnxPart(
    val name: String,
    val offset: Long,
    val packedBytes: Long,
    val bytes: Long,
    val sha256: String,
)

/** The bytes of the official AAR that hold both libraries for one processor type, in load order. */
internal data class OnnxPack(
    val abi: String,
    val start: Long,
    val length: Long,
    val parts: List<OnnxPart>,
)

/** [message] is short enough to show as it is. */
internal class OnnxPackException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * The native half of ONNX Runtime. The APK holds only its Java API. These two libraries come from
 * the matching AAR on Maven Central when a model first needs them.
 *
 * A published Maven version never changes, so the byte ranges and hashes are fixed here. Update
 * them together with the dependency in build.gradle.kts.
 */
internal object OnnxRuntimePack {
    const val VERSION = "1.20.0"
    const val AAR_URL = "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/" +
        "$VERSION/onnxruntime-android-$VERSION.aar"

    val packs = listOf(
        OnnxPack(
            abi = "arm64-v8a",
            start = 200_832L,
            length = 6_594_150L,
            parts = listOf(
                OnnxPart(
                    "libonnxruntime.so", 0L, 6_283_488L, 17_571_160L,
                    "52329b7c8e5fcd5c1aa88b01093215faaef362e3f3d0e374cb8b10d1e4704677",
                ),
                OnnxPart(
                    "libonnxruntime4j_jni.so", 6_283_575L, 310_575L, 915_968L,
                    "ac94a0df9d6f2e4eb2a18723807e4cb2e38b5a78bceb9c367bcbf84633171649",
                ),
            ),
        ),
        OnnxPack(
            abi = "armeabi-v7a",
            start = 6_795_065L,
            length = 6_122_679L,
            parts = listOf(
                OnnxPart(
                    "libonnxruntime.so", 0L, 5_827_049L, 12_294_888L,
                    "634fc9868e3ac188f78feb75c9fd8bfe6cb5f52bda84df0863fbaebe083e6350",
                ),
                OnnxPart(
                    "libonnxruntime4j_jni.so", 5_827_138L, 295_541L, 778_216L,
                    "bd95ce75c1e0ec91b563c9953b52b595a2edfc5fb4ca6e5f0ca30f0935824838",
                ),
            ),
        ),
    )

    @Volatile private var loaded = false

    /** Both APKs hold one processor type, so the running process decides, not the device. */
    fun packFor(is64Bit: Boolean, abis64: List<String>, abis32: List<String>): OnnxPack? =
        (if (is64Bit) abis64 else abis32).firstNotNullOfOrNull { abi -> packs.firstOrNull { it.abi == abi } }

    private fun currentPack(): OnnxPack? =
        packFor(Process.is64Bit(), Build.SUPPORTED_64_BIT_ABIS.toList(), Build.SUPPORTED_32_BIT_ABIS.toList())

    private fun requirePack(): OnnxPack =
        currentPack() ?: throw OnnxPackException("This device can't run the vocal engine.")

    val downloadBytes: Long get() = currentPack()?.length ?: 0L

    private fun root(context: Context) = File(context.applicationContext.noBackupFilesDir, "onnxruntime")

    private fun folder(context: Context, pack: OnnxPack) = File(root(context), "$VERSION-${pack.abi}")

    /** A quick check by size. The hash is checked by [load]. */
    fun isInstalled(context: Context): Boolean {
        val pack = currentPack() ?: return false
        return hasFiles(folder(context, pack), pack)
    }

    internal fun hasFiles(dir: File, pack: OnnxPack): Boolean =
        pack.parts.all { File(dir, it.name).length() == it.bytes }

    /** Files already mapped into this process keep working until it ends. */
    private fun remove(context: Context) {
        root(context).deleteRecursively()
    }

    private val ownership = Mutex()

    internal fun keepEngine(vocal: Boolean, mixer: Boolean) = vocal || mixer

    suspend fun removeIfUnused(context: Context) = ownership.withLock {
        if (!keepEngine(VocalStemPackStore.modelFile(context).isFile, StemPacks.directory(context).isDirectory)) {
            remove(context)
        }
    }

    // Serialize both clients, including the gap between installing the engine and
    // publishing a new model. Never let one client delete the other's partial file.
    suspend fun installForModel(
        context: Context, progress: (Long) -> Unit, allowDownload: Boolean = true, publish: suspend () -> Unit,
    ) = ownership.withLock {
        if (allowDownload) downloadLocked(context, progress) else check(isInstalled(context))
        publish()
    }

    suspend fun download(context: Context, onProgress: (Long) -> Unit) =
        installForModel(context, onProgress) {}

    /** Downloads what is missing and installs it. Cancelling keeps the partial file for next time. */
    private suspend fun downloadLocked(context: Context, onProgress: (Long) -> Unit): Unit = withContext(Dispatchers.IO) {
        if (isInstalled(context)) return@withContext
        val pack = requirePack()
        val home = root(context)
        val dir = folder(context, pack)
        val partial = File(home, "${dir.name}.part")
        // Anything else here belongs to an older version or an interrupted install.
        home.listFiles()?.forEach { if (it != partial) it.deleteRecursively() }
        home.mkdirs()
        if (home.usableSpace < pack.length + pack.parts.sumOf { it.bytes }) {
            throw OnnxPackException("Not enough free space for the vocal engine.")
        }
        try {
            withCancellableHttp { fetch(pack, partial, onProgress) }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            if (e is OnnxPackException) throw e
            throw OnnxPackException("Connection lost. Try again to continue.", e)
        }
        currentCoroutineContext().ensureActive()
        install(partial, pack, dir) { ensureActive() }
    }

    /** Where to continue a partial file. One that is too long can't be ours, so it starts again. */
    internal fun resumeAt(savedBytes: Long, length: Long): Long = if (savedBytes in 0L..length) savedBytes else 0L

    /** Only the exact range asked for may be added to the partial file. */
    internal fun isExpectedRange(code: Int, contentRange: String?, first: Long, last: Long): Boolean =
        code == HttpURLConnection.HTTP_PARTIAL && contentRange.orEmpty().trim().startsWith("bytes $first-$last/")

    private suspend fun fetch(pack: OnnxPack, partial: File, onProgress: (Long) -> Unit) {
        var saved = resumeAt(partial.length(), pack.length)
        onProgress(saved)
        if (saved == pack.length) return
        val first = pack.start + saved
        val last = pack.start + pack.length - 1
        val conn = openHttp(URL(AAR_URL)).apply {
            connectTimeout = 20_000
            readTimeout = 45_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "DazzIt/1.0")
            setRequestProperty("Range", "bytes=$first-$last")
        }
        try {
            val code = conn.responseCode
            if (!isExpectedRange(code, conn.getHeaderField("Content-Range"), first, last)) {
                throw OnnxPackException("Engine download failed (HTTP $code). Try again later.")
            }
            conn.inputStream.use { input ->
                FileOutputStream(partial, saved > 0L).use { out ->
                    val buffer = ByteArray(32 * 1024)
                    while (saved < pack.length) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer, 0, minOf(buffer.size.toLong(), pack.length - saved).toInt())
                        if (n < 0) throw IOException("Ended early")
                        out.write(buffer, 0, n)
                        saved += n
                        onProgress(saved)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Unpacks beside [dir] and renames, so [dir] only ever holds complete, checked files. */
    internal fun install(partial: File, pack: OnnxPack, dir: File, checkActive: () -> Unit = {}) {
        val staging = File(dir.parentFile, "${dir.name}.new")
        staging.deleteRecursively()
        try {
            if (!staging.mkdirs()) throw OnnxPackException("Could not save the vocal engine.")
            val intact = RandomAccessFile(partial, "r").use { source ->
                pack.parts.all { unpack(source, it, File(staging, it.name)) }
            }
            if (!intact) {
                // Resuming a damaged file would fail for ever.
                partial.delete()
                throw OnnxPackException("The download was damaged. Try again.")
            }
            checkActive()
            dir.deleteRecursively()
            if (!staging.renameTo(dir)) throw OnnxPackException("Could not save the vocal engine.")
            partial.delete()
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun unpack(source: RandomAccessFile, part: OnnxPart, target: File): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        val inflater = Inflater(true)
        val intact = try {
            FileOutputStream(target).use { out ->
                // Read-only before the first byte, as Android asks of code loaded from storage.
                if (!target.setReadOnly()) throw OnnxPackException("Could not save the vocal engine.")
                source.seek(part.offset)
                val packed = ByteArray(32 * 1024)
                val plain = ByteArray(64 * 1024)
                var packedLeft = part.packedBytes
                var left = part.bytes
                var ok = true
                while (ok && left > 0L) {
                    if (inflater.needsInput()) {
                        val n = source.read(packed, 0, minOf(packed.size.toLong(), packedLeft).toInt())
                        if (n > 0) {
                            inflater.setInput(packed, 0, n)
                            packedLeft -= n
                        } else {
                            ok = false
                        }
                    }
                    val n = inflater.inflate(plain, 0, minOf(plain.size.toLong(), left).toInt())
                    if (n == 0 && !inflater.needsInput()) ok = false
                    out.write(plain, 0, n)
                    digest.update(plain, 0, n)
                    left -= n
                }
                out.fd.sync()
                ok
            }
        } catch (_: DataFormatException) {
            false
        } finally {
            inflater.end()
        }
        return intact && hex(digest) == part.sha256
    }

    internal fun matches(file: File, part: OnnxPart): Boolean {
        if (file.length() != part.bytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest) == part.sha256
    }

    private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }

    /**
     * Checks both hashes, then loads the libraries once per process. Call this before any other
     * `ai.onnxruntime` class: their static setup fails for good if the libraries are absent.
     */
    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        val pack = requirePack()
        val dir = folder(context, pack)
        if (!hasFiles(dir, pack)) throw OnnxPackException("The vocal engine is not downloaded.")
        if (!pack.parts.all { matches(File(dir, it.name), it) }) {
            remove(context)
            throw OnnxPackException("The vocal engine was damaged. Download it again.")
        }
        for (part in pack.parts) {
            val file = File(dir, part.name)
            file.setReadOnly()
            System.load(file.absolutePath)
        }
        OrtJavaApi().start()
        loaded = true
    }
}

/**
 * Does the rest of `OnnxRuntime.init()`. On Android that method ignores the
 * `onnxruntime.native.path` properties and always calls `System.loadLibrary`, which only looks
 * inside the APK. The libraries are already loaded here, so this fills in the same fields and
 * marks it done. Checked against 1.20.0; a unit test fails if a new version renames anything.
 */
internal class OrtJavaApi {
    private val type = Class.forName("ai.onnxruntime.OnnxRuntime", false, OrtJavaApi::class.java.classLoader)
    private val loaded = field("loaded")
    private val apiHandle = field("ortApiHandle")
    private val trainingHandle = field("ortTrainingApiHandle")
    private val trainingEnabled = field("trainingEnabled")
    private val providers = field("providers")
    private val version = field("version")
    private val initApi = method("initialiseAPIBase", Int::class.java)
    private val initTraining = method("initialiseTrainingAPIBase", Long::class.java, Int::class.java)
    private val initProviders = method("initialiseProviders", Long::class.java)
    private val initVersion = method("initialiseVersion")

    private fun field(name: String) = type.getDeclaredField(name).apply { isAccessible = true }

    private fun method(name: String, vararg args: Class<*>) =
        type.getDeclaredMethod(name, *args).apply { isAccessible = true }

    fun start() = synchronized(type) {
        if (loaded.getBoolean(null)) return@synchronized
        val api = initApi.invoke(null, API_VERSION) as Long
        check(api != 0L) { "ONNX Runtime does not match its Java API." }
        val training = initTraining.invoke(null, api, API_VERSION) as Long
        apiHandle.setLong(null, api)
        trainingHandle.setLong(null, training)
        trainingEnabled.setBoolean(null, training != 0L)
        providers.set(null, initProviders.invoke(null, api))
        version.set(null, initVersion.invoke(null))
        loaded.setBoolean(null, true)
    }

    private companion object {
        /** `ORT_API_VERSION_14`, the value `init()` uses in 1.20.0. */
        const val API_VERSION = 14
    }
}
