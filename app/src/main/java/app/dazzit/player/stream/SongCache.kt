package app.dazzit.player.stream

import android.content.Context
import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import kotlin.coroutines.CoroutineContext

/** Store complete entries together. Never persist access tokens or expiring stream URLs. */
class SongCache(context: Context) {
    private val root = File(context.cacheDir, "songs")
    private val prefs = context.getSharedPreferences("stream", Context.MODE_PRIVATE)
    var settings = StreamSettings(
        preferred = Resolver.entries.find { it.name == prefs.getString("resolver", "") } ?: Resolver.InnerTube,
        fallback = prefs.getBoolean("fallback", true),
        preferLocal = prefs.getBoolean("local", true),
        mixed = prefs.getBoolean("mixed", false),
        limitGb = prefs.getInt("limit", 5),
    )
        set(value) {
            field = value
            prefs.edit().putString("resolver", value.preferred.name).putBoolean("fallback", value.fallback)
                .putBoolean("local", value.preferLocal).putBoolean("mixed", value.mixed)
                .putInt("limit", value.limitGb).apply()
        }

    private fun entries() = root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
        .sortedByDescending { it.lastModified() }

    @Synchronized fun trim(limit: Int = settings.limitGb) {
        var remaining = limit * 1_000_000_000L
        for (dir in entries()) {
            val size = dir.listFiles().orEmpty().sumOf { it.length() }
            if (size > remaining || limit == 0) dir.deleteRecursively() else remaining -= size
        }
    }

    fun saved() = entries().mapNotNull { runCatching { read(it) }.getOrNull() }

    private fun read(dir: File): LibraryTrack {
        val info = JSONObject(File(dir, "track.json").readText())
        val audio = File(dir, "audio")
        require(audio.length() > 0)
        return LibraryTrack("yt:" + dir.name, info.getString("title"), info.getString("artist"),
            info.getString("album"), LocalCodec.valueOf(info.getString("codec")),
            AudioFormat(info.getInt("rate"), 16, 2), info.getLong("duration"), info.getInt("kbps"),
            Uri.fromFile(audio), videoId = dir.name, coverUrl = info.optString("art"))
    }

    private fun transfer(url: String, file: File, max: Long, job: CoroutineContext) {
        val c = connect(url)
        try {
            if (c.responseCode != 200 || c.contentLengthLong > max ||
                (file.name == "audio" && c.contentType.orEmpty().startsWith("text/"))) throw IOException()
            c.inputStream.use { src ->
                file.outputStream().use { dst ->
                    val buf = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        job.ensureActive()
                        val n = src.read(buf)
                        if (n == -1) break
                        total += n
                        if (total > max) throw IOException()
                        dst.write(buf, 0, n)
                    }
                    if (total == 0L || (c.contentLengthLong >= 0 && total != c.contentLengthLong)) throw IOException()
                }
            }
        } finally { c.disconnect() }
    }

    fun prepare(track: LibraryTrack, options: StreamSettings, job: CoroutineContext): LibraryTrack {
        val id = requireNotNull(track.videoId)
        require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
        val dir = File(root, id)
        runCatching { read(dir) }.getOrNull()?.let {
            dir.setLastModified(System.currentTimeMillis())
            return it
        }
        root.mkdirs()
        val temp = java.nio.file.Files.createTempDirectory(root.toPath(), ".part").toFile()
        try {
            val stream = options.resolve { resolver ->
                job.ensureActive()
                val result = resolveStream(id, resolver)
                transfer(result.url, File(temp, "audio"), 256_000_000, job)
                result
            }
            if (track.coverUrl.isNotBlank()) {
                try {
                    val host = URL(track.coverUrl).host
                    if (host.endsWith(".ytimg.com") || host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com"))
                        transfer(track.coverUrl, File(temp, "cover"), 4_000_000, job)
                } catch (_: IOException) { File(temp, "cover").delete() }
            }
            File(temp, "track.json").writeText(JSONObject().put("title", track.title)
                .put("artist", track.artist).put("album", track.album).put("art", track.coverUrl)
                .put("duration", track.durationMs).put("rate", stream.rate)
                .put("kbps", stream.kbps).put("codec", stream.codec.name).toString())
            synchronized(this) {
                job.ensureActive()
                if (dir.exists()) dir.deleteRecursively()
                if (!temp.renameTo(dir)) throw IOException()
                trim()
                return read(dir)
            }
        } finally { temp.deleteRecursively() }
    }
}
