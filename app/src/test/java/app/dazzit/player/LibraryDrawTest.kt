package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibrarySourceFilter
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.DrawHandle
import app.dazzit.player.ui.screens.DrawTint
import app.dazzit.player.ui.screens.drawBatch
import app.dazzit.player.ui.screens.firstLight
import app.dazzit.player.ui.screens.canAcceptDraw
import app.dazzit.player.ui.screens.drawChoices
import app.dazzit.player.ui.screens.drawKey
import app.dazzit.player.ui.screens.drawTier
import app.dazzit.player.ui.screens.localDrawCatalog
import app.dazzit.player.ui.screens.stopDrawPreview
import app.dazzit.player.ui.screens.visibleLibrarySource
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryDrawTest {
    private val one = LibraryTrack("local1", "Example", "Test", "", LocalCodec.FLAC,
        AudioFormat(48000, 16, 2), 1000L, 500, Uri.parse("content://media/external/audio/media/1"))

    @Test fun drawUsesDisjointPlayGroupsWithLikesFirst() {
        val pool = List(9) { one.copy(id = "$it") }
        val plays = listOf(0, 1, 2, 3, 9, 10, 33, 10).mapIndexed { i, n -> "$i" to n }.toMap()
        fun line(index: Int) = drawTier(pool[index], pool, plays, setOf("7")).line
        check(line(7) == "Liked  1 in 9")
        check(line(5) == "Heavy rotation  2 in 9" && line(6) == line(5))
        check(line(3) == "Regular  2 in 9" && line(4) == line(3))
        check(line(1) == "Deep cut  2 in 9" && line(2) == line(1))
        check(line(0) == "Not played yet  2 in 9" && line(8) == line(0))
    }

    @Test fun drawTintUsesUnroundedShareOfEligibleSongs() {
        val pool = List(100) { one.copy(id = "$it") }
        fun tier(count: Int) = drawTier(pool.first(), pool, emptyMap(), pool.take(count).map { it.id }.toSet())
        check(tier(2).tint == DrawTint.Gold)
        check(tier(3).tint == DrawTint.Violet && tier(10).tint == DrawTint.Violet)
        check(tier(11).tint == DrawTint.Blue && tier(35).tint == DrawTint.Blue)
        check(tier(36).tint == DrawTint.Accent)
        check(tier(99).line == "Liked  99 in 100")
        check(tier(100).line == "Liked")
        val remaining = pool.take(12)
        check(drawTier(remaining.first(), remaining, mapOf("0" to 2, "12" to 1), emptySet()).line ==
            "Deep cut  1 in 12")
    }

    @Test fun tierLinesHaveNoDividersAndLightNeverOverstatesThePick() {
        val pool = List(100) { one.copy(id = "$it") }
        for (count in listOf(1, 4, 20, 40, 100)) {
            val tier = drawTier(pool.first(), pool, emptyMap(), pool.take(count).map { it.id }.toSet())
            check(tier.line.none { it in "·•/" })
            check(firstLight(tier.tint, false) == tier.tint)
            val hint = firstLight(tier.tint, true)
            check(hint.ordinal >= tier.tint.ordinal)
            check(hint.ordinal - tier.tint.ordinal <= 1)
        }
        check(firstLight(DrawTint.Gold, true) == DrawTint.Violet)
        check(firstLight(DrawTint.Accent, true) == DrawTint.Accent)
    }

    private class Handles {
        var accepted = 0
        var cancelled = 0
        var closed = 0
        fun pick(ids: List<UInt>, position: Int) = DrawHandle(ids[position],
            accept = { accepted++; it }, cancel = { cancelled++ }, close = { closed++ })
    }

    @Test fun tenPicksHaveDistinctIdsAndOnlyFillTheShortfallFromTheQueue() {
        val library = List(15) { one.copy(id = "$it") }
        val queued = library.take(6)
        val eligible = localDrawCatalog(library, (library + library).asSequence(), setOf("6"),
            activeId = "7", seen = setOf("8"))
        val handles = Handles()
        val picks = drawBatch(eligible, queued.map { it.id }.toSet(), 10,
            emptyMap(), emptySet(), handles::pick)
        check(picks.map { it.track.id }.toSet().size == 10)
        check(picks.take(6).all { !it.queued && it.track.id.toInt() >= 9 })
        check(picks.drop(6).all { it.queued && it.track in queued })
        check(picks.first().handle.finish(true))
        picks.forEach { it.handle.finish(false) }
        picks.forEach { check(!it.handle.finish(true)) }
        check(handles.accepted == 1 && handles.cancelled == 9 && handles.closed == 10)
    }

    @Test fun smallAndAlreadyQueuedLibrariesStayFinite() {
        val handles = Handles()
        val library = List(3) { one.copy(id = "$it") }
        val picks = drawBatch(library + library, setOf("0", "1", "2"), 10,
            emptyMap(), emptySet(), handles::pick)
        check(picks.all { it.queued } && picks.map { it.track }.toSet() == library.toSet())
        picks.forEach { check(it.handle.finish(true)) }
        check(handles.closed == 3 && handles.cancelled == 0)
        val single = drawBatch(library, setOf("0", "1"), 1, emptyMap(), emptySet(), handles::pick).single()
        check(single.track.id == "2")
        single.handle.finish(false)
        check(handles.closed == 4 && handles.cancelled == 1)
    }

    @Test fun incompleteBatchAndInvalidNativeIdCancelEvenTheLastHandle() {
        val handles = Handles()
        val library = List(4) { one.copy(id = "$it") }
        val failed = drawBatch(library, emptySet(), 10, emptyMap(), emptySet()) { ids, pos ->
            if (ids.size == 2) handles.pick(listOf(0u), 0) else handles.pick(ids, pos)
        }
        check(failed.isEmpty())
        check(handles.cancelled == 3 && handles.closed == 3 && handles.accepted == 0)
        var closed = 0
        val refused = DrawHandle(1u, { null }, { error("Already consumed") }, { closed++ })
        check(!refused.finish(true))
        refused.finish(false)
        check(closed == 1)
    }

    @Test fun playlistCatalogRejectsRemoteSourcesBeforeMatchingTags() {
        val library = listOf(one, one.copy(id = "byos:1"), one.copy(id = "yt:1"),
            one.copy(id = "cloud", uri = Uri.parse("content://unknown/1")),
            one.copy(id = "picker", uri = Uri.parse("content://media/picker/0/cloud/media/1")))
        check(localDrawCatalog(library, library.asSequence(), emptySet()) == listOf(one))
    }

    @Test fun requiresCurrentUniqueAvailableLocalEntry() {
        val other = one.copy(uri = Uri.parse("content://media/external/audio/media/2"))
        val blocked = listOf(one.copy(id = "tone", isReferenceTone = true),
            one.copy(id = "peer:1"), one.copy(id = "hidden"), one.copy(id = "remote", videoId = "test"),
            one.copy(id = "sp_1"), one.copy(id = "unavailable", streamUnavailable = true))
        val all = blocked + one
        check(localDrawCatalog(all, (all + one).asSequence(), setOf("hidden")) == listOf(one))
        check(localDrawCatalog(all, sequenceOf(other), emptySet()).isEmpty())
        check(localDrawCatalog(all + other, sequenceOf(one), emptySet()).isEmpty())
        check(localDrawCatalog(emptyList(), sequenceOf(one), emptySet()).isEmpty())
    }

    @Test fun viewSkipsCurrentQueueAndPriorPreviews() {
        val next = one.copy(id = "local2")
        val seen = one.copy(id = "local3")
        val fresh = one.copy(id = "local4")
        val filteredOut = one.copy(id = "filtered")
        val online = one.copy(id = "stream", videoId = "example")
        val all = listOf(one, next, seen, fresh, filteredOut, online)
        val filtered = all - filteredOut
        val choices = localDrawCatalog(all, all.asSequence(), emptySet(), one.id, listOf(next), filtered, setOf(seen.id))
        check(choices == listOf(fresh))
        val conflict = fresh.copy(uri = Uri.parse("file:///conflict"))
        check(localDrawCatalog(all + conflict, sequenceOf(fresh), emptySet(), filtered = filtered).isEmpty())
    }

    @Test fun recheckBeforeAcceptDoesNotMoveQueuedOrChangedTracks() {
        val conflict = one.copy(uri = Uri.parse("file:///replaced"))
        check(canAcceptDraw(one, listOf(one), null, emptyList(), emptySet()))
        check(!canAcceptDraw(one, listOf(one), one.id, emptyList(), emptySet()))
        check(!canAcceptDraw(one, listOf(one), null, listOf(one), emptySet()))
        check(!canAcceptDraw(one, listOf(one), null, emptyList(), setOf(one.id)))
        check(!canAcceptDraw(one, emptyList(), null, emptyList(), emptySet()))
        check(!canAcceptDraw(one, listOf(one, conflict), null, emptyList(), emptySet()))
        check(!canAcceptDraw(one, listOf(conflict), null, emptyList(), emptySet()))
    }

    @Test fun hiddenChipCannotOverrideLocalMode() {
        for (saved in LibrarySourceFilter.entries) {
            val local = visibleLibrarySource(HomeFeedMode.LOCAL, saved)
            check(local == LibrarySourceFilter.LOCAL)
            check(visibleLibrarySource(HomeFeedMode.MIXED, saved) == saved)
        }
    }

    @Test fun bookmarksFollowTheFileAndCueAcrossViews() {
        val local = one.copy(uri = Uri.parse("file:///Music/1.flac"))
        val other = one.copy(id = "other", uri = Uri.parse("content://media/external/audio/media/2"))
        val saved = setOf(local.drawKey())
        val all = listOf(local.copy(), other)
        check(drawChoices(all, saved, null) == listOf(local))
        check(drawChoices(all, saved, setOf(other.id)).isEmpty())
        check(drawChoices(all, null, setOf(other.id)) == listOf(other))
        check(drawChoices(all, emptySet(), null).isEmpty())
        check(drawChoices(listOf(other), saved, null).isEmpty())
        val changed = listOf(local.copy(uri = other.uri), local.copy(cueStartMs = 30),
            local.copy(durationMs = 900), local.copy(title = "New"))
        check(drawChoices(changed, saved, null).isEmpty())
    }

    @Test fun cleanupNeverResumesOrStopsAnotherSession() {
        val exits = mutableListOf<Boolean>()
        stopDrawPreview(null, null) { exits.add(it) }
        stopDrawPreview(1L, null) { exits.add(it) }
        stopDrawPreview(1L, 2L) { exits.add(it) }
        check(exits.isEmpty())
        stopDrawPreview(1L, 1L) { exits.add(it) }
        check(exits == listOf(false))
    }

    @Test fun drawRejectsUnknownProvidersAndDisguisedOnlineEntries() {
        val local = one.copy(uri = Uri.parse("content://com.android.externalstorage.documents/document/1"))
        val rows = listOf(one.copy(uri = Uri.parse("content://fixture/1")), local.copy(id = "yt:1"), local.copy(id = "byos:1"),
            local.copy(uri = Uri.parse("content://media/picker/0/cloud/media/1")),
            local.copy(uri = Uri.parse("https://example.invalid/file")), local)
        check(drawChoices(rows, null, null) == listOf(local))
    }
}
