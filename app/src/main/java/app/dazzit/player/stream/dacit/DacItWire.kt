package app.dazzit.player.stream.dacit

// Adapted from the owner’s DACIt v6 (androidoreo8/DACIt, fc05b16).

import app.dazzit.player.core.AudioFormat
import java.io.*
import java.net.InetAddress
import java.nio.ByteBuffer

const val PORT = 7345
const val DISCO_PORT = 7346
const val CMD_PORT = 7347
const val MAGIC = 0x44414331
const val MAGIC_FRAMED = 0x44414332
const val MAGIC_UDP = 0x44414333
const val PKT_AUDIO = 1
const val PKT_CMD = 2

const val ENC_PCM_16 = 1
const val ENC_PCM_24 = 2
const val ENC_PCM_FLOAT = 3
const val ENC_OPUS = 4
const val ENC_AAC = 5
const val ENC_FLAC = 6
const val ENC_DOP_64 = 7

const val CMD_PLAY = 0x01
const val CMD_PAUSE = 0x02
const val CMD_NEXT = 0x03
const val CMD_PREV = 0x04
const val CMD_VOL_UP = 0x05
const val CMD_VOL_DOWN = 0x06
const val CMD_SHUTDOWN = 0x07
const val CMD_PAUSE_STREAM = 0x08
const val CMD_RESUME_STREAM = 0x09
const val CMD_STATE_PLAYING = 0x0A
const val CMD_STATE_PAUSED = 0x0B
const val CMD_STATE_NOCONTROL = 0x0C
const val CMD_STATE_NEXT = 0x0D
const val CMD_STATE_PREV = 0x0E
const val CMD_SEEK_FWD = 0x0F
const val CMD_SEEK_BACK = 0x10
const val CMD_SEEK_END = 0x11

fun encodeSeekStepCmd(forward: Boolean, stepSec: Int): Int {
    val clamped = stepSec.coerceIn(1, 60)
    return (if (forward) 0x20 else 0x60) + clamped
}

fun decodeSeekStepCmd(cmd: Int): Pair<Boolean, Int>? = when (cmd) {
    in 0x21..0x5C -> true to (cmd - 0x20)
    in 0x61..0x9C -> false to (cmd - 0x60)
    else -> null
}

fun isSeekCmd(cmd: Int): Boolean =
    cmd == CMD_SEEK_FWD || cmd == CMD_SEEK_BACK || cmd == CMD_SEEK_END || decodeSeekStepCmd(cmd) != null

internal const val SPP_ID = "8f4b6c10-3a9d-4d2b-9f1a-7c5e2b8a1042"
internal const val UDP_HEADER = 18

internal fun trustedPeer(value: String): InetAddress {
    val parts = value.trim().split('.')
    require(parts.size == 4 && parts.all { it.length in 1..3 && it.all(Char::isDigit) && it.toInt() in 0..255 }) {
        "Enter a private IPv4 address"
    }
    return InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray()).also {
        require(it.isSiteLocalAddress) { "Use a trusted private network" }
    }
}

internal fun pcmFormat(rate: Int, channels: Int, encoding: Int): AudioFormat {
    require(rate in 8000..768000 && channels in 1..2)
    val bits = when (encoding) {
        ENC_PCM_16 -> 16
        ENC_PCM_24 -> 24
        else -> error("Set DACIt to 16/24-bit integer PCM")
    }
    return AudioFormat(rate, bits, channels)
}

internal fun readHeader(input: DataInputStream, framed: Boolean): AudioFormat {
    require(input.readInt() == if (framed) MAGIC_FRAMED else MAGIC)
    return pcmFormat(input.readInt(), input.readInt(), input.readInt())
}

internal fun parseCommands(input: InputStream, parser: ControlStreamParser) {
    val buffer = ByteArray(4096)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count > 0) parser.feedBytes(buffer, 0, count)
    }
}

internal class FramedTransportMux(private val rawOut: OutputStream) {
    private val lock = Any()
    private var headerSent = false
    private var scratch = ByteArray(8192)

    val audioOut: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            synchronized(lock) {
                if (!headerSent) {
                    headerSent = true
                    rawOut.write(b, off, len)
                    rawOut.flush()
                    return
                }
                val needed = 5 + len
                if (scratch.size < needed) scratch = ByteArray(needed)
                scratch[0] = PKT_AUDIO.toByte()
                scratch[1] = (len ushr 24).toByte()
                scratch[2] = (len ushr 16).toByte()
                scratch[3] = (len ushr 8).toByte()
                scratch[4] = len.toByte()
                System.arraycopy(b, off, scratch, 5, len)
                rawOut.write(scratch, 0, needed)
            }
        }

        override fun flush() {
            synchronized(lock) { rawOut.flush() }
        }
    }

    val cmdOut: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            synchronized(lock) {
                if (!headerSent) return
                val pkt = ByteArray(5 + len)
                pkt[0] = PKT_CMD.toByte()
                pkt[1] = (len ushr 24).toByte()
                pkt[2] = (len ushr 16).toByte()
                pkt[3] = (len ushr 8).toByte()
                pkt[4] = len.toByte()
                System.arraycopy(b, off, pkt, 5, len)
                rawOut.write(pkt, 0, pkt.size)
                rawOut.flush()
            }
        }

        override fun flush() {
            synchronized(lock) { rawOut.flush() }
        }
    }
}
// Opt-in Dazz It session extension. Legacy DACIt stays on DAC1/2/3.
internal const val SESSION = 0x445a5331
internal const val TRACK_EXT = 0x42
internal const val END_EXT = 0x43
internal const val ADPCM = 0x40
internal const val SEEK_ABSOLUTE = 0x41

internal fun absoluteSeek(ms: Long) =
    ControlEnvelope.buildFrame(SEEK_ABSOLUTE, ByteBuffer.allocate(8).putLong(ms.coerceAtLeast(0)).array())

internal fun bluetoothDivisor(rate: Int): Int =
    (1..16).firstOrNull { rate % it == 0 && rate / it in 8000..48000 }
        ?: error("Unsupported Bluetooth source rate")

internal const val SOURCE_EXT = 0x45
