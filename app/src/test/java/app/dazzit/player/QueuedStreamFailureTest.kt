package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.stream.StreamFailureAction
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.PlaybackQueue
import app.dazzit.player.ui.QueueConsumption
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QueuedStreamFailureTest {
    private val a = LibraryTrack("a", "A", "Test", "", LocalCodec.OPUS, AudioFormat(48000, 16, 2),
        60000L, 160, videoId = "aaaaaaaaaaa")
    private val b = a.copy(id = "b", videoId = "bbbbbbbbbbb")
    private val c = a.copy(id = "c", videoId = "ccccccccccc")

    private fun queueState(items: List<LibraryTrack>) = MutableStateFlow(
        DazzitUiState(queue = items, upNextQueue = items, smartDjUpcoming = items),
    )

    @Test fun queuedStreamRecoversAfterTransientFailureButSuccessConsumesOneOccurrence() {
        for (reason in listOf(null, StreamFailureAction.SIGN_IN_REQUIRED,
            StreamFailureAction.UNKNOWN, StreamFailureAction.NO_PLAYABLE_STREAM)) {
            val items = listOf(a, a, b)
            val flow = queueState(items)
            val queue = PlaybackQueue(flow)
            var take: QueueConsumption? = null
            assertEquals(a, queue.advance(false, SmartSessionMemory()) { take = it }?.track)
            assertEquals(listOf(a, b), flow.value.upNextQueue)
            flow.value = flow.value.copy(positionMs = 111L)
            queue.onStreamFailure(a, take, reason)
            assertEquals(items, flow.value.upNextQueue)
            assertEquals(items, flow.value.smartDjUpcoming)
            assertEquals(111L, flow.value.positionMs)
            assertEquals(a, queue.advance(true, SmartSessionMemory())?.track)
            assertEquals(listOf(a, b), flow.value.upNextQueue)
        }
    }

    @Test fun pickingAMiddleRowRestoresTheWholeOrderIncludingTheSkippedPrefix() {
        val items = listOf(a, b, c)
        val flow = queueState(items)
        val queue = PlaybackQueue(flow)
        var take: QueueConsumption? = null
        assertEquals(b, queue.take(1) { take = it })
        assertEquals(listOf(c), flow.value.upNextQueue)
        queue.onStreamFailure(b, take, StreamFailureAction.NO_PLAYABLE_STREAM)
        assertEquals(items, flow.value.upNextQueue)
        assertEquals(items, flow.value.smartDjUpcoming)
    }

    @Test fun concurrentEditsAndExplicitEmptyClearWinOverFailure() {
        val flow = queueState(listOf(a, b, c))
        val queue = PlaybackQueue(flow)
        var take: QueueConsumption? = null
        queue.take(0) { take = it }
        queue.moveUpNext(1, 0)
        queue.onStreamFailure(a, take)
        assertEquals(listOf(c, b), flow.value.upNextQueue)
        assertEquals(listOf(c, b), flow.value.smartDjUpcoming)
        queue.take(1) { take = it }
        queue.clearUpNext()
        queue.onStreamFailure(b, take)
        assertTrue(flow.value.upNextQueue.isEmpty())
        assertTrue(flow.value.smartDjUpcoming.isEmpty())
    }

    @Test fun confirmedUnavailableRemovesAliasesFromAllQueueViewsWithoutRestoring() {
        val flow = queueState(listOf(a, b, a.copy(id = "alias"), c))
        val queue = PlaybackQueue(flow)
        var take: QueueConsumption? = null
        queue.advance(true, SmartSessionMemory()) { take = it }
        queue.onStreamFailure(a, take, StreamFailureAction.TRACK_UNAVAILABLE)
        assertEquals(listOf(b, c), flow.value.queue)
        assertEquals(listOf(b, c), flow.value.upNextQueue)
        assertEquals(listOf(b, c), flow.value.smartDjUpcoming)
    }
}
