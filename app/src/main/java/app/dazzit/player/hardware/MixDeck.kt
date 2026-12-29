package app.dazzit.player.hardware

import app.dazzit.player.core.AudioFormat as TrackFormat
import app.dazzit.player.core.AutoMixRateMismatchPolicy
import app.dazzit.player.core.decideMixRatePolicy
import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitPreset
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

/** The producer publishes this only after MediaCodec confirms its actual format. */
internal class MixDeck(
    val sourceRate: Int,
    val sourceChannels: Int,
    val outputRate: Int,
    val outputChannels: Int,
    light: Boolean,
) : AutoCloseable {
    private val native = MixTransition(
        AudioFormat(sourceRate.toUInt(), 32u, sourceChannels.toUByte()),
        AudioFormat(outputRate.toUInt(), 32u, outputChannels.toUByte()),
        light,
    )
    private var held = ByteArray(0)
    @Volatile private var producer: Thread? = null
    val queuedFrames get() = native.queuedFrames().toInt()
    val playedFrames get() = native.playedFrames().toLong()
    val handedOver get() = native.phase() == AutoMixPhase.POST_MIX_HANDOFF

    fun offer(samples: FloatArray, start: Int, stop: AtomicBoolean) {
        producer = Thread.currentThread()
        var offset = start
        while (offset < samples.size) {
            // Keep a whole outstanding decoder block for the handoff if the ring is full.
            val count = minOf(samples.size - offset, 8192 * sourceChannels)
            val block = samples.bytes(offset, count)
            while (!native.offer(block)) {
                if (stop.get() || Thread.currentThread().isInterrupted) {
                    held = samples.bytes(offset, samples.size - offset)
                    return
                }
                // incoming() and stopping both wake this thread. Each retry copies the whole block again, so
                // the timeout is only a safety net while a deck waits, sometimes for most of a song.
                LockSupport.parkNanos(500_000_000L)
            }
            offset += count
        }
    }

    fun incoming(frames: Int, tempo: Float): FloatArray? {
        val pcm = native.incoming(frames.toUInt(), tempo)
        LockSupport.unpark(producer)
        return if (pcm.isEmpty()) null else pcm.floats()
    }

    fun blend(a: FloatArray, b: FloatArray, config: DixxitMixConfig, now: Long, gain: Float) {
        val start = config.evaluateAtSong1Ms(now)
        val end = config.evaluateAtSong1Ms(now + (a.size / outputChannels * 1000L + outputRate - 1) / outputRate)
        val envelope = MixEnvelope(
            start.progress, end.progress, start.song1Gain, start.song2Gain,
            end.song1Gain, end.song2Gain,
            config.preset == DixxitPreset.SMOOTH_BLEND && config.clampedEntryOffsetMs == 0L,
            gain,
        )
        val result = native.blend(a.bytes(), b.bytes(), envelope)
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(a)
    }

    /** Only called after the producer has joined. Both parts are still at B's native rate. */
    fun handoff(): FloatArray {
        val tail = native.handoff()
        return if (held.isEmpty()) tail.floats() else (tail + held).floats()
    }

    override fun close() = native.close()

    private fun FloatArray.bytes(offset: Int = 0, count: Int = size): ByteArray {
        val buffer = ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN)
        buffer.asFloatBuffer().put(this, offset, count)
        return buffer.array()
    }

    private fun ByteArray.floats() = FloatArray(size / 4).also {
        ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it)
    }
}
