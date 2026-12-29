package app.dazzit.player.hardware

import android.content.Context
import android.os.SystemClock
import app.dazzit.player.net.openHttp
import app.dazzit.player.net.withCancellableHttp
import com.atilika.kuromoji.dict.CharacterDefinitions
import com.atilika.kuromoji.dict.ConnectionCosts
import com.atilika.kuromoji.dict.InsertedDictionary
import com.atilika.kuromoji.dict.TokenInfoDictionary
import com.atilika.kuromoji.dict.UnknownDictionary
import com.atilika.kuromoji.ipadic.Tokenizer
import com.atilika.kuromoji.trie.DoubleArrayTrie
import com.atilika.kuromoji.util.ResourceResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * The Kuromoji IPADIC dictionary is left out of the APK. It is fetched once from the official jar on
 * Maven Central, checked against a fixed SHA-256 and unpacked into private, never backed up storage.
 */
internal object JapaneseDictionary {

    sealed interface State {
        /** Not here yet: not needed so far, or waiting for a connection that may be used. */
        data object Missing : State
        data class Downloading(val percent: Int) : State
        data object Ready : State
        data class Failed(val message: String) : State
    }

    private const val JAR_URL =
        "https://repo1.maven.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar"
    internal const val JAR_SHA256 = "24909fd751c0b439f7af5131b080eb65bc85062f0c4977ca4a71c76abe74e0b6"
    private const val JAR_BYTES = 13_343_016L
    internal const val ENTRY_PREFIX = "com/atilika/kuromoji/ipadic/"
    private const val FREE_BYTES_NEEDED = 60L * 1024 * 1024
    private const val RETRY_AFTER_MS = 60_000L

    /** Unpacked name to unpacked size. */
    internal val FILES: Map<String, Long> = mapOf(
        "characterDefinitions.bin" to 398_718L,
        "connectionCosts.bin" to 3_463_720L,
        "doubleArrayTrie.bin" to 5_649_577L,
        "tokenInfoDictionary.bin" to 9_411_048L,
        "tokenInfoFeaturesMap.bin" to 8_987_055L,
        "tokenInfoPartOfSpeechMap.bin" to 2_734L,
        "tokenInfoTargetMap.bin" to 5_511_352L,
        "unknownDictionary.bin" to 2_586L,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow<State>(State.Missing)
    val state: StateFlow<State> = mutableState.asStateFlow()

    @Volatile private var appContext: Context? = null
    @Volatile private var directory: File? = null
    // Closed until the settings have been read, so Local mode is never missed.
    @Volatile private var online = false
    private var download: Job? = null
    @Volatile private var failedAt: Long? = null

    /** True where the jar on the classpath still holds the dictionary, as in unit tests. */
    private val bundled: Boolean by lazy { Tokenizer::class.java.getResource("unknownDictionary.bin") != null }

    fun init(context: Context) {
        val app = context.applicationContext
        val target = File(app.noBackupFilesDir, "japanese-dictionary-0.9.0")
        appContext = app
        directory = target
        if (bundled || isComplete(target)) mutableState.value = State.Ready
    }

    /** False in Local mode, which also stops a running download. */
    @Synchronized
    fun setOnline(allowed: Boolean) {
        online = allowed
        if (!allowed) download?.cancel()
    }

    /**
     * Starts the download if it is missing and the connection may be used. On its own it waits for
     * unmetered Wi-Fi. [userAsked] is a tap on Download, which may use any connection.
     */
    @Synchronized
    fun request(userAsked: Boolean = false) {
        val context = appContext ?: return
        val target = directory ?: return
        // Cancellation can still be unwinding the previous job and deleting its .part file.
        if (mutableState.value == State.Ready || download?.isCompleted == false) return
        val last = failedAt
        if (!userAsked && last != null && SystemClock.elapsedRealtime() - last < RETRY_AFTER_MS) return
        download = scope.launch {
            val allowed = { mayDownload(online, ArtworkVideo.network(context), userAsked) }
            if (!allowed()) {
                if (userAsked) mutableState.value = State.Failed("No connection. Try again when online.")
                return@launch
            }
            val jar = File(target.path + ".jar.part")
            try {
                mutableState.value = State.Downloading(0)
                if (context.noBackupFilesDir.usableSpace < FREE_BYTES_NEEDED) {
                    throw IOException("Free up 60 MB and try again.")
                }
                withCancellableHttp {
                    fetch(jar) { percent ->
                        ensureActive()
                        if (!allowed()) throw CancellationException("Connection may no longer be used")
                        mutableState.value = State.Downloading(percent)
                    }
                }
                ensureActive()
                unpack(jar, target) { ensureActive() }
                failedAt = null
                mutableState.value = State.Ready
            } catch (e: CancellationException) {
                mutableState.value = State.Missing
                throw e
            } catch (e: Exception) {
                // Cancelling a blocked HTTP read can surface as an IOException.
                mutableState.value = State.Missing
                ensureActive()
                failedAt = SystemClock.elapsedRealtime()
                mutableState.value = State.Failed(
                    e.message?.takeIf { it.startsWith("Free up") } ?: "Download failed. Try again.",
                )
            } finally {
                jar.delete()
            }
        }
    }

    internal fun mayDownload(online: Boolean, network: VideoNetwork, userAsked: Boolean): Boolean =
        online && if (userAsked) network != VideoNetwork.NONE else network == VideoNetwork.WIFI

    private fun fetch(jar: File, progress: (Int) -> Unit) {
        val connection = openHttp(URL(JAR_URL))
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Bad response")
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var reported = 0
            connection.inputStream.use { input ->
                jar.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (!online) throw CancellationException("Local mode")
                        total += count
                        if (total > JAR_BYTES) throw IOException("Unexpected size")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val percent = (total * 100 / JAR_BYTES).toInt()
                        if (percent >= reported + 5) {
                            reported = percent
                            progress(percent)
                        }
                    }
                }
            }
            if (hex(digest.digest()) != JAR_SHA256) throw IOException("Checksum mismatch")
        } finally {
            connection.disconnect()
        }
    }

    internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    internal fun isComplete(target: File, files: Map<String, Long> = FILES): Boolean =
        files.all { (name, size) -> File(target, name).length() == size }

    /** Unpacks beside [target] and renames, so a half written dictionary is never used. */
    internal fun unpack(jar: File, target: File, files: Map<String, Long> = FILES, checkActive: () -> Unit = {}) {
        val staging = File(target.path + ".part")
        staging.deleteRecursively()
        try {
            if (!staging.mkdirs()) throw IOException("Cannot create folder")
            ZipFile(jar).use { zip ->
                for ((name, size) in files) {
                    checkActive()
                    val entry = zip.getEntry(ENTRY_PREFIX + name) ?: throw IOException("Missing $name")
                    val file = File(staging, name)
                    zip.getInputStream(entry).use { input -> file.outputStream().use { input.copyTo(it) } }
                    if (file.length() != size) throw IOException("Wrong size for $name")
                }
            }
            checkActive()
            target.deleteRecursively()
            if (!staging.renameTo(target)) throw IOException("Cannot save dictionary")
        } finally {
            staging.deleteRecursively()
        }
    }

    /** A new tokenizer, or null while the dictionary is missing. Slow: keep off the main thread. */
    fun newTokenizer(): Tokenizer? {
        if (bundled) return Tokenizer()
        val target = directory?.takeIf { isComplete(it) } ?: return null
        return try {
            FileDictionaryBuilder(target).build()
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: RuntimeException) {
            // Damaged files are removed, so the next request fetches them again.
            target.deleteRecursively()
            failedAt = SystemClock.elapsedRealtime()
            mutableState.value = State.Failed("Dictionary was damaged. Download it again.")
            null
        }
    }

    /** The IPADIC builder reading from files instead of the classpath (Kuromoji 0.9.0). */
    private class FileDictionaryBuilder(private val folder: File) : Tokenizer.Builder() {
        override fun loadDictionaries() {
            val opened = mutableListOf<InputStream>()
            val files = ResourceResolver { name ->
                File(folder, name).inputStream().buffered().also { opened.add(it) }
            }
            try {
                // IPADIC's default penalties, used only by the search modes.
                penalties = arrayListOf(2, 3000, 7, 1700)
                resolver = files
                doubleArrayTrie = DoubleArrayTrie.newInstance(files)
                connectionCosts = ConnectionCosts.newInstance(files)
                tokenInfoDictionary = TokenInfoDictionary.newInstance(files)
                characterDefinitions = CharacterDefinitions.newInstance(files)
                unknownDictionary = UnknownDictionary.newInstance(files, characterDefinitions, totalFeatures)
                insertedDictionary = InsertedDictionary(totalFeatures)
            } catch (e: IOException) {
                throw IllegalStateException("Could not load dictionaries.", e)
            } finally {
                opened.forEach { runCatching { it.close() } }
            }
        }
    }
}
