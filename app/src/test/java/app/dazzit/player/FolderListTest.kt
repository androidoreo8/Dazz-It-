package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.hardware.MediaFolders
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.components.buildFolderList
import app.dazzit.player.ui.components.extractTrackFolderSegments
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class FolderListTest {
    private fun track(id: String, uri: String) = LibraryTrack(
        id = id, title = id, artist = "Artist", album = "Album", codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2), durationMs = 1_000, bitrateKbps = 900, uri = Uri.parse(uri),
    )

    @Test
    fun aFolderInsideAFolderIsAnEqualEntry() {
        val songs = listOf(
            track("a", "file:///storage/emulated/0/Music/a.flac"),
            track("b", "file:///storage/emulated/0/Music/Rock/b.flac"),
            track("c", "file:///storage/emulated/0/Music/Rock/Live/c.flac"),
        )
        assertEquals(listOf("Live", "Music", "Rock"), buildFolderList(songs).map { it.name })
        assertEquals(listOf(1, 1, 1), buildFolderList(songs).map { it.files.size })
        val (header, items) = buildCategoryItems(songs, LibraryCategory.FOLDERS, sortDescending = false)
        assertEquals("3 Folders", header)
        assertEquals(3, items.size)
    }

    @Test
    fun aNumberedAddressNeverBecomesAFolderName() {
        val song = track("m", "content://media/external_primary/audio/media/123456")
        assertEquals(listOf("Device Storage"), extractTrackFolderSegments(song))
    }

    @Test
    fun androidPathsLoseOnlyTheStorageRoot() {
        assertEquals(listOf("Music", "Rock"), MediaFolders.segments("Music/Rock/"))
        assertEquals(listOf("Music", "Rock"), MediaFolders.segments("/storage/emulated/0/Music/Rock"))
        assertEquals(listOf("Music"), MediaFolders.segments("/storage/ABCD-1234/Music"))
        assertEquals(listOf("Device Storage"), MediaFolders.segments("/"))
    }
}
