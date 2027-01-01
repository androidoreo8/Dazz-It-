package app.dazzit.player.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongChallengeTest {
    private val songs = listOf("First Light" to "Ann", "Second Wind" to "Ben", "愛" to "Chi")

    @Test
    fun codesKeepTheSongsOrderAndRounds() {
        val sent = checkNotNull(SongChallenge.from(true, songs, listOf(1, 0, 9)))
        val opened = checkNotNull(SongChallenge.parse(sent.link))
        assertEquals(sent.marks, opened.marks)
        assertEquals(listOf(1, 0, 9), opened.rounds)
        assertEquals(true, opened.hook)
        assertEquals(27, opened.score)
        assertEquals(2, opened.solved)
        songs.forEach { (title, artist) ->
            assert(title !in sent.link && artist !in sent.link)
        }
    }

    @Test
    fun theSameSongWithOtherPunctuationStillMatches() {
        assertEquals(SongChallenge.mark("Don’t Stop (feat. Zed)", "ANN"), SongChallenge.mark("Dont stop", "Ann"))
        assertNotEquals(SongChallenge.mark("Don’t Stop", "Ann"), SongChallenge.mark("Don’t Stop", "Ben"))
    }

    @Test
    fun brokenCodesAreRefused() {
        val link = checkNotNull(SongChallenge.from(false, songs, listOf(3, 3, 3))).link
        assertNull(SongChallenge.from(false, songs, listOf(1)))
        listOf(
            "$link-", "$link/1", link.replace("/333/", "/33/"), link.replace("/333/", "/3x3/"),
            link.replace("intro", "other"), link.uppercase(), link + "-" + "0".repeat(200), "",
        ).forEach { assertNull(SongChallenge.parse(it)) }
    }
}
