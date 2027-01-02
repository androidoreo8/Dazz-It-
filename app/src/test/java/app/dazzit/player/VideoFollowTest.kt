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
    fun learnsLoadingTimeAndGivesUpInsteadOfStuttering() {
        val follow = VideoFollow()
        follow.target(0, 60_000, 0)
        assertNull(follow.target(1_500, 61_500, 60_000))
        assertEquals(66_000L, follow.target(4_500, 64_500, 63_000))
        assertEquals(72_000L, follow.target(9_000, 69_000, 67_500))
        assertNull(follow.target(13_500, 73_500, 70_000))
    }
}
