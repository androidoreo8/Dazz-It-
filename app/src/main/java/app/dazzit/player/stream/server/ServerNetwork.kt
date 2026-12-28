package app.dazzit.player.stream.server

import android.media.MediaDataSource
import app.dazzit.player.net.SecureDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

// Never forward a token or a sign-in POST to a redirect target.
private val client by lazy {
    OkHttpClient.Builder().dns(SecureDns).followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
}

internal fun safeServerError(error: Throwable): ServerError = when (error) {
    is ServerError -> error
    is UnknownHostException -> ServerError("Can't find that server")
    is SocketTimeoutException -> ServerError("The server took too long")
    is ConnectException -> ServerError("Can't reach the server")
    is SSLException -> ServerError("Secure connection failed")
    else -> ServerError("Couldn't load music from the server")
}

internal suspend fun fetchServerText(
    url: String,
    headers: Map<String, String> = emptyMap(),
    body: String? = null,
): String = suspendCancellableCoroutine { continuation ->
    val request = Request.Builder().url(url).header("Accept", "application/json")
    headers.forEach { (key, value) -> request.header(key, value) }
    if (body != null) request.post(body.toRequestBody("application/json".toMediaType()))
    val call = client.newCall(request.build())
    continuation.invokeOnCancellation { call.cancel() }
    Dispatchers.IO.asExecutor().execute {
        if (!continuation.isActive) return@execute
        val result = runCatching {
            call.execute().use { reply ->
                when (reply.code) {
                    401, 403 -> throw ServerError("Sign in again to browse this server")
                    in 300..399 -> throw ServerError("Enter the final server address")
                    !in 200..299 -> throw ServerError("Server error (HTTP ${reply.code})")
                }
                reply.body?.string() ?: throw ServerError("Empty server reply")
            }
        }
        continuation.resumeWith(result.recoverCatching { throw safeServerError(it) })
    }
}

/**
 * Network bytes only. The extractor gets a seekable source, never an authenticated URI.
 * Keep the current response open for sequential reads and reopen on seek.
 */
internal class ServerBytes(
    private val request: Request,
    private val online: () -> Boolean,
) : MediaDataSource() {
    @Volatile private var closed = false
    @Volatile private var call: Call? = null
    private var response: Response? = null
    private var input: InputStream? = null
    private var cursor = 0L
    private var length = -1L

    private fun stream(position: Long): InputStream {
        if (closed || !online()) throw ServerError("Server disconnected")
        if (position == cursor) input?.let { return it }
        response?.close()
        input = null
        val next = client.newCall(request.newBuilder()
            .header("Range", "bytes=$position-").header("Accept-Encoding", "identity").build())
        call = next
        if (closed || !online()) throw ServerError("Server disconnected")
        val reply = next.execute()
        response = reply
        try {
            val body = reply.body ?: throw ServerError("Empty stream")
            val range = reply.header("Content-Range")
            when {
                reply.code == 200 && position == 0L -> length = body.contentLength()
                reply.code == 206 && range != null && range.startsWith("bytes $position-") ->
                    length = range.substringAfterLast('/').toLongOrNull() ?: -1L
                else -> throw ServerError("The server couldn't read this part of the song")
            }
            cursor = position
            return body.byteStream().also { input = it }
        } catch (e: Exception) {
            reply.close()
            throw e
        }
    }

    @Synchronized
    override fun getSize(): Long = try {
        if (input == null && length < 0) stream(0)
        length
    } catch (e: Exception) {
        throw safeServerError(e)
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (closed || !online() || position < 0 || (length >= 0 && position >= length)) return -1
        return try {
            stream(position).read(buffer, offset, size).also { if (it > 0) cursor += it }
        } catch (e: Exception) {
            throw safeServerError(e)
        }
    }

    override fun close() {
        closed = true
        call?.cancel()
        runCatching { response?.close() }
    }
}
