package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.ArtResolution
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.DefaultPlayerConfig
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.PersistedPlaybackCheckpoint
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsIntroQuips
import app.dazzit.player.hardware.QuipRarity
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.stream.BufferWindow
import app.dazzit.player.stream.CacheMode
import app.dazzit.player.stream.DEFAULT_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MAX_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MIN_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.buildYouTubeMusicShareUrl
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.computeMorphDiscRotationDeg
import app.dazzit.player.ui.components.usesRotaryDiscMorph
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrateDiggingAndPolishTest {

    @Test
    fun streamSettingsBufferDefaultsAndClampingWork() {
        val defaults = StreamSettings()
        assertEquals(15, DEFAULT_STREAM_BUFFER_SECONDS)
        assertEquals(15, defaults.bufferSeconds)
        assertEquals(15, defaults.clampedBufferSeconds())

        assertEquals(MIN_STREAM_BUFFER_SECONDS, StreamSettings(bufferSeconds = 1).clampedBufferSeconds())
        assertEquals(MAX_STREAM_BUFFER_SECONDS, StreamSettings(bufferSeconds = 240).clampedBufferSeconds())
        assertEquals(25, StreamSettings(bufferSeconds = 25).clampedBufferSeconds())

        val customAhead = BufferWindow(CacheMode.AHEAD, kbps = 256, targetBufferSeconds = 40)
        assertEquals(40, customAhead.seconds)
    }

    @Test
    fun youtubeArtworkUrlsUpgradeToMaxResolution() {
        val lh3 = "https://lh3.googleusercontent.com/abc123=w120-h120-l90-rj"
        val upgradedLh3 = upgradeYouTubeArtworkUrl(lh3)
        assertTrue("Expected =w1200-h1200 upgrade, got $upgradedLh3", upgradedLh3.contains("=w1200-h1200-l90-rj"))

        val ytThumb = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        val upgradedYt = upgradeYouTubeArtworkUrl(ytThumb)
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg", upgradedYt)

        assertEquals("", upgradeYouTubeArtworkUrl(""))
    }

    @Test
    fun preIntroQuipsRespectSyncedOnlyGuardAndFiveTierRarityWithMythicDazzIt() {
        assertTrue(
            "Expected 80..100 curated quips, got ${LyricsIntroQuips.allQuips.size}",
            LyricsIntroQuips.allQuips.size in 80..100,
        )
        assertEquals(5, QuipRarity.entries.size)
        assertEquals(listOf("Dazz It!"), LyricsIntroQuips.mythicQuips)
        assertEquals(
            QuipRarity.MYTHIC,
            LyricsIntroQuips.allQuips.first { it.text == "Dazz It!" }.rarity,
        )

        val synced = TrackLyrics(
            lines = listOf(
                LyricLine(timeMs = 12_000L, text = "First sung line"),
                LyricLine(timeMs = 18_000L, text = "Second sung line"),
            ),
            isSynced = true,
            sourceLabel = "lrclib",
        )
        val unsynced = TrackLyrics(
            lines = listOf(LyricLine(timeMs = 12_000L, text = "Plain text line")),
            isSynced = false,
            sourceLabel = "plain",
        )

        assertTrue(LyricsIntroQuips.shouldShowPreIntroQuip(synced, effectivePositionMs = 4_000L))
        assertFalse(LyricsIntroQuips.shouldShowPreIntroQuip(synced, effectivePositionMs = 12_000L))
        assertFalse(LyricsIntroQuips.shouldShowPreIntroQuip(unsynced, effectivePositionMs = 4_000L))
        assertFalse(LyricsIntroQuips.shouldShowPreIntroQuip(null, effectivePositionMs = 1_000L))

        val sampled = (1L..5000L).map { LyricsIntroQuips.pickPreIntroQuip(it) }
        val countsByTier = sampled.groupingBy { it.rarity }.eachCount()
        assertTrue((countsByTier[QuipRarity.COMMON] ?: 0) > (countsByTier[QuipRarity.UNCOMMON] ?: 0))
        assertTrue((countsByTier[QuipRarity.UNCOMMON] ?: 0) > (countsByTier[QuipRarity.RARE] ?: 0))
        assertTrue((countsByTier[QuipRarity.RARE] ?: 0) > (countsByTier[QuipRarity.EPIC] ?: 0))
        assertTrue((countsByTier[QuipRarity.MYTHIC] ?: 0) > 0)
        assertTrue(sampled.filter { it.rarity == QuipRarity.MYTHIC }.all { it.text == "Dazz It!" })
    }

    @Test
    fun playerDockActionsNormalizationAndComplementaryMorePartitionCleanly() {
        assertEquals(listOf("lyrics", "queue", "like", "add_to_playlist", "equalizer", "output", "pipeline", "info"),
            PlayerDockAction.DEFAULT_IDS)
        assertEquals(PlayerDockAction.entries.size, PlayerDockAction.entries.map { it.id }.distinct().size)
        assertEquals(listOf("speed_pitch"), PlayerDockAction.normalizeDockIds(listOf("speed_pitch")))
        assertEquals(listOf("video"), PlayerDockAction.normalizeDockIds(listOf("video", "video")))
        assertTrue(PlayerDockAction.VIDEO in PlayerDockAction.complementaryMoreActions(PlayerDockAction.DEFAULT_IDS))
        assertTrue(PlayerDockAction.VIDEO !in PlayerDockAction.complementaryMoreActions(listOf("video")))
        val custom = listOf("dac_it", "mixxit", "sound_profile", "lyrics_style", "quick_add", "metadata_editor")
        assertEquals(custom, PlayerDockAction.normalizeDockIds(custom))
        assertTrue(PlayerDockAction.complementaryMoreActions(custom).none { it.id in custom || it.id == "more" })

        val normalized = PlayerDockAction.normalizeDockIds(listOf("share", "unknown_id", "share", "lyrics"))
        assertEquals(listOf("share", "lyrics"), normalized)
        assertEquals(PlayerDockAction.DEFAULT_IDS, PlayerDockAction.normalizeDockIds(emptyList()))

        val moreActions = PlayerDockAction.complementaryMoreActions(PlayerDockAction.DEFAULT_IDS)
        assertEquals(PlayerDockAction.entries.size - PlayerDockAction.DEFAULT_IDS.size, moreActions.size)
        assertTrue(moreActions.none { it.id in PlayerDockAction.DEFAULT_IDS })
        assertTrue(moreActions.any { it == PlayerDockAction.SHARE })
        assertTrue(moreActions.any { it == PlayerDockAction.START_RADIO })
    }

    @Test
    fun shareUrlBuildsDirectVideoOrSearchYouTubeMusicLink() {
        val onlineTrack = LibraryTrack(
            id = "yt:abc12345678",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            codec = LocalCodec.OPUS,
            format = AudioFormat(48_000, 16, 2),
            durationMs = 240_000L,
            bitrateKbps = 160,
            uri = null,
            videoId = "abc12345678",
        )
        assertEquals(
            "https://music.youtube.com/watch?v=abc12345678",
            buildYouTubeMusicShareUrl(onlineTrack),
        )

        val localTrack = onlineTrack.copy(id = "local:1", videoId = null)
        val searchUrl = buildYouTubeMusicShareUrl(localTrack)
        assertTrue(searchUrl.startsWith("https://music.youtube.com/search?q="))
        assertTrue(searchUrl.contains("Midnight"))
        assertTrue(searchUrl.contains("M83"))
    }

    @Test
    fun allSevenLibraryConfigsDefaultToFullArtAndGuideArcsDefaultOff() {
        assertEquals(ArtResolution.FULL, ArcLibraryConfig().artResolution)
        assertEquals(ArtResolution.FULL, CardDeckConfig().artResolution)
        assertEquals(ArtResolution.FULL, ClusterConfig().artResolution)
        assertEquals(ArtResolution.FULL, DoorFlipConfig().artResolution)
        assertEquals(ArtResolution.FULL, Wall3DConfig().artResolution)
        assertEquals(ArtResolution.FULL, CoverFlowConfig().artResolution)
        assertEquals(0, ArtResolution.FULL.maxDimPx)

        assertFalse(ArcLibraryConfig().showArcPath)
        assertFalse(ArcLibraryConfig().showBackgroundGuideArcs)
        assertFalse(DefaultPlayerConfig().showBackgroundArcGuide)
    }

    @Test
    fun rotaryDiscMorphPhaseLocksAtProgressOneAndZeroForNonDiscPlayers() {
        assertTrue(PlayerUiStyle.VINYL.usesRotaryDiscMorph())
        assertTrue(PlayerUiStyle.CD_PLAYER.usesRotaryDiscMorph())
        assertTrue(PlayerUiStyle.CD_TRAY.usesRotaryDiscMorph())
        assertFalse(PlayerUiStyle.DEFAULT.usesRotaryDiscMorph())
        assertFalse(PlayerUiStyle.COVERFLOW.usesRotaryDiscMorph())
        assertFalse(PlayerUiStyle.CASSETTE.usesRotaryDiscMorph())

        assertEquals(0f, computeMorphDiscRotationDeg(PlayerUiStyle.DEFAULT, 1f, 215f), 0.001f)
        assertEquals(0f, computeMorphDiscRotationDeg(PlayerUiStyle.VINYL, 0f, 215f), 0.001f)
        assertEquals(215f, computeMorphDiscRotationDeg(PlayerUiStyle.VINYL, 1f, 215f), 0.001f)
        assertEquals(120f, computeMorphDiscRotationDeg(PlayerUiStyle.CD_PLAYER, 1f, 480f), 0.001f)
    }

    @Test
    fun legacyPhysicalBookThemeMigratesSafelyToDefault() {
        assertEquals(LibraryTheme.DEFAULT, LibraryTheme.fromStoredName("PHYSICAL_BOOK"))
        assertFalse(LibraryTheme.entries.any { it.name == "PHYSICAL_BOOK" })
    }

    @Test
    fun spotlightContextMenuPlacesAddToQueueFirstAndAddToPlaylistSecond() {
        val track = LibraryTrack(
            id = "local:99",
            title = "Track One",
            artist = "Artist One",
            album = "Album One",
            codec = LocalCodec.FLAC,
            format = AudioFormat(96_000, 24, 2),
            durationMs = 200_000L,
            bitrateKbps = 2400,
            uri = null,
        )
        val actions = buildStandardTrackSpotlightActions(
            track = track,
            onAddToQueue = {},
            onAddToPlaylist = {},
            onPlayNext = {},
            onStartRadio = {},
            onShare = {},
        )
        assertTrue(actions.size >= 5)
        assertEquals("add_to_queue", actions[0].id)
        assertEquals("add_to_playlist", actions[1].id)
    }

    @Test
    fun persistedPlaybackCheckpointRoundTripsExactPosition() {
        val original = PersistedPlaybackCheckpoint(
            id = "yt:abc12345678",
            title = "Nightcall",
            artist = "Kavinsky",
            album = "OutRun",
            codecName = LocalCodec.OPUS.name,
            sampleRate = 48_000,
            bitDepth = 16,
            channels = 2,
            durationMs = 258_000L,
            bitrateKbps = 160,
            uriString = null,
            videoId = "abc12345678",
            coverUrl = "https://lh3.googleusercontent.com/test=w1200-h1200-l90-rj",
            albumArtist = "Kavinsky",
            positionMs = 142_350L,
            savedAtMs = 1_750_000_000_000L,
        )
        val encoded = Json.encodeToString(original)
        val decoded = Json.decodeFromString<PersistedPlaybackCheckpoint>(encoded)
        assertEquals(original, decoded)
    }
}
