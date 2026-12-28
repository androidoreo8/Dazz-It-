package app.dazzit.player

import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.DeclarativeThemePack
import app.dazzit.player.data.DetailSortOption
import app.dazzit.player.data.DisplayRefreshRateTarget
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.data.PlayerBackgroundStyle
import app.dazzit.player.data.PlayerElementColorStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylDeckVariation
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.stream.spotify.SpotifySyncedPlaylist
import app.dazzit.player.stream.spotify.SpotifyTrackItem
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AnchoredMenuPlacement
import app.dazzit.player.ui.components.computeAnchoredMenuPlacement
import app.dazzit.player.ui.components.sortLibraryTracks
import app.dazzit.player.ui.screens.computeOpenReelRadii
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OverhaulFeaturesTest {

    private fun sampleTrack(
        id: String,
        title: String,
        album: String,
        addedAtMs: Long = 0L,
    ) = LibraryTrack(
        id = id,
        title = title,
        artist = "Artist",
        album = album,
        codec = LocalCodec.FLAC,
        format = AudioFormat(sampleRate = 44_100, bitDepth = 16, channels = 2),
        durationMs = 180_000L,
        bitrateKbps = 900,
        addedAtMs = addedAtMs,
    )

    @Test
    fun playerUiStylesContainAppleMusicAndMigrateLegacyVinylEdge() {
        assertEquals(10, PlayerUiStyle.entries.size)
        assertTrue(PlayerUiStyle.entries.contains(PlayerUiStyle.APPLE_MUSIC))
        assertEquals(PlayerUiStyle.VINYL, PlayerUiStyle.fromStoredName("VINYL_EDGE"))
        assertTrue(VinylDeckVariation.entries.contains(VinylDeckVariation.STANDARD))
        assertTrue(VinylDeckVariation.entries.contains(VinylDeckVariation.EDGE_ZOOMED))
        assertTrue(CassetteDeckLayout.entries.contains(CassetteDeckLayout.OPEN_REEL))
    }

    @Test
    fun miniLyricsDefaultAndLegacySingleLineFocusMigration() {
        val defaults = UserSettings()
        assertEquals(MiniLyricsStyle.SEAMLESS_BORDERLESS, defaults.miniLyricsStyle)
        assertTrue(defaults.swapRomanizationAsMain)
        assertEquals(LyricsBehaviorMode.LINE_SCROLL, LyricsBehaviorMode.fromStoredName("SINGLE_LINE_FOCUS"))
        assertFalse(LyricsBehaviorMode.entries.any { it.name == "SINGLE_LINE_FOCUS" })
        assertEquals(LyricsAnimationStyle.APPLE_WORD_GLOW, LyricsAnimationStyle.fromStoredName("PER_WORD_LIFT"))
        assertEquals(LyricsAnimationStyle.VINYL_SCROLL, LyricsAnimationStyle.fromStoredName("VINYL_SCROLL"))
        assertEquals(LyricsAnimationStyle.CUE_CARDS, LyricsAnimationStyle.fromStoredName("STAGE_OVERLAP"))
        assertTrue(LyricsAnimationStyle.entries.contains(LyricsAnimationStyle.JAPANESE_KARAOKE))
    }

    @Test
    fun sortLibraryTracksSupportsAllFiveOptionsIncludingSilentPlayCount() {
        val tracks = listOf(
            sampleTrack(id = "t1", title = "Zeta", album = "2020 Hits", addedAtMs = 10L),
            sampleTrack(id = "t2", title = "Alpha", album = "2024 Mix", addedAtMs = 30L),
            sampleTrack(id = "t3", title = "Mid", album = "2022 Live", addedAtMs = 20L),
        )
        val playCounts = mapOf("t1" to 42, "t2" to 5, "t3" to 19)

        assertEquals(
            listOf("t2", "t3", "t1"),
            sortLibraryTracks(tracks, DetailSortOption.ALPHABET, ascending = true, playCountsById = playCounts).map { it.id },
        )
        assertEquals(
            listOf("t1", "t3", "t2"),
            sortLibraryTracks(tracks, DetailSortOption.PLAY_COUNT, ascending = false, playCountsById = playCounts).map { it.id },
        )
        assertEquals(
            listOf("t2", "t3", "t1"),
            sortLibraryTracks(tracks, DetailSortOption.YEAR, ascending = false, playCountsById = playCounts).map { it.id },
        )
        assertEquals(
            listOf("t2", "t3", "t1"),
            sortLibraryTracks(tracks, DetailSortOption.DATE_ADDED, ascending = false, playCountsById = playCounts).map { it.id },
        )
        assertEquals(
            listOf("t1", "t2", "t3"),
            sortLibraryTracks(tracks, DetailSortOption.RELEVANCE, ascending = true, playCountsById = playCounts).map { it.id },
        )
    }

    @Test
    fun spotifyLikedTracksStrictlyEmptyWhenToggleOff() {
        val liked = SpotifySyncedPlaylist(
            id = "liked",
            name = "Liked Songs",
            isLikedSongs = true,
            tracks = listOf(
                SpotifyTrackItem(
                    spotifyId = "sp1",
                    title = "Track",
                    artist = "Artist",
                    album = "Alb",
                    durationMs = 180_000L,
                ),
            ),
        )
        val disabled = DazzitUiState(
            settings = UserSettings(spotifyUnofficialEnabled = false),
            spotifyPlaylists = listOf(liked),
        )
        assertTrue(disabled.spotifyLikedTracks.isEmpty())
    }

    @Test
    fun computeOpenReelRadiiConservesCrossSectionalArea() {
        val minR = 24f
        val maxR = 80f
        val expectedSumSq = minR * minR + maxR * maxR
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { p ->
            val (leftR, rightR) = computeOpenReelRadii(p, minR, maxR)
            val actualSumSq = leftR * leftR + rightR * rightR
            assertTrue("Expected area conserved at p=$p", abs(actualSumSq - expectedSumSq) < 0.05f)
        }
        val (startL, startR) = computeOpenReelRadii(0f, minR, maxR)
        assertEquals(maxR, startL, 0.01f)
        assertEquals(minR, startR, 0.01f)
        val (endL, endR) = computeOpenReelRadii(1f, minR, maxR)
        assertEquals(minR, endL, 0.01f)
        assertEquals(maxR, endR, 0.01f)
    }

    @Test
    fun computeAnchoredMenuPlacementSelectsBelowAboveAndClampedShift() {
        val below = computeAnchoredMenuPlacement(
            anchorTopPx = 120f,
            anchorHeightPx = 80f,
            menuHeightPx = 300f,
            viewportHeightPx = 1600f,
            topInsetPx = 48f,
            bottomInsetPx = 80f,
            gapPx = 12f,
        )
        assertEquals(AnchoredMenuPlacement.BELOW, below.placement)

        val above = computeAnchoredMenuPlacement(
            anchorTopPx = 1380f,
            anchorHeightPx = 80f,
            menuHeightPx = 300f,
            viewportHeightPx = 1600f,
            topInsetPx = 48f,
            bottomInsetPx = 80f,
            gapPx = 12f,
        )
        assertEquals(AnchoredMenuPlacement.ABOVE, above.placement)

        val clamped = computeAnchoredMenuPlacement(
            anchorTopPx = 260f,
            anchorHeightPx = 80f,
            menuHeightPx = 400f,
            viewportHeightPx = 560f,
            topInsetPx = 40f,
            bottomInsetPx = 40f,
            gapPx = 12f,
        )
        assertEquals(AnchoredMenuPlacement.CLAMPED_SHIFT, clamped.placement)
    }

    @Test
    fun refreshRateAndArtworkStylingOptionsInclude185Hz() {
        assertTrue(DisplayRefreshRateTarget.entries.any { it.targetHz == 144 })
        assertTrue(DisplayRefreshRateTarget.entries.any { it.targetHz == 165 })
        assertTrue(DisplayRefreshRateTarget.entries.any { it.targetHz == 185 })
        assertTrue(PlayerElementColorStyle.entries.size >= 4)
        assertTrue(PlayerBackgroundStyle.entries.size >= 5)
    }

    @Test
    fun declarativeThemePackValidatesRoundTripAndRejectsExecutableContent() {
        val pack = DeclarativeThemePack.fromCurrentSettings(
            settings = UserSettings(playerUiStyle = PlayerUiStyle.APPLE_MUSIC),
            name = "Glass Apple",
            author = "Tester",
        )
        val json = DeclarativeThemePack.exportJson(pack)
        val parsed = DeclarativeThemePack.parseAndValidate(json)
        assertTrue(parsed.isSuccess)
        assertEquals("Glass Apple", parsed.getOrThrow().name)
        assertEquals(PlayerUiStyle.APPLE_MUSIC.name, parsed.getOrThrow().playerUiStyle)

        val evilDex = """{"schemaVersion":1,"name":"Evil","description":"loads payload.dex"}"""
        assertTrue(DeclarativeThemePack.parseAndValidate(evilDex).isFailure)

        val evilScript = """{"schemaVersion":1,"name":"Evil","description":"<script>alert(1)</script>"}"""
        assertTrue(DeclarativeThemePack.parseAndValidate(evilScript).isFailure)
    }
}
