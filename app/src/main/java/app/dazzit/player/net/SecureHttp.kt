package app.dazzit.player.net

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

/**
 * Opens [url] for HTTP. The platform connection cannot use a custom resolver, so names that
 * need Secure DNS get an OkHttp-backed connection instead. Otherwise nothing changes.
 */
internal fun openHttp(url: URL): HttpURLConnection =
    if (SecureDns.appliesTo(url.host)) OkHttpUrlConnection(url, secureClient)
    else url.openConnection() as HttpURLConnection

/** The parts of [HttpURLConnection] this app uses, carried out by OkHttp. */
internal class OkHttpUrlConnection(
    url: URL,
    private val client: OkHttpClient,
) : HttpURLConnection(url) {
    private val requestHeaders = TreeMap<String, MutableList<String>>(String.CASE_INSENSITIVE_ORDER)
    private var verb = "GET"
    private var upload: ByteArrayOutputStream? = null
    private var response: Response? = null
    private var failure: IOException? = null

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
            return call.execute().also { response = it }
        } catch (e: IOException) {
            failure = e
            throw e
        } catch (e: IllegalArgumentException) {
            val wrapped = IOException(e.message, e)
            failure = wrapped
            throw wrapped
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
