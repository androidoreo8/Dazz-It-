package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AudioCodecBadgeKind
import app.dazzit.player.ui.components.buildFolderList
import app.dazzit.player.ui.components.playFileAt
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.components.normalizeCodecDetailSegments
import app.dazzit.player.ui.components.resolveAudioCodecBadge
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FolderHierarchyAndCodecFormatTest {

    private fun track(id: String, title: String, path: String, videoId: String? = null) = LibraryTrack(
        id = id,
        title = title,
        artist = "Artist",
        album = "Album",
        codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2),
        durationMs = 90_000L,
        bitrateKbps = 900,
        uri = Uri.parse("file:///storage/emulated/0/$path"),
        videoId = videoId,
    )

    @Test
    fun folderTapKeepsDisplayedTiesAndDoesNotSkipAnUnavailableSelection() {
        val files = listOf(
            track("z", "Zulu", "Box/z.flac"),
            track("b", "alpha", "Box/b.flac"),
            track("a", "Alpha", "Box/a.flac"),
            track("jellyfin:test:1", "Beta", "Box/remote.flac"),
        )
        val level = buildFolderList(files).single().files
        assertEquals(listOf("b", "a", "jellyfin:test:1", "z"), level.map { it.id })
        var blocked = 0
        val requests = mutableListOf<List<String>>()
        for (index in listOf(1, 2, 3)) {
            level.playFileAt(index, LibraryTrack::canPlayOffline, { blocked++ }) { list, start ->
                requests.add(list.drop(start).filter { it.canPlayOffline() }.map { it.id })
            }
        }
        assertEquals(1, blocked)
        assertEquals(listOf(listOf("a", "z"), listOf("z")), requests)
    }

    @Test
    fun foldersAtAnyDepthAreEqualAndCountOnlyTheirOwnSongs() {
        val tracks = listOf(
            track("1", "Rock One", "Music/Rock/one.flac"),
            track("2", "Rock Two", "music/rock/two.flac"),
            track("3", "Live One", "Music/Rock/Live/2020/three.flac"),
            track("4", "Loose Track", "Music/loose.flac"),
            track("5", "Download", "Downloads/four.flac"),
            track("6", "Other Live", "Downloads/2020/five.flac"),
            track("7", "Stream", "Music/Rock/stream.flac", videoId = "yt123"),
        )
        val folders = buildFolderList(tracks)
        // "Live" holds no songs of its own, so it is not listed. Equal names stay separate folders.
        assertEquals(listOf("2020", "2020", "Downloads", "Music", "Rock"), folders.map { it.name })
        assertEquals(listOf(1, 1, 1, 1, 2), folders.map { it.files.size })
        assertEquals(folders.size, folders.distinctBy { it.key }.size)
        assertEquals(listOf("Rock One", "Rock Two"), folders.last().files.map { it.title })
    }

    @Test
    fun folderSearchFindsFoldersByNameAndSongsByTitle() {
        val tracks = listOf(
            track("1", "Rock One", "Music/Rock/one.flac"),
            track("2", "Blue", "Music/Jazz/three.flac"),
        )
        assertEquals(listOf("Jazz"), buildFolderList(tracks, "jazz").map { it.name })
        assertEquals(listOf("Rock"), buildFolderList(tracks, "rock one").map { it.name })
    }

    @Test
    fun codecBadgeDetailsUseCleanTechnicalLabels() {
        val hiRes = LibraryTrack(
            id = "hires", title = "Hi-Res FLAC", artist = "A", album = "B",
            codec = LocalCodec.FLAC, format = AudioFormat(96_000, 24, 2),
            durationMs = 210_000L, bitrateKbps = 3_200,
        )
        val hiResBadge = resolveAudioCodecBadge(hiRes)
        assertEquals(AudioCodecBadgeKind.HI_RES_GOLD, hiResBadge?.kind)
        assertEquals("24-bit · 96 kHz", hiResBadge?.secondaryLabel)

        val cdFlac = LibraryTrack(
            id = "cd", title = "CD FLAC", artist = "A", album = "B",
            codec = LocalCodec.FLAC, format = AudioFormat(44_100, 16, 2),
            durationMs = 200_000L, bitrateKbps = 950,
        )
        val cdBadge = resolveAudioCodecBadge(cdFlac)
        assertEquals(AudioCodecBadgeKind.FLAC, cdBadge?.kind)
        assertEquals("16-bit · 44.1 kHz", cdBadge?.secondaryLabel)

        val mp3 = LibraryTrack(
            id = "mp3", title = "MP3", artist = "A", album = "B",
            codec = LocalCodec.MP3, format = AudioFormat(44_100, 16, 2),
            durationMs = 180_000L, bitrateKbps = 320,
        )
        val mp3Badge = resolveAudioCodecBadge(mp3)
        assertEquals(AudioCodecBadgeKind.MP3, mp3Badge?.kind)
        assertEquals("320 kbps", mp3Badge?.secondaryLabel)
    }

    @Test
    fun codecDetailSegmentsNormalizeLegacyPreviewLabels() {
        assertEquals(listOf("24-bit", "96 kHz"), normalizeCodecDetailSegments("24/96k"))
        assertEquals(listOf("16-bit", "44.1 kHz"), normalizeCodecDetailSegments("16/44.1k"))
        assertEquals(listOf("96 kHz"), normalizeCodecDetailSegments("96k"))
        assertEquals(listOf("24-bit", "96 kHz"), normalizeCodecDetailSegments("24-bit · 96 kHz"))
        assertEquals(listOf("128"), normalizeCodecDetailSegments("128"))
    }
}
