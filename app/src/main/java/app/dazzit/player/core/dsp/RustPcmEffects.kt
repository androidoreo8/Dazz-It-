package app.dazzit.player.core.dsp

import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.RustFidelityBridge
import com.sun.jna.Pointer
import java.util.concurrent.CompletableFuture
import uniffi.dazzit_core.PlaybackEq
import uniffi.dazzit_core.RustDspChainHandle
import uniffi.dazzit_core.RustDspImpulse

/** Both AAudio and externally supplied PCM use the same per-ear controls. */
internal fun PeqPreset?.playbackEq(): PlaybackEq? {
    val peq = this?.takeUnless { it.isFlat() } ?: return null
    fun channel(index: Int) = with(RustFidelityBridge) {
        PeqPreset(peq.name, peq.preampDb, peq.bandsForChannel(index)).toRust()
    }
    val left = channel(0)
    return PlaybackEq(
        left, if (peq.dualChannel) channel(1) else left,
        peq.trimForChannel(0), peq.trimForChannel(1),
    )
}

/** One owner, on the output thread. The IR worker never touches this handle. */
internal class RustPcmEffects(private val rate: Int, private val channels: Int) : AutoCloseable {
    private val handle = RustDspChainHandle(rate.toUInt(), channels.toUByte())
    private val capacity = handle.blockSamples().toInt()
    private val block = Pointer(handle.blockAddress().toLong())
    private var preset: PeqPreset? = null
    private var amp: TubeAmpSettings? = null
    private var ladder: R2rDacSettings? = null
    private var crossfeed = CrossfeedLevel.OFF
    private var listeningRoom = Dazzmosphere.Off
    private var compensation: DazzhhhLive? = null
    val roomActive get() = listeningRoom.enabled || compensation != null

    fun resetRoom() {
        if (roomActive) handle.resetDazzmosphere()
    }

    private var compressor = EasyEqCompressorMode.OFF
    private var softLimiter = false
    private var balance = 0f
    private var iso: Iso226LoudnessSettings? = null
    private var limiter: LookaheadLimiterSettings? = null
    private var impulse: ImpulseResponse? = null
    private var preparing: CompletableFuture<RustDspImpulse?>? = null
    private var gain: ReplayGainProcessor.Target? = null
    private var started = false
    private var tailBuffer: FloatArray? = null

    fun update(
        peq: PeqPreset?, tube: TubeAmpSettings, dac: R2rDacSettings, space: Dazzmosphere, noise: DazzhhhLive?,
    ) {
        if (compensation !== noise) {
            if (noise == null) handle.setDazzhhh(null) else noise.attach(handle::setDazzhhh)
            compensation = noise
        }
        if (preset !== peq) {
            handle.setPeq(peq.playbackEq())
            preset = peq
        }
        if (amp != tube) {
            with(tube) {
                handle.setTubeAmp(enabled, topology.ordinal.toUByte(), drive, biasAsymmetry, transformerWarmth, wetMix)
            }
            amp = tube
        }
        if (ladder != dac) {
            with(dac) {
                handle.setR2rDac(enabled, topology.ordinal.toUByte(), ladderTexture, nosRolloff, analogWarmth, wetMix)
            }
            ladder = dac
        }
        if (listeningRoom != space) {
            with(space) { handle.setDazzmosphere(enabled, angle, distance, room, ears.widthCm, ears.shadow) }
            listeningRoom = space
        }
        val level = PcmEffects.globalCrossfeed
        if (crossfeed != level) {
            handle.setCrossfeed(level.ordinal.toUByte())
            crossfeed = level
        }
        val mode = PcmEffects.globalCompressorMode
        val soft = PcmEffects.globalOutputLimiter
        val pan = PcmEffects.globalChannelBalance
        if (compressor != mode || softLimiter != soft || balance != pan) {
            handle.setDynamics(mode.ordinal.toUByte(), soft, pan)
            compressor = mode
            softLimiter = soft
            balance = pan
        }
        val loudness = PcmEffects.globalIso226Loudness
        if (iso != loudness) {
            with(loudness) { handle.setLoudness(enabled, attenuationDb, strength, referenceDb) }
            iso = loudness
        }
        val limit = PcmEffects.globalLookaheadLimiter
        if (limiter != limit) {
            with(limit) { handle.setLimiter(enabled, ceilingDb, lookaheadMs, releaseMs) }
            limiter = limit
        }
        if (channels == 2) updateImpulse(PcmEffects.globalImpulse)
    }

    private fun updateImpulse(next: ImpulseResponse?) {
        if (impulse !== next) {
            discardPending()
            handle.setImpulse(null)
            impulse = next
            preparing = next?.prepareNative(rate)
        }
        val future = preparing ?: return
        if (!future.isDone) return
        preparing = null
        future.getNow(null)?.use { handle.setImpulse(it) }
    }

    private fun discardPending() {
        preparing?.thenAccept { it?.close() }
        preparing = null
    }

    fun reset() {
        handle.reset()
        started = false
    }

    fun process(samples: FloatArray, target: ReplayGainProcessor.Target?) {
        if (gain !== target) {
            handle.setReplayGain(target?.enabled == true, target?.db ?: 0f, started && target?.glide == true)
            gain = target
        }
        // JNA bulk copies primitive floats. Keep the owner reachable through
        // the last read, even if this is the last block before teardown.
        synchronized(handle) {
            val end = samples.size - samples.size % channels
            var offset = 0
            while (offset < end) {
                val count = minOf(capacity, end - offset)
                block.write(0L, samples, offset, count)
                check(handle.processBlock(count.toUInt()))
                block.read(0L, samples, offset, count)
                offset += count
            }
            if (end > 0) started = true
        }
    }

    /** At most one block per call, including for multi-second room responses. */
    fun takeTail(): FloatArray? = synchronized(handle) {
        if (!started) return@synchronized null
        val n = handle.drainBlock().toInt()
        if (n == 0) {
            started = false
            return@synchronized null
        }
        check(n in 1..capacity)
        val tail = tailBuffer?.takeIf { it.size == n } ?: FloatArray(n).also { tailBuffer = it }
        block.read(0L, tail, 0, n)
        tail
    }

    override fun close() {
        discardPending()
        synchronized(handle) { handle.close() }
    }
}
