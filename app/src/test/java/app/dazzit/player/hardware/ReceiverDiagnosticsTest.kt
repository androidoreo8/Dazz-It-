package app.dazzit.player.hardware

import org.junit.Test

class ReceiverDiagnosticsTest {
    @Test fun separatesBufferAndOutputCounters() {
        ReceiverDiagnosticsChecks.runAll()
    }
}
