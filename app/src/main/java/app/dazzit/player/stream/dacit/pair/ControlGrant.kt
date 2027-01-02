package app.dazzit.player.stream.dacit.pair

import java.io.Closeable
import java.io.DataInputStream
import java.net.Socket
import java.security.SecureRandom
import java.util.Timer
import java.util.TimerTask
import javax.net.ssl.SSLSocket
import uniffi.dazzit_core.RemotePolicy
import uniffi.dazzit_core.RemoteSignal

internal enum class ControlRole { CONTROLLER, PLAYER }

/** One foreground decision, for one saved peer, in one direction. Never opens a listener. */
internal class ControlGrant(
    private val identity: PairIdentity,
    savedPeer: String?,
    consent: ControlRole?,
    private val now: () -> Long,
) : Closeable {
    private val peer = requireNotNull(savedPeer).also { require(validPin(it) && it != identity.pin) }
    private val controller = requireNotNull(consent) == ControlRole.CONTROLLER
    private val opened = now()
    private var socket: Socket? = null
    private var policy: RemotePolicy? = null
    @Volatile var closed = false
        private set

    private val expiry = Timer("DACIt consent expiry", true).apply {
        schedule(object : TimerTask() {
            override fun run() = this@ControlGrant.close()
        }, 60_000)
    }

    @Synchronized private fun live(): ULong {
        val time = now()
        check(!closed && time - opened in 0L until 60_000L)
        return time.toULong()
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        expiry.cancel()
        runCatching { socket?.close() } // interrupts reads, including a pending handshake
        policy?.revoke()
    }

    // Socket ownership ends here, including on failed pin, missing consent or malformed data.
    fun connect(transport: Socket, host: Boolean, ready: (Channel) -> Unit) {
        transport.use {
            synchronized(this) {
                live()
                check(socket == null)
                socket = transport
            }
            try {
                identity.withPinnedTls(peer, transport, host) { tls ->
                    live()
                    val hello = if (controller) "DZC1 CONTROLLER\n" else "DZC1 PLAYER\n"
                    val expected = if (controller) "DZC1 PLAYER\n" else "DZC1 CONTROLLER\n"
                    val local = ByteArray(16).also { SecureRandom().nextBytes(it) }
                    tls.outputStream.apply { write(hello.toByteArray()); write(local); flush() }
                    val input = DataInputStream(tls.inputStream)
                    check(expected.toByteArray().all { byte -> input.read() == byte.toInt() })
                    val remote = ByteArray(16).also { input.readFully(it) }
                    check(!local.contentEquals(remote))
                    // Both sides must have completed TLS and opted into complementary roles.
                    RemotePolicy(controller, local, remote, live()).use { gate ->
                        synchronized(this) {
                            live()
                            policy = gate
                        }
                        try {
                            ready(PinnedChannel(tls, input))
                        } finally {
                            close()
                        }
                    }
                }
            } finally {
                close()
            }
        }
    }

    /** Direction and signal validity are checked by Rust on both send and receipt.
     * No player reference, transport handle, generic bytes or paths leave this API. */
    interface Channel {
        fun send(signal: RemoteSignal)
        fun receive(deliver: (RemoteSignal) -> Unit)
    }

    private inner class PinnedChannel(
        private val tls: SSLSocket,
        private val input: DataInputStream,
    ) : Channel {
        private inline fun guarded(action: () -> Unit) {
            try {
                live()
                action()
            } catch (failure: Throwable) {
                close()
                throw failure
            }
        }

        override fun send(signal: RemoteSignal) = guarded {
            val bytes = synchronized(this@ControlGrant) {
                checkNotNull(policy?.encode(signal, live()))
            }
            tls.outputStream.apply { write(bytes); flush() }
        }

        override fun receive(deliver: (RemoteSignal) -> Unit) = guarded {
            val frame = ByteArray(21)
            input.readFully(frame)
            synchronized(this@ControlGrant) {
                val signal = checkNotNull(policy?.accept(frame, live()))
                live()
                deliver(signal)
            }
        }
    }
}
