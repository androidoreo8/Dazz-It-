package app.dazzit.player

import app.dazzit.player.core.LiveAudioTelemetryBus
import org.junit.Test

class MeterTest {
    @Test fun silenceAfterIdleCannotInheritThePreviousSpectrum() = checkRestart(48_000, true, 0)
    @Test fun idleBreaksTheCachedFrameEvenWithinTheThrottleInterval() = checkRestart(48_000, true, 500)
    @Test fun newSampleRateCannotRelabelOldFrequencies() = checkRestart(96_000, false, 0)

    private fun checkRestart(rate: Int, idle: Boolean, interval: Long) {
        val bus = LiveAudioTelemetryBus
        bus.resetAll()
        try {
            val pulse = FloatArray(2048) { if (it % 16 == 0) 0.75f else 0f }
            bus.pushInterleavedFloat(pulse, sampleRateHz = 48_000, channels = 1)
            val now = System.currentTimeMillis()
            val old = bus.computeSnapshot(nowEpochMs = now, minIntervalMs = 0)
            check(old.isActive && old.estimatedCutoffHz != null)
            bus.computeSnapshot(160, now, 0)
            if (idle) bus.markIdle()
            bus.pushInterleavedFloat(FloatArray(64), sampleRateHz = rate, channels = 1)
            val fresh = bus.computeSnapshot(nowEpochMs = now + 1, minIntervalMs = interval)
            check(fresh.isActive && fresh.sampleRateHz == rate)
            check(fresh.estimatedCutoffHz == null) { "Silent input showed ${fresh.estimatedCutoffHz} Hz" }
            check(fresh.spectrumBinsDb.all { it <= -72f })
            check(bus.computeSnapshot(160, now + 1, interval).estimatedCutoffHz == null)
            check(fresh.leftPeakDb == -60f && old.leftPeakDb > -60f)
            bus.pushInterleavedFloat(pulse, sampleRateHz = rate, channels = 1)
            check(bus.computeSnapshot(nowEpochMs = now + 2, minIntervalMs = 0).estimatedCutoffHz != null)
        } finally {
            bus.resetAll()
        }
    }
}
