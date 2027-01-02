package app.dazzit.player.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.TreeMap
import java.util.concurrent.TimeUnit

private val secureClient by lazy { OkHttpClient.Builder().dns(SecureDns).build() }

// Synchronous providers may retry deep inside a lookup. Carry cancellation across dispatcher
// changes without changing the connection policy of callers outside this block.
private val httpCancellation = ThreadLocal<Job?>()

/** Receiver HTTP workers run outside the loading coroutine. Tie each call to its track. */
internal fun openTrackHttp(url: URL, signal: Job): HttpURLConnection =
    OkHttpUrlConnection(url, secureClient, signal)

internal suspend fun <T> withCancellableHttp(block: suspend CoroutineScope.() -> T): T {
    // A child with no work completes immediately on cancellation, even while the parent is
    // blocked reading a response. Waiting for the parent's completion would be too late.
    val signal = Job(currentCoroutineContext().job)
    return try {
        withContext(httpCancellation.asContextElement(signal), block)
    } finally {
        signal.complete()
    }
}

private fun Call.registerCancellation(signal: Job?): DisposableHandle? {
    signal ?: return null
    signal.ensureActive()
    return signal.invokeOnCompletion { cause -> if (cause != null) cancel() }
}

internal fun <T> Call.useCancellableResponse(read: (Response) -> T): T {
    val registration = registerCancellation(httpCancellation.get())
    return try {
        execute().use(read)
    } finally {
        registration?.dispose()
    }
}

/**
 * Opens [url] for HTTP. The platform connection cannot use a custom resolver, so names that
 * need Secure DNS get an OkHttp-backed connection instead. Otherwise nothing changes.
 */
internal fun openHttp(url: URL): HttpURLConnection {
    val signal = httpCancellation.get()
    signal?.ensureActive()
    return if (signal != null || SecureDns.appliesTo(url.host)) OkHttpUrlConnection(url, secureClient)
    else url.openConnection() as HttpURLConnection
}

/** The parts of [HttpURLConnection] this app uses, carried out by OkHttp. */
internal class OkHttpUrlConnection(
    url: URL,
    private val client: OkHttpClient,
    private val cancellation: Job? = httpCancellation.get(),
) : HttpURLConnection(url) {
    private val requestHeaders = TreeMap<String, MutableList<String>>(String.CASE_INSENSITIVE_ORDER)
    private var verb = "GET"
    private var upload: ByteArrayOutputStream? = null
    private var response: Response? = null
    private var failure: IOException? = null
    private var registration: DisposableHandle? = null

    override fun setRequestMethod(method: String) {
        verb = method
    }

    override fun getRequestMethod(): String = verb

    override fun setRequestProperty(key: String, value: String?) {
        check(response == null) { "Already connected" }
        if (value == null) requestHeaders.remove(key) else requestHeaders[key] = mutableListOf(value)
    }

    override fun addRequestProperty(key: String, value: String?) {
        check(response == null) { "Already connected" }
        if (value != null) requestHeaders.getOrPut(key) { mutableListOf() }.add(value)
    }

    override fun getRequestProperty(key: String): String? = requestHeaders[key]?.lastOrNull()

    /** The request is sent when the reply is first read. */
    override fun connect() = Unit

    override fun getOutputStream(): OutputStream {
        check(response == null) { "Already connected" }
        check(doOutput) { "doOutput is false" }
        if (verb == "GET") verb = "POST"
        return upload ?: ByteArrayOutputStream().also { upload = it }
    }

    override fun getResponseCode(): Int = send().code

    override fun getResponseMessage(): String = send().message

    override fun getURL(): URL = response?.request?.url?.toUrl() ?: super.getURL()

    override fun getInputStream(): InputStream {
        val reply = send()
        if (reply.code >= 400) throw FileNotFoundException(url.toString())
        return reply.body?.byteStream() ?: throw IOException("Empty reply")
    }

    override fun getErrorStream(): InputStream? =
        response?.takeIf { it.code >= 400 }?.body?.byteStream()

    override fun getHeaderField(name: String?): String? =
        if (name == null) null else reply()?.header(name)

    override fun getHeaderFieldKey(n: Int): String? {
        val headers: Headers = reply()?.headers ?: return null
        return if (n >= 1 && n <= headers.size) headers.name(n - 1) else null
    }

    override fun getHeaderField(n: Int): String? {
        val headers: Headers = reply()?.headers ?: return null
        return if (n >= 1 && n <= headers.size) headers.value(n - 1) else null
    }

    override fun getHeaderFields(): Map<String, List<String>> {
        val headers = reply()?.headers ?: return emptyMap()
        val fields = TreeMap<String, MutableList<String>>(String.CASE_INSENSITIVE_ORDER)
        for (i in 0 until headers.size) fields.getOrPut(headers.name(i)) { mutableListOf() }.add(headers.value(i))
        return fields
    }

    override fun disconnect() {
        registration?.dispose()
        registration = null
        response?.close()
    }

    override fun usingProxy(): Boolean = false

    private fun reply(): Response? = try {
        send()
    } catch (_: IOException) {
        null
    }

    private fun send(): Response {
        response?.let { return it }
        failure?.let { throw it }
        try {
            val call = client.newBuilder()
                .connectTimeout(connectTimeout.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(readTimeout.toLong(), TimeUnit.MILLISECONDS)
                .writeTimeout(readTimeout.toLong(), TimeUnit.MILLISECONDS)
                .followRedirects(instanceFollowRedirects)
                .followSslRedirects(false)
                .build()
                .newCall(request())
            registration = call.registerCancellation(cancellation)
            return call.execute().also { response = it }
        } catch (e: IOException) {
            failure = e
            throw e
        } catch (e: IllegalArgumentException) {
            val wrapped = IOException(e.message, e)
            failure = wrapped
            throw wrapped
        } finally {
            if (response == null) {
                registration?.dispose()
                registration = null
            }
        }
    }

    private fun request(): Request {
        val builder = Request.Builder().url(super.getURL())
        requestHeaders.forEach { (key, values) -> values.forEach { builder.addHeader(key, it) } }
        if ("User-Agent" !in requestHeaders) {
            builder.header("User-Agent", System.getProperty("http.agent") ?: "DazzIt")
        }
        val bytes = upload?.toByteArray()
        val body = when {
            verb == "GET" || verb == "HEAD" -> null
            bytes != null -> {
                val type = getRequestProperty("Content-Type") ?: "application/x-www-form-urlencoded"
                bytes.toRequestBody(type.toMediaTypeOrNull())
            }
            verb in setOf("POST", "PUT", "PATCH", "PROPFIND") -> ByteArray(0).toRequestBody()
            else -> null
        }
        return builder.method(verb, body).build()
    }
}
