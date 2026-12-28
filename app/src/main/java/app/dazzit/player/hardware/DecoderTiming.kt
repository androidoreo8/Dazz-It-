package app.dazzit.player.hardware

internal class DecoderTiming {
    private var previous = -1L
    private var lastWarning = -10_000L
    fun reset() { previous = -1L }
    fun observe(position: Long) {
        val before = previous
        previous = position
        if (before < 0 || position - before in -250L..2000L) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastWarning < 10_000L) return
        lastWarning = now
        PlaybackDiagnosticsLog.report("Decoder timestamp jump", "$before ms to $position ms")
    }
}
