package app.dazzit.player

import app.dazzit.player.hardware.VideoFollow
import app.dazzit.player.hardware.followsSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFollowTest {
    @Test
    fun onlyVideosAsLongAsTheSongFollowIt() {
        assertTrue(followsSong(201_000, 200_000))
        assertFalse(followsSong(230_000, 200_000))
        assertFalse(followsSong(30_000, 30_000))
        assertTrue(followsSong(30_000, 30_000, fullVideo = true))
        assertFalse(followsSong(30_000, 0, fullVideo = true))
        assertFalse(followsSong(185_000, 180_000, fullVideo = true))
    }

    @Test
    fun startsAtTheSongAndFollowsASeekAtOnce() {
        val follow = VideoFollow()
        assertEquals(60_000L, follow.target(0, 60_000, 0))
        assertNull(follow.target(500, 60_500, 60_400))
        assertEquals(120_000L, follow.target(1_000, 120_000, 60_900))
        assertEquals(10_000L, follow.target(1_500, 10_000, 120_100))
    }

    @Test
    fun jumpingIntoTheEndingSeeksOnceUntilRepeatOrSeekBack() {
        val follow = VideoFollow()
        val seeks = mutableListOf<Long>()
        fun hold(position: Long) = follow.holdEnding(position, 180_000) { seeks.add(it) }
        assertFalse(hold(20_000))
        assertTrue(hold(181_000))
        follow.reset()
        assertTrue(hold(182_000))
        assertEquals(listOf(179_999L), seeks)
        assertFalse(hold(0))
        assertTrue(hold(179_500))
        assertEquals(listOf(179_999L, 179_999L), seeks)
    }

    @Test
    fun repeatPauseAndSeekDiscardOldBufferingLead() {
        val follow = VideoFollow()
        assertEquals(500L, follow.target(0, 500, 0))
        assertEquals(7_000L, follow.target(5_000, 5_500, 4_000))
        assertEquals(0L, follow.target(5_500, 0, 5_000))
        follow.reset()
        assertEquals(12_000L, follow.target(60_000, 12_000, 0))
    }

    @Test
    fun fastPlaybackDoesNotMistakeElapsedTimeForASeek() {
        val follow = VideoFollow()
        repeat(3) { n ->
            val now = n * 8_000L
            assertTrue(follow.target(now, 10_000L + n * 10_000L, 0, 1.25f) != null)
        }
        assertNull(follow.target(24_000, 40_000, 0, 1.25f))
        assertEquals(2_000L, follow.target(24_500, 2_000, 0, 1.25f))
    }

    @Test
    fun learnsLoadingTimeAndGivesUpInsteadOfStuttering() {
        val follow = VideoFollow()
        follow.target(0, 60_000, 0)
        assertNull(follow.target(1_500, 61_500, 60_000))
        assertEquals(66_000L, follow.target(4_500, 64_500, 63_000))
        assertEquals(72_000L, follow.target(9_000, 69_000, 67_500))
        assertNull(follow.target(13_500, 73_500, 70_000))
        assertFalse(follow.stalled)
        assertNull(follow.target(15_000, 75_000, 70_000))
        assertTrue(follow.stalled)
        assertEquals(2_000L, follow.target(15_500, 2_000, 70_000))
        assertFalse(follow.stalled)
    }
}
