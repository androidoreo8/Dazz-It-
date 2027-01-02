package app.dazzit.player.data

import org.junit.Test

class RecorderConsentTest {
    @Test fun sparseEnvironmentSamplesUseAllSlotsWithoutInventingDisplayRate() {
        var now = 0L
        val r = FlightRecorder { now }
        r.enable(true)
        repeat(61) { i ->
            now = i * 5_000_000_000L
            r.sample(20, i.toLong(), 0)
        }
        val rows = r.report().lines().filter { it.startsWith("+") }
        check(rows.size == 60 && rows.first().startsWith("+5s ") && rows.last().startsWith("+300s "))
        check(rows.all { "lastDisplayHz=unknown" in it })
    }

    @Test fun oldInstallExplicitChoiceRestartAndLateRead() {
        var stored: Boolean? = null
        val first = FlightRecorder()
        val consent = RecorderConsent(first)
        consent.restore(stored)
        check(!first.enabled.value)
        consent.choose(true) { stored = it }
        first.playback("USB open")
        val restarted = FlightRecorder()
        val second = RecorderConsent(restarted)
        second.restore(stored)
        check(restarted.enabled.value && restarted.report() == "No events recorded")
        restarted.clear()
        check(restarted.enabled.value)
        second.choose(false) { stored = it }
        val last = FlightRecorder()
        RecorderConsent(last).restore(stored)
        check(!last.enabled.value)
        val pending = RecorderConsent(last)
        pending.choose(false) { stored = it }
        pending.restore(true)
        check(!last.enabled.value)
    }

    @Test fun slowEvidenceSurvivesReopeningThenExpires() {
        var clock = 0L
        val r = FlightRecorder { clock }
        r.enable(true)
        r.sample(40, 22, 2)
        r.windowSample(165f, 0, 4, false, 2, true)
        fun frames(n: Int, step: Long) = repeat(n) {
            clock += step
            r.frame(clock, 4_000_000, 165f, -1, 1, 1, 1, 0)
        }
        frames(29, 66_666_667)
        r.breakCadence()
        frames(400, 6_060_606)
        val report = r.report()
        check("activeFPS=15 " in report && "activeFPS=165 " in report && "activeMode=4" in report && "thermalStatus=2" in report)
        frames(10000, 6_060_606)
        check("activeMode=4" !in r.report())
        r.clear()
        check(r.report() == "No events recorded")
    }
}
