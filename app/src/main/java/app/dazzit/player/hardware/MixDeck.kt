package app.dazzit.player.hardware

import app.dazzit.player.core.AudioFormat as TrackFormat
import app.dazzit.player.core.AutoMixRateMismatchPolicy
import app.dazzit.player.core.decideMixRatePolicy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport
import uniffi.dazzit_core.AudioFormat
import uniffi.dazzit_core.AutoMixPhase
import uniffi.dazzit_core.MixEnvelope
import uniffi.dazzit_core.MixRateDecision
import uniffi.dazzit_core.MixTransition

/** Lets go of a deck's filter over the last tenth of a blend, so the untouched song doesn't jump in. */
internal fun releaseDeckFilter(filtered: FloatArray, dry: FloatArray, channels: Int, from: Float, to: Float) {
    val frames = filtered.size / channels.coerceAtLeast(1)
    for (i in filtered.indices) {
        val progress = from + (to - from) * (i / channels) / (frames - 1).coerceAtLeast(1)
        val wet = ((1f - progress) * 10f).coerceIn(0f, 1f)
        filtered[i] = dry[i] + (filtered[i] - dry[i]) * wet
    }
}

/** The question comes up for every buffer once the next song is open. Only a changed one needs asking again. */
internal class MixRateMemo(
    private val ask: (AutoMixRateMismatchPolicy, TrackFormat, TrackFormat, Boolean) -> MixRateDecision =
        ::decideMixRatePolicy,
) {
    private var policy: AutoMixRateMismatchPolicy? = null
    private var deckA: TrackFormat? = null
    private var deckB: TrackFormat? = null
    private var exclusive = false
    private var answer: MixRateDecision? = null

    fun decide(
        policy: AutoMixRateMismatchPolicy,
        deckA: TrackFormat,
        deckB: TrackFormat,
        exclusiveHardwareSink: Boolean,
    ): MixRateDecision {
        answer?.let {
            if (policy == this.policy && deckA == this.deckA && deckB == this.deckB &&
                exclusiveHardwareSink == exclusive) return it
        }
        return ask(policy, deckA, deckB, exclusiveHardwareSink).also {
            this.policy = policy
            this.deckA = deckA
            this.deckB = deckB
            exclusive = exclusiveHardwareSink
            answer = it
        }
    }
}

/** Playback side of the preloaded deck. Reading is the only operation that spends intro frames. */
internal interface MixInput {
    val outputRate: Int
    val outputChannels: Int
    val queuedFrames: Int
    fun incoming(frames: Int, tempo: Float): FloatArray?
    fun blend(a: FloatArray, start: Int, b: FloatArray, envelope: MixEnvelope)
}

/** The producer publishes this only after MediaCodec confirms its actual format. */
internal class MixDeck(
    val sourceRate: Int,
    val sourceChannels: Int,
    override val outputRate: Int,
    override val outputChannels: Int,
    light: Boolean,
) : AutoCloseable, MixInput {
    private val native = MixTransition(
        AudioFormat(sourceRate.toUInt(), 32u, sourceChannels.toUByte()),
        AudioFormat(outputRate.toUInt(), 32u, outputChannels.toUByte()),
        light,
    )
    // UniFFI returns owned arrays. Reuse all caller-side storage, with separate
    // scratch for the producer and playback worker to avoid cross-thread aliasing.
    private class PcmBlock(size: Int) {
        val bytes = ByteArray(size)
        val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        var decoded: FloatArray? = null
    }

    // Some decoders alternate between two frame counts. Keep both exact sizes
    // because UniFFI passes an entire byte array, including any unused capacity.
    private class PcmScratch {
        private var current = PcmBlock(0)
        private var spare: PcmBlock? = null

        private fun buffer(size: Int): PcmBlock {
            if (size != current.bytes.size) {
                val old = current
                current = spare?.takeIf { it.bytes.size == size } ?: PcmBlock(size)
                spare = old
            }
            current.view.clear()
            return current
        }

        fun encode(samples: FloatArray, start: Int = 0, count: Int = samples.size): ByteArray {
            val block = buffer(count * 4)
            block.view.put(samples, start, count)
            return block.bytes
        }

        fun decode(pcm: ByteArray, dst: FloatArray? = null, start: Int = 0): FloatArray {
            val block = buffer(pcm.size)
            val samples = dst ?: block.decoded ?: FloatArray(pcm.size / 4).also { block.decoded = it }
            pcm.copyInto(block.bytes)
            block.view.get(samples, start, pcm.size / 4)
            return samples
        }
    }

    private val producerPcm = PcmScratch()
    private val outgoing = PcmScratch()
    private val incoming = PcmScratch()
    private var held = ByteArray(0)
    @Volatile private var producer: Thread? = null
    override val queuedFrames get() = native.queuedFrames().toInt()
    val playedFrames get() = native.playedFrames().toLong()
    val handedOver get() = native.phase() == AutoMixPhase.POST_MIX_HANDOFF

    fun offer(samples: FloatArray, start: Int, stop: AtomicBoolean) {
        producer = Thread.currentThread()
        var offset = start
        while (offset < samples.size) {
            // Keep a whole outstanding decoder block for the handoff if the ring is full.
            val count = minOf(samples.size - offset, 8192 * sourceChannels)
            val block = producerPcm.encode(samples, offset, count)
            while (!native.offer(block)) {
                if (stop.get() || Thread.currentThread().isInterrupted) {
                    held = producerPcm.encode(samples, offset, samples.size - offset)
                    return
                }
                // incoming() and stopping both wake this thread. Each retry copies the whole block again, so
                // the timeout is only a safety net while a deck waits, sometimes for most of a song.
                LockSupport.parkNanos(500_000_000L)
            }
            offset += count
        }
    }

    override fun incoming(frames: Int, tempo: Float): FloatArray? {
        val pcm = native.incoming(frames.toUInt(), tempo)
        LockSupport.unpark(producer)
        if (pcm.isEmpty()) return null
        return incoming.decode(pcm)
    }

    override fun blend(a: FloatArray, start: Int, b: FloatArray, envelope: MixEnvelope) {
        val result = native.blend(outgoing.encode(a, start, b.size), incoming.encode(b), envelope)
        outgoing.decode(result, a, start)
    }

    /** Only called after the producer has published its final state. Both parts are still at B's native rate. */
    fun handoff(): FloatArray {
        val tail = native.handoff()
        return if (held.isEmpty()) tail.floats() else (tail + held).floats()
    }

    override fun close() = native.close()

    private fun ByteArray.floats() = FloatArray(size / 4).also {
        ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it)
    }
}
