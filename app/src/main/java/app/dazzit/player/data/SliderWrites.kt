package app.dazzit.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** While one slider value is saving, combine further changes into the last position.
 * Pending writes drain non-cancellably so teardown cannot drop the final slider value. */
internal class SliderWrites<T>(private val persist: suspend (T) -> Unit) {
    private val writer = Mutex()
    private val stateLock = Any()
    private var latest: Any? = EMPTY
    private var draining = false

    suspend fun save(value: T) {
        val becomeDrainer = synchronized(stateLock) {
            latest = value
            if (!draining) {
                draining = true
                true
            } else {
                false
            }
        }
        if (becomeDrainer) {
            withContext(NonCancellable) {
                writer.withLock { drainLoop() }
            }
        } else {
            writer.withLock {
                val retry = synchronized(stateLock) {
                    if (!draining && latest !== EMPTY) {
                        draining = true
                        true
                    } else {
                        false
                    }
                }
                if (retry) {
                    withContext(NonCancellable) { drainLoop() }
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun drainLoop() {
        var completedNormally = false
        var lastError: Throwable? = null
        try {
            while (true) {
                val next = synchronized(stateLock) {
                    if (latest === EMPTY) {
                        draining = false
                        completedNormally = true
                        EMPTY
                    } else {
                        val v = latest
                        latest = EMPTY
                        v
                    }
                }
                if (next === EMPTY) break
                val value = next as T
                try {
                    persist(value)
                    lastError = null
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    val superseded = synchronized(stateLock) { latest !== EMPTY }
                    if (!superseded) {
                        try {
                            persist(value)
                            lastError = null
                        } catch (retryErr: Throwable) {
                            if (retryErr is CancellationException) throw retryErr
                            lastError = retryErr
                        }
                    }
                }
            }
        } finally {
            if (!completedNormally) {
                synchronized(stateLock) { draining = false }
            }
        }
        lastError?.let { throw it }
    }

    private companion object {
        val EMPTY = Any()
    }
}
