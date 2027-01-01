package app.dazzit.player.share

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class PlaylistOfferTest {
    private val a = PlaylistOffer.Tags("Fixture A", "Local artist", "Album", 1234)
    private val b = PlaylistOffer.Tags("Fixture B", "Local artist", "Album", 5678)

    @Test fun publicReferencesAreSaltedAndResolveOnlyDistinctMatchesInOrder() {
        val rows = listOf(b, a, b)
        val code = PlaylistOffer.create(rows)!!.link
        assertNotEquals(code, PlaylistOffer.create(rows)!!.link)
        assertFalse(code.contains("Fixture"))
        assertFalse(code.contains("artist"))
        val offer = PlaylistOffer.parse(code)!!
        assertEquals(code, offer.link)
        assertEquals(3, offer.count)
        assertEquals(rows, offer.resolve(listOf(a, b)) { it })
        assertEquals(listOf(a), offer.resolve(listOf(a, b, b)) { it })
        assertEquals(listOf(b, b), offer.resolve(listOf(b)) { it })
        assertTrue(offer.resolve(listOf(PlaylistOffer.Tags(a.title, a.artist, a.album, 1235))) { it }.isEmpty())
    }

    @Test fun keysDoNotDependOnTheDefaultLocale() {
        // Turkish lowercases "I" to a dotless "ı"; sender and receiver locales must not matter.
        val tagged = PlaylistOffer.Tags("TITLE I", "ARTIST I", "ALBUM", 1234)
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.ROOT)
            val code = PlaylistOffer.create(listOf(tagged))!!.link
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(listOf(tagged), PlaylistOffer.parse(code)!!.resolve(listOf(tagged)) { it })
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun strictBoundaries() {
        val code = PlaylistOffer.create(List(PlaylistOffer.LIMIT) { a })!!.link
        assertEquals(PlaylistOffer.LIMIT, PlaylistOffer.parse(code)!!.count)
        assertNull(PlaylistOffer.create(List(PlaylistOffer.LIMIT + 1) { a }))
        assertNull(PlaylistOffer.create(emptyList()))
        assertNull(PlaylistOffer.create(listOf(PlaylistOffer.Tags("T", "", "A", 1))))
        assertNull(PlaylistOffer.create(listOf(PlaylistOffer.Tags("T\u0000", "B", "A", 1))))
        for (bad in listOf(code.dropLast(1), code + "a".repeat(16), code.replace("v1/", "v2/"),
            code.dropLast(8) + "?token=x", code.substringBeforeLast('/') + "/123", "content://local/path")) {
            assertNull(PlaylistOffer.parse(bad))
        }
    }
}
