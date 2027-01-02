package app.dazzit.player.data

/** The old switch was session-only. Never infer consent from telemetry or backup. */
internal class RecorderConsent(private val recorder: FlightRecorder) {
    private var initialized = false

    @Synchronized fun restore(saved: Boolean?) {
        if (initialized) return
        initialized = true
        recorder.enable(saved == true)
    }

    @Synchronized fun choose(on: Boolean, save: (Boolean) -> Unit) {
        initialized = true // A late startup read must not undo an explicit choice.
        recorder.enable(on)
        save(on)
    }
}

internal val recorderConsent = RecorderConsent(flight)
