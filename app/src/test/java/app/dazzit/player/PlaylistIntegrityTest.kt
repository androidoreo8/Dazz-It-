package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.*
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaylistEdits
import app.dazzit.player.ui.DazzitUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaylistIntegrityTest {
    private fun file(path: String) = LibraryTrack(
        path, "Tile", "Grid", "Shapes", LocalCodec.FLAC, AudioFormat(44100, 16, 2), 1000L, 800,
        uri = Uri.parse("file:///storage/$path"),
    )

    @Test fun importReopenAndSortKeepEachOccurrence() {
        val a = file("One/a+b.flac")
        val b = file("Two/b.flac")
        val library = listOf(a, b, file("Three/b.flac"))
        for (ext in listOf("m3u", "m3u8")) {
            val parsed = PlaylistCodec.parse("\uFEFF#EXTM3U\r\na+b.flac\n#EXTINF:1,Grid - Absent\nnone.flac\nb.flac\nTwo/b.flac\na+b.flac", "Grid.$ext")
            val result = importM3u(parsed, library)
            check(result.summary == "3 matched · 1 missing · 1 ambiguous")
            check(result.rows[1].title == "Absent")
            check(result.rows.map { it.key }.distinct().size == 5)
            val pl = CustomPlaylist("p", "Test").withReferences(result.rows)
            val codec = Json { encodeDefaults = true }
            val saved = codec.decodeFromString<CustomPlaylist>(codec.encodeToString(pl))
            check(pl == saved)
            val rows = saved.displayRows(library.associateBy { it.id })
            check(rows.map { it.track } == listOf(a, null, null, b, a))
            check(rows.map { it.playableIndex } == listOf(0, -1, -1, 1, 2))
            check(sortedRows(rows, listOf(b, a, a)).map { it.ref.key } ==
                listOf(3, 1, 2, 0, 4).map { rows[it].ref.key })
            check(saved.appendUnique(listOf(b.id)).trackIds == saved.trackIds)
            check(PlaylistCodec.matchPlaylistTracks(parsed, library) == listOf(a, b, a))
        }
    }

    @Test fun plsAndXspfPreserveRepeatsMissingAndAmbiguousRows() {
        val tracks = listOf(file("A/01.flac"), file("B/01.flac").copy(title = "Second"))
        val pls = PlaylistCodec.parse("[playlist]\nFile1=01.flac\nTitle1=Grid - Second\nFile2=gone.flac\nFile3=01.flac\nFile4=B/01.flac", "x.pls")
        val xml = PlaylistCodec.parse("""<playlist><trackList>
            <track><location>01.flac</location><title>Second</title></track>
            <track><location>gone.flac</location></track>
            <track><location>01.flac</location></track>
            <track><location>B/01.flac</location></track>
            </trackList></playlist>""", "x.xspf")
        for (parsed in listOf(pls, xml)) {
            val result = importPlaylistRows(parsed, tracks)
            check(result.summary == "2 matched · 1 missing · 1 ambiguous")
            check(result.rows.map { it.issue } == listOf("", "Missing", "Ambiguous", ""))
            check(result.rows.map { it.key }.toSet().size == 4)
            check(PlaylistCodec.matchPlaylistTracks(parsed, tracks) == listOf(tracks[1], tracks[1]))
        }
    }

    @Test fun cueReimportKeepsSlicesAndMissingRows() {
        val source = file("disc.flac")
        val parsed = PlaylistCodec.parse("""FILE "disc.flac" WAVE
            TRACK 01 AUDIO
              INDEX 01 00:00:00
            TRACK 02 AUDIO
              INDEX 01 00:00:30
            FILE "missing.flac" WAVE
            TRACK 03 AUDIO
              INDEX 01 00:00:00""", "x.cue")
        val result = importPlaylistRows(parsed, listOf(source))
        check(result.cueSlices.map { it.cueStartMs } == listOf(0L, 400L))
        check(importPlaylistRows(parsed, listOf(source) + result.cueSlices).summary == "2 matched · 1 missing")
    }

    @Test fun invalidLocationsNeverFallBackToMatchingNames() {
        val lines = listOf("../a.flac", "%2e%2e%2fa.flac", "%252e%252e/a.flac", "https://example.invalid/a.flac",
            "file://remote/a.flac", "//remote/a.flac", "a.flac?secret", "a%00.flac")
        val parsed = PlaylistCodec.parse(lines.joinToString("\n") { "#EXTINF:1,Grid - Tile\n$it" }, "x.m3u")
        val rows = importM3u(parsed, listOf(file("a.flac"))).rows
        check(rows.size == lines.size && rows.all { it.issue == "Unsupported" && it.title == "Tile" })
    }

    @Test fun exportedLocalEscapesAndYoutubeIdsRoundTripWithoutOpeningExternalLinks() {
        val online = file("yt:AbCdEf123_-").copy(uri = null, videoId = "AbCdEf123_-", title = "Online")
        val library = listOf(file("hash%23.flac"), file("percent%25.flac"), online)
        val exported = PlaylistCodec.export("Mix", library, PlaylistFormat.M3U8)
        val parsed = PlaylistCodec.parse(exported, "mix.m3u8")
        check(PlaylistCodec.matchPlaylistTracks(parsed, library) == library)
        val missing = importM3u(parsed, emptyList()).rows.last()
        check(missing.issue == "Missing" && missing.title == "Online")
        val spoof = PlaylistCodec.parse(exported.replace("music.youtube.com", "music.youtube.com.invalid"), "mix.m3u8")
        val blocked = importM3u(spoof, library).rows.last()
        check(blocked.issue == "Unsupported" && blocked.title == "Online")
    }

    @Test fun queueSnapshotKeepsCurrentAndEveryRepeatedPosition() {
        val first = file("grid.flac")
        val second = file("tile.flac")
        val upcoming = mutableListOf(second, first, first)
        val entries = snapshotReferences(queueSnapshot(first, upcoming))
        upcoming.clear()
        check(entries.map { it.trackId } == listOf(first.id, second.id, first.id, first.id))
        check(entries.map { it.key }.distinct().size == 4)
        check(entries.map { it.title } == List(4) { "Tile" })
    }

    @Test fun moveAndRemoveTargetOnlyOneOccurrence() {
        val state = MutableStateFlow(DazzitUiState())
        val edits = PlaylistEdits(state) {}
        val a = file("a.flac")
        val b = file("b.flac")
        edits.createPlaylist("Tiles", listOf(a, b, a))
        val saved = state.value.customPlaylists.single()
        val last = saved.entries.last()
        edits.moveTrackInPlaylist(saved.id, 2, 0)
        check(state.value.customPlaylists.single().entries.first() == last)
        edits.removeOccurrence(saved.id, last.key)
        check(state.value.customPlaylists.single().entries == saved.entries.take(2))
    }

    @Test fun legacyOrderSurvivesMissingTracksAndAppends() {
        val pl = Json.decodeFromString<CustomPlaylist>("""{"id":"old","name":"Grid","trackIds":["a","b","a"]}""")
        check(pl.references().map { it.key }.toSet().size == 3)
        check(pl.appendUnique(listOf("a","c")).trackIds == listOf("a","b","a","c"))
        check(pl.displayRows(emptyMap()).size == 3)
    }
}
