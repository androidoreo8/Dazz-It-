package app.dazzit.youtube

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import com.metrolist.innertubex.extraction.StreamResolveException

/** Built on first use and kept for the life of the process, as YouTubeStreams asks. */
internal object AddOn {
    @Volatile private var made: Pair<Songs, LocalServer>? = null

    fun get(context: Context) = made ?: synchronized(this) {
        made ?: Songs(context.applicationContext).let { it to LocalServer(it) }.also { made = it }
    }

    fun reason(e: Throwable): String = (e as? StreamResolveException)?.reason?.name ?: e.javaClass.simpleName
}

/**
 * The whole contract with the player:
 * call("open", videoId) answers url, mime, codecs, bitrate, sampleRate and length, or error.
 * call("drop", videoId) forgets a song whose stream broke.
 */
class StreamProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val context = requireNotNull(context)
        // Android does not check a provider's permission for call().
        context.enforceCallingPermission("app.dazzit.youtube.STREAM", null)
        val answer = Bundle().apply { putInt("version", 1) }
        val id = arg?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return answer
        val (songs, server) = AddOn.get(context)
        when (method) {
            "drop" -> songs.drop(id)
            "open" -> try {
                val song = songs.get(id)
                answer.putString("url", server.url(id))
                answer.putString("mime", song.mime)
                answer.putString("codecs", song.codecs)
                answer.putInt("bitrate", song.bitrate)
                answer.putInt("sampleRate", song.sampleRate)
                answer.putLong("length", song.length)
            } catch (e: Exception) {
                answer.putString("error", AddOn.reason(e))
            }
        }
        return answer
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
}
