package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.BackupAppData
import app.dazzit.player.core.BackupBundle
import app.dazzit.player.core.BackupPreference
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.PlaylistReference
import app.dazzit.player.data.withReferences
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.SpeedDialState
import app.dazzit.player.data.TrackStatEntry
import app.dazzit.player.data.mergeListeningStats
import app.dazzit.player.data.mergeProfileHistory
import app.dazzit.player.data.minus
import app.dazzit.player.sync.ProfilePlan
import app.dazzit.player.sync.ProfileReview
import app.dazzit.player.sync.ProfileView
import app.dazzit.player.sync.profileChange
import app.dazzit.player.sync.profileRef
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileChangeTest {
    private fun track(id: String) =
        LibraryTrack(id, "Title $id", "Sea", "Blue", LocalCodec.FLAC, AudioFormat(44100, 16, 2), 180000, 900)

    private val library = listOf("a", "b", "c").map(::track)
    private val songs = mapOf(
        "A" to ProfileView.Song(listOf(0)), "B" to ProfileView.Song(listOf(1)),
        "C" to ProfileView.Song(listOf(2)), "Far" to ProfileView.Song(),
    )
    private val aliases = songs.keys.associateWith { it }
    private fun list(name: String, vararg songs: String) = ProfileView.Playlist(name, songs.map { ProfileView.Item(it) })
    private val stat = TrackStatEntry("a", "Title a", "Sea", "Blue", "FLAC", true, 44100, 16, 3, 300)
    private val own = CustomPlaylist("p", "Morning", listOf("a", "x", "b"), createdAtMs = 1)
    private val snapshot = BackupBundle(
        schemaVersion = 2,
        history = ListeningStatsData(totalPlays = 3, totalListeningMs = 300, tracks = mapOf("a" to stat)),
        appData = BackupAppData(
            setOf("Sea"), SpeedDialState(listOf(SpeedDialPin(PinKind.SONG, "a", "Title a"))), setOf("a", "x"),
            mapOf("a" to 3f),
        ),
        preferences = mapOf("dark_theme" to BackupPreference("boolean", "true")),
        playlists = listOf(own),
    )
    private val before = ProfileView(
        songs, aliases, likes = mapOf("A" to listOf("1")), ratings = mapOf("A" to 12),
        pins = mapOf("song" to mapOf("A" to listOf("2")), "shelf" to mapOf("sea" to listOf("3"))),
        playlists = mapOf("P" to list("Morning", "A", "B")),
        totals = ProfileView.Count(3, 300), tracks = mapOf("A" to ProfileView.Count(3, 300)),
    )
    private val links = mapOf(profileRef("p") to "P")

    @Test
    fun anUnchangedProfileTouchesNothing() {
        val change = profileChange(before, before, snapshot, library, links)
        assertTrue(change.review.empty)
        assertEquals(links, change.links)
        assertEquals(ListeningStatsData(), change.plan.history)
    }

    @Test
    fun changesFromTheOtherDeviceArriveAndCanBeUndone() {
        val after = before.copy(
            likes = mapOf("B" to listOf("4"), "Far" to listOf("5")),
            ratings = mapOf("A" to 0, "B" to 17),
            pins = mapOf("playlist" to mapOf("P" to listOf("6")), "shelf" to mapOf("sky" to listOf("7"))),
            names = mapOf("sky" to "Sky"),
            playlists = mapOf("P" to list("Evening", "C", "A", "Far"), "Q" to list("New", "B"), "R" to list("Gone", "Far")),
            settings = mapOf("dark_theme" to "false"),
            totals = ProfileView.Count(8, 900),
            tracks = mapOf("A" to ProfileView.Count(5, 500), "B" to ProfileView.Count(3, 400)),
        )
        val change = profileChange(before, after, snapshot, library, links)
        val plan = change.plan
        assertEquals(setOf("b"), plan.like)
        // "x" was liked here but the profile knows nothing about it.
        assertEquals(setOf("a"), plan.unlike)
        assertEquals(mapOf("a" to 0f, "b" to 4.25f), plan.ratings)
        assertEquals(listOf("custom_playlist_p"), plan.addPins.map { it.id })
        assertEquals(listOf("a"), plan.dropPins.map { it.id })
        assertEquals(setOf("Sky"), plan.addShelf)
        assertEquals(setOf("Sea"), plan.dropShelf)
        val (evening, new, unavailable) = plan.putPlaylists
        assertEquals("Evening", evening.name)
        assertEquals(listOf("c", "a", "x", "unresolved:profile:Far"), evening.trackIds)
        assertEquals("Missing", evening.entries.last().issue)
        assertEquals("Missing", unavailable.entries.single().issue)
        assertEquals(1, change.review.removedItems)
        assertEquals(1, change.review.clearedRatings)
        assertEquals(listOf("b"), new.trackIds)
        assertEquals("Q", change.links[profileRef(new.id)])
        assertEquals(BackupPreference("boolean", "false"), plan.settings["dark_theme"])
        assertEquals(1, change.review.missing)
        assertEquals(5, change.review.plays)

        val undo = change.undo
        assertEquals(setOf("a"), undo.like)
        assertEquals(mapOf("a" to 3f, "b" to 0f), undo.ratings)
        assertEquals(listOf(own), undo.putPlaylists)
        assertEquals(setOf(new.id, unavailable.id), undo.dropPlaylists)
        val history = requireNotNull(snapshot.history)
        val joined = mergeListeningStats(history, plan.history)
        assertEquals(8, joined.totalPlays)
        val played = joined.copy(totalPlays = 9, totalListeningMs = 950)
        val restored = played.minus(undo.history)
        assertEquals(4, restored.totalPlays)
        assertEquals(350, restored.totalListeningMs)
        assertEquals(history.tracks, restored.tracks)
    }

    private val first = PlaylistReference("one", "unresolved:import", "Tide", "Ambiguous")
    private val second = first.copy(key = "two", title = "Second take")
    private val online = PlaylistReference("yt", "youtube:own", "Wave")
    private val rows = listOf(first, online, second)
    private val local = BackupBundle(2, playlists = listOf(own.withReferences(rows)))
    private val items = listOf(ProfileView.Item("Far", "1"), ProfileView.Item("Y", "2"), ProfileView.Item("Far", "3"))
    private fun view(entries: List<ProfileView.Item>) = ProfileView(
        songs = songs + ("Y" to ProfileView.Song(tags = ProfileView.Tags("Wave"))),
        playlists = mapOf("P" to ProfileView.Playlist(own.name, entries)),
    )

    @Test fun peerWithoutThePlaylistChangesNothingEvenWhenTheTracksAreUnavailable() {
        val here = view(items).copy(likes = mapOf("Y" to listOf("like")))
        val change = profileChange(here, here, local, library, links)
        assertEquals(ProfileReview(), change.review)
        assertEquals(ProfilePlan(), change.plan)
        assertEquals(ProfilePlan(), change.undo)
    }

    @Test fun skippedMetadataDoesNotCreateAnExtraMissingRow() {
        val withGap = local.copy(playlists = listOf(own.withReferences(rows + PlaylistReference("bad", "other"))))
        val here = view(items)
        val change = profileChange(here, here, withGap, library, links)
        assertEquals(ProfilePlan(), change.plan)
        assertEquals(ProfileReview(), change.review)
    }

    @Test fun peerInsertsBetweenUnavailableRowsAndUndoRestoresEveryField() {
        val added = ProfileView.Item("B", "4")
        val joined = view(items.take(1) + added + items.drop(1))
        val change = profileChange(view(items), joined, local, library, links)
        val next = change.plan.putPlaylists.single()
        assertEquals(listOf(first, PlaylistReference("profile-4", "b"), online, second), next.entries)
        assertEquals(ProfileReview(changedPlaylists = listOf(own.name)), change.review)
        assertEquals(local.playlists, change.undo.putPlaylists)
        val again = profileChange(joined, joined, local.copy(playlists = listOf(next)), library, change.links)
        assertEquals(ProfilePlan(), again.plan)
        assertEquals(ProfileReview(), again.review)
    }

    @Test fun peerRemovesTheFirstDuplicateAndMovesTheSecond() {
        val joined = view(listOf(items[2], items[1]))
        val change = profileChange(view(items), joined, local, library, links)
        assertEquals(listOf(second, online), change.plan.putPlaylists.single().entries)
        assertEquals(1, change.review.removedItems)
        assertEquals(0, change.review.missing)
        assertEquals(local.playlists, change.undo.putPlaylists)
    }

    @Test fun collapsedTwinRetainsLocalOccurrencesThroughSongAliases() {
        val twin = ProfileView.Playlist(own.name, items.map {
            ProfileView.Item(if (it.song == "Far") "F" else it.song, "other-" + it.id)
        })
        val joined = ProfileView(aliases = mapOf("Far" to "F"), playlists = mapOf("Q" to twin))
        val collapsed = mapOf(profileRef(own.id) to "Q")
        val change = profileChange(view(items), joined, local, library, collapsed, links)
        assertEquals(ProfileReview(), change.review)
        assertEquals(ProfilePlan(), change.plan)
        assertEquals(collapsed, change.links)
    }

    @Test fun recipientKeepsMissingRowsUntilAPlayableCopyArrives() {
        val joined = view(items)
        val empty = BackupBundle(2)
        val received = profileChange(ProfileView(), joined, empty, library, emptyMap())
        val playlist = received.plan.putPlaylists.single()
        assertEquals(2, received.review.missing)
        assertEquals(listOf("unresolved:profile:Far", "unresolved:profile:Y", "unresolved:profile:Far"), playlist.trackIds)
        assertEquals(setOf(playlist.id), received.undo.dropPlaylists)
        val applied = empty.copy(playlists = listOf(playlist))
        val again = profileChange(joined, joined, applied, library, received.links)
        assertEquals(ProfileReview(), again.review)
        assertEquals(ProfilePlan(), again.plan)

        val found = joined.copy(songs = joined.songs + ("Y" to ProfileView.Song(listOf(library.size))),
            likes = mapOf("Y" to listOf("like")))
        val resolved = profileChange(found, found, applied, library, received.links,
            playlistLibrary = library + track("youtube:here"))
        val updated = resolved.plan.putPlaylists.single()
        assertEquals(playlist.entries[1].copy(trackId = "youtube:here", issue = ""), updated.entries[1])
        assertTrue(resolved.plan.like.isEmpty())
        assertEquals(0, resolved.review.missing)
        assertEquals(applied.playlists, resolved.undo.putPlaylists)
        val signedOut = profileChange(joined, joined, empty.copy(playlists = listOf(updated)), library, received.links)
        assertEquals(ProfilePlan(), signedOut.plan)
        assertEquals(ProfileReview(), signedOut.review)
    }

    @Test
    fun restoringOneWriterUnderAnotherFileIdDoesNotMultiplyItsPlays() {
        val original = requireNotNull(snapshot.history)
        val copy = original.copy(tracks = mapOf("b" to stat.copy(id = "b")))
        val restored = mergeProfileHistory(original, copy)
        assertEquals(3, restored.totalPlays)
        assertEquals(300L, restored.totalListeningMs)
        assertEquals(restored, mergeProfileHistory(restored, copy))
    }

    @Test
    fun aPlaylistDeletedElsewhereIsRemovedAndKeptForUndo() {
        val change = profileChange(before, before.copy(playlists = emptyMap()), snapshot, library, links)
        assertEquals(setOf("p"), change.plan.dropPlaylists)
        assertEquals(listOf("Morning"), change.review.removedPlaylists)
        assertEquals(listOf(own), change.undo.putPlaylists)
        assertTrue(change.links.isEmpty())
    }
}
