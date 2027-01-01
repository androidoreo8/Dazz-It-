package app.dazzit.player.stream

import android.content.ContentProviderClient
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.DeadObjectException
import app.dazzit.player.core.LocalCodec
import java.io.IOException
import java.net.SocketException

/** The add-on answered, but it has no sound for this song. */
internal class AddOnFailure(message: String) : IOException(message)

/**
 * The separate YouTube add-on app (`youtube-addon/`). It takes a video ID and answers with an address on this
 * phone. It never receives the account, and only an add-on signed with this app's key is used.
 */
internal object YoutubeAddOn {
    const val PACKAGE = "app.dazzit.youtube"
    /** Shown when a song cannot play without the add-on. It also opens the add-on's setup. */
    const val NEEDED = "YouTube songs need the YouTube Add-on."
    private val streams = Uri.parse("content://$PACKAGE.streams")
    private val address = Regex("http://127\\.0\\.0\\.1:\\d{1,5}/[0-9a-f-]{36}/[A-Za-z0-9_-]{11}")
    private val offline = setOf(
        "NETWORK", "UnknownHostException", "ConnectException", "SocketException", "SocketTimeoutException",
        "ConnectTimeoutException", "HttpRequestTimeoutException", "TimeoutCancellationException",
    )
    @Volatile private var app: Context? = null
    /** Held while in use, so Android does not stop the add-on in the middle of a song. */
    private var client: ContentProviderClient? = null

    fun attach(context: Context) { app = context.applicationContext }

    val installed: Boolean get() = app?.let {
        it.packageManager.checkSignatures(it.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH
    } ?: false

    /** The app runs on a phone without the add-on. False in plain tests. */
    val missing: Boolean get() = app != null && !installed

    fun version(context: Context): String? =
        runCatching { context.packageManager.getPackageInfo(PACKAGE, 0).versionName }.getOrNull()

    fun owns(url: String) = address.matches(url)

    fun open(id: String): Stream = stream(call("open", id) ?: throw IOException("The YouTube add-on did not answer"))

    /** Forget a song whose sound broke off, so the next [open] finds it a new stream. */
    fun drop(id: String) { runCatching { call("drop", id) } }

    internal fun stream(answer: Bundle): Stream {
        answer.getString("error")?.let { reason ->
            if (reason in offline) throw SocketException("YouTube add-on: no connection")
            throw AddOnFailure(
                if (reason == "AGE_RESTRICTED") "YouTube player: AGE_RESTRICTED Age verification"
                else "No playable stream from the YouTube add-on",
            )
        }
        val url = answer.getString("url").orEmpty()
        val mime = answer.getString("mime").orEmpty()
        val codecs = answer.getString("codecs").orEmpty()
        val codec = when {
            mime == "audio/webm" && "opus" in codecs -> LocalCodec.OPUS
            mime == "audio/mp4" && (codecs.isEmpty() || "mp4a" in codecs) -> LocalCodec.AAC
            else -> throw AddOnFailure("No playable stream from the YouTube add-on")
        }
        if (!owns(url)) throw AddOnFailure("No playable stream from the YouTube add-on")
        return Stream(
            url = url, codec = codec, kbps = answer.getInt("bitrate") / 1000,
            rate = answer.getInt("sampleRate").takeIf { it > 0 } ?: if (codec == LocalCodec.OPUS) 48_000 else 44_100,
        )
    }

    private fun call(method: String, id: String): Bundle? {
        repeat(2) { attempt ->
            val to = synchronized(this) {
                client ?: app?.contentResolver?.acquireUnstableContentProviderClient(streams)?.also { client = it }
            } ?: return null
            try {
                return to.call(method, id, null)
            } catch (e: DeadObjectException) {
                // The add-on was updated or stopped. Connect to it once more.
                synchronized(this) { if (client === to) client = null }
                to.close()
                if (attempt == 1) throw IOException("The YouTube add-on stopped", e)
            } catch (e: SecurityException) {
                throw IOException("The YouTube add-on refused this app", e)
            }
        }
        return null
    }
}
