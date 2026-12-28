package app.dazzit.player

import app.dazzit.player.stream.cast.SpeakerLevel
import app.dazzit.player.stream.cast.updateSpeakerLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakerVolumeTest {
    @Test fun volumeDownUsesCurrentSpeakerLevelAndConfirmsResult() {
        var live = 10
        val result = updateSpeakerLevel({ live }, { live = it }, { false }) { it - 4 }
        assertEquals(6, live)
        assertEquals(SpeakerLevel(6, true), result)
    }

    @Test fun refusalReportsActualLevelAndUnavailableOrClosedNeverWrites() {
        val denied = updateSpeakerLevel({ 12 }, { error("Refused") }, { false }) { 80 }
        assertEquals(SpeakerLevel(12, false), denied)
        var writes = 0
        updateSpeakerLevel({ null }, { writes++ }, { false }) { it + 4 }
        var closed = false
        updateSpeakerLevel({ closed = true; 12 }, { writes++ }, { closed }) { it + 4 }
        assertEquals(0, writes)
    }
}
