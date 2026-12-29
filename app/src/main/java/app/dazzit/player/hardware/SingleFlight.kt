package app.dazzit.player.hardware

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Share only concurrent loads. No result, failed request or caller scope stays in the map. */
internal class SingleFlight<K : Any, V> {
    private val pending = ConcurrentHashMap<K, CompletableDeferred<V>>()

    suspend fun load(key: K, work: suspend () -> V): V {
        while (true) {
            currentCoroutineContext().ensureActive()
            val result = CompletableDeferred<V>()
            val running = pending.putIfAbsent(key, result)
            if (running != null) {
                try {
                    return running.await()
                } catch (_: CancellationException) {
                    // A cancelled owner must not cancel a still-visible follower.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            try {
                val value = work()
                pending.remove(key, result)
                result.complete(value)
                return value
            } catch (error: Throwable) {
                pending.remove(key, result)
                result.completeExceptionally(error)
                throw error
            }
        }
    }
}
