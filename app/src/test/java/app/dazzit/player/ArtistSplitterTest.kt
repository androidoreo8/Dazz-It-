package app.dazzit.player

import app.dazzit.player.core.ArtistSplitter
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistSplitterTest {
    @Test
    fun returnsUnknownArtistForBlankOrDelimiterOnlyInput() {
        val expected = listOf(ArtistSplitter.UNKNOWN_ARTIST)
        assertEquals(expected, ArtistSplitter.split(null))
        assertEquals(expected, ArtistSplitter.split(""))
        assertEquals(expected, ArtistSplitter.split("   \t\n  "))
        assertEquals(expected, ArtistSplitter.split(" ; / , & feat. "))
    }

    @Test
    fun splitsCommonDelimitersCleanly() {
        assertEquals(listOf("Artist A", "Artist B"), ArtistSplitter.split("Artist A; Artist B"))
        assertEquals(listOf("Artist A", "Artist B"), ArtistSplitter.split("Artist A/Artist B"))
        assertEquals(listOf("Artist A", "Artist B"), ArtistSplitter.split("Artist A & Artist B"))
        assertEquals(listOf("Artist A", "Artist B"), ArtistSplitter.split("Artist A, Artist B"))
        assertEquals(listOf("The Weeknd", "Daft Punk"), ArtistSplitter.split("The Weeknd feat. Daft Punk"))
        assertEquals(listOf("Drake", "21 Savage"), ArtistSplitter.split("Drake ft. 21 Savage"))
        assertEquals(listOf("Gorillaz", "Del the Funky Homosapien"), ArtistSplitter.split("Gorillaz featuring Del the Funky Homosapien"))
        assertEquals(
            listOf("Artist A", "Artist B", "Artist C", "Artist D"),
            ArtistSplitter.split("Artist A; Artist B feat. Artist C & Artist D"),
        )
        assertEquals(
            listOf("Daft Punk", "Pharrell Williams", "Nile Rodgers"),
            ArtistSplitter.split("Daft Punk (feat. Pharrell Williams & Nile Rodgers)"),
        )
        assertEquals(
            listOf("Artist A", "Artist B", "Artist C"),
            ArtistSplitter.split("Artist A [ft. Artist B] & Artist C"),
        )
        assertEquals(
            listOf("Artist A", "Artist B (Remix)"),
            ArtistSplitter.split("Artist A (feat. Artist B (Remix))"),
        )
    }

    @Test
    fun preservesKnownSingleArtistNamesAndSuffixes() {
        assertEquals(listOf("Tyler, the Creator"), ArtistSplitter.split("Tyler, the Creator"))
        assertEquals(
            listOf("Tyler, The Creator", "Kali Uchis"),
            ArtistSplitter.split("Tyler, The Creator, Kali Uchis"),
        )
        assertEquals(listOf("Earth, Wind & Fire"), ArtistSplitter.split("Earth, Wind & Fire"))
        assertEquals(
            listOf("Earth, Wind & Fire", "Chic"),
            ArtistSplitter.split("Earth, Wind & Fire; Chic"),
        )
        assertEquals(listOf("AC/DC"), ArtistSplitter.split("AC/DC"))
        assertEquals(
            listOf("AC/DC", "Metallica"),
            ArtistSplitter.split("AC/DC / Metallica"),
        )
        assertEquals(
            listOf("ac/dc", "Tyler, the Creator"),
            ArtistSplitter.split("ac/dc feat. Tyler, the Creator"),
        )
        assertEquals(
            listOf("Crosby, Stills, Nash & Young", "Neil Young"),
            ArtistSplitter.split("Crosby, Stills, Nash & Young; Neil Young"),
        )
        assertEquals(
            listOf("Simon & Garfunkel", "Art Garfunkel"),
            ArtistSplitter.split("Simon & Garfunkel & Art Garfunkel"),
        )
        assertEquals(
            listOf("Sammy Davis, Jr.", "Frank Sinatra"),
            ArtistSplitter.split("Sammy Davis, Jr., Frank Sinatra"),
        )
        assertEquals(
            listOf("Hank Williams, Jr.", "Waylon Jennings"),
            ArtistSplitter.split("Hank Williams, Jr. & Waylon Jennings"),
        )
    }

    @Test
    fun doesNotSplitInsideWordsContainingFeatOrFt() {
        assertEquals(listOf("Soft Machine"), ArtistSplitter.split("Soft Machine"))
        assertEquals(listOf("Featured Artist"), ArtistSplitter.split("Featured Artist"))
        assertEquals(listOf("Swift"), ArtistSplitter.split("Swift"))
    }

    @Test
    fun deduplicatesCaseInsensitivelyPreservingFirstCasingAndOrder() {
        assertEquals(
            listOf("Daft Punk", "The Weeknd", "Pharrell"),
            ArtistSplitter.split("Daft Punk, The Weeknd, daft punk, Pharrell, THE WEEKND"),
        )
        assertEquals(
            listOf("YOASOBI", "Ayase"),
            ArtistSplitter.split("YOASOBI / Ayase / yoasobi"),
        )
    }

    @Test
    fun neverReturnsEmptyOrBlankTokensAndHandlesUnicode() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistSplitter.split(" , ; Artist A , , ; /  Artist B  & "),
        )
        assertEquals(
            listOf("宇多田ヒカル", "小袋成彬"),
            ArtistSplitter.split("宇多田ヒカル feat. 小袋成彬"),
        )
        assertEquals(
            listOf("Björk", "Rosalía"),
            ArtistSplitter.split("Björk & Rosalía"),
        )
        assertEquals(
            listOf("Drake"),
            ArtistSplitter.split("feat. Drake"),
        )
    }
}
