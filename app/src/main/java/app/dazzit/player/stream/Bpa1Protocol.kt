package app.dazzit.player.stream

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.usb.PcmPacker
import uniffi.dazzit_core.Bpa1StreamSession
import uniffi.dazzit_core.bpa1DecodeAudioFrame
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import kotlin.math.max
import kotlin.math.min

/**
 * Kotlin companion for the locked BPA1 v1 wire protocol (`BRIEF.md` section 7 &
 * `rust-core/src/stream/bpa1.rs`).
 *
 * Uses the exact 16-byte little-endian audio frame header ("BPA1") and
 * length-prefixed (`u16 LE len + u8 type + body`) control channel.
 */
object Bpa1Protocol {
    const val MAGIC_TEXT = "BPA1"
    const val MAGIC_U32_LE = 0x31415042
    const val HEADER_BYTES = 16
    const val PROTOCOL_VERSION = 1
    const val MAX_CONTROL_FRAME_BYTES = 64 * 1024
    const val MDNS_SERVICE_TYPE = "_dazzit-bpa1._tcp."
    const val CAPABILITY_PCM_EXACT = 0x01
    const val CAPABILITY_FLOW_CONTROL = 0x02
    // Opt-in: initial credit, one report per accepted packet, TrackEnd echoed after drain.
    const val CAPABILITY_PACKET_CREDIT = 0x04
    const val CAPABILITY_WINDOW = 0x08

    private val random = SecureRandom()

    fun generatePairingToken(): String {
        val value = random.nextInt(900_000) + 100_000
        return value.toString()
    }

    fun buildPairingUri(
        host: String,
        controlPort: Int,
        pairingToken: String,
        deviceName: String,
    ): String {
        val safeHost = host.ifBlank { "127.0.0.1" }
        val encodedToken = URLEncoder.encode(pairingToken, StandardCharsets.UTF_8.name())
        val encodedName = URLEncoder.encode(deviceName, StandardCharsets.UTF_8.name())
        return "dazzit-bpa1://$safeHost:$controlPort?token=$encodedToken&name=$encodedName"
    }

    data class PairingEndpoint(
        val host: String,
        val controlPort: Int,
        val token: String,
        val deviceName: String,
    )

    fun parsePairingUri(uri: String): PairingEndpoint? {
        if (!uri.startsWith("dazzit-bpa1://")) return null
        val withoutScheme = uri.removePrefix("dazzit-bpa1://")
        val qIdx = withoutScheme.indexOf('?')
        val authority = if (qIdx >= 0) withoutScheme.substring(0, qIdx) else withoutScheme
        val query = if (qIdx >= 0) withoutScheme.substring(qIdx + 1) else ""
        val colonIdx = authority.lastIndexOf(':')
        if (colonIdx <= 0) return null
        val host = authority.substring(0, colonIdx)
        val port = authority.substring(colonIdx + 1).toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val params = mutableMapOf<String, String>()
        if (query.isNotEmpty()) {
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq)
                    val v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8.name())
                    params[k] = v
                }
            }
        }
        val token = params["token"] ?: return null
        val name = params["name"].orEmpty().ifBlank { host }
        return PairingEndpoint(host = host, controlPort = port, token = token, deviceName = name)
    }

    data class Bpa1Header(
        val sampleRate: Int,
        val bitDepth: Int,
        val channels: Int,
        val payloadBytes: Int,
        val sequence: UInt,
    ) {
        val slotBytes: Int get() = bitDepth / 8
        val frameBytes: Int get() = channels * slotBytes
        val audioFormat: AudioFormat
            get() = AudioFormat(
                sampleRate = sampleRate,
                bitDepth = bitDepth,
                channels = channels,
            )

        fun validate(): Boolean {
            if (sampleRate !in 8_000..768_000) return false
            if (bitDepth != 16 && bitDepth != 24 && bitDepth != 32) return false
            if (channels !in 1..8) return false
            if (payloadBytes !in 0..0xFFFF) return false
            val fb = frameBytes
            return fb > 0 && payloadBytes % fb == 0
        }

        fun encode(): ByteArray {
            require(validate()) { "Invalid BPA1 header parameters" }
            val out = ByteArray(HEADER_BYTES)
            out[0] = 'B'.code.toByte()
            out[1] = 'P'.code.toByte()
            out[2] = 'A'.code.toByte()
            out[3] = '1'.code.toByte()
            out[4] = (sampleRate and 0xFF).toByte()
            out[5] = ((sampleRate ushr 8) and 0xFF).toByte()
            out[6] = ((sampleRate ushr 16) and 0xFF).toByte()
            out[7] = ((sampleRate ushr 24) and 0xFF).toByte()
            out[8] = bitDepth.toByte()
            out[9] = channels.toByte()
            out[10] = (payloadBytes and 0xFF).toByte()
            out[11] = ((payloadBytes ushr 8) and 0xFF).toByte()
            val seq = sequence.toInt()
            out[12] = (seq and 0xFF).toByte()
            out[13] = ((seq ushr 8) and 0xFF).toByte()
            out[14] = ((seq ushr 16) and 0xFF).toByte()
            out[15] = ((seq ushr 24) and 0xFF).toByte()
            return out
        }

        companion object {
            fun decode(bytes: ByteArray, offset: Int = 0): Bpa1Header {
                require(offset >= 0 && bytes.size - offset >= HEADER_BYTES) { "Truncated BPA1 header" }
                require(
                    bytes[offset] == 'B'.code.toByte() &&
                        bytes[offset + 1] == 'P'.code.toByte() &&
                        bytes[offset + 2] == 'A'.code.toByte() &&
                        bytes[offset + 3] == '1'.code.toByte(),
                ) { "Invalid BPA1 magic" }
                val sampleRate = (bytes[offset + 4].toInt() and 0xFF) or
                    ((bytes[offset + 5].toInt() and 0xFF) shl 8) or
                    ((bytes[offset + 6].toInt() and 0xFF) shl 16) or
                    ((bytes[offset + 7].toInt() and 0xFF) shl 24)
                val bitDepth = bytes[offset + 8].toInt() and 0xFF
                val channels = bytes[offset + 9].toInt() and 0xFF
                val payloadBytes = (bytes[offset + 10].toInt() and 0xFF) or
                    ((bytes[offset + 11].toInt() and 0xFF) shl 8)
                val seqInt = (bytes[offset + 12].toInt() and 0xFF) or
                    ((bytes[offset + 13].toInt() and 0xFF) shl 8) or
                    ((bytes[offset + 14].toInt() and 0xFF) shl 16) or
                    ((bytes[offset + 15].toInt() and 0xFF) shl 24)
                val hdr = Bpa1Header(
                    sampleRate = sampleRate,
                    bitDepth = bitDepth,
                    channels = channels,
                    payloadBytes = payloadBytes,
                    sequence = seqInt.toUInt(),
                )
                require(hdr.validate()) { "Invalid BPA1 header fields" }
                return hdr
            }
        }
    }

    data class DecodedAudioFrame(
        val header: Bpa1Header,
        val samplesMsbI32: IntArray,
        val payloadBytesCopy: ByteArray,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DecodedAudioFrame) return false
            return header == other.header &&
                samplesMsbI32.contentEquals(other.samplesMsbI32) &&
                payloadBytesCopy.contentEquals(other.payloadBytesCopy)
        }

        override fun hashCode(): Int {
            var res = header.hashCode()
            res = 31 * res + samplesMsbI32.contentHashCode()
            res = 31 * res + payloadBytesCopy.contentHashCode()
            return res
        }
    }

    fun decodeAudioFrame(frameBytes: ByteArray): DecodedAudioFrame {
        val hdr = Bpa1Header.decode(frameBytes, 0)
        val expectedLen = HEADER_BYTES + hdr.payloadBytes
        require(frameBytes.size == expectedLen) {
            "BPA1 frame length mismatch: expected $expectedLen, got ${frameBytes.size}"
        }
        val payloadCopy = frameBytes.copyOfRange(HEADER_BYTES, expectedLen)
        val rustSamples = runCatching {
            val decoded = bpa1DecodeAudioFrame(frameBytes)
            IntArray(decoded.samplesMsbI32.size) { i -> decoded.samplesMsbI32[i] }
        }.getOrNull()
        if (rustSamples != null) {
            return DecodedAudioFrame(header = hdr, samplesMsbI32 = rustSamples, payloadBytesCopy = payloadCopy)
        }
        val slot = hdr.slotBytes
        val count = payloadCopy.size / slot
        val unpacked = IntArray(count)
        when (slot) {
            2 -> {
                for (i in 0 until count) {
                    val idx = i * 2
                    val b0 = payloadCopy[idx].toInt() and 0xFF
                    val b1 = payloadCopy[idx + 1].toInt() and 0xFF
                    val s16 = ((b1 shl 8) or b0).toShort().toInt()
                    unpacked[i] = PcmPacker.justify(s16, 16)
                }
            }
            3 -> {
                for (i in 0 until count) {
                    val idx = i * 3
                    val b0 = payloadCopy[idx].toInt() and 0xFF
                    val b1 = payloadCopy[idx + 1].toInt() and 0xFF
                    val b2 = payloadCopy[idx + 2].toInt()
                    val s24 = (b2 shl 16) or (b1 shl 8) or b0
                    unpacked[i] = PcmPacker.justify(s24, 24)
                }
            }
            4 -> {
                for (i in 0 until count) {
                    val idx = i * 4
                    unpacked[i] = (payloadCopy[idx].toInt() and 0xFF) or
                        ((payloadCopy[idx + 1].toInt() and 0xFF) shl 8) or
                        ((payloadCopy[idx + 2].toInt() and 0xFF) shl 16) or
                        (payloadCopy[idx + 3].toInt() shl 24)
                }
            }
            else -> error("Unsupported BPA1 slot bytes: $slot")
        }
        return DecodedAudioFrame(header = hdr, samplesMsbI32 = unpacked, payloadBytesCopy = payloadCopy)
    }

    sealed interface ControlMessage {
        val typeId: Int

        data class Hello(
            val version: Int = PROTOCOL_VERSION,
            val pairingToken: String,
            val peerName: String,
            val capabilities: Int = CAPABILITY_PCM_EXACT or CAPABILITY_FLOW_CONTROL,
        ) : ControlMessage {
            override val typeId: Int = 0x01
        }

        data class HelloAck(
            val version: Int = PROTOCOL_VERSION,
            val accepted: Boolean,
            val deviceName: String,
            val audioPort: Int,
            val capabilities: Int = CAPABILITY_PCM_EXACT or CAPABILITY_FLOW_CONTROL,
            val reason: String = "",
        ) : ControlMessage {
            override val typeId: Int = 0x02
        }

        data class TrackStart(
            val format: AudioFormat,
            val durationMs: Long,
            val startingSequence: UInt,
            val title: String,
            val artist: String,
            val album: String,
        ) : ControlMessage {
            override val typeId: Int = 0x03
        }

        data object TrackEnd : ControlMessage {
            override val typeId: Int = 0x04
        }

        data object Pause : ControlMessage {
            override val typeId: Int = 0x05
        }

        data object Resume : ControlMessage {
            override val typeId: Int = 0x06
        }

        data object Flush : ControlMessage {
            override val typeId: Int = 0x07
        }

        data object Stop : ControlMessage {
            override val typeId: Int = 0x08
        }

        data class BufferReport(
            val bufferedMs: Int,
            val targetMs: Int,
            val underruns: Int,
            val freeBytes: Long,
        ) : ControlMessage {
            override val typeId: Int = 0x09
        }

        data class Error(
            val message: String,
        ) : ControlMessage {
            override val typeId: Int = 0x0A
        }

        companion object {
            fun encode(msg: ControlMessage): ByteArray {
                val body = ByteArrayOutputStream()
                body.write(msg.typeId and 0xFF)
                when (msg) {
                    is Hello -> {
                        body.write(msg.version and 0xFF)
                        writeU32(body, msg.capabilities.toLong())
                        writeStr(body, msg.pairingToken)
                        writeStr(body, msg.peerName)
                    }
                    is HelloAck -> {
                        body.write(msg.version and 0xFF)
                        body.write(if (msg.accepted) 1 else 0)
                        writeU16(body, msg.audioPort)
                        writeU32(body, msg.capabilities.toLong())
                        writeStr(body, msg.deviceName)
                        writeStr(body, msg.reason)
                    }
                    is TrackStart -> {
                        writeU32(body, msg.format.sampleRate.toLong())
                        writeU16(body, msg.format.bitDepth)
                        body.write(msg.format.channels and 0xFF)
                        writeU64(body, msg.durationMs)
                        writeU32(body, msg.startingSequence.toLong())
                        writeStr(body, msg.title)
                        writeStr(body, msg.artist)
                        writeStr(body, msg.album)
                    }
                    TrackEnd, Pause, Resume, Flush, Stop -> Unit
                    is BufferReport -> {
                        writeU32(body, msg.bufferedMs.toLong())
                        writeU32(body, msg.targetMs.toLong())
                        writeU32(body, msg.underruns.toLong())
                        writeU32(body, msg.freeBytes)
                    }
                    is Error -> {
                        writeStr(body, msg.message)
                    }
                }
                val rawBody = body.toByteArray()
                require(rawBody.size <= MAX_CONTROL_FRAME_BYTES && rawBody.size <= 0xFFFF) {
                    "Control frame exceeds u16 length"
                }
                val framed = ByteArray(2 + rawBody.size)
                framed[0] = (rawBody.size and 0xFF).toByte()
                framed[1] = ((rawBody.size ushr 8) and 0xFF).toByte()
                System.arraycopy(rawBody, 0, framed, 2, rawBody.size)
                return framed
            }

            fun decodeFramed(frame: ByteArray): ControlMessage {
                require(frame.size >= 3) { "Truncated control frame" }
                val declared = (frame[0].toInt() and 0xFF) or ((frame[1].toInt() and 0xFF) shl 8)
                require(declared > 0 && frame.size == 2 + declared) { "Control frame length mismatch" }
                return decodePayload(frame, 2, frame.size)
            }

            fun readFramed(input: InputStream): ControlMessage? {
                val lenBytes = ByteArray(2)
                val first = input.read()
                if (first < 0) return null
                val second = input.read()
                if (second < 0) throw EOFException("Truncated control frame length")
                lenBytes[0] = first.toByte()
                lenBytes[1] = second.toByte()
                val declared = (lenBytes[0].toInt() and 0xFF) or ((lenBytes[1].toInt() and 0xFF) shl 8)
                require(declared in 1..MAX_CONTROL_FRAME_BYTES) {
                    "Invalid control frame length: $declared"
                }
                val payload = ByteArray(declared)
                DataInputStream(input).readFully(payload)
                return decodePayload(payload, 0, payload.size)
            }

            fun decodePayload(buf: ByteArray, start: Int, end: Int): ControlMessage {
                require(end - start >= 1) { "Empty control payload" }
                var pos = start
                fun need(n: Int) {
                    require(pos + n <= end) { "Truncated control payload" }
                }
                fun rU8(): Int {
                    need(1)
                    return buf[pos++].toInt() and 0xFF
                }
                fun rU16(): Int {
                    need(2)
                    val v = (buf[pos].toInt() and 0xFF) or ((buf[pos + 1].toInt() and 0xFF) shl 8)
                    pos += 2
                    return v
                }
                fun rU32(): Long {
                    need(4)
                    val v = (buf[pos].toLong() and 0xFFL) or
                        ((buf[pos + 1].toLong() and 0xFFL) shl 8) or
                        ((buf[pos + 2].toLong() and 0xFFL) shl 16) or
                        ((buf[pos + 3].toLong() and 0xFFL) shl 24)
                    pos += 4
                    return v
                }
                fun rU64(): Long {
                    need(8)
                    var v = 0L
                    for (i in 0 until 8) {
                        v = v or ((buf[pos + i].toLong() and 0xFFL) shl (i * 8))
                    }
                    pos += 8
                    return v
                }
                fun rStr(): String {
                    val len = rU16()
                    need(len)
                    val s = String(buf, pos, len, StandardCharsets.UTF_8)
                    pos += len
                    return s
                }

                val type = rU8()
                val msg = when (type) {
                    0x01 -> {
                        val ver = rU8()
                        val caps = rU32().toInt()
                        val token = rStr()
                        val peer = rStr()
                        Hello(ver, token, peer, caps)
                    }
                    0x02 -> {
                        val ver = rU8()
                        val accepted = rU8() != 0
                        val audioPort = rU16()
                        val caps = rU32().toInt()
                        val dev = rStr()
                        val reason = rStr()
                        HelloAck(ver, accepted, dev, audioPort, caps, reason)
                    }
                    0x03 -> {
                        val sr = rU32().toInt()
                        val bd = rU16()
                        val ch = rU8()
                        val dur = rU64()
                        val seq = rU32().toUInt()
                        val title = rStr()
                        val artist = rStr()
                        val album = rStr()
                        TrackStart(
                            format = AudioFormat(sr, bd, ch),
                            durationMs = dur,
                            startingSequence = seq,
                            title = title,
                            artist = artist,
                            album = album,
                        )
                    }
                    0x04 -> TrackEnd
                    0x05 -> Pause
                    0x06 -> Resume
                    0x07 -> Flush
                    0x08 -> Stop
                    0x09 -> BufferReport(
                        bufferedMs = rU32().toInt(),
                        targetMs = rU32().toInt(),
                        underruns = rU32().toInt(),
                        freeBytes = rU32(),
                    )
                    0x0A -> Error(rStr())
                    else -> error("Unknown control message type: $type")
                }
                require(pos == end) { "Trailing bytes in control message" }
                return msg
            }

            private fun writeU16(out: ByteArrayOutputStream, value: Int) {
                out.write(value and 0xFF)
                out.write((value ushr 8) and 0xFF)
            }

            private fun writeU32(out: ByteArrayOutputStream, value: Long) {
                out.write((value and 0xFFL).toInt())
                out.write(((value ushr 8) and 0xFFL).toInt())
                out.write(((value ushr 16) and 0xFFL).toInt())
                out.write(((value ushr 24) and 0xFFL).toInt())
            }

            private fun writeU64(out: ByteArrayOutputStream, value: Long) {
                for (i in 0 until 8) {
                    out.write(((value ushr (i * 8)) and 0xFFL).toInt())
                }
            }

            private fun writeStr(out: ByteArrayOutputStream, s: String) {
                val bytes = s.toByteArray(StandardCharsets.UTF_8)
                require(bytes.size <= 0xFFFF) { "String exceeds u16 limit" }
                writeU16(out, bytes.size)
                out.writeBytes(bytes)
            }
        }
    }
}

/**
 * Clock-mastered PCM receiver ring buffer. Uses Rust `Bpa1StreamSession` when native library
 * is loaded and mirrors the exact same watermark / gap / underrun semantics in JVM fallback.
 */
class Bpa1RingSession(
    val format: AudioFormat,
    targetMs: Int = 240,
    capacityMs: Int = 900,
) : AutoCloseable {
    private val rustSession: Bpa1StreamSession? = runCatching {
        Bpa1StreamSession(
            format = uniffi.dazzit_core.AudioFormat(
                sampleRate = format.sampleRate.toUInt(),
                bitDepth = format.bitDepth.toUShort(),
                channels = format.channels.toUByte(),
            ),
            targetMs = targetMs.coerceAtLeast(40).toUInt(),
            capacityMs = capacityMs.coerceAtLeast(targetMs.coerceAtLeast(80)).toUInt(),
        )
    }.getOrNull()

    private val lock = Any()
    private val channels = format.channels.coerceAtLeast(1)
    private val sampleRate = format.sampleRate.coerceAtLeast(8_000)
    private val capacitySamples: Int
    private val targetSamples: Int
    private val startWatermarkSamples: Int
    private val ring: IntArray
    private var readPos = 0
    private var count = 0
    private var expectedSeq: UInt? = null
    private var underrunCount = 0
    private var gapCount = 0
    private var primedFlag = false
    private var finished = false

    init {
        val capFrames = ((sampleRate.toLong() * max(capacityMs, max(targetMs, 80)).toLong()) / 1000L).toInt().coerceAtLeast(1)
        val tgtFrames = ((sampleRate.toLong() * max(targetMs, 40).toLong()) / 1000L).toInt().coerceAtMost(capFrames).coerceAtLeast(1)
        val startFrames = (tgtFrames / 2).coerceAtLeast(1)
        capacitySamples = capFrames * channels
        targetSamples = tgtFrames * channels
        startWatermarkSamples = startFrames * channels
        ring = if (rustSession == null) IntArray(capacitySamples) else IntArray(0)
    }

    fun pushFrameBytes(frameBytes: ByteArray): Int {
        if (rustSession != null) {
            return rustSession.pushFrameBytes(frameBytes).toInt()
        }
        val decoded = Bpa1Protocol.decodeAudioFrame(frameBytes)
        require(decoded.header.audioFormat == format) {
            "BPA1 frame format ${decoded.header.audioFormat} != active track format $format"
        }
        synchronized(lock) {
            finished = false
            val prevExpected = expectedSeq
            if (prevExpected != null && decoded.header.sequence != prevExpected) {
                gapCount++
            }
            expectedSeq = decoded.header.sequence + 1u
            val free = capacitySamples - count
            val accepted = min(decoded.samplesMsbI32.size, free)
            for (i in 0 until accepted) {
                val writeIdx = (readPos + count) % capacitySamples
                ring[writeIdx] = decoded.samplesMsbI32[i]
                count++
            }
            if (count >= startWatermarkSamples) {
                primedFlag = true
            }
            return accepted
        }
    }

    fun finishInput() {
        if (rustSession != null) rustSession.finishInput()
        else synchronized(lock) {
            finished = true
            primedFlag = count > 0
        }
    }

    fun drainSamples(maxSamples: Int): IntArray {
        if (rustSession != null) {
            val bytes = rustSession.drainPcmBytes(maxSamples.coerceAtLeast(0).toUInt())
            val samples = IntArray(bytes.size / 4)
            java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .asIntBuffer().get(samples)
            return samples
        }
        synchronized(lock) {
            if (!primedFlag) return IntArray(0)
            val alignedReq = (maxSamples / channels) * channels
            val availableAligned = (count / channels) * channels
            val take = min(alignedReq, availableAligned)
            if (take <= 0) {
                underrunCount++
                primedFlag = false
                return IntArray(0)
            }
            val out = IntArray(take)
            for (i in 0 until take) {
                out[i] = ring[readPos]
                readPos = (readPos + 1) % capacitySamples
                count--
            }
            if (finished && count == 0) primedFlag = false
            return out
        }
    }

    fun isPrimed(): Boolean =
        rustSession?.isPrimed() ?: synchronized(lock) { primedFlag }

    fun bufferedMs(): Int =
        rustSession?.bufferedMs()?.toInt() ?: synchronized(lock) {
            val frames = (count / channels).toLong()
            ((frames * 1000L) / sampleRate.toLong()).toInt()
        }

    fun targetMs(): Int =
        rustSession?.targetMs()?.toInt() ?: synchronized(lock) {
            val frames = (targetSamples / channels).toLong()
            ((frames * 1000L) / sampleRate.toLong()).toInt()
        }

    fun freeBytes(): Long =
        rustSession?.freeBytes()?.toLong() ?: synchronized(lock) {
            val freeSamples = (capacitySamples - count).toLong()
            val slot = (format.bitDepth / 8).coerceAtLeast(2).toLong()
            freeSamples * slot
        }

    fun underruns(): Int =
        rustSession?.underruns()?.toInt() ?: synchronized(lock) { underrunCount }

    fun sequenceGaps(): Int =
        rustSession?.sequenceGaps()?.toInt() ?: synchronized(lock) { gapCount }

    fun reset(startingSequence: UInt? = null) {
        if (rustSession != null) {
            rustSession.reset(startingSequence)
            return
        }
        synchronized(lock) {
            readPos = 0
            count = 0
            finished = false
            expectedSeq = startingSequence
            primedFlag = false
        }
    }

    fun bufferReport(): Bpa1Protocol.ControlMessage.BufferReport =
        rustSession?.bufferStats()?.let {
            Bpa1Protocol.ControlMessage.BufferReport(
                it.bufferedMs.toInt(), it.targetMs.toInt(), it.underruns.toInt(), it.freeBytes.toLong(),
            )
        } ?: Bpa1Protocol.ControlMessage.BufferReport(
            bufferedMs = bufferedMs(),
            targetMs = targetMs(),
            underruns = underruns(),
            freeBytes = freeBytes(),
        )

    override fun close() {
        runCatching { rustSession?.close() }
    }
}
