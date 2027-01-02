package app.dazzit.player

import app.dazzit.player.stream.cast.CastVolume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerVolumeTest {
    private class Speaker(scope: CoroutineScope) {
        var live: Int? = 45
        var shown: Int? = null
        var pending: CompletableDeferred<Unit>? = null
        var refused = false
        var errors = 0
        val writes = mutableListOf<Int>()
        val volume = CastVolume(scope, { 100L }, { pending?.await(); live }, {
            if (refused) error("Refused")
            writes.add(it)
        }, { shown = it }, { errors++ })
    }

    @Test fun volumeDownChecksTheLiveLevelAndAddsKeysDuringTheRead() = runBlocking {
        val speaker = Speaker(this)
        speaker.volume.refresh()
        speaker.live = 10
        val gate = CompletableDeferred<Unit>()
        speaker.pending = gate
        val feedback = mutableListOf<Int>()
        repeat(2) { speaker.volume.adjust(-4) { feedback.add(it) } }
        assertEquals(listOf(41, 37), feedback)
        yield()
        assertTrue(speaker.writes.isEmpty())
        gate.complete(Unit)
        yield()
        assertEquals(listOf(2), speaker.writes)
        assertEquals(2, speaker.shown)
        speaker.volume.close()
    }

    @Test fun dragAndKeysReplacePendingWritesAndIgnoreStalePolls() {
        lateinit var speaker: Speaker
        runBlocking {
            speaker = Speaker(this)
            speaker.volume.refresh()
            speaker.volume.set(20)
            yield()
            speaker.volume.set(40)
            speaker.volume.set(50)
            repeat(3) { speaker.volume.adjust(4) {} }
            speaker.volume.refresh()
            assertEquals(62, speaker.shown)
            assertEquals(listOf(20), speaker.writes)
            speaker.live = 60
        }
        assertEquals(listOf(20, 62), speaker.writes)
        assertEquals(60, speaker.shown)
    }

    @Test fun refusalRestoresActualLevelAndUnavailableOrClosedNeverWrites() = runBlocking {
        val speaker = Speaker(this)
        speaker.volume.refresh()
        speaker.refused = true
        speaker.volume.set(80)
        yield()
        assertEquals(45, speaker.shown)
        speaker.refused = false
        speaker.live = null
        speaker.volume.adjust(4) {}
        yield()
        assertEquals(2, speaker.errors)
        speaker.volume.set(75)
        speaker.volume.close()
        yield()
        assertTrue(speaker.writes.isEmpty())
    }
}
