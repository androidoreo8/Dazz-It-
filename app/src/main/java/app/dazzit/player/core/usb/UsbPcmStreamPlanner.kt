package app.dazzit.player.core.usb

import app.dazzit.player.core.DazzitException

/**
 * Kotlin counterpart to `rust-core/src/usb/stream.rs`: schedules MSB-justified
 * integer PCM frames into USB microframe packets using feedback-adjusted pacing.
 */
interface UsbPcmFrameSource {
    fun remainingFrames(): Long?
    fun readInterleavedFrames(frames: Int, channels: Int, out: MutableList<Int>): Int
}

class UsbPcmRingBufferSource(
    private val channels: Int,
) : UsbPcmFrameSource {
    private val ch = channels.coerceAtLeast(1)
    private val queue = ArrayDeque<Int>()
    private var eof = false

    fun pushInterleaved(interleaved: IntArray) {
        for (s in interleaved) {
            queue.addLast(s)
        }
    }

    fun markEof() {
        eof = true
    }

    fun queuedFrames(): Int = queue.size / ch

    override fun remainingFrames(): Long? =
        if (eof) queuedFrames().toLong() else null

    override fun readInterleavedFrames(frames: Int, channels: Int, out: MutableList<Int>): Int {
        val effCh = channels.coerceAtLeast(1)
        val avail = queue.size / effCh
        val toRead = minOf(frames, avail)
        repeat(toRead * effCh) {
            out.add(queue.removeFirst())
        }
        return toRead
    }
}

sealed interface UsbIsoCompletion {
    data class Data(val slot: Int, val packetErrors: Int) : UsbIsoCompletion
    data class Feedback(val q16: Long?) : UsbIsoCompletion
}

interface UsbIsoTransport {
    fun submit(slot: Int, packetLengths: IntArray, data: ByteArray)
    fun reap(): UsbIsoCompletion
}

data class UsbStreamParams(
    val rate: Int,
    val channels: Int,
    val slotBytes: Int,
    val slots: Int,
    val packetsPerUrb: Int,
    val maxPacket: Int,
)

data class UsbStreamStats(
    val urbsSubmitted: Long = 0,
    val urbsCompleted: Long = 0,
    val framesSent: Long = 0,
    val bytesSent: Long = 0,
    val packetErrors: Long = 0,
    val feedbackCount: Long = 0,
    val feedbackMin: Long? = null,
    val feedbackMax: Long? = null,
    val feedbackLast: Long? = null,
)

object UsbPcmStreamPlanner {
    fun runStream(
        transport: UsbIsoTransport,
        params: UsbStreamParams,
        source: UsbPcmFrameSource,
    ): UsbStreamStats {
        val frameBytes = params.channels * params.slotBytes
        val worst = PacketSizer.maxPacketBytes(params.rate, params.channels, params.slotBytes)
        if (worst > params.maxPacket || frameBytes <= 0) {
            throw DazzitException.Output(
                "format needs up to $worst bytes per packet but endpoint allows ${params.maxPacket}"
            )
        }

        val sizer = PacketSizer(params.rate)
        var submitted = 0L
        var completed = 0L
        var framesSent = 0L
        var bytesSent = 0L
        var packetErrors = 0L
        var feedbackCount = 0L
        var feedbackMin: Long? = null
        var feedbackMax: Long? = null
        var feedbackLast: Long? = null
        var inflight = 0

        fun buildNextUrb(): Pair<IntArray, ByteArray>? {
            val lengths = ArrayList<Int>(params.packetsPerUrb)
            val dataParts = ArrayList<ByteArray>(params.packetsPerUrb)
            val samples = ArrayList<Int>()
            val maxFrames = params.maxPacket / frameBytes

            for (p in 0 until params.packetsPerUrb) {
                val rem = source.remainingFrames()
                if (rem == 0L) break
                var target = minOf(sizer.nextFrames(), maxFrames)
                if (rem != null) {
                    target = minOf(target.toLong(), rem).toInt()
                }
                if (target <= 0) break
                samples.clear()
                val produced = source.readInterleavedFrames(target, params.channels, samples)
                if (produced == 0) break
                val packed = PcmPacker.pack(samples.toIntArray(), params.slotBytes)
                    ?: throw DazzitException.Output("unsupported USB PCM slot size ${params.slotBytes}")
                dataParts.add(packed)
                lengths.add(produced * frameBytes)
                framesSent += produced
            }
            if (lengths.isEmpty()) return null
            val totalBytes = dataParts.sumOf { it.size }
            val merged = ByteArray(totalBytes)
            var pos = 0
            for (part in dataParts) {
                part.copyInto(merged, destinationOffset = pos)
                pos += part.size
            }
            return lengths.toIntArray() to merged
        }

        for (slot in 0 until params.slots) {
            val (lengths, data) = buildNextUrb() ?: break
            bytesSent += data.size
            transport.submit(slot, lengths, data)
            submitted++
            inflight++
        }

        while (inflight > 0) {
            when (val completion = transport.reap()) {
                is UsbIsoCompletion.Feedback -> {
                    val q16 = completion.q16
                    if (q16 != null) {
                        sizer.setFeedbackQ16(q16)
                        feedbackCount++
                        feedbackMin = feedbackMin?.coerceAtMost(q16) ?: q16
                        feedbackMax = feedbackMax?.coerceAtLeast(q16) ?: q16
                        feedbackLast = q16
                    }
                }
                is UsbIsoCompletion.Data -> {
                    inflight--
                    completed++
                    packetErrors += completion.packetErrors
                    val next = buildNextUrb()
                    if (next != null) {
                        val (lengths, data) = next
                        bytesSent += data.size
                        transport.submit(completion.slot, lengths, data)
                        submitted++
                        inflight++
                    }
                }
            }
        }

        return UsbStreamStats(
            urbsSubmitted = submitted,
            urbsCompleted = completed,
            framesSent = framesSent,
            bytesSent = bytesSent,
            packetErrors = packetErrors,
            feedbackCount = feedbackCount,
            feedbackMin = feedbackMin,
            feedbackMax = feedbackMax,
            feedbackLast = feedbackLast,
        )
    }
}
