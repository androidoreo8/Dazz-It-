package app.dazzit.player.net

import app.dazzit.player.core.DnsOverHttpsConfig
import app.dazzit.player.core.DnsOverHttpsPreset
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException

class SecureDnsTest {
    private val systemAddress = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1))
    private val systemNames = mutableListOf<String>()
    private val routes = mutableListOf<Pair<String, List<String>>>()
    private val failures = mutableListOf<String>()
    private var queries = 0
    private var now = 0L

    private fun resolver(
        config: DnsOverHttpsConfig,
        exchange: (ByteArray) -> ByteArray = { reply(it, ttl = 120) },
    ) = SecureDnsResolver(
        config = { config },
        system = {
            synchronized(systemNames) { systemNames += it }
            listOf(systemAddress)
        },
        transportFactory = { endpoint, bootstrap ->
            routes += endpoint to bootstrap
            DohTransport { query ->
                synchronized(this) { queries++ }
                exchange(query)
            }
        },
        clockMs = { now },
        onFailure = { failures += it },
    )

    /** A reply echoing the question, with one address record of the asked type. */
    private fun reply(query: ByteArray, ttl: Int, rcode: Int = 0, records: Int = 1): ByteArray {
        val type = query[query.size - 3].toInt()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0x81.toByte(), (0x80 or rcode).toByte(), 0, 1, 0, records.toByte(), 0, 0, 0, 0))
        out.write(query, 12, query.size - 12)
        repeat(records) {
            val data = if (type == DnsWire.TYPE_A) byteArrayOf(93, 1, 2, 3) else ByteArray(16).also { it[0] = 0x20 }
            out.write(byteArrayOf(0xC0.toByte(), 12, 0, type.toByte(), 0, 1))
            out.write(byteArrayOf(0, 0, (ttl shr 8).toByte(), ttl.toByte(), 0, data.size.toByte()))
            out.write(data)
        }
        return out.toByteArray()
    }

    private val on = DnsOverHttpsConfig(enabled = true)

    @Test
    fun queryFollowsTheDnsWireFormat() {
        assertArrayEquals(
            byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 2, 'a'.code.toByte(), 'b'.code.toByte(), 2,
                'i'.code.toByte(), 'o'.code.toByte(), 0, 0, 28, 0, 1),
            DnsWire.query("ab.io.", DnsWire.TYPE_AAAA),
        )
        assertThrows(IOException::class.java) { DnsWire.parse(byteArrayOf(0, 0, 1), DnsWire.TYPE_A) }
    }

    @Test
    fun eachPresetMapsToItsEndpointAndBootstrapAddresses() {
        for (preset in DnsOverHttpsPreset.entries.filter { it != DnsOverHttpsPreset.CUSTOM }) {
            routes.clear()
            resolver(on.copy(preset = preset)).lookup("music.youtube.com")
            assertEquals(listOf(preset.endpointUrl!! to preset.bootstrapIps), routes)
        }
        routes.clear()
        resolver(
            on.copy(
                preset = DnsOverHttpsPreset.CUSTOM,
                customUrl = "https://DNS.example.com/dns-query/",
                customBootstrap = "192.0.2.1, 2001:db8::1 nonsense",
            ),
        ).lookup("music.youtube.com")
        assertEquals(
            listOf("https://dns.example.com/dns-query" to listOf("192.0.2.1", "2001:db8::1")),
            routes,
        )
        assertTrue(systemNames.isEmpty())
    }

    @Test
    fun disabledUsesOnlyNormalDns() {
        assertEquals(listOf(systemAddress), resolver(DnsOverHttpsConfig()).lookup("music.youtube.com"))
        assertEquals(listOf("music.youtube.com"), systemNames)
        assertTrue(routes.isEmpty())
    }

    @Test
    fun localNamesAndAddressLiteralsSkipSecureDns() {
        val local = listOf(
            "192.168.1.20", "8.8.8.8", "[fe80::1]", "::1", "localhost", "nas", "tower.local",
            "Receiver.LAN.", "box.home.arpa", "media.internal", "pi.fritz.box", "host.tail1.ts.net",
        )
        val resolver = resolver(on)
        local.forEach { resolver.lookup(it) }
        assertEquals(local, systemNames)
        assertTrue(routes.isEmpty())
        assertFalse(LanHosts.usesSystemDns("local.example.com"))
        assertFalse(LanHosts.usesSystemDns("evil-lan.com"))
    }

    @Test
    fun answersAreCachedForTheirTtlWithinBounds() {
        val resolver = resolver(on, exchange = { reply(it, ttl = 1) })
        val first = resolver.lookup("example.com")
        assertEquals(2, first.size)
        assertEquals(2, queries)
        now = 29_000
        resolver.lookup("example.com")
        assertEquals(2, queries)
        now = 31_000
        resolver.lookup("example.com")
        assertEquals(4, queries)
    }

    @Test
    fun resolverFailureFailsClosed() {
        val resolver = resolver(on, exchange = { throw IOException("unreachable") })
        val error = assertThrows(SecureDnsException::class.java) { resolver.lookup("example.com") }
        assertTrue(error.message!!.contains("unreachable"))
        assertTrue(systemNames.isEmpty())
        assertEquals(1, failures.size)
    }

    @Test
    fun serverErrorFailsClosedButUnknownNameIsOrdinary() {
        val broken = resolver(on, exchange = { reply(it, ttl = 60, rcode = 2, records = 0) })
        assertThrows(SecureDnsException::class.java) { broken.lookup("example.com") }

        failures.clear()
        val missing = resolver(on, exchange = { reply(it, ttl = 60, rcode = 3, records = 0) })
        val error = assertThrows(UnknownHostException::class.java) { missing.lookup("nope.example.com") }
        assertFalse(error is SecureDnsException)
        assertTrue(failures.isEmpty())
        assertTrue(systemNames.isEmpty())
    }

    @Test
    fun invalidCustomAddressFailsClosed() {
        val resolver = resolver(on.copy(preset = DnsOverHttpsPreset.CUSTOM, customUrl = "http://plain.example.com"))
        assertThrows(SecureDnsException::class.java) { resolver.lookup("example.com") }
        assertTrue(systemNames.isEmpty())
        assertTrue(routes.isEmpty())
    }

    @Test
    fun okHttpBackedConnectionBehavesLikeThePlatformOne() {
        val seen = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            seen += "${request.method} ${request.header("Range")} $body"
            val code = if (request.url.encodedPath == "/missing") 404 else 206
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .header("Content-Range", "bytes 0-1/2")
                .body("hi".toResponseBody("text/plain".toMediaType()))
                .build()
        }).build()

        val ok = OkHttpUrlConnection(URL("https://example.com/a"), client)
        ok.setRequestProperty("Range", "bytes=0-1")
        ok.doOutput = true
        ok.outputStream.use { it.write("q=1".toByteArray()) }
        assertEquals(206, ok.responseCode)
        assertEquals("bytes 0-1/2", ok.getHeaderField("content-range"))
        assertEquals("hi", ok.inputStream.bufferedReader().readText())
        ok.disconnect()

        val missing = OkHttpUrlConnection(URL("https://example.com/missing"), client)
        assertEquals(404, missing.responseCode)
        assertThrows(IOException::class.java) { missing.inputStream }
        assertEquals("hi", missing.errorStream!!.bufferedReader().readText())

        assertEquals(listOf("POST bytes=0-1 q=1", "GET null "), seen)
    }
}
