package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibrarySourceFilter
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.allowsLocalDraw
import app.dazzit.player.ui.screens.canAcceptDraw
import app.dazzit.player.ui.screens.localDrawCatalog
import app.dazzit.player.ui.screens.visibleLibrarySource
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryDrawTest {
    private val one = LibraryTrack("local1", "Example", "Test", "", LocalCodec.FLAC,
        AudioFormat(48000, 16, 2), 1000L, 500, Uri.parse("content://fixture/1"))

    @Test fun requiresCurrentUniqueAvailableLocalEntry() {
        val other = one.copy(uri = Uri.parse("content://fixture/2"))
        val blocked = listOf(one.copy(id = "tone", isReferenceTone = true),
            one.copy(id = "peer:1"), one.copy(id = "hidden"), one.copy(id = "remote", videoId = "test"),
            one.copy(id = "sp_1"), one.copy(id = "unavailable", streamUnavailable = true))
        val all = blocked + one
        check(localDrawCatalog(all, (all + one).asSequence(), setOf("hidden")) == listOf(one))
        check(localDrawCatalog(all, sequenceOf(other), emptySet()).isEmpty())
        check(localDrawCatalog(all + other, sequenceOf(one), emptySet()).isEmpty())
        check(localDrawCatalog(emptyList(), sequenceOf(one), emptySet()).isEmpty())
    }

    @Test fun mixedViewSkipsCurrentQueueAndPriorPreviews() {
        val next = one.copy(id = "local2")
        val seen = one.copy(id = "local3")
        val fresh = one.copy(id = "local4")
        val filteredOut = one.copy(id = "filtered")
        val online = one.copy(id = "stream", videoId = "example")
        val all = listOf(one, next, seen, fresh, filteredOut, online)
        val filtered = all - filteredOut
        check(allowsLocalDraw(HomeFeedMode.MIXED, LibrarySourceFilter.ALL))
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
            check(local == LibrarySourceFilter.LOCAL && allowsLocalDraw(HomeFeedMode.LOCAL, local))
            check(visibleLibrarySource(HomeFeedMode.MIXED, saved) == saved)
        }
    }

    @Test fun onlineViewsDoNotUseTheLocalCatalog() {
        check(!allowsLocalDraw(HomeFeedMode.ONLINE, LibrarySourceFilter.ALL))
        check(!allowsLocalDraw(HomeFeedMode.MIXED, LibrarySourceFilter.SPOTIFY))
        check(allowsLocalDraw(HomeFeedMode.MIXED, LibrarySourceFilter.LOCAL))
    }
}
