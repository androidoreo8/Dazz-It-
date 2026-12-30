package app.dazzit.player.stream.dacit.pair

import app.dazzit.player.stream.dacit.pair.ControlRole.CONTROLLER
import app.dazzit.player.stream.dacit.pair.ControlRole.PLAYER
import app.dazzit.player.stream.dacit.pair.PairTlsTest.Companion.a
import app.dazzit.player.stream.dacit.pair.PairTlsTest.Companion.b
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assume.assumeTrue
import org.junit.Test
import uniffi.dazzit_core.RemoteSignal.*

class ControlGrantTest {
    private fun loopback(host: (Socket) -> Unit, join: (Socket) -> Unit) {
        val loop = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loop).use { server ->
            server.soTimeout = 8000
            val task = FutureTask { server.accept().use(host) }
            Thread(task).start()
            try {
                Socket(loop, server.localPort).use(join)
            } finally {
                task.get(10, TimeUnit.SECONDS)
            }
        }
    }

    @Test fun missingConsentUnknownPeerAndStaleGrantDenied() {
        check(runCatching { ControlGrant(a, b.pin, null) { 0 } }.isFailure)
        check(runCatching { ControlGrant(a, null, PLAYER) { 0 } }.isFailure)
        check(runCatching { ControlGrant(a, a.pin, PLAYER) { 0 } }.isFailure)
        var now = 0L
        val grant = ControlGrant(a, b.pin, PLAYER) { now }
        now = 60_000
        grant.use {
            val transport = Socket()
            check(runCatching { it.connect(transport, true) {} }.isFailure && transport.isClosed)
        }
    }

    @Test fun wrongPeerSameRoleAndPairingCannotEnterControl() {
        val delivered = AtomicInteger()
        for (scenario in 0..3) {
            val host = ControlGrant(a, if (scenario == 0) "0".repeat(64) else b.pin, PLAYER) { 0 }
            val join = ControlGrant(b, a.pin, if (scenario == 1) PLAYER else CONTROLLER) { 0 }
            if (scenario == 3) host.close()
            loopback({ socket ->
                check(runCatching { host.connect(socket, true) { delivered.incrementAndGet() } }.isFailure)
            }, { socket ->
                check(runCatching {
                    if (scenario == 2) PairAttempt(b.pin, a.pin, a.pin) { 0 }.verify(b, socket, false)
                    else join.connect(socket, false) { delivered.incrementAndGet() }
                }.isFailure)
            })
            join.close()
            check(host.closed && delivered.get() == 0)
        }
    }

    // These cases require a matching host cdylib. Android's ordinary JVM job only
    // packages ARM libraries, so run with the host UniFFI library override.
    private fun requireHostCore() {
        assumeTrue(System.getProperty("uniffi.component.dazzit_core.libraryOverride") != null)
    }

    @Test fun nativeLoopbackInBothDirectionsAndNoReuse() {
        requireHostCore()
        for (hostControls in listOf(true, false)) {
            val host = ControlGrant(a, b.pin, if (hostControls) CONTROLLER else PLAYER) { 0 }
            val join = ControlGrant(b, a.pin, if (hostControls) PLAYER else CONTROLLER) { 0 }
            val count = AtomicInteger()
            fun endpoint(channel: ControlGrant.Channel, controller: Boolean) {
                if (controller) {
                    channel.send(PAUSE)
                    channel.receive { check(it == PAUSED); count.incrementAndGet() }
                } else {
                    channel.receive { check(it == PAUSE); count.incrementAndGet() }
                    channel.send(PAUSED)
                }
            }
            loopback({ host.connect(it, true) { ch -> endpoint(ch, hostControls) } },
                { join.connect(it, false) { ch -> endpoint(ch, !hostControls) } })
            check(host.closed && join.closed && count.get() == 2)
            check(runCatching { join.connect(Socket(), false) {} }.isFailure)
        }
    }

    @Test fun nativeAuthenticatedPeerCannotInjectStateOrReplay() {
        requireHostCore()
        // A paired but misbehaving controller must still satisfy the Rust policy.
        for (scenario in listOf("state", "gap", "wrong-session", "replay", "burst")) {
            val now = java.util.concurrent.atomic.AtomicLong(0)
            val grant = ControlGrant(a, b.pin, PLAYER, now::get)
            val seen = mutableListOf<uniffi.dazzit_core.RemoteSignal>()
            val repeat = scenario == "replay" || scenario == "burst"
            loopback({ socket ->
                grant.connect(socket, true) { channel ->
                    if (repeat) channel.receive { seen.add(it) }
                    if (scenario != "burst") now.set(500)
                    check(runCatching { channel.receive { seen.add(it) } }.isFailure)
                    check(grant.closed)
                }
            }, { socket ->
                b.withPinnedTls(a.pin, socket, false) { tls ->
                    val input = java.io.DataInputStream(tls.inputStream)
                    val out = java.io.DataOutputStream(tls.outputStream)
                    out.writeBytes("DZC1 CONTROLLER\n")
                    out.write(ByteArray(16) { 42 })
                    out.flush()
                    check(input.readLineForTest() == "DZC1 PLAYER")
                    val nonce = ByteArray(16).also { input.readFully(it) }
                    if (scenario == "wrong-session") nonce[0] = (nonce[0].toInt() xor 1).toByte()
                    fun frame(sequence: Int, code: Int) {
                        out.write(nonce)
                        out.writeInt(sequence)
                        out.writeByte(code)
                    }
                    if (repeat) frame(1, 1)
                    frame(if (scenario == "gap" || scenario == "burst") 2 else 1,
                        if (scenario == "state") 0x81 else 1)
                    out.flush()
                }
            })
            check(seen == if (repeat) listOf(PAUSE) else emptyList())
        }
    }

    private fun java.io.DataInputStream.readLineForTest(): String {
        val line = ByteArray("DZC1 PLAYER\n".length)
        readFully(line)
        return line.decodeToString().trimEnd('\n')
    }

    @Test fun nativeRevocationInterruptsBlockedRead() {
        requireHostCore()
        val host = ControlGrant(a, b.pin, PLAYER) { 0 }
        val join = ControlGrant(b, a.pin, CONTROLLER) { 0 }
        val calls = AtomicInteger()
        val waiting = java.util.concurrent.CountDownLatch(1)
        loopback({ socket ->
            host.connect(socket, true) { channel ->
                waiting.countDown()
                check(runCatching { channel.receive { calls.incrementAndGet() } }.isFailure)
            }
        }, { socket ->
            join.connect(socket, false) { channel ->
                check(waiting.await(3, TimeUnit.SECONDS))
                host.close()
                check(runCatching { channel.receive { calls.incrementAndGet() } }.isFailure)
            }
        })
        check(calls.get() == 0 && host.closed && join.closed)
    }
}
