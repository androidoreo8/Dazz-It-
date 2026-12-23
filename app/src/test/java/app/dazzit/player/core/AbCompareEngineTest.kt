package app.dazzit.player.core

import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AbCompareEngineTest {

    private fun track(
        id: String,
        title: String,
        artist: String,
        codec: LocalCodec = LocalCodec.FLAC,
        sampleRateHz: Int = 96_000,
        bitDepth: Int = 24,
        bitrateKbps: Int = 0,
    ) = LibraryTrack(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        codec = codec,
        format = AudioFormat(sampleRate = sampleRateHz, bitDepth = bitDepth, channels = 2),
        durationMs = 180_000L,
        bitrateKbps = bitrateKbps,
    )

    @Test
    fun blindModeHidesSpecsUntilRevealedAndScoresCorrectly() {
        val hiRes = AbCompareCandidate(track("1", "Song", "Artist", LocalCodec.FLAC, 96_000, 24), "FLAC 24-bit 96kHz", true)
        val lossy = AbCompareCandidate(track("2", "Song (Remastered)", "Artist", LocalCodec.MP3, 44_100, 0, 320), "MP3 44.1kHz 320kbps", false)
        val started = AbCompareEngine.startSession(hiRes, lossy, blindMode = true, rng = Random(1))

        assertTrue(started.blindMode)
        assertFalse(started.revealed)
        assertEquals("Mystery A", started.displayLabelFor(AbSlot.A))
        assertEquals("Mystery B", started.displayLabelFor(AbSlot.B))

        val higherSlot = if (started.swappedForBlind) AbSlot.B else AbSlot.A
        val guessed = AbCompareEngine.submitBlindGuess(started, higherSlot)
        assertTrue(guessed.revealed)
        assertEquals(1, guessed.blindTrials)
        assertEquals(1, guessed.blindWins)
        assertTrue(guessed.displayLabelFor(higherSlot).contains("96kHz"))
    }

    @Test
    fun toggleSlotAndCycleDualDacModeWorkCleanly() {
        val a = AbCompareCandidate(track("1", "A", "X"), "FLAC 24-bit 96kHz", true)
        val b = AbCompareCandidate(track("2", "A", "X", sampleRateHz = 44_100, bitDepth = 16), "FLAC 16-bit 44.1kHz", true)
        val s0 = AbCompareEngine.startSession(a, b, blindMode = false)
        assertEquals(AbSlot.A, s0.activeSlot)
        val s1 = AbCompareEngine.toggleSlot(s0)
        assertEquals(AbSlot.B, s1.activeSlot)
        assertEquals(DualDacMode.OFF, s1.dualDacMode)
        assertEquals(DualDacMode.AB_SWITCH, AbCompareEngine.cycleDualDacMode(s1).dualDacMode)
        assertEquals(DualDacMode.SIMULTANEOUS, AbCompareEngine.cycleDualDacMode(AbCompareEngine.cycleDualDacMode(s1)).dualDacMode)
    }

    @Test
    fun abxTrialAndSpoilerMaskAndVerdictWork() {
        val a = AbCompareCandidate(track("1", "A", "X"), "FLAC 24-bit 96kHz", true)
        val b = AbCompareCandidate(track("2", "A", "X", LocalCodec.OPUS, 48_000, 0, 160), "OPUS 48kHz 160kbps", false)
        val base = AbCompareEngine.startSession(a, b, blindMode = true, rng = Random(7))
        val abx = AbCompareEngine.startAbxTrial(base, rng = Random(2))

        assertTrue(abx.shouldMaskAudioSpoilers)
        assertTrue(BlindSpoilerMessages.pick(3).isNotBlank())
        val after = AbCompareEngine.submitAbxGuess(abx, abx.abxTarget)
        assertFalse(after.shouldMaskAudioSpoilers)
        assertEquals(1, after.blindTrials)
        assertEquals(1, after.blindWins)
        assertEquals(100, after.accuracyPercent)
        assertEquals(1, after.history.size)
        assertTrue(after.scoreVerdict.contains("4+ trials"))
    }
}
