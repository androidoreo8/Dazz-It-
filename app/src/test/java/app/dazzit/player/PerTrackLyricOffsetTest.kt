package app.dazzit.player

import app.dazzit.player.data.PerTrackLyricOffsetStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerTrackLyricOffsetTest {
    @Test
    fun duplicateTrackNamesWithDifferentIdsOrUrisStayIsolated() {
        val store = PerTrackLyricOffsetStore()
        // Same display title "Ghost" across studio, live, and alternate cuts.
        val studioId = "track-101"
        val studioUri = "content://media/external/audio/media/101"
        val liveId = "track-102"
        val liveUri = "content://media/external/audio/media/102"
        val altUri = "content://media/external/audio/media/103"

        assertNotEquals(
            PerTrackLyricOffsetStore.trackKey(studioId, studioUri),
            PerTrackLyricOffsetStore.trackKey(liveId, liveUri),
        )
        assertNotEquals(
            PerTrackLyricOffsetStore.trackKey(studioId, studioUri),
            PerTrackLyricOffsetStore.trackKey(studioId, altUri),
        )
        // Delimiter characters inside ID/URI cannot collide.
        assertNotEquals(
            PerTrackLyricOffsetStore.trackKey("a:b", "c"),
            PerTrackLyricOffsetStore.trackKey("a", "b:c"),
        )

        store.setOffsetMs(studioId, studioUri, 450)
        store.adjustOffsetMs(liveId, liveUri, -300)

        assertEquals(450, store.getOffsetMs(studioId, studioUri))
        assertEquals(-300, store.getOffsetMs(liveId, liveUri))
        assertEquals(0, store.getOffsetMs(studioId, altUri))
    }

    @Test
    fun resettingOneTrackLeavesOthersAndGlobalOffsetUntouched() {
        val store = PerTrackLyricOffsetStore()
        var globalOffsetMs = 200

        store.setOffsetMs("t1", "file:///music/ghost_studio.flac", 600)
        store.setOffsetMs("t2", "file:///music/ghost_live.flac", -400)

        assertTrue(store.reset("t1", "file:///music/ghost_studio.flac"))
        assertFalse(store.reset("t1", "file:///music/ghost_studio.flac"))

        assertEquals(0, store.getOffsetMs("t1", "file:///music/ghost_studio.flac"))
        assertEquals(-400, store.getOffsetMs("t2", "file:///music/ghost_live.flac"))
        assertEquals(200, globalOffsetMs)
        assertEquals(200, store.combinedOffsetMs("t1", "file:///music/ghost_studio.flac", globalOffsetMs))
        assertEquals(-200, store.combinedOffsetMs("t2", "file:///music/ghost_live.flac", globalOffsetMs))
        assertEquals(1, store.snapshot().size)

        // Setting back to zero also removes the stored override.
        assertEquals(0, store.setOffsetMs("t2", "file:///music/ghost_live.flac", 0))
        assertTrue(store.snapshot().isEmpty())
    }

    @Test
    fun combinesPerTrackAndGlobalOffsetForSeekPauseAndRestart() {
        val store = PerTrackLyricOffsetStore()
        val id = "live-cut"
        val uri = "content://media/external/audio/media/9"
        val globalOffsetMs = 250

        store.setOffsetMs(id, uri, 350)
        assertEquals(600, store.combinedOffsetMs(id, uri, globalOffsetMs))

        // Seek to a lyric line stamped at 12,000 ms, then pause there.
        val seekTarget = store.seekPositionMs(12_000L, id, uri, globalOffsetMs)
        assertEquals(11_400L, seekTarget)
        assertEquals(12_000L, store.effectiveLyricPositionMs(seekTarget, id, uri, globalOffsetMs))

        // Restart from 0 ms applies the combined offset cleanly.
        assertEquals(600L, store.effectiveLyricPositionMs(0L, id, uri, globalOffsetMs))

        // Negative combined offset clamps display and seek targets at 0 ms.
        store.setOffsetMs(id, uri, -900)
        assertEquals(-650, store.combinedOffsetMs(id, uri, globalOffsetMs))
        assertEquals(0L, store.effectiveLyricPositionMs(200L, id, uri, globalOffsetMs))
        assertEquals(12_650L, store.seekPositionMs(12_000L, id, uri, globalOffsetMs))
        assertEquals(
            12_000L,
            store.effectiveLyricPositionMs(
                store.seekPositionMs(12_000L, id, uri, globalOffsetMs),
                id,
                uri,
                globalOffsetMs,
            ),
        )
    }

    @Test
    fun clampsExtremeValuesAndEmptyKeysSafely() {
        val max = PerTrackLyricOffsetStore.MAX_OFFSET_MS
        val min = PerTrackLyricOffsetStore.MIN_OFFSET_MS
        val store = PerTrackLyricOffsetStore(
            initialOffsets = mapOf(
                PerTrackLyricOffsetStore.trackKey("hi") to Int.MAX_VALUE,
                PerTrackLyricOffsetStore.trackKey("lo") to Int.MIN_VALUE,
                PerTrackLyricOffsetStore.trackKey("zero") to 0,
            ),
        )

        assertEquals(max, store.getOffsetMs("hi"))
        assertEquals(min, store.getOffsetMs("lo"))
        assertEquals(0, store.getOffsetMs("zero"))
        assertFalse(store.snapshot().containsKey(PerTrackLyricOffsetStore.trackKey("zero")))

        assertEquals(max, store.setOffsetMs("a", "u1", 999_999))
        assertEquals(max, store.adjustOffsetMs("a", "u1", Int.MAX_VALUE))
        assertEquals(min, store.adjustOffsetMs("a", "u1", Int.MIN_VALUE))

        // Combined offset clamps global offset safely without Int overflow while preserving both caps.
        assertEquals(max * 2, store.combinedOffsetMs("hi", globalOffsetMs = Int.MAX_VALUE))
        assertEquals(min * 2, store.combinedOffsetMs("lo", globalOffsetMs = Int.MIN_VALUE))
        assertEquals(Long.MAX_VALUE, store.effectiveLyricPositionMs(Long.MAX_VALUE, "hi", globalOffsetMs = Int.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, store.seekPositionMs(Long.MAX_VALUE, "lo", globalOffsetMs = Int.MIN_VALUE))

        // Blank track key is ignored without polluting the store.
        assertEquals(0, store.setOffsetMs("  ", " ", 300))
        assertEquals(0, store.getOffsetMs("", null))
        assertFalse(store.reset("", null))
    }
}
