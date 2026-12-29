package app.dazzit.player

import androidx.compose.ui.geometry.Rect
import app.dazzit.player.data.AppleMusicPlayerConfig
import app.dazzit.player.data.DazzleArtworkStyle
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.hardware.ArtworkVideo
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.hardware.VideoNetwork
import app.dazzit.player.hardware.sameVersion
import app.dazzit.player.hardware.videoAllowed
import app.dazzit.player.ui.components.LyricCue
import app.dazzit.player.ui.components.VideoLight
import app.dazzit.player.ui.components.averageInto
import app.dazzit.player.ui.components.isSlim
import app.dazzit.player.ui.components.lyricPair
import app.dazzit.player.ui.components.lyricsStageColor
import app.dazzit.player.ui.components.softWeight
import app.dazzit.player.ui.components.stagePhrases
import app.dazzit.player.ui.components.stageWords
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LyricStageAndVideoTest {
    @Test
    fun translationLeadsAndTheUsualLineMovesUnderIt() {
        assertEquals("愛" to "ai", lyricPair("愛", "ai", swap = false))
        assertEquals("ai" to "愛", lyricPair("愛", "ai", swap = true))
        assertEquals("love" to "愛", lyricPair("愛", "ai", swap = false, translated = "love"))
        assertEquals("love" to "ai", lyricPair("愛", "ai", swap = true, translated = "love"))
        assertEquals("Hello" to null, lyricPair("Hello", "Hello", swap = true, translated = " "))
    }

    private fun cues(text: String): List<LyricCue> =
        Regex("\\S+").findAll(text).mapIndexed { i, m -> LyricCue(m.range, i * 300L, i * 300L + 300L) }.toList()

    @Test
    fun bigWordsKeepEveryWordInOrder() {
        val text = "I was walking in the rain when you called me out of nowhere, again"
        val phrases = stagePhrases(text, cues(text))
        assertTrue(phrases.size > 1)
        assertEquals(text.split(" "), phrases.flatMap { it.words }.map { it.text })
        assertTrue(phrases.all { it.key in -1..it.words.lastIndex })
        assertEquals("love", stagePhrases("the love", cues("the love")).single().let { it.words[it.key].text })
        assertEquals(emptyList<Any>(), stagePhrases("", emptyList()))
    }

    @Test
    fun bigWordsJoinTextWrittenWithoutSpaces() {
        val words = stageWords("愛してる yeah", listOf(LyricCue(0..0, 0, 100), LyricCue(1..3, 100, 200), LyricCue(5..8, 200, 300)))
        assertEquals(listOf("愛", "してる", "yeah"), words.map { it.text })
        assertEquals(listOf(true, false, true), words.map { it.spaced })
    }

    @Test
    fun onlyStylesWithTheirOwnLookPaintABackground() {
        assertNull(lyricsStageColor(LyricsWindowStyle.APPLE_MUSIC))
        for (style in LyricsWindowStyle.entries) lyricsStageColor(style)?.let { assertEquals(style.name, 1f, it.alpha, 0f) }
    }

    @Test
    fun wordTimingIsReadFromBothFormats() {
        val ttml = LyricsResolver.parseLyricsText(
            """<tt><body><p begin="00:01.000" end="00:03.000"><span begin="00:01.000" end="00:01.500">Hello</span> """ +
                """<span begin="00:01.500" end="00:02.000">you &amp; me</span></p></body></tt>""",
            "test",
        )!!
        assertTrue(ttml.isWordSynced)
        assertEquals("Hello you & me", ttml.lines.single().text)
        assertEquals(listOf(1_000L, 1_500L), ttml.lines.single().words.map { it.timeMs })

        val yrc = LyricsResolver.parseLyricsText("[1000,2000](1000,500,0)Hello (1500,500,0)(oh) (2000,500,0)world", "test")!!
        assertEquals("Hello (oh) world", yrc.lines.single().text)
        assertEquals(3, yrc.lines.single().words.size)
    }

    @Test
    fun wordTimingFromAnotherRecordingIsRefused() {
        fun lyrics(offset: Long, vararg lines: String) =
            TrackLyrics(lines.mapIndexed { i, text -> LyricLine(i * 4_000L + offset, text) }, true, "test")
        val song = arrayOf("First line here", "Second line here", "Third line here", "Fourth line here")
        val ours = lyrics(0, *song)
        assertTrue(LyricsResolver.linesAgree(ours, lyrics(300, *song)))
        assertFalse(LyricsResolver.linesAgree(ours, lyrics(5_000, *song)))
        val chorus = lyrics(0, "Verse number one", "Verse number two", "Same chorus here", "Verse number three")
        val onlyChorus = lyrics(0, "Same chorus here", "Same chorus here", "Same chorus here", "Same chorus here")
        assertFalse(LyricsResolver.linesAgree(chorus, onlyChorus))
        assertFalse(LyricsResolver.linesAgree(ours, lyrics(0, "Something else", "Not this song", "Still not it", "Nor this")))
    }

    @Test
    fun videoStaysOffPaidConnectionsUntilAllowed() {
        assertTrue(videoAllowed(VideoNetwork.WIFI, onMobile = false, onMeteredWifi = false))
        assertFalse(videoAllowed(VideoNetwork.MOBILE, onMobile = false, onMeteredWifi = true))
        assertFalse(videoAllowed(VideoNetwork.METERED_WIFI, onMobile = true, onMeteredWifi = false))
        assertTrue(videoAllowed(VideoNetwork.MOBILE, onMobile = true, onMeteredWifi = false))
        assertTrue(videoAllowed(VideoNetwork.METERED_WIFI, onMobile = false, onMeteredWifi = true))
        assertFalse(videoAllowed(VideoNetwork.NONE, onMobile = true, onMeteredWifi = true))
    }

    @Test
    fun onlyTheRightVideoIsPicked() {
        assertTrue(sameVersion("Hello", "Hello (Official Video)"))
        assertFalse(sameVersion("Hello", "Hello (Live)"))
        assertTrue(sameVersion("Hello (Live)", "Hello - Live"))

        val clip = "https://video-ssl.itunes.apple.com/clip.m4v"
        fun body(name: String, artist: String, url: String) =
            """{"results":[{"trackName":"$name","artistName":"$artist","previewUrl":"$url"}]}"""
        assertEquals(clip, ArtworkVideo.pickPreview(body("Hello", "Adele", clip), "Hello", "Adele"))
        assertNull(ArtworkVideo.pickPreview(body("Hello (Live)", "Adele", clip), "Hello", "Adele"))
        assertNull(ArtworkVideo.pickPreview(body("Hello", "Someone Else", clip), "Hello", "Adele"))
        assertNull(ArtworkVideo.pickPreview(body("Hello", "Adele", "https://example.com/clip.m4v"), "Hello", "Adele"))
        assertNull(ArtworkVideo.pickPreview("broken", "Hello", "Adele"))
    }

    @Test
    fun videoLightFollowsThePicture() {
        for (i in 0..10) {
            val at = i / 10f
            assertEquals(1f, (-1..2).sumOf { softWeight(at - it).toDouble() }.toFloat(), 1e-5f)
        }
        val side = 48
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val picture = IntArray(side * side) { if (it % side < side / 2) red else blue }
        val cells = FloatArray(8 * 8 * 3)
        averageInto(cells, picture, side)
        assertEquals(1f, cells[0], 1e-5f)
        assertEquals(1f, cells[7 * 3 + 2], 1e-5f)

        val light = VideoLight()
        light.take(this, picture, side, Rect(100f, 0f, 200f, 100f))
        assertEquals(1f, light.near(0f, 50f).red, 0.01f)
        assertEquals(1f, light.near(900f, 50f).blue, 0.01f)
        light.release(this)
        assertFalse(light.active)
    }

    @Test
    fun dazzleStartsSquareAndOldSettingsStillLoad() {
        assertEquals(DazzleArtworkStyle.SQUARE, AppleMusicPlayerConfig().artworkStyle)
        val old = Json { ignoreUnknownKeys = true }.decodeFromString<AppleMusicPlayerConfig>("""{"artworkTopFraction":0.5}""")
        assertEquals(DazzleArtworkStyle.SQUARE, old.artworkStyle)
        assertEquals(0.5f, old.artworkTopFraction, 0f)
        assertEquals(
            setOf(SeekbarStyle.DAZZLE, SeekbarStyle.GROOVE, SeekbarStyle.PULSE),
            SeekbarStyle.entries.filter { it.isSlim }.toSet(),
        )
    }

    private fun ttmlLine(inner: String) = LyricsResolver.parseLyricsText(
        """<tt><body><p begin="1s" end="4s">$inner</p></body></tt>""", "test",
    )!!.lines.single()

    @Test
    fun timedLyricsLoseNoWords() {
        val untimed = ttmlLine("""Oh <span begin="1s" end="2s">hello</span>""")
        assertEquals("Oh hello", untimed.text)
        assertTrue(untimed.words.isEmpty())

        val quoted = ttmlLine("""(<span begin="1s" end="2s">hello</span>, <span begin="2s" end="3s">you</span>)""")
        assertEquals("(hello, you)", quoted.text)
        assertEquals(listOf("(hello, ", "you)"), quoted.words.map { it.text })
    }

    @Test
    fun translationsInsideALineAreNotSungWords() {
        val line = ttmlLine(
            """<span begin="1s" end="2s">Hola</span> <span ttm:role="x-bg"><span begin="1.5s" end="3s">(oh)</span></span>""" +
                """<span ttm:role="x-translation" xml:lang="en">Hello</span><span ttm:role="x-roman">hola</span>""",
        )
        assertEquals("Hola (oh)", line.text)
        assertEquals(listOf(1_000L, 1_500L), line.words.map { it.timeMs })
        val overlap = ttmlLine("""<span begin="3s">late</span><span ttm:role="x-bg"> <span begin="2s">(early)</span></span>""")
        assertEquals("late (early)", overlap.text)
        assertEquals(listOf(3_000L, 3_000L), overlap.words.map { it.timeMs })
    }
}
