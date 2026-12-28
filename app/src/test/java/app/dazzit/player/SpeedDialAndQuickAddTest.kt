package app.dazzit.player

import android.content.Intent
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.QuickAddOutcome
import app.dazzit.player.core.quickAddOutcome
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.SpeedDialRules
import app.dazzit.player.data.SpeedDialState
import app.dazzit.player.hardware.PlaybackShortcutRouter
import app.dazzit.player.hardware.ShortcutTarget
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.PlayerShortcuts
import app.dazzit.player.ui.screens.PlayerControls
import app.dazzit.player.ui.screens.resolveSpeedDial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpeedDialAndQuickAddTest {

    private val song = LibraryTrack(
        id = "s1", title = "Song", artist = "Band", album = "Album", codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2), durationMs = 1_000L, bitrateKbps = 0,
    )
    private val mix = CustomPlaylist(id = "p1", name = "Mix", trackIds = listOf("other"))

    private fun pin(id: String, kind: PinKind = PinKind.SONG) = SpeedDialPin(kind, id, id)

    @Test
    fun quickAddAddsOnceAndReportsWhyNot() {
        assertEquals(QuickAddOutcome.Add("p1", "Mix"), quickAddOutcome(song, listOf(mix), "p1"))
        assertEquals(
            QuickAddOutcome.Duplicate("Mix"),
            quickAddOutcome(song, listOf(mix.copy(trackIds = listOf("s1"))), "p1"),
        )
        assertEquals(QuickAddOutcome.NoTarget, quickAddOutcome(song, listOf(mix), null))
        assertEquals(QuickAddOutcome.NoTarget, quickAddOutcome(song, listOf(mix), "deleted"))
        assertEquals(QuickAddOutcome.NoTrack, quickAddOutcome(null, listOf(mix), "p1"))
        assertEquals(QuickAddOutcome.NoTrack, quickAddOutcome(song.copy(isReferenceTone = true), listOf(mix), "p1"))
        assertEquals(QuickAddOutcome.NotReady, quickAddOutcome(song, listOf(mix), "p1", ready = false))
    }

    @Test
    fun pinsSurviveEncodingAndSkipWhatCannotBeRead() {
        val pins = listOf(SpeedDialPin(PinKind.ALBUM, "album_1", "Album", "Band"), pin("s1"))
        assertEquals(pins, SpeedDialRules.decode(SpeedDialRules.encode(pins)))
        val mixed = """[{"kind":"PODCAST","id":"x","title":"y"},{"kind":"SONG","id":"a","title":"b"},
            {"kind":"SONG","id":"a","title":"again"}]"""
        assertEquals(listOf("a"), SpeedDialRules.decode(mixed).map { it.id })
        assertTrue(SpeedDialRules.decode("not json").isEmpty())
        assertTrue(SpeedDialRules.decode(null).isEmpty())
    }

    @Test
    fun theDialHoldsNineShownPins() {
        val full = SpeedDialState(pins = (1..9).map { pin("s$it") })
        assertNull(SpeedDialRules.pin(full, pin("s10"), shown = null))
        assertNull(SpeedDialRules.pin(full, pin("s10"), shown = 9))
        // A pin whose item is missing doesn't take up a place.
        assertEquals(10, SpeedDialRules.pin(full, pin("s10"), shown = 8)!!.pins.size)
        assertEquals(full, SpeedDialRules.pin(full, pin("s1"), shown = 9))
    }

    @Test
    fun quickAddPlaylistIsPinnedAndForgottenTogether() {
        val chosen = SpeedDialRules.setQuickAdd(SpeedDialState(), "p1", "Mix", shown = 0)!!
        assertEquals("p1", chosen.quickAddId)
        assertEquals("custom_playlist_p1", chosen.pins.single().id)
        assertNull(SpeedDialRules.unpin(chosen, PinKind.PLAYLIST, "custom_playlist_p1").quickAddId)
        assertEquals("p1", SpeedDialRules.unpin(chosen, PinKind.SONG, "custom_playlist_p1").quickAddId)
        assertEquals(SpeedDialState(), SpeedDialRules.playlistDeleted(chosen, "p1"))
    }

    @Test
    fun missingItemsAreHiddenButKept() {
        val item = LibraryBrowserItem(
            id = "custom_playlist_ytm_abc", title = "Synced", subtitle = "", codecLabel = "", isHiRes = false,
            durationLabel = "", bitrateLabel = "", letter = 'S', primaryTrack = song,
        )
        val pins = listOf(
            pin("gone"),
            pin("s1"),
            SpeedDialPin(PinKind.PLAYLIST, "ytm_playlist_abc", "Synced"),
            SpeedDialPin(PinKind.ALBUM, "album_missing", "Album"),
        )
        val tiles = resolveSpeedDial(pins, listOf(item), emptyList(), emptyList(), mapOf("s1" to song))
        assertEquals(listOf("s1", "ytm_playlist_abc"), tiles.map { it.pin.id })
        assertEquals(4, pins.size)
    }

    @Test
    fun addToPlaylistStaysInTheBackgroundOnlyWithAQuickAddPlaylist() {
        val ids = listOf("add_to_playlist", "queue", "like")
        val action = "dock.add_to_playlist"
        assertEquals(ShortcutTarget.QuickAdd, PlaybackShortcutRouter.resolve(action, ids, hasQuickAdd = true))
        assertEquals(
            ShortcutTarget.OpenApp("add_to_playlist"),
            PlaybackShortcutRouter.resolve(action, ids, hasQuickAdd = false),
        )
        assertFalse(PlaybackShortcutRouter.needsActivity("add_to_playlist", hasQuickAdd = true))
        assertTrue(PlaybackShortcutRouter.needsActivity("add_to_playlist", hasQuickAdd = false))
        assertTrue(PlaybackShortcutRouter.needsActivity("queue", hasQuickAdd = true))
        assertFalse(PlaybackShortcutRouter.needsActivity("like", hasQuickAdd = false))
        assertEquals("Quick add", PlaybackShortcutRouter.label("add_to_playlist", "Playlist", true))
        assertEquals("Queue", PlaybackShortcutRouter.label("queue", "Queue", true))
    }

    @Test
    fun shortcutIntentsReachTheApp() {
        val context = RuntimeEnvironment.getApplication()
        val add = PlaybackShortcutRouter.activityIntent(context, "add_to_playlist")
        assertFalse(add.filterEquals(PlaybackShortcutRouter.activityIntent(context, "queue")))

        PlayerShortcuts.playlistSheetRequest.value = false
        PlayerShortcuts.handle(add)
        assertTrue(PlayerShortcuts.playlistSheetRequest.value)
        assertFalse(add.hasExtra(PlaybackShortcutRouter.EXTRA_SHORTCUT))
        PlayerShortcuts.playlistSheetRequest.value = false

        val replayed = PlaybackShortcutRouter.activityIntent(context, "add_to_playlist")
            .addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        PlayerShortcuts.handle(replayed)
        assertFalse(PlayerShortcuts.playlistSheetRequest.value)

        PlayerControls.pending.value = null
        PlayerShortcuts.handle(PlaybackShortcutRouter.activityIntent(context, "queue"))
        assertEquals("queue", PlayerControls.pending.value)
        PlayerControls.pending.value = null
    }
}
