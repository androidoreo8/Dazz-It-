package app.dazzit.player

import kotlin.random.Random
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.ui.putBack
import app.dazzit.player.ui.stillWanted
import app.dazzit.player.ui.after
import app.dazzit.player.ui.onePerRecording
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LibraryLists
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.SongVersionKind
import app.dazzit.player.core.SongVersions
import app.dazzit.player.core.TagField
import app.dazzit.player.core.suggestTagFixes
import app.dazzit.player.core.tagsFromFileName
import app.dazzit.player.core.withCopiesBack
import app.dazzit.player.core.withoutCopies
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.PersistedLibraryTrack
import app.dazzit.player.data.StartPlace
import app.dazzit.player.hardware.DownloadFolders
import app.dazzit.player.hardware.StoredPath
import app.dazzit.player.hardware.StreamDownloadCandidate
import app.dazzit.player.hardware.StreamDownloadManager
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.MusicSource
import app.dazzit.player.ui.SavedTags
import app.dazzit.player.ui.restorable
import app.dazzit.player.ui.screens.SettingsSearchEngine
import app.dazzit.player.ui.screens.SettingsSearchAction
import app.dazzit.player.ui.screens.settingsDestination
import app.dazzit.player.ui.test
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class LibraryToolsTest {
    private fun track(id: String, title: String = id, artist: String = "Band", album: String = "Album", ms: Long = 200_000L) = LibraryTrack(
        id = id, title = title, artist = artist, album = album, codec = LocalCodec.FLAC,
        format = AudioFormat(sampleRate = 44_100, bitDepth = 16, channels = 2), durationMs = ms, bitrateKbps = 900,
    )

    @Test
    fun songVersionsComeFromTheExtraPartOfATitle() {
        fun kinds(title: String) = SongVersions.describe(title).kinds
        for (studio in listOf("Live and Let Die", "Cover Me", "Hello", "Acoustic Motorbike", "Live Forever")) {
            assertEquals(studio, emptyList<SongVersionKind>(), kinds(studio))
        }
        assertEquals(listOf(SongVersionKind.LIVE), kinds("Hello (Live at Wembley)"))
        assertEquals(listOf(SongVersionKind.REMASTER), kinds("Hello - 2011 Remaster"))
        assertEquals(listOf(SongVersionKind.INSTRUMENTAL), kinds("Hello [Instrumental]"))
        assertEquals(listOf(SongVersionKind.ACOUSTIC), kinds("Hello (Acoustic)"))
        assertEquals("Probably studio", SongVersions.describe("Hello").label)
    }

    @Test
    fun recordingsOfOneSongLineUp() {
        val studio = track("studio", "Hello")
        val live = track("live", "Hello (Live at Wembley)", ms = 260_000L)
        val copy = track("copy", "Hello")
        val other = track("other", "Goodbye")
        assertEquals(SongVersions.songKey("Hello", "Band"), SongVersions.songKey("Hello (Live at Wembley)", "Band feat. Guest"))
        assertNotEquals(SongVersions.songKey("Hello", "Band"), SongVersions.songKey("Hello", "Another"))
        assertEquals(listOf("live"), SongVersions.others(studio, listOf(studio, live, copy, other)).map { it.first.id })
    }

    @Test
    fun removingCopiesKeepsTheSongInPlaylistsAndCanBeUndone() {
        val a = track("a")
        val b = track("b")
        val c = track("c")
        val before = LibraryLists(
            queue = listOf(a, b, c), upNext = listOf(b, c),
            playlists = listOf(CustomPlaylist("1", "Both", listOf("b", "a", "c")), CustomPlaylist("2", "One", listOf("c", "b"))),
        )
        val after = before.withoutCopies(mapOf("b" to "a"))
        assertEquals(listOf("a", "c"), after.queue.map { it.id })
        assertEquals(listOf("a", "c"), after.upNext.map { it.id })
        assertEquals(listOf(listOf("a", "c"), listOf("c", "a")), after.playlists.map { it.trackIds })
        assertEquals(before, after.withCopiesBack(before, after, setOf("b")))

        val changed = after.copy(queue = after.queue + track("new"))
        assertEquals(setOf("a", "b", "c", "new"), changed.withCopiesBack(before, after, setOf("b")).queue.map { it.id }.toSet())
    }

    @Test
    fun fileNamesFillOnlyWhatIsMissing() {
        assertEquals(mapOf(TagField.ARTIST to "Band", TagField.TITLE to "Song"), tagsFromFileName("03 - Band - Song.flac"))
        assertEquals(mapOf(TagField.TITLE to "99 Luftballons"), tagsFromFileName("99 Luftballons.mp3"))
        assertEquals(mapOf(TagField.TITLE to "Title"), tagsFromFileName("Music/07 Title.mp3"))
        assertEquals(emptyMap<TagField, String>(), tagsFromFileName("--.mp3"))
        assertEquals(
            mapOf(TagField.TITLE to "Song", TagField.ARTIST to "Band"),
            suggestTagFixes(emptyMap(), "03 - Band - Song.flac"),
        )
        assertEquals(
            emptyMap<TagField, String>(),
            suggestTagFixes(mapOf(TagField.TITLE to "Song", TagField.ARTIST to "Band", TagField.ALBUM to "Album"), "x.flac"),
        )
    }

    @Test
    fun undoLeavesATagThatChangedAgainAlone() {
        val saved = SavedTags(
            id = "a", uri = "", before = mapOf(TagField.TITLE to "Old", TagField.ARTIST to ""),
            after = mapOf(TagField.TITLE to "New", TagField.ARTIST to "Band"),
            title = "", artist = "", album = "", albumArtist = "", needsTagFix = false,
        )
        assertEquals(mapOf(TagField.TITLE to "Old"), saved.restorable(mapOf(TagField.TITLE to "New", TagField.ARTIST to "Mine")))
    }

    @Test
    fun downloadFoldersAndPlaylistsWorkEverywhere() {
        assertEquals("AC_DC_ Live_", DownloadFolders.folderName(" AC/DC: Live? "))
        assertEquals("Collection", DownloadFolders.folderName("..."))
        assertEquals("_CON", DownloadFolders.folderName("CON"))
        assertEquals("Console", DownloadFolders.folderName("Console"))
        assertTrue(DownloadFolders.folderName("x".repeat(300)).length <= 80)

        val folder = StoredPath("primary", "Music/Dazzit/Mix")
        assertEquals("a.flac", DownloadFolders.relativePath(folder, StoredPath("primary", "Music/Dazzit/Mix/a.flac")))
        assertEquals("../../Songs/a.flac", DownloadFolders.relativePath(folder, StoredPath("primary", "Music/Songs/a.flac")))
        assertNull(DownloadFolders.relativePath(folder, StoredPath("1234-ABCD", "Music/a.flac")))

        val text = DownloadFolders.playlistText("My\nMix", listOf(track("a", "Song") to "#1.flac"))
        assertEquals("#EXTM3U\n#PLAYLIST:My Mix\n#EXTINF:200,Band - Song\n./#1.flac\n", text)
    }

    @Test
    fun cdQualityComesFirstOnlyWhenAsked() {
        fun candidate(codec: LocalCodec, rate: Int, bits: Int, kbps: Int) =
            StreamDownloadCandidate("$codec $rate/$bits", "https://example.com/a", codec, rate, bits, kbps, "", "")
        val lossy = candidate(LocalCodec.OPUS, 48_000, 16, 320)
        val cd = candidate(LocalCodec.FLAC, 44_100, 16, 900)
        val hiRes = candidate(LocalCodec.FLAC, 96_000, 24, 2_800)
        val huge = candidate(LocalCodec.FLAC, 192_000, 24, 6_000)
        val dsd = candidate(LocalCodec.DSF, 2_822_400, 1, 5_600)
        val all = listOf(lossy, huge, dsd, cd, hiRes)
        assertEquals(cd, StreamDownloadManager.selectBestDownloadCandidate(all, preferCd = true))
        assertEquals(dsd, StreamDownloadManager.selectBestDownloadCandidate(all))
        assertEquals(
            listOf(cd, hiRes, huge, dsd, lossy),
            all.sortedByDescending { StreamDownloadManager.qualityRankScore(it, preferCd = true) },
        )
    }

    @Test
    fun startPageSurvivesSavingAndBadData() {
        val place = StartPlace("PLAYLISTS", "id-1", "Night drive")
        assertEquals(place, StartPlace.decode(Json.encodeToString(place)))
        assertNull(StartPlace.decode(null))
        assertNull(StartPlace.decode("not saved right"))
    }

    @Test
    fun sourceTestsNeverShowAddresses() = runBlocking {
        val result = MusicSource("x", "Server", "Signed in") {
            throw IOException("Failed: https://home.example/rest?u=me&t=secret")
        }.test()
        assertFalse(result.ok)
        assertFalse(result.text.contains("example") || result.text.contains("secret"))
        assertEquals("Not set up", MusicSource("x", "Server", "Not set up", null).test().text)
        assertTrue(MusicSource("x", "Server", "Signed in") { "Server answers" }.test().ok)
    }

    @Test
    fun settingsResultsResolveBeyondTheCategory() {
        val separateScreens = setOf("seekbar_style", "library_view", "flow_style", "peq", "geq", "dazzu", "easyeq", "tone")
        val unmapped = SettingsSearchEngine.index.filter {
            it.action == SettingsSearchAction.OPEN_CATEGORY && settingsDestination(it.id) == null
        }
        assertEquals(separateScreens, unmapped.map { it.id }.toSet())
        assertEquals("my_devices_row", settingsDestination("my_devices")?.row)
        assertEquals("player_display", settingsDestination("dazzer_points")?.sheet)
        assertEquals("dac_routing", settingsDestination("dac_app_volume")?.sheet)
        assertEquals("player_display", settingsDestination("volume_position")?.sheet)
        assertEquals("settings_volume_hud_finish_picker", settingsDestination("volume_bar_finish")?.row)
    }

    @Test
    fun newSettingsCanBeFound() {
        fun ids(query: String) = SettingsSearchEngine.search(query).map { it.item.id }
        assertTrue("music_servers" in ids("server"))
        assertEquals("pure_mode", ids("pure mode").first())
        assertEquals("crossfeed", ids("crossfeed").first())
        assertEquals("seekbar_style", ids("seekbar").first())
        assertTrue("artwork_video" in ids("mobile data"))
        assertTrue("stream_quality" in ids("streaming quality"))
        assertTrue("startup_page" in ids("start page"))
        assertTrue("dazzer_points" in ids("dazzer points"))
        assertTrue("dazzer_points" in ids("dazzer"))
        assertTrue("volume_bar_finish" in ids("volume bar"))
        assertTrue("volume_bar_finish" in ids("volume surface"))
        assertEquals("Player", app.dazzit.player.data.SettingsCategory.PLAYER_UI.label)
        assertEquals("Library", app.dazzit.player.data.SettingsCategory.LIBRARY_UI.label)
        assertEquals("Widgets", app.dazzit.player.data.SettingsCategory.WIDGETS_UI.label)
        assertEquals(
            app.dazzit.player.data.SettingsCategory.LIBRARY_UI,
            SettingsSearchEngine.index.first { it.id == "content_and_background" }.category,
        )
        assertTrue("player_ui_studio" in ids("player ui"))
        assertTrue("content_and_background" in ids("library interface"))
        assertTrue("widgets" in ids("widgets ui"))
        assertTrue("widgets" in ids("widget ui"))
        val all = SettingsSearchEngine.index.map { it.id }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun shufflePlaysEachRecordingOnce() {
        val low = track("low", "Hello")
        val high = low.copy(id = "high", format = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2))
        val stream = low.copy(id = "yt:1", videoId = "1", durationMs = 201_000L)
        val live = track("live", "Hello (Live at Wembley)")
        val longer = track("longer", "Hello", ms = 260_000L)
        val unnamed = track("u1", "", "")
        val kept = onePerRecording(listOf(low, stream, high, live, longer, high, unnamed, unnamed.copy(id = "u2")))
        assertEquals(listOf("high", "live", "longer", "u1", "u2"), kept.map { it.id })
        assertEquals(listOf("live", "longer"), listOf(low, high, live, longer).after("high").map { it.id })
        assertEquals(listOf("low"), listOf(low).after("missing").map { it.id })
    }

    @Test
    fun aSecondSongWithTheSameNameKeepsItsOwnDownload() {
        val dir = java.nio.file.Files.createTempDirectory("downloads").toFile()
        try {
            assertEquals("Band - Hello", StreamDownloadManager.freeBaseName(dir, "Band - Hello", "1"))
            java.io.File(dir, "Band - Hello.dazzit.json").writeText("{\"videoId\":\"1\"}")
            assertEquals("Band - Hello", StreamDownloadManager.freeBaseName(dir, "Band - Hello", "1"))
            assertEquals("Band - Hello (2)", StreamDownloadManager.freeBaseName(dir, "Band - Hello", "2"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aFileIsOnlyAskedForItsFormatOnce() {
        val song = track("a", "Hello")
        val real = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2)
        val scanned = PersistedLibraryTrack.fromLibraryTrack(song, "folder", 7L).withFormat(real)
        val next = PersistedLibraryTrack.keeping(scanned, scanned.toLibraryTrack())
        assertTrue(next.formatRead)
        assertEquals("folder", next.sourceTag)
        assertEquals(7L, next.lastModifiedMs)
        assertEquals(real, next.toLibraryTrack().format)
        assertFalse(PersistedLibraryTrack.keeping(null, song).formatRead)
    }

    @Test
    fun smartShuffleDoesNotRepeatWhileOthersWait() {
        val songs = List(300) { track("song$it", "Title $it", "Band ${it % 40}") }
        val random = Random(3)
        var memory = SmartSessionMemory()
        var now = songs.first()
        val order = List(270) {
            memory = memory.recordPlay(now)
            now.id.also { now = SmartAudioEngine.pickNextSmartShuffle(songs, now, memory, random)!! }
        }
        assertEquals(order.size, order.toSet().size)
    }

    @Test
    fun libraryFixesRespectNewerEdits() {
        val before = mapOf(TagField.TITLE to "01 hello", TagField.ARTIST to "")
        val after = mapOf(TagField.TITLE to "Hello", TagField.ARTIST to "Band")
        assertEquals(after, stillWanted(before, after, mapOf(TagField.TITLE to "01 hello")))
        assertEquals(mapOf(TagField.ARTIST to "Band"), stillWanted(before, after, mapOf(TagField.TITLE to "My own title")))

        val saved = SavedTags("a", "uri", before, after, "01 hello", "", "Old album", "", needsTagFix = true)
        val now = track("a", "Hello", "My edit", "My album").copy(needsTagFix = false)
        val back = saved.putBack(now, setOf(TagField.TITLE))
        assertEquals(listOf("01 hello", "My edit", "My album"), listOf(back.title, back.artist, back.album))
        assertFalse(back.needsTagFix)
        assertTrue(saved.putBack(now, before.keys).needsTagFix)
    }

    @Test
    fun playlistFilesNeverReplaceSomeoneElses() {
        val files = mapOf("Mix.m3u8" to "theirs", "Mix (2).m3u8" to "ours")
        assertEquals("Mix (2).m3u8" to "ours", DownloadFolders.playlistSlot("Mix", files::get) { it == "ours" })
        assertEquals("Mix (3).m3u8" to null, DownloadFolders.playlistSlot("Mix", files::get) { false })
        assertEquals("New.m3u8" to null, DownloadFolders.playlistSlot("New", files::get) { false })
    }

    @Test
    fun scannedSongsKeepTheFormatOfTheirFile() {
        val guess = PersistedLibraryTrack.fromLibraryTrack(track("a"))
        assertFalse(guess.formatRead)
        val real = guess.withFormat(AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 1))
        assertEquals(AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 1), real.toLibraryTrack().format)
        assertTrue(real.formatRead)
        assertEquals(guess.copy(formatRead = true), guess.withFormat(null))
    }
}
