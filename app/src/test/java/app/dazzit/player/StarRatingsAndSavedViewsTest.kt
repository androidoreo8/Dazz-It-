package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.LibraryFilterQuery
import app.dazzit.player.data.LibrarySavedViewsStore
import app.dazzit.player.data.SavedLibraryView
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.data.filterTracks
import app.dazzit.player.data.starterLibraryViews
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.RatingSession
import app.dazzit.player.ui.components.StarStrip
import app.dazzit.player.ui.components.starFill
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
        assertEquals(4f, StarRatingsStore.afterTap(0f, 4), 0f)
        assertEquals(0f, StarRatingsStore.afterTap(4f, 4), 0f)
        assertEquals(5f, StarRatingsStore.afterTap(2f, 9), 0f)
        assertEquals(0f, StarRatingsStore.afterTap(2f, -3), 0f)
        assertEquals(0f, StarRatingsStore.afterTap(0f, 0), 0f)
    }

    @Test
    fun preferencesAndBackupsKeepWholeStarsAndFractions() {
        assertEquals(4f, requireNotNull(StarRatingsStore.storedRating(4)), 0f)
        assertEquals(3.25f, requireNotNull(StarRatingsStore.storedRating(3.25f)), 0f)
        assertNull(StarRatingsStore.storedRating(0))
        assertNull(StarRatingsStore.storedRating(6))
        assertNull(StarRatingsStore.storedRating(Float.NaN))
        assertEquals(mapOf("old" to 4f, "new" to 3.25f),
            StarRatingsStore.decodeRatings("""{"old":4,"new":3.25}"""))
        assertEquals(4f, StarRatingsStore.afterTap(3.25f, 4), 0f)
    }

    @Test
    fun nearestQuarterRoundsTiesUpAndRejectsBadValues() {
        assertEquals(3f, requireNotNull(StarRatingsStore.nearestQuarter(3.124f)), 0f)
        assertEquals(3.25f, requireNotNull(StarRatingsStore.nearestQuarter(3.125f)), 0f)
        assertEquals(3.25f, requireNotNull(StarRatingsStore.nearestQuarter(3.374f)), 0f)
        assertEquals(3.5f, requireNotNull(StarRatingsStore.nearestQuarter(3.375f)), 0f)
        assertEquals(5f, requireNotNull(StarRatingsStore.nearestQuarter(4.99f)), 0f)
        for (bad in listOf(-0.01f, 5.01f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertNull(StarRatingsStore.nearestQuarter(bad))
        }
    }

    @Test
    fun sliderUsesVisibleStarWidthAndHoldsAtWholeValuesInGaps() {
        val strip = StarStrip(middle = 160f, pitch = 56f, width = 48f)
        assertEquals(160f, strip.center(2), 0f)
        assertEquals(0f, strip.valueAt(0f), 0f)
        assertEquals(5f, strip.valueAt(320f), 0f)
        assertEquals(3f, strip.valueAt(188f), 0f)
        assertEquals(3.25f, strip.valueAt(204f), 0f)
        assertEquals(listOf(1f, 1f, 1f, 0.25f, 0f), List(5) { starFill(3.25f, it) })
        repeat(5) { i ->
            for (quarter in 0..4) {
                val x = strip.center(i) - strip.width / 2 + quarter * strip.width / 4
                assertEquals(i + quarter / 4f, strip.valueAt(x), 0.0001f)
            }
        }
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
        val original = mapOf("t1" to 5f, "t2" to 3.25f, "t3" to 1f)
        val json = StarRatingsStore.encodeRatings(original)
        assertEquals(original, StarRatingsStore.decodeRatings(json))

        assertNull(StarRatingsStore.decodeRatings("not-json"))
        assertNull(StarRatingsStore.decodeRatings("   "))
        assertNull(StarRatingsStore.decodeRatings("""{" ": 4}"""))
        assertNull(StarRatingsStore.decodeRatings("""{"t1": "five"}"""))

        assertNull(StarRatingsStore.decodeRatings("""{" t1 ": 9, "t2": 0}"""))
        assertNull(StarRatingsStore.decodeRatings("""{"t1": -1}"""))
        assertNull(StarRatingsStore.decodeRatings("""{"t1": NaN}"""))
    }

    @Test
    fun mergeRatingsSupportsMergeReplaceAndExplicitZeroClears() {
        val current = mapOf("a" to 5f, "b" to 3f, "c" to 4f)
        val incoming = mapOf("b" to 0f, "c" to 2f, "d" to 5f)

        val merged = StarRatingsStore.mergeRatings(current, incoming, merge = true)
        assertEquals(mapOf("a" to 5f, "c" to 2f, "d" to 5f), merged)

        val replaced = StarRatingsStore.mergeRatings(current, incoming, merge = false)
        assertEquals(mapOf("c" to 2f, "d" to 5f), replaced)
    }

    @Test
    fun filterQueryNormalizesWhitespaceCaseAndBounds() {
        val normalized = LibraryFilterQuery(
            minStars = 99f,
            codecs = setOf(" flac ", "dsd", "", "FLAC"),
            minSampleRateHz = -44_100,
            artistContains = "  Miles  ",
            albumContains = "  Blue ",
            folderContains = "  Jazz/1959  ",
            textContains = "  kind  ",
        ).normalized()

        assertEquals(5f, normalized.minStars, 0f)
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
        val ratings = mapOf("1" to 4f, "2" to 5f, "3" to 5f, "4" to 2f, "5" to 5f)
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
            minStars = 5f,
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
        val old = """[{"id":"a","name":"Top","query":{"minStars":4},"createdAtMs":0}]"""
        assertEquals(4f, LibrarySavedViewsStore.decodeViews(old).single().query.minStars, 0f)
        val tracks = listOf(track("a"), track("b"), track("c"))
        val ratings = mapOf("a" to 3f, "b" to 3.25f, "c" to 3.5f)
        assertEquals(tracks.drop(1), filterTracks(tracks, LibraryFilterQuery(minStars = 3.25f), ratings, emptySet()))
        val views = listOf(
            SavedLibraryView(
                id = "v1",
                name = "Late Night Jazz",
                query = LibraryFilterQuery(minStars = 3.25f, onlyLossless = true, textContains = "jazz"),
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

    @Test
    fun damagedSavedViewsJsonReturnsEmptyList() {
        for (bad in listOf("not-json", "{", """{"views":[]}""", """[{"id":"missing-fields"}]""")) {
            assertEquals(emptyList<SavedLibraryView>(), LibrarySavedViewsStore.decodeViews(bad))
        }
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class RatingSessionTest {
    @Test
    fun holdWithoutChoosingAndCancelledDragNeverSave() {
        val saved = mutableListOf<Float>()
        val session = RatingSession(Offset(300f, 480f), IntSize(320, 512), 1f, 3.25f, true, {}) { saved.add(it) }
        assertEquals(3.25f, session.value, 0f)
        session.move(Offset(300f, 400f))
        session.release()
        assertTrue(saved.isEmpty())
        session.move(session.middle)
        session.dismiss()
        session.release()
        assertTrue(saved.isEmpty())
    }

    @Test
    fun ratingSessionTracksContinuouslyAndOnlySavesOnRelease() {
        for (size in listOf(IntSize(320, 512), IntSize(384, 512), IntSize(640, 960), IntSize(960, 384))) {
            val saved = mutableListOf<Float>()
            val session = RatingSession(Offset.Zero, size, 1f, 0f, true, {}) { saved.add(it) }
            val strip = session.strip
            assertEquals(size.width / 2f, strip.center(2), 0f)
            assertEquals(size.height / 2f, session.middle.y, 0f)
            assertTrue(strip.center(0) - strip.width / 2 > 0f)
            assertTrue(strip.width <= 80f)
            session.move(Offset(strip.center(3) - strip.width * 0.18f, session.middle.y))
            assertEquals(3.32f, session.value, 0.0001f)
            assertTrue(saved.isEmpty())
            session.release()
            assertEquals(listOf(3.25f), saved)
            session.move(Offset(0f, session.middle.y))
            session.release()
            assertEquals(listOf(3.25f, 0f), saved)
        }
    }
}
