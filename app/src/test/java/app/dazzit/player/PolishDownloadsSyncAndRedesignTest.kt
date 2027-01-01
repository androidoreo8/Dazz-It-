package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.StorageVisibilityMode
import app.dazzit.player.data.UserSettings
import app.dazzit.player.stream.YoutubeMusicPlaylistSync
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AudioCodecBadgeKind
import app.dazzit.player.ui.components.BatchTrackSelectionState
import app.dazzit.player.ui.components.resolveAudioCodecBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolishDownloadsSyncAndRedesignTest {

    @Test
    fun storageDownloadAndAutoSyncDefaultsMatchSpec() {
        val defaults = UserSettings()
        assertEquals(StorageVisibilityMode.HIDDEN_APP_DATA, defaults.storageVisibilityMode)
        assertTrue("Art bundling defaults ON", defaults.downloadIncludeArt)
        assertTrue("Metadata bundling defaults ON", defaults.downloadIncludeMetadata)
        assertTrue("Lyrics bundling defaults ON", defaults.downloadIncludeLyrics)
        assertFalse("YTM playlist auto-sync defaults OFF", defaults.youtubeMusicAutoSyncPlaylists)
        assertFalse("Spotify playlist auto-sync defaults OFF", defaults.spotifyAutoSyncPlaylists)
    }

    @Test
    fun bookSpreadLibraryThemeIsRemoved() {
        val themeNames = LibraryTheme.entries.map { it.name }
        assertFalse("BOOK_SPREAD must be removed", themeNames.any { it == "BOOK_SPREAD" || it == "PHYSICAL_BOOK" })
    }

    @Test
    fun batchSelectionDragRangeUpAndDownWorks() {
        val state = BatchTrackSelectionState()
        val ids = listOf("t0", "t1", "t2", "t3", "t4")

        // Drag down from index 1 to 3
        state.applyDragRange(orderedIds = ids, baseSelection = emptySet(), anchorIndex = 1, currentIndex = 3)
        assertEquals(setOf("t1", "t2", "t3"), state.selectedIds)

        // Drag up from index 3 to 0
        state.applyDragRange(orderedIds = ids, baseSelection = emptySet(), anchorIndex = 3, currentIndex = 0)
        assertEquals(setOf("t0", "t1", "t2", "t3"), state.selectedIds)

        // Toggle removes a single item and clear resets state
        state.toggle("t2")
        assertFalse(state.isSelected("t2"))
        state.clear()
        assertFalse(state.isActive)
        assertEquals(0, state.count)
    }

    @Test
    fun youtubeMusicPlaylistSyncNormalizesAndDeduplicatesExports() {
        assertEquals("chill vibes", YoutubeMusicPlaylistSync.normalizePlaylistKey("  Chill   Vibes "))
        val planned = YoutubeMusicPlaylistSync.planExportVideoIds(
            candidateVideoIds = listOf("dQw4w9WgXcQ", "bad", "dQw4w9WgXcQ", "9bZkp7q19f0", "existing123"),
            existingRemoteVideoIds = setOf("existing123"),
        )
        assertEquals(listOf("dQw4w9WgXcQ", "9bZkp7q19f0"), planned)
    }

    @Test
    fun audioCodecBadgesResolveHiResDsdMqaAndFlacTiers() {
        val dsdTrack = LibraryTrack(
            id = "dsd", title = "DSD Master", artist = "A", album = "B",
            codec = LocalCodec.DSF, format = AudioFormat(5_644_800, 1, 2),
            durationMs = 240_000L, bitrateKbps = 11_289,
        )
        val dsdBadge = resolveAudioCodecBadge(dsdTrack)
        assertNotNull(dsdBadge)
        assertEquals(AudioCodecBadgeKind.DSD, dsdBadge!!.kind)
        assertEquals("128", dsdBadge.secondaryLabel)

        val mqaTrack = LibraryTrack(
            id = "mqa", title = "Studio Track (MQA)", artist = "A", album = "B",
            codec = LocalCodec.FLAC, format = AudioFormat(96_000, 24, 2),
            durationMs = 210_000L, bitrateKbps = 2_800,
        )
        assertEquals(AudioCodecBadgeKind.MQA, resolveAudioCodecBadge(mqaTrack)?.kind)

        val hiResTrack = LibraryTrack(
            id = "hires", title = "Hi-Res FLAC", artist = "A", album = "B",
            codec = LocalCodec.FLAC, format = AudioFormat(96_000, 24, 2),
            durationMs = 210_000L, bitrateKbps = 3_200,
        )
        assertEquals(AudioCodecBadgeKind.HI_RES_GOLD, resolveAudioCodecBadge(hiResTrack)?.kind)

        val cdFlacTrack = LibraryTrack(
            id = "cdflac", title = "CD FLAC", artist = "A", album = "B",
            codec = LocalCodec.FLAC, format = AudioFormat(44_100, 16, 2),
            durationMs = 200_000L, bitrateKbps = 950,
        )
        assertEquals(AudioCodecBadgeKind.FLAC, resolveAudioCodecBadge(cdFlacTrack)?.kind)
    }
}
