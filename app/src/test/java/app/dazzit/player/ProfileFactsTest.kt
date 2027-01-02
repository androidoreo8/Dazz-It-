package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.BackupAppData
import app.dazzit.player.core.BackupBundle
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.LinkedTrack
import app.dazzit.player.data.SpeedDialState
import app.dazzit.player.sync.localProfileTags
import app.dazzit.player.sync.profileFacts
import app.dazzit.player.ui.LibraryTrack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ProfileFactsTest {
    @Test fun onlineLookupOnlyUsesSongTags() {
        val online = LibraryTrack("youtube:private", "Wave", "Sea", "Blue", LocalCodec.OPUS,
            AudioFormat(48000, 16, 2), 180000, 160, videoId = "private-video",
            coverUrl = "https://local/cover?signature=example")
        assertEquals(
            """[{"title":"Wave","artist":"Sea","album":"Blue","durationMs":180000}]""",
            localProfileTags(listOf(online)),
        )
    }

    @Test fun migrationKeepsMissingRowsAndOnlyExportsMetadata() {
        val id = "content://library/42"
        val data = BackupAppData(emptySet(), SpeedDialState(), setOf(id), mapOf(id to 3.25f))
        val snapshot = BackupBundle(
            schemaVersion = 2,
            appData = data,
            playlists = listOf(CustomPlaylist("private-list", "Morning", listOf(id, "missing-id", id))),
            linkedTracks = listOf(LinkedTrack(
                id = id, title = "Wave", artist = "Sea", album = "Blue", durationMs = 180000,
                videoId = "private-video", coverUrl = "https://local/cover?signature=example",
            )),
        )
        val text = profileFacts(snapshot, emptyList())
        for (hidden in listOf("content:", "https:", "signature", "private-", "missing-id")) {
            assertFalse(text.contains(hidden))
        }
        val facts = Json.parseToJsonElement(text).jsonObject
        val tracks = facts.getValue("tracks").jsonArray
        assertEquals(2, tracks.size)
        assertEquals("13", tracks[0].jsonObject.getValue("quarters").toString())
        val rows = facts.getValue("playlists").jsonArray.single().jsonObject.getValue("songs")
        assertEquals("[0,1,0]", rows.toString())
    }
}
