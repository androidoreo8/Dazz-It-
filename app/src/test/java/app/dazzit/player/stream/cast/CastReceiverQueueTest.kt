package app.dazzit.player.stream.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastReceiverQueueTest {
    private class Tv : CastQueueRemote {
        val appended = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var reject: (() -> Unit)? = null
        override fun append(current: String, url: String, metadata: CastMetadata, rejected: () -> Unit) {
            appended += url
            reject = rejected
        }
        override fun remove(url: String) { removed += url }
    }

    private class Phone(val scope: CoroutineScope, val choice: String = "B") {
        val tv = Tv()
        val queue = CastReceiverQueue(tv)
        val preload = CastPreload<String, String>(queue::discard)
        var valid = true
        val prepared = checkNotNull(preload.update(24_000, { CastPreview(choice) { valid } }) {
            CastPreparation(scope) { "private-next" }
        })
        var loads = 0
        var advances = 0
        var playing: Job? = null

        suspend fun ready() {
            val url = prepared.await() ?: return
            if (preload.owns(prepared)) {
                queue.offer("private-current", prepared.signal, url,
                    CastMetadata(choice, "", "", "audio/mpeg", 100, 40_000))
            }
        }

        fun finish() {
            preload.finish {
                advances++
                valid = false // Consuming the phone queue changes its revision.
                preload.validate()
                val taken = checkNotNull(preload.begin(choice))
                playing = taken.signal
                if (queue.take(taken.signal) == null) loads++
            }
        }

        fun status(url: String) {
            if (queue.matches(url)) queue.advance(::finish)
        }
    }

    @Test fun currentUrlAloneAdoptsOnceAcrossCallbackAndPoll() = runBlocking {
        val phone = Phone(this)
        phone.ready()
        assertEquals(listOf("private-next"), phone.tv.appended)
        phone.status("private-current")
        assertTrue(phone.queue.waitingForNext(100, loading = true))
        assertEquals(0, phone.advances)
        repeat(3) { phone.status("private-next") }
        assertEquals(1, phone.advances)
        assertEquals(0, phone.loads)
        assertTrue(phone.tv.removed.isEmpty())
        assertTrue(phone.playing === phone.prepared.signal && phone.prepared.signal.isActive)
        phone.prepared.signal.cancel()
    }

    @Test fun reorderOrSleepAfterAppendRevokesEvenBeforeInsertReturns() = runBlocking {
        val phone = Phone(this)
        phone.ready()
        phone.valid = false
        phone.preload.validate()
        phone.tv.reject!!.invoke()
        assertTrue(phone.queue.wasDiscarded("private-current", "private-next"))
        assertFalse(phone.queue.wasDiscarded("replacement", "private-next"))
        phone.status("private-next")
        assertEquals(listOf("private-next"), phone.tv.removed)
        assertFalse(phone.prepared.signal.isActive)
        assertEquals(0, phone.advances)
    }

    @Test fun manualSkipCannotClaimEvenTheSamePreparedSong() = runBlocking {
        val phone = Phone(this)
        phone.ready()
        assertNull(phone.preload.begin("B"))
        phone.status("private-next")
        assertFalse(phone.prepared.signal.isActive)
        assertEquals(listOf("private-next"), phone.tv.removed)
        assertEquals(0, phone.advances)
    }

    @Test fun skipBeforePublicationStopsLateWorker() = runBlocking {
        val phone = Phone(this)
        phone.prepared.await()
        assertNull(phone.preload.begin("C"))
        assertFalse(phone.preload.owns(phone.prepared))
        assertTrue(phone.tv.appended.isEmpty())
    }

    @Test fun rejectedAppendUsesPreparedPhoneLoadWithoutAnotherWait() = runBlocking {
        val phone = Phone(this)
        phone.ready()
        phone.tv.reject!!.invoke()
        assertFalse(phone.queue.waitingForNext(100, loading = false))
        phone.finish()
        assertEquals(1, phone.advances)
        assertEquals(1, phone.loads)
        assertTrue(phone.playing === phone.prepared.signal)
        phone.prepared.signal.cancel()
    }

    @Test fun disconnectDuringPromotionCannotResurrectTheStream() = runBlocking {
        val phone = Phone(this)
        phone.ready()
        phone.queue.advance { phone.preload.discard() }
        phone.status("private-next")
        assertNull(phone.queue.take(phone.prepared.signal))
        assertFalse(phone.prepared.signal.isActive)
        assertEquals(0, phone.advances)
    }

    @Test fun repeatOneUsesANewUrlForTheSameTrack() = runBlocking {
        val phone = Phone(this, choice = "A")
        phone.ready()
        phone.status("private-current")
        assertEquals(0, phone.advances)
        repeat(2) { phone.status("private-next") }
        assertEquals(1, phone.advances)
        assertEquals(0, phone.loads)
        phone.prepared.signal.cancel()
    }

    @Test fun receiverThatNeverAdvancesFallsBackOnce() = runBlocking {
        val phone = Phone(this)
        phone.ready()
        assertTrue(phone.queue.waitingForNext(0, loading = false))
        assertFalse(phone.queue.waitingForNext(1_001, loading = false))
        phone.finish()
        phone.status("private-next")
        assertEquals(1, phone.advances)
        assertEquals(1, phone.loads)
        phone.prepared.signal.cancel()
    }
}
