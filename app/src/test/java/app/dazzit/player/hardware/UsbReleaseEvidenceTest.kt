package app.dazzit.player.hardware

import app.dazzit.player.data.FlightRecorder
import org.junit.Test

class UsbReleaseEvidenceTest {
    @Test fun bothCallsRunInOrderAndReportOnlyObservedOutcomes() {
        for (release in 0..2) for (connect in 0..2) {
            val recorder = FlightRecorder()
            recorder.enable(true)
            val calls = mutableListOf<String>()
            fun result(value: Int): Boolean {
                if (value == 2) error("private fixture")
                return value == 1
            }
            releaseUsbInterface(
                release = { calls.add("release"); result(release) },
                reconnect = { calls.add("connect"); result(connect) },
                report = { a, b -> calls.add("report"); recorder.usbRelease(a, b) },
            )
            check(calls == listOf("release", "connect", "report"))
            val report = recorder.report()
            check("releaseInterface=${release == 1} usbfsConnect=${connect == 1}" in report)
            check("private" !in report)
        }
    }
}
