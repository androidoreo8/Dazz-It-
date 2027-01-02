package app.dazzit.player.ui.screens

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LibrarySearchTest {
    @Test fun cancelDuringDebounceAndClearImmediately() = runBlocking {
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            librarySearch("old") { error("Superseded query ran") }
        }
        old.cancelAndJoin()
        assertEquals("", librarySearch("") { it })
    }

    @Test fun oldWorkerCannotPublishAfterNewSearch() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val published = mutableListOf<String>()
        val old = launch {
            published += librarySearch("old") {
                started.complete(Unit)
                runBlocking { release.await() }
                it
            }
        }
        withTimeout(5000) { started.await() }
        old.cancel()
        release.complete(Unit)
        published += librarySearch("new") { it }
        old.join()
        assertEquals(listOf("new"), published)
    }
}
