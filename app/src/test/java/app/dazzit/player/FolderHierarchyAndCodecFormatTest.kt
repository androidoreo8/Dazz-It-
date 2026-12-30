package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AudioCodecBadgeKind
import app.dazzit.player.ui.components.buildFolderLevel
import app.dazzit.player.ui.components.playFileAt
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.components.normalizeCodecDetailSegments
import app.dazzit.player.ui.components.resolveAudioCodecBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        val level = buildFolderLevel(files, listOf("Box"))
        assertEquals(listOf("b", "a", "jellyfin:test:1", "z"), level.files.map { it.id })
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
    fun folderHierarchyDrillsDownThroughImmediateChildrenAndDirectFiles() {
        val tracks = listOf(
            track("1", "Rock One", "Music/Rock/one.flac"),
            track("2", "Rock Two", "Music/Rock/two.flac"),
            track("3", "Jazz One", "Music/Jazz/three.flac"),
            track("4", "Loose Track", "Music/loose.flac"),
            track("5", "Download", "Downloads/four.flac"),
            track("6", "Stream", "Music/Rock/stream.flac", videoId = "yt123"),
        )

        val root = buildFolderLevel(tracks, emptyList())
        assertEquals(listOf("Downloads", "Music"), root.subfolders.map { it.name })
        assertEquals(emptyList<LibraryTrack>(), root.files)
        assertEquals(5, root.allTracksUnderCurrent.size)
        val music = root.subfolders.first { it.name == "Music" }
        assertEquals(listOf("Music"), music.fullPath)
        assertEquals(2, music.subfolderCount)
        assertEquals(4, music.recursiveTracks.size)

        val musicLevel = buildFolderLevel(tracks, listOf("Music"))
        assertEquals(listOf("Jazz", "Rock"), musicLevel.subfolders.map { it.name })
        assertEquals(listOf("Loose Track"), musicLevel.files.map { it.title })
        assertEquals(4, musicLevel.allTracksUnderCurrent.size)
        val rock = musicLevel.subfolders.first { it.name == "Rock" }
        assertEquals(listOf("Music", "Rock"), rock.fullPath)
        assertEquals(0, rock.subfolderCount)
        assertEquals(listOf("Rock One", "Rock Two"), rock.recursiveTracks.map { it.title })

        val rockLevel = buildFolderLevel(tracks, listOf("Music", "Rock"))
        assertTrue(rockLevel.subfolders.isEmpty())
        assertEquals(listOf("Rock One", "Rock Two"), rockLevel.files.map { it.title })
        assertEquals(2, rockLevel.allTracksUnderCurrent.size)
    }

    @Test
    fun folderHierarchySearchKeepsMatchingSubtree() {
        val tracks = listOf(
            track("1", "Rock One", "Music/Rock/one.flac"),
            track("2", "Jazz One", "Music/Jazz/three.flac"),
        )
        val filtered = buildFolderLevel(tracks, listOf("Music"), searchQuery = "jazz")
        assertEquals(listOf("Jazz"), filtered.subfolders.map { it.name })
        assertTrue(filtered.files.isEmpty())
        assertEquals(listOf("Jazz One"), filtered.allTracksUnderCurrent.map { it.title })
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
