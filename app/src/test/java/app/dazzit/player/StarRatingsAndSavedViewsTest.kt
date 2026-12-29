package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.LibraryFilterQuery
import app.dazzit.player.data.LibrarySavedViewsStore
import app.dazzit.player.data.SavedLibraryView
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.data.filterTracks
import app.dazzit.player.data.starterLibraryViews
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StarRatingsAndSavedViewsTest {

    private fun track(
        id: String,
        title: String = "Track $id",
        artist: String = "Artist A",
        album: String = "Album 1",
        codec: LocalCodec = LocalCodec.FLAC,
        sampleRate: Int = 44_100,
        bitDepth: Int = 16,
        albumArtist: String = "",
        genres: List<String> = emptyList(),
        streamUnavailable: Boolean = false,
    ) = LibraryTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        codec = codec,
        format = AudioFormat(sampleRate, bitDepth, 2),
        durationMs = 180_000L,
        bitrateKbps = if (codec.isLossless()) 900 else 320,
        uri = null,
        albumArtist = albumArtist,
        genres = genres,
        streamUnavailable = streamUnavailable,
    )

    @Test
    fun starTapTogglesSameValueToZeroAndClampsRange() {
        assertEquals(4, StarRatingsStore.afterTap(0, 4))
        assertEquals(0, StarRatingsStore.afterTap(4, 4))
        assertEquals(5, StarRatingsStore.afterTap(2, 9))
        assertEquals(0, StarRatingsStore.afterTap(2, -3))
        assertEquals(0, StarRatingsStore.afterTap(0, 0))
    }

    @Test
    fun trackKeyPrefersIdThenPathThenNormalizedTags() {
        assertEquals("abc", StarRatingsStore.trackKey("  abc  ", "/music/a.flac", "Song", "Artist"))
        assertEquals("path:/music/a.flac", StarRatingsStore.trackKey(" ", " /music/a.flac ", "Song", "Artist"))
        assertEquals("tags:4:song:artist", StarRatingsStore.trackKey("", null, "  Song ", " ARTIST "))
        assertEquals("", StarRatingsStore.trackKey("", null, "   ", "Artist"))
    }

    @Test
    fun encodeDecodeRatingsRoundTripsAndRejectsMalformedJson() {
        val original = mapOf("t1" to 5, "t2" to 3, "t3" to 1)
        val json = StarRatingsStore.encodeRatings(original)
        assertEquals(original, StarRatingsStore.decodeRatings(json))

        assertNull(StarRatingsStore.decodeRatings("not-json"))
        assertNull(StarRatingsStore.decodeRatings("   "))
        assertNull(StarRatingsStore.decodeRatings("""{" ": 4}"""))
        assertNull(StarRatingsStore.decodeRatings("""{"t1": "five"}"""))

        val clamped = StarRatingsStore.decodeRatings("""{" t1 ": 9, "t2": -2, "t3": 0}""")
        assertEquals(mapOf("t1" to 5, "t2" to 0, "t3" to 0), clamped)
    }

    @Test
    fun mergeRatingsSupportsMergeReplaceAndExplicitZeroClears() {
        val current = mapOf("a" to 5, "b" to 3, "c" to 4)
        val incoming = mapOf("b" to 0, "c" to 2, "d" to 5)

        val merged = StarRatingsStore.mergeRatings(current, incoming, merge = true)
        assertEquals(mapOf("a" to 5, "c" to 2, "d" to 5), merged)

        val replaced = StarRatingsStore.mergeRatings(current, incoming, merge = false)
        assertEquals(mapOf("c" to 2, "d" to 5), replaced)
    }

    @Test
    fun filterQueryNormalizesWhitespaceCaseAndBounds() {
        val normalized = LibraryFilterQuery(
            minStars = 99,
            codecs = setOf(" flac ", "dsd", "", "FLAC"),
            minSampleRateHz = -44_100,
            artistContains = "  Miles  ",
            albumContains = "  Blue ",
            folderContains = "  Jazz/1959  ",
            textContains = "  kind  ",
        ).normalized()

        assertEquals(5, normalized.minStars)
        assertEquals(setOf("FLAC", "DSD"), normalized.codecs)
        assertEquals(0, normalized.minSampleRateHz)
        assertEquals("Miles", normalized.artistContains)
        assertEquals("Blue", normalized.albumContains)
        assertEquals("Jazz/1959", normalized.folderContains)
        assertEquals("kind", normalized.textContains)
    }

    @Test
    fun filterTracksCombinesStarLosslessHiResDsdLikedCodecAndAvailability() {
        val cdFlac = track("1", artist = "Miles Davis", album = "Kind of Blue", codec = LocalCodec.FLAC, sampleRate = 44_100, bitDepth = 16, genres = listOf("Jazz"))
        val hiResFlac = track("2", artist = "Miles Davis", album = "Sketches", codec = LocalCodec.FLAC, sampleRate = 96_000, bitDepth = 24, genres = listOf("Jazz"))
        val dsdTrack = track("3", artist = "Bill Evans", album = "Waltz", codec = LocalCodec.DSF, sampleRate = 2_822_400, bitDepth = 1, genres = listOf("Jazz"))
        val mp3Track = track("4", artist = "Pop Star", album = "Hits", codec = LocalCodec.MP3, sampleRate = 44_100, bitDepth = 16, genres = listOf("Pop"))
        val unavailableHiRes = track("5", artist = "Miles Davis", album = "Bitches Brew", codec = LocalCodec.ALAC, sampleRate = 192_000, bitDepth = 24, streamUnavailable = true)

        val all = listOf(cdFlac, hiResFlac, dsdTrack, mp3Track, unavailableHiRes)
        val ratings = mapOf("1" to 4, "2" to 5, "3" to 5, "4" to 2, "5" to 5)
        val liked = setOf("2", "3", "5")

        // Empty query returns input untouched.
        assertEquals(all, filterTracks(all, LibraryFilterQuery(), ratings, liked))

        // Top rated (4★+) starter view.
        val topView = starterLibraryViews.first { it.id == "top" }
        assertEquals(listOf("1", "2", "3", "5"), filterTracks(all, topView.query, ratings, liked).map { it.id })

        // Hi-Res Lossless + exclude unavailable.
        val hiResAvailable = LibraryFilterQuery(onlyHiRes = true, onlyLossless = true, excludeUnavailable = true)
        assertEquals(listOf("2", "3"), filterTracks(all, hiResAvailable, ratings, liked).map { it.id })

        // DSD filter.
        assertEquals(listOf("3"), filterTracks(all, LibraryFilterQuery(onlyDsd = true), ratings, liked).map { it.id })

        // Codec picker ORs within picker, including "DSD" matching DSF/DFF.
        val codecQuery = LibraryFilterQuery(codecs = setOf("mp3", "dsd"))
        assertEquals(listOf("3", "4"), filterTracks(all, codecQuery, ratings, liked).map { it.id })

        // Favorites & 5★ + artist + sample rate + external unavailable set.
        val combo = LibraryFilterQuery(
            minStars = 5,
            onlyLiked = true,
            artistContains = "miles",
            minSampleRateHz = 96_000,
            excludeUnavailable = true,
        )
        assertEquals(listOf("2"), filterTracks(all, combo, ratings, liked, unavailableIds = setOf("5")).map { it.id })

        // Text search matches genres too; folder fallback returns "Local Library" when URI is null.
        assertEquals(listOf("4"), filterTracks(all, LibraryFilterQuery(textContains = "pop"), ratings, liked).map { it.id })
        assertEquals(all.map { it.id }, filterTracks(all, LibraryFilterQuery(folderContains = "local library"), ratings, liked).map { it.id })
        assertEquals(emptyList<String>(), filterTracks(all, LibraryFilterQuery(folderContains = "nonexistent/folder"), ratings, liked).map { it.id })
    }

    @Test
    fun savedViewsJsonRoundTripsAndIgnoresUnknownKeys() {
        val views = listOf(
            SavedLibraryView(
                id = "v1",
                name = "Late Night Jazz",
                query = LibraryFilterQuery(minStars = 4, onlyLossless = true, textContains = "jazz"),
                createdAtMs = 1_700_000_000_000L,
            ),
        )
        val encoded = LibrarySavedViewsStore.encodeViews(views)
        val decoded = LibrarySavedViewsStore.decodeViews(encoded)
        assertEquals(views, decoded)

        val withUnknownField = """[{"id":"v2","name":"DSD Only","query":{"onlyDsd":true,"futureFlag":true},"createdAtMs":42,"extra":"ignored"}]"""
        val decodedUnknown = LibrarySavedViewsStore.decodeViews(withUnknownField)
        assertEquals(1, decodedUnknown.size)
        assertNotNull(decodedUnknown.first())
        assertEquals("v2", decodedUnknown.first().id)
        assertTrue(decodedUnknown.first().query.onlyDsd)
    }
}
