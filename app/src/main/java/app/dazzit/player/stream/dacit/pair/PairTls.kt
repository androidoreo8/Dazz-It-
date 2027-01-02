package app.dazzit.player.stream.dacit.pair

import java.net.Socket
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

internal fun fingerprint(cert: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
        .joinToString("") { "%02X".format(it) }

internal fun validPin(value: String) = value.matches(Regex("[0-9A-F]{64}"))

// Supply only the dedicated app identity, never another key from AndroidKeyStore.
internal class PairIdentity(private val cert: X509Certificate, private val key: PrivateKey) : X509KeyManager {
    val pin = fingerprint(cert)
    init {
        cert.checkValidity()
        require(cert.publicKey.algorithm == "EC" && key.algorithm == "EC")
    }
    override fun getPrivateKey(alias: String?) = key.takeIf { alias == "pair" }
    override fun getCertificateChain(alias: String?) = arrayOf(cert).takeIf { alias == "pair" }
    override fun getClientAliases(type: String?, issuers: Array<out Principal>?) =
        arrayOf("pair").takeIf { type == "EC" }
    override fun getServerAliases(type: String?, issuers: Array<out Principal>?) = getClientAliases(type, issuers)
    override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) =
        "pair".takeIf { types?.contains("EC") == true }
    override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?) =
        "pair".takeIf { type == "EC" }
}

// The full, independently supplied SPKI pin is the only trust anchor. TLS proves
// possession of the private key. No CA, address or discovery-name fallback.
private class PinnedPeer(private val expected: String) : X509TrustManager {
    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = verify(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = verify(chain)
    private fun verify(chain: Array<out X509Certificate>?) {
        val leaf = chain?.singleOrNull() ?: throw CertificateException()
        leaf.checkValidity()
        if (leaf.publicKey.algorithm != "EC" || fingerprint(leaf) != expected) throw CertificateException()
    }
}

internal class PairCooldown {
    private var last: Long? = null
    @Synchronized fun acquire(now: Long) {
        check(last?.let { now - it < 5000L } != true)
        last = now
    }
}

/** Single-use foreground permission. No control capability or shared stream token. */
internal class PairAttempt(
    private val local: String,
    private val expected: String,
    private val saved: String?,
    private val now: () -> Long,
) {
    private val opened = now()
    private var consumed = false
    private var cancelled = false
    private var proven = false

    init {
        require(validPin(local) && validPin(expected) && local != expected)
        require(saved == null || expected == saved)
    }

    @Synchronized fun cancel() { cancelled = true }

    @Synchronized fun checkLive() {
        check(!cancelled && now() - opened in 0L until 60_000L)
    }

    @Synchronized fun verifiedPin(): String {
        checkLive()
        check(proven)
        return expected
    }

    @Synchronized private fun consume(identity: PairIdentity) {
        checkLive()
        check(!consumed && identity.pin == local)
        consumed = true
    }

    fun verify(identity: PairIdentity, transport: Socket, host: Boolean) {
        consume(identity)
        identity.withPinnedTls(expected, transport, host) {
            checkLive()
            // TLS 1.3 clients must wait for server confirmation of client auth.
            // The only permitted payload is a fixed, role-specific acknowledgement.
            val mode = if (saved == null) "PAIR" else "CHECK"
            val localAck = "DZI1 $mode HOST\n".toByteArray()
            val peerAck = "DZI1 $mode JOIN\n".toByteArray()
            it.outputStream.apply { write(if (host) localAck else peerAck); flush() }
            val ack = if (host) peerAck else localAck
            check(ack.all { byte -> it.inputStream.read() == byte.toInt() })
        }
        synchronized(this) {
            checkLive()
            proven = true
        }
    }
}

// Shared TLS adapter only. Pairing and control have separate consent and wire formats.
internal fun PairIdentity.withPinnedTls(
    expected: String,
    transport: Socket,
    host: Boolean,
    authenticated: (SSLSocket) -> Unit,
) {
    require(validPin(expected) && expected != pin)
    // Each attempt gets a fresh TLS context. No cached session or early data.
    val context = SSLContext.getInstance("TLS").apply {
        init(arrayOf(this@withPinnedTls), arrayOf(PinnedPeer(expected)), null)
    }
    val tls = context.socketFactory.createSocket(transport, "dacit.invalid", transport.port, true) as SSLSocket
    tls.use {
        it.useClientMode = !host
        if (host) it.needClientAuth = true
        it.enabledProtocols = arrayOf("TLSv1.3")
        it.soTimeout = 6000
        it.startHandshake()
        check(it.session.protocol == "TLSv1.3")
        check(fingerprint(it.session.peerCertificates.single() as X509Certificate) == expected)
        authenticated(it)
    }
}
