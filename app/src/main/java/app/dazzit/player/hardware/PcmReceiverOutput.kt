package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat as AndroidFormat
import android.media.AudioManager
import app.dazzit.player.stream.dacit.LinkPreferences
import app.dazzit.player.stream.dacit.ReceiverPath
import app.dazzit.player.stream.dacit.BufferMode
import android.media.AudioTrack
import android.os.Build
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.PcmDither
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.stream.Bpa1IncomingTrack
import app.dazzit.player.stream.Bpa1Protocol
import app.dazzit.player.stream.Bpa1RingSession
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Receiver output sink for incoming BPA1 native-rate PCM streams.
 *
 * Uses clock-mastered [Bpa1RingSession] backpressure (no receiver-side resampling or
 * receiver volume scaling in bit-perfect mode) and routes to Tier B ([UsbDirectPcmSink]),
 * Tier A (API 34+ bit-perfect mixer attributes), or Tier C (`AudioTrack`), reporting
 * strictly observed [OutputFacts] so `rust-core/src/fidelity.rs` determines `OutputStatus`.
 */
class PcmReceiverOutput(
    private val context: Context,
    private val audioManager: AudioManager,
    private val audioProbe: AudioProbe,
    private val usbProbe: UsbProbe,
) {
    interface Callbacks {
        fun onOutputFactsObserved(
            facts: OutputFacts,
            usbLockedRateHz: Int?,
            usbAltSummary: String?,
        )

        fun onStreamTelemetry(
            bufferedMs: Int,
            targetMs: Int,
            underruns: Int,
            sequenceGaps: Int,
            outputUnderruns: Int,
            longestPacketGapMs: Long,
        )

        fun onPlaybackPosition(positionMs: Long, durationMs: Long)
        fun onPrimedStateChanged(primed: Boolean)
        fun onError(message: String)
    }

    private val lock = Any()
    private var ringSession: Bpa1RingSession? = null
    private var activeFormat: AudioFormat? = null
    private var callbacks: Callbacks? = null

    // Only this receiver's managed AudioTrack may be attenuated.
    // Never change Android media volume, USB feature units or a direct path.
    @Volatile private var managed = false
    @Volatile private var level = 20
    @Volatile var monitorMuted = false

    @Synchronized fun stepVolume(up: Boolean): Int? {
        if (!running.get() || !managed) return null
        level = (level + if (up) 1 else -1).coerceIn(0, 20)
        return level * 5
    }

    fun resetVolume() { level = 20 }

    private val running = AtomicBoolean(false)
    private val paused = app.dazzit.player.core.PlaybackPause()
    private val eofSignaled = AtomicBoolean(false)
    private val eqPresetRef = AtomicReference<PeqPreset?>(null)
    private val ditherModeRef = AtomicReference(DitherMode.OFF)
    private val ditherSettingsRef = AtomicReference(DitherSettings())
    private val tuning432Ref = AtomicReference(Tuning432Settings())
    private val tubeAmpRef = AtomicReference(TubeAmpSettings())
    private val r2rDacRef = AtomicReference(R2rDacSettings())

    @Volatile private var consumerThread: Thread? = null
    private var tierABitPerfectEnabled = true
    private var tierBUsbExclusiveEnabled = true
    private var usbTakeoverEnabled = false

    fun updateSettings(
        tierABitPerfectEnabled: Boolean,
        tierBUsbExclusiveEnabled: Boolean,
        usbTakeoverEnabled: Boolean,
        eqPreset: PeqPreset?,
        ditherMode: DitherMode,
        ditherSettings: DitherSettings = DitherSettings.fromLegacyMode(ditherMode),
        tuning432: Tuning432Settings = Tuning432Settings(),
        tubeAmp: TubeAmpSettings = TubeAmpSettings(),
        r2rDac: R2rDacSettings = R2rDacSettings(),
    ) {
        this.tierABitPerfectEnabled = tierABitPerfectEnabled
        this.tierBUsbExclusiveEnabled = tierBUsbExclusiveEnabled
        this.usbTakeoverEnabled = usbTakeoverEnabled
        eqPresetRef.set(eqPreset)
        ditherModeRef.set(ditherMode)
        ditherSettingsRef.set(ditherSettings)
        tuning432Ref.set(tuning432)
        tubeAmpRef.set(tubeAmp.clamped())
        r2rDacRef.set(r2rDac.clamped())
    }

    fun startTrack(
        track: Bpa1IncomingTrack,
        callbacks: Callbacks,
        requireDirectUsb: Boolean = false,
        preferences: LinkPreferences = LinkPreferences(),
    ) {
        stop()
        val format = track.format
        val session = Bpa1RingSession(format = format, targetMs = preferences.buffer.target, capacityMs = preferences.buffer.capacity)
        session.reset(track.startingSequence)
        synchronized(lock) {
            this.ringSession = session
            this.activeFormat = format
            this.callbacks = callbacks
        }
        paused.set(false)
        drained.set(false)
        eofSignaled.set(false)
        lastPacketNs = 0L
        longestGapMs = 0L
        running.set(true)

        val dspActive = (eqPresetRef.get()?.let { PeqEngine.changesAudio(it) } == true) ||
            PcmDither.isAudiblyChanging(ditherSettingsRef.get()) ||
            PcmDither.isAudiblyChanging(ditherModeRef.get()) ||
            tuning432Ref.get().enabled ||
            tubeAmpRef.get().isAudiblyChanging() ||
            r2rDacRef.get().isAudiblyChanging() ||
            PcmEffects.anyGlobalActive()

        val thread = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            runOutputLoop(track = track, session = session, allowDirectPaths = !dspActive, cb = callbacks, requireDirectUsb = requireDirectUsb || preferences.path == ReceiverPath.USB, prefs = preferences)
        }, "Bpa1ReceiverOutput").apply {
            isDaemon = true
            start()
        }
        consumerThread = thread
    }

    private val timingEpoch = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var lastPacketNs = 0L
    @Volatile private var longestGapMs = 0L

    fun pushFrame(rawFrameBytes: ByteArray): Int? {
        val now = System.nanoTime()
        val previous = lastPacketNs
        if (previous != 0L) longestGapMs = maxOf(longestGapMs, (now - previous) / 1_000_000L)
        lastPacketNs = now
        val session = synchronized(lock) { ringSession } ?: return null
        return runCatching {
            session.pushFrameBytes(rawFrameBytes)
        }.onFailure { err ->
            synchronized(lock) { callbacks }?.onError(err.message ?: "Invalid BPA1 frame")
        }.getOrNull()
    }

    fun pause() {
        lastPacketNs = 0L
        paused.set(true)
        timingEpoch.incrementAndGet()
        LiveAudioTelemetryBus.markIdle()
    }

    /** A disconnected sender can leave its last track on screen. Only a live,
     * primed receiver can report immediate playback. Otherwise wait for data. */
    fun resume(): Boolean = synchronized(lock) {
        val session = ringSession ?: return false
        if (!running.get() || drained.get() || consumerThread?.isAlive != true) return false
        val ready = session.isPrimed()
        lastPacketNs = 0L
        paused.set(false)
        ready
    }

    fun flush() {
        val session = synchronized(lock) { ringSession } ?: return
        timingEpoch.incrementAndGet()
        lastPacketNs = 0L
        session.reset(null)
        LiveAudioTelemetryBus.markIdle()
        synchronized(lock) { callbacks }?.onPrimedStateChanged(false)
    }

    fun markTrackEnd() {
        synchronized(lock) { ringSession }?.finishInput()
        eofSignaled.set(true)
    }

    fun awaitDrain(): Boolean {
        val worker = consumerThread ?: return false
        worker.join(5000)
        return !worker.isAlive && drained.get()
    }

    private val drained = java.util.concurrent.atomic.AtomicBoolean(false)

    fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport? {
        val session = synchronized(lock) { ringSession } ?: return null
        return session.bufferReport()
    }

    fun stop() {
        managed = false
        running.set(false)
        paused.set(false)
        LiveAudioTelemetryBus.markIdle()
        consumerThread?.join(500)
        consumerThread = null
        synchronized(lock) {
            ringSession?.close()
            ringSession = null
            activeFormat = null
            callbacks = null
        }
    }

    private fun runOutputLoop(
        track: Bpa1IncomingTrack,
        session: Bpa1RingSession,
        allowDirectPaths: Boolean,
        requireDirectUsb: Boolean,
        prefs: LinkPreferences,
        cb: Callbacks,
    ) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        val format = track.format
        val strictHal = prefs.path == ReceiverPath.HAL
        val vendor = prefs.path == ReceiverPath.VENDOR
        var mixerId: Int? = null
        var usbSink: UsbDirectPcmSink? = null
        var pendingUsbFacts: OutputFacts? = null
        var audioTrack: AudioTrack? = null
        var audioTrackEncoding = AndroidFormat.ENCODING_PCM_16BIT

        try {
            check(!requireDirectUsb || allowDirectPaths) { "Disable EQ, dither and effects for USB direct." }
            if (allowDirectPaths && (requireDirectUsb || (tierBUsbExclusiveEnabled && prefs.path == ReceiverPath.AUTO))) {
                // The direct sink claims the interfaces and sets the clock once.
                when (
                    val res = UsbDirectPcmSink.open(
                        context = context,
                        sampleRateHz = format.sampleRate,
                        bitDepth = format.bitDepth,
                        channels = format.channels,
                        useFeedback = true,
                    )
                ) {
                    is UsbDirectPcmSink.OpenResult.Ready -> {
                        usbSink = res.sink
                        val altText = res.sink.activeAltSetting?.let { alt ->
                            "alt ${alt.altSetting} · ${alt.bitResolution}b/${alt.subslotBytes}B"
                        }
                        val facts = OutputFacts(
                            deviceId = res.sink.deviceId,
                            deviceType = OutputDeviceType.USB_DAC,
                            mixerBehaviorGranted = MixerBehavior.EXCLUSIVE_DIRECT,
                            actualFormat = format,
                            effectsActive = false,
                            volumeMode = VolumeMode.HARDWARE,
                            verification = Verification.ASSUMED,
                        )
                        pendingUsbFacts = facts
                        cb.onOutputFactsObserved(facts, format.sampleRate, altText)
                    }
                    is UsbDirectPcmSink.OpenResult.Unavailable -> {
                        check(!requireDirectUsb) { res.reason }
                        usbSink = null
                    }
                }
            }

            check(!requireDirectUsb || usbSink != null) { "USB direct unavailable. Check DAC access and format." }
            var reportingDirectTierA = false
            var lastMixerFacts: OutputFacts? = null
            if (usbSink == null) {
                val tierA = if (allowDirectPaths && (strictHal || (tierABitPerfectEnabled && prefs.path == ReceiverPath.AUTO))) {
                    audioProbe.negotiateTierABitPerfect(format, allowBitPerfect = true)
                } else {
                    null
                }
                mixerId = tierA?.facts?.deviceId
                check(!strictHal || (tierA != null && tierA.facts.actualFormat == format)) { "No exact HAL format." }
                reportingDirectTierA = tierA != null
                audioTrackEncoding = tierA?.androidEncoding ?: resolveAudioTrackEncoding(format)
                if (vendor) check(allowDirectPaths && supportsDirect(format, audioTrackEncoding)) { "Direct PCM unavailable." }
                val outTrack = createAudioTrack(
                    sampleRate = format.sampleRate,
                    channels = format.channels,
                    encoding = audioTrackEncoding,
                    lowLatency = prefs.buffer == BufferMode.LOW,
                )
                audioTrack = outTrack
                val observedFacts = tierA?.facts ?: audioProbe.observeActiveOutputFacts(
                    activeFormat = format,
                    hardwareVolumeBypassed = false,
                    tierAActiveEncoding = null,
                )
                cb.onOutputFactsObserved(if (vendor) observedFacts.copy(verification = Verification.ASSUMED) else observedFacts,
                    null, if (vendor) "Direct requested · unverified" else null)
            }

            val ch = format.channels.coerceAtLeast(1)
            val blockFrames = (format.sampleRate / 50).coerceIn(256, 4096)
            val blockSamples = blockFrames * ch
            var lastPrimed = false
            var lastTelemetryMs = -400L
            val diagnostics = ReceiverDiagnostics()
            fun reportHealth() {
                val report = session.bufferReport()
                if (diagnostics.sample(
                        report.underruns, audioTrack?.underrunCount ?: 0,
                        usbSink?.health()?.underruns ?: 0, session.sequenceGaps(), longestGapMs,
                    )) {
                    android.util.Log.i("DazzItReceiver", diagnostics.toString())
                }
                // The core receives ring starvation only. Output counters are independent.
                cb.onStreamTelemetry(
                    bufferedMs = report.bufferedMs,
                    targetMs = report.targetMs,
                    underruns = diagnostics.bufferStarvations,
                    sequenceGaps = diagnostics.sequenceGaps,
                    outputUnderruns = diagnostics.outputUnderruns(),
                    longestPacketGapMs = diagnostics.longestPacketGapMs,
                )
            }
            var framesPlayed = 0L
            val effects = PcmEffects()
            var appliedLevel = 20
            var lastVarispeedRate = format.sampleRate
            var ditherStates = PcmDither.buildChannelStates(ch)
            var outByteBuf = ByteArray(0)
            var scratch = FloatArray(0)
            fun asFloat(samples: IntArray): FloatArray {
                if (scratch.size != samples.size) scratch = FloatArray(samples.size)
                for (i in samples.indices) scratch[i] = samples[i].toFloat() / 2147483648f
                return scratch
            }

            while (running.get()) {
                if (paused.get()) {
                    audioTrack?.let {
                        if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.pause()
                    }
                    paused.awaitResume { !running.get() }
                    continue
                }
                val primed = session.isPrimed()
                if (primed != lastPrimed) {
                    lastPrimed = primed
                    cb.onPrimedStateChanged(primed)
                }

                if (!primed) {
                    if (eofSignaled.get() && !session.isPrimed()) {
                        break
                    }
                    Thread.sleep(10)
                    continue
                }

                val epoch = timingEpoch.get()
                val samples = session.drainSamples(blockSamples)
                if (samples.isEmpty()) {
                    if (eofSignaled.get()) {
                        break
                    }
                    if (running.get() && !paused.get() && epoch == timingEpoch.get()) {
                        diagnostics.empty(System.nanoTime(), epoch)
                        reportHealth()
                    }
                    cb.onPrimedStateChanged(false)
                    lastPrimed = false
                    Thread.sleep(10)
                    continue
                }

                val resumed = diagnostics.waitingForData()
                if (resumed) diagnostics.data(System.nanoTime(), timingEpoch.get())
                val curTuning = tuning432Ref.get()
                val curDither = ditherSettingsRef.get()
                val dspNowActive = effects.update(format.sampleRate, ch, eqPresetRef.get(),
                    tubeAmpRef.get(), r2rDacRef.get(), curTuning) ||
                    PcmDither.isAudiblyChanging(curDither) || PcmDither.isAudiblyChanging(ditherModeRef.get())

                var wroteViaUsb = false
                val activeUsb = usbSink?.takeIf { it.isNativeTransportActive }
                check(!(strictHal || vendor) || !dspNowActive) { "Direct audio interrupted by DSP" }
                check(!prefs.stopOnUnplug || usbSink == null || activeUsb != null) { "USB DAC disconnected" }
                check(!requireDirectUsb || (activeUsb != null && !dspNowActive)) { "USB direct path changed." }
                if (activeUsb != null) {
                    if (dspNowActive) {
                        diagnostics.rememberUsb(activeUsb.health().underruns)
                        usbSink?.closeQuietly()
                        usbSink = null
                        audioTrackEncoding = resolveAudioTrackEncoding(format)
                        if (audioTrack == null) {
                            audioTrack = createAudioTrack(format.sampleRate, ch, audioTrackEncoding)
                        }
                        cb.onOutputFactsObserved(
                            audioProbe.observeActiveOutputFacts(format),
                            null,
                            null,
                        )
                    } else if (activeUsb.writeMsbI32(samples)) {
                        if (pendingUsbFacts != null && activeUsb.completedFrames() > 0L) {
                            cb.onOutputFactsObserved(pendingUsbFacts.copy(verification = Verification.VERIFIED),
                                format.sampleRate, activeUsb.activeAltSetting?.let { "alt ${it.altSetting} · ${it.bitResolution}b/${it.subslotBytes}B" })
                            pendingUsbFacts = null
                        }
                        LiveAudioTelemetryBus.pushMsbI32(samples, samples.size, format.sampleRate, ch)
                        wroteViaUsb = true
                    } else if (running.get()) {
                        check(!requireDirectUsb && !prefs.stopOnUnplug) { "USB direct write failed." }
                        diagnostics.rememberUsb(activeUsb.health().underruns)
                        usbSink?.closeQuietly()
                        usbSink = null
                        audioTrackEncoding = resolveAudioTrackEncoding(format)
                        if (audioTrack == null) {
                            audioTrack = createAudioTrack(format.sampleRate, ch, audioTrackEncoding)
                        }
                        cb.onOutputFactsObserved(
                            audioProbe.observeActiveOutputFacts(format),
                            null,
                            null,
                        )
                    }
                }

                if (!wroteViaUsb && running.get()) {
                    check(!requireDirectUsb) { "USB direct stopped." }
                    if (reportingDirectTierA && dspNowActive) {
                        reportingDirectTierA = false
                        lastMixerFacts = null
                        cb.onOutputFactsObserved(
                            audioProbe.observeActiveOutputFacts(
                                activeFormat = format,
                                hardwareVolumeBypassed = false,
                                tierAActiveEncoding = null,
                            ),
                            null,
                            null,
                        )
                    }
                    val outTrack = audioTrack ?: createAudioTrack(format.sampleRate, ch, audioTrackEncoding)
                        .also { audioTrack = it }
                    if (outTrack.playState != AudioTrack.PLAYSTATE_PLAYING) outTrack.play()
                    managed = !reportingDirectTierA && !vendor
                    val targetLevel = if (monitorMuted) 0 else level
                    if (strictHal && outTrack.routedDevice != null && outTrack.routedDevice?.id != mixerId)
                        error("HAL output changed")
                    if (managed && appliedLevel != targetLevel) {
                        if (outTrack.setVolume(targetLevel / 20f) == AudioTrack.SUCCESS) appliedLevel = targetLevel
                    }
                    val desiredVarispeedRate = curTuning.playbackRateHz(format.sampleRate)
                    if (lastVarispeedRate != desiredVarispeedRate) {
                        check(outTrack.setPlaybackRate(desiredVarispeedRate) == AudioTrack.SUCCESS) { "Playback speed unsupported" }
                        lastVarispeedRate = desiredVarispeedRate
                    }
                    if (dspNowActive) {
                        val floats = asFloat(samples)
                        effects.process(floats)
                        LiveAudioTelemetryBus.pushInterleavedFloat(floats, floats.size, format.sampleRate, ch)
                        when (audioTrackEncoding) {
                            AndroidFormat.ENCODING_PCM_FLOAT -> {
                                writeComplete(floats.size) { offset, count -> outTrack.write(floats, offset, count, AudioTrack.WRITE_BLOCKING) }
                            }
                            AndroidFormat.ENCODING_PCM_16BIT -> {
                                val need = floats.size * 2
                                if (outByteBuf.size < need) outByteBuf = ByteArray(need)
                                val written = PcmDither.floatToPcm16LeWithTpdf(
                                    samples = floats,
                                    sampleCount = floats.size,
                                    channels = ch,
                                    channelStates = ditherStates,
                                    outBytes = outByteBuf,
                                    shape = curDither.shape,
                                )
                                writeComplete(written) { offset, count -> outTrack.write(outByteBuf, offset, count, AudioTrack.WRITE_BLOCKING) }
                            }
                            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                                val need = floats.size * 3
                                if (outByteBuf.size < need) outByteBuf = ByteArray(need)
                                val written = PcmDither.floatToPcm24PackedLeWithTpdf(
                                    samples = floats,
                                    sampleCount = floats.size,
                                    channels = ch,
                                    channelStates = ditherStates,
                                    outBytes = outByteBuf,
                                    shape = curDither.shape,
                                )
                                writeComplete(written) { offset, count -> outTrack.write(outByteBuf, offset, count, AudioTrack.WRITE_BLOCKING) }
                            }
                            else -> {
                                val need = floats.size * 4
                                if (outByteBuf.size < need) outByteBuf = ByteArray(need)
                                for (i in floats.indices) {
                                    samples[i] = (floats[i].coerceIn(-1f, 0.99999994f) * 2147483647f).toInt()
                                }
                                packMsbI32ToLeBytes(samples, 4, outByteBuf)
                                writeComplete(need) { offset, count -> outTrack.write(outByteBuf, offset, count, AudioTrack.WRITE_BLOCKING) }
                            }
                        }
                    } else if (audioTrackEncoding == AndroidFormat.ENCODING_PCM_FLOAT) {
                        val floats = asFloat(samples)
                        LiveAudioTelemetryBus.pushInterleavedFloat(floats, floats.size, format.sampleRate, ch)
                        writeComplete(floats.size) { offset, count -> outTrack.write(floats, offset, count, AudioTrack.WRITE_BLOCKING) }
                    } else {
                        LiveAudioTelemetryBus.pushMsbI32(samples, samples.size, format.sampleRate, ch)
                        val slot = when (audioTrackEncoding) {
                            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
                            AndroidFormat.ENCODING_PCM_32BIT -> 4
                            else -> 2
                        }
                        val need = samples.size * slot
                        if (outByteBuf.size < need) outByteBuf = ByteArray(need)
                        packMsbI32ToLeBytes(samples, slot, outByteBuf)
                        writeComplete(need) { offset, count -> outTrack.write(outByteBuf, offset, count, AudioTrack.WRITE_BLOCKING) }
                    }
                }

                framesPlayed += (samples.size / ch).toLong()
                val nowMs = android.os.SystemClock.elapsedRealtime()
                if (resumed || nowMs - lastTelemetryMs >= 400L) {
                    lastTelemetryMs = nowMs
                    val managedTrack = audioTrack
                    if (!wroteViaUsb && managedTrack != null && running.get()) {
                        val ports = DapDirectOutput.routedPortIds(managedTrack)
                        val checkMixer = reportingDirectTierA && !vendor
                        if (checkMixer || lastMixerFacts?.deviceId != (ports.singleOrNull() ?: -1)) {
                            val facts = audioProbe.observeActiveOutputFacts(
                                activeFormat = format,
                                hardwareVolumeBypassed = checkMixer,
                                tierAActiveEncoding = audioTrackEncoding.takeIf { checkMixer },
                                negotiatedTierAPort = mixerId.takeIf { checkMixer },
                                routedPorts = ports,
                            )
                            if (facts != lastMixerFacts) {
                                lastMixerFacts = facts
                                cb.onOutputFactsObserved(facts, null, if (vendor) "Direct requested · unverified" else null)
                            }
                        }
                    }
                    val posMs = (framesPlayed * 1000L) / format.sampleRate.coerceAtLeast(1)
                    cb.onPlaybackPosition(posMs, track.durationMs)
                    reportHealth()
                }
            }
            usbSink?.markEndOfStream()
            drained.set(eofSignaled.get() && running.get())
        } catch (e: Exception) {
            if (running.get()) {
                cb.onError(if (requireDirectUsb) "USB ${format.sampleRate} Hz/${format.bitDepth} bit: ${e.message ?: e.javaClass.simpleName}" else e.message ?: "Receiver playback failure")
            }
        } finally {
            managed = false
            mixerId?.let { audioProbe.clearReceiverMixer(it) }
            usbSink?.closeQuietly()
            runCatching {
                audioTrack?.stop()
                audioTrack?.release()
            }
        }
    }

    private inline fun writeComplete(size: Int, write: (Int, Int) -> Int) {
        var offset = 0
        while (offset < size && running.get()) {
            val written = write(offset, size - offset)
            check(written > 0) { "Receiver audio write failed ($written)" }
            offset += written
        }
    }

    private fun resolveAudioTrackEncoding(format: AudioFormat): Int {
        val chMask = channelMaskFor(format.channels)
        return when (format.bitDepth) {
            24 -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    AudioTrack.getMinBufferSize(format.sampleRate, chMask, AndroidFormat.ENCODING_PCM_24BIT_PACKED) > 0
                ) {
                    AndroidFormat.ENCODING_PCM_24BIT_PACKED
                } else {
                    AndroidFormat.ENCODING_PCM_FLOAT
                }
            }
            32 -> AndroidFormat.ENCODING_PCM_32BIT
            else -> AndroidFormat.ENCODING_PCM_16BIT
        }
    }

    @Suppress("DEPRECATION")
    private fun supportsDirect(format: AudioFormat, encoding: Int): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val request = AndroidFormat.Builder().setEncoding(encoding).setSampleRate(format.sampleRate)
            .setChannelMask(channelMaskFor(format.channels)).build()
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        return AudioTrack.isDirectPlaybackSupported(request, attrs)
    }

    private fun createAudioTrack(sampleRate: Int, channels: Int, encoding: Int, lowLatency: Boolean = false): AudioTrack {
        val chMask = channelMaskFor(channels)
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, chMask, encoding).coerceAtLeast(8192)
        val sampleBytes = when (encoding) {
            AndroidFormat.ENCODING_PCM_16BIT -> 2
            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
            else -> 4
        }
        // Keep at least 120 ms of device headroom, including at higher rates.
        val deviceBuffer = (sampleRate * (if (lowLatency) 30 else 120) / 1000) * channels * sampleBytes
        val created = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AndroidFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(chMask)
                    .setEncoding(encoding)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(if (lowLatency) minBuf else minBuf * 2, deviceBuffer))
            .build()
        val usbOut = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
        if (usbOut != null) {
            created.preferredDevice = usbOut
        }
        return created
    }

    companion object {
        fun channelMaskFor(channels: Int): Int = when (channels) {
            1 -> AndroidFormat.CHANNEL_OUT_MONO
            2 -> AndroidFormat.CHANNEL_OUT_STEREO
            4 -> AndroidFormat.CHANNEL_OUT_QUAD
            6 -> AndroidFormat.CHANNEL_OUT_5POINT1
            8 -> AndroidFormat.CHANNEL_OUT_7POINT1_SURROUND
            else -> AndroidFormat.CHANNEL_OUT_STEREO
        }

        fun packMsbI32ToLeBytes(samples: IntArray, slotBytes: Int, out: ByteArray) {
            when (slotBytes) {
                2 -> {
                    for (i in samples.indices) {
                        val s16 = samples[i] shr 16
                        val base = i * 2
                        out[base] = (s16 and 0xFF).toByte()
                        out[base + 1] = ((s16 ushr 8) and 0xFF).toByte()
                    }
                }
                3 -> {
                    for (i in samples.indices) {
                        val s24 = samples[i] shr 8
                        val base = i * 3
                        out[base] = (s24 and 0xFF).toByte()
                        out[base + 1] = ((s24 ushr 8) and 0xFF).toByte()
                        out[base + 2] = ((s24 ushr 16) and 0xFF).toByte()
                    }
                }
                else -> {
                    for (i in samples.indices) {
                        val s32 = samples[i]
                        val base = i * 4
                        out[base] = (s32 and 0xFF).toByte()
                        out[base + 1] = ((s32 ushr 8) and 0xFF).toByte()
                        out[base + 2] = ((s32 ushr 16) and 0xFF).toByte()
                        out[base + 3] = ((s32 ushr 24) and 0xFF).toByte()
                    }
                }
            }
        }
    }
}
