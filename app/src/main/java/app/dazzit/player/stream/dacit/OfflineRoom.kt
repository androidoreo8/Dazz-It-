package app.dazzit.player.stream.dacit

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.hardware.PcmReceiverOutput
import app.dazzit.player.stream.Bpa1IncomingTrack
import app.dazzit.player.stream.Bpa1Protocol

/** One PCM conversion for the room. The host has its own bounded system output. */
internal class OfflineMonitor(private val output: PcmReceiverOutput) : PcmReceiverOutput.Callbacks {
    @Volatile private var failure: String? = null
    private var sequence = 0u
    private lateinit var format: AudioFormat
    private var limit = 0
    fun start(input: AudioFormat, plan: WirePlan, prefs: LinkPreferences) {
        failure = null
        sequence = 0u
        format = input.copy(sampleRate = plan.rate, bitDepth = plan.frameBytes * 4)
        limit = prefs.buffer.target + 60
        output.startTrack(Bpa1IncomingTrack("Widdit", "", "", format, 0L, 0u), this,
            preferences = prefs.copy(path = ReceiverPath.SYSTEM))
    }

    fun write(data: ByteArray, offset: Int, cancelled: () -> Boolean) {
        val length = data.size - offset
        val until = System.nanoTime() + 5_000_000_000L
        while (!cancelled()) {
            failure?.let { error(it) }
            val report = output.queryBufferReport() ?: error("Host output closed")
            if (report.freeBytes >= length && report.bufferedMs <= limit) {
                val frame = Bpa1Protocol.Bpa1Header(format.sampleRate, format.bitDepth,
                    format.channels, length, sequence++).encode().copyOf(length + 16)
                data.copyInto(frame, 16, offset)
                checkNotNull(output.pushFrame(frame))
                return
            }
            check(System.nanoTime() < until) { "Host output stalled" }
            Thread.sleep(4)
        }
    }
    fun mute(value: Boolean) { output.monitorMuted = value }
    fun pause() = output.pause()
    fun resume() = output.resume()
    fun drain() { output.markTrackEnd(); output.awaitDrain() }
    fun stop() = output.stop()
    override fun onError(message: String) { failure = message }
    override fun onPlaybackPosition(positionMs: Long, durationMs: Long) {}
    override fun onPrimedStateChanged(primed: Boolean) {}
    override fun onOutputFactsObserved(facts: OutputFacts, usbLockedRateHz: Int?, usbAltSummary: String?) {}
    override fun onStreamTelemetry(bufferedMs: Int, targetMs: Int, underruns: Int, sequenceGaps: Int,
        outputUnderruns: Int, longestPacketGapMs: Long) {}
}
