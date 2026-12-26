package app.dazzit.player

import app.dazzit.player.hardware.MixTransitionLog
import app.dazzit.player.hardware.MixTransitionLog.Event
import app.dazzit.player.hardware.MixTransitionLog.Outcome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixTransitionLogTest {
    companion object {
        private val initiallyEnabled = MixTransitionLog.enabled
    }

    @After
    fun resetLog() {
        MixTransitionLog.enabled = false
        MixTransitionLog.clear()
    }

    @Test
    fun disabledByDefaultAndStopsCollectingImmediatelyWhenTurnedOff() {
        assertFalse(initiallyEnabled)
        MixTransitionLog.record(Event.CANDIDATE_CHECK, detailCode = 1, timestampMs = 10L)
        assertTrue(MixTransitionLog.snapshot().isEmpty())

        MixTransitionLog.enabled = true
        MixTransitionLog.record(Event.CANDIDATE_CHECK, detailCode = 1, timestampMs = 20L)
        MixTransitionLog.record(Event.DECODER_READY, detailCode = 48000, timestampMs = 30L)
        MixTransitionLog.enabled = false
        MixTransitionLog.record(Event.FIRST_MIXED_FRAME, detailCode = 512, timestampMs = 40L)

        val entries = MixTransitionLog.snapshot()
        assertEquals(2, entries.size)
        assertEquals(MixTransitionLog.Entry(20L, Event.CANDIDATE_CHECK, 1), entries[0])
        assertEquals(MixTransitionLog.Entry(30L, Event.DECODER_READY, 48000), entries[1])
    }

    @Test
    fun boundedRingBufferEvictsOldestInChronologicalOrderAndClears() {
        MixTransitionLog.enabled = true
        val total = MixTransitionLog.MAX_ENTRIES + 15
        for (i in 0 until total) {
            MixTransitionLog.record(Event.UNDERRUN, detailCode = i, timestampMs = i.toLong())
        }

        val entries = MixTransitionLog.snapshot()
        assertEquals(MixTransitionLog.MAX_ENTRIES, entries.size)
        assertEquals(15, entries.first().detailCode)
        assertEquals(15L, entries.first().timestampMs)
        assertEquals(total - 1, entries.last().detailCode)
        assertEquals((total - 1).toLong(), entries.last().timestampMs)

        // Turning off preserves existing snapshot until explicitly cleared.
        MixTransitionLog.enabled = false
        assertEquals(MixTransitionLog.MAX_ENTRIES, MixTransitionLog.snapshot().size)

        MixTransitionLog.clear()
        assertTrue(MixTransitionLog.snapshot().isEmpty())
        assertNull(MixTransitionLog.classify())
    }

    @Test
    fun snapshotIsDetachedFromLaterWrites() {
        MixTransitionLog.enabled = true
        MixTransitionLog.record(Event.CANDIDATE_CHECK, detailCode = 1, timestampMs = 1L)
        val snap = MixTransitionLog.snapshot()
        MixTransitionLog.record(Event.HANDOFF_COMPLETE, timestampMs = 2L)
        assertEquals(1, snap.size)
        assertEquals(2, MixTransitionLog.snapshot().size)
    }

    @Test
    fun distinguishesOverlapSilentAdvanceAndPlainChange() {
        MixTransitionLog.enabled = true

        MixTransitionLog.record(Event.CANDIDATE_CHECK, detailCode = 1, timestampMs = 100L)
        MixTransitionLog.record(Event.DECODER_READY, detailCode = 44100, timestampMs = 110L)
        MixTransitionLog.record(Event.FIRST_MIXED_FRAME, detailCode = 1024, timestampMs = 120L)
        MixTransitionLog.record(Event.HANDOFF_COMPLETE, timestampMs = 130L)
        assertEquals(Outcome.OVERLAP, MixTransitionLog.classify())

        MixTransitionLog.clear()
        MixTransitionLog.record(Event.CANDIDATE_CHECK, detailCode = 1, timestampMs = 200L)
        MixTransitionLog.record(Event.DECODER_FAILED, detailCode = -2, timestampMs = 210L)
        MixTransitionLog.record(Event.QUIET_TAIL_TRIGGER, detailCode = 380, timestampMs = 220L)
        MixTransitionLog.record(Event.HANDOFF_COMPLETE, timestampMs = 230L)
        assertEquals(Outcome.SILENT_ADVANCE, MixTransitionLog.classify())

        MixTransitionLog.clear()
        MixTransitionLog.record(Event.CANDIDATE_CHECK, detailCode = 0, timestampMs = 300L)
        MixTransitionLog.record(Event.FALLBACK_PLAIN, detailCode = 7, timestampMs = 310L)
        assertEquals(Outcome.PLAIN_CHANGE, MixTransitionLog.classify())
    }
}
