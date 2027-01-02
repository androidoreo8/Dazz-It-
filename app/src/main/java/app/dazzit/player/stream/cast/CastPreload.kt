package app.dazzit.player.stream.cast

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async

/** A snapshot of the phone's choice. Checking it doesn't consume or reshuffle the queue. */
internal class CastPreview<T>(val track: T, val stillCurrent: () -> Boolean)

/** Resolve once, even if the song ends during preparation or the guest request fails. */
internal class CastPreparation<V>(scope: CoroutineScope, prepare: (Job) -> V) {
    // Keep HTTP cancellation independent of the blocking worker, and alive for range requests.
    val signal = Job(scope.coroutineContext[Job])
    private val result = scope.async(Dispatchers.IO) {
        try {
            prepare(signal)
        } catch (_: IOException) {
            null
        }
    }

    init {
        signal.invokeOnCompletion { result.cancel() }
    }

    suspend fun await(): V? = result.await()
}

/** Only a matching automatic advance can take ownership of the pending stream. */
internal class CastPreload<T, V>(private val onDiscard: () -> Unit = {}) {
    private var attempted = false
    private var preview: CastPreview<T>? = null
    private var pending: CastPreparation<V>? = null
    private var advancing = false

    fun validate() {
        if (!advancing && preview?.stillCurrent?.invoke() == false) discard()
    }

    fun owns(preparation: CastPreparation<V>): Boolean {
        validate()
        return pending === preparation && preparation.signal.isActive
    }

    fun update(remainingMs: Long, peek: () -> CastPreview<T>?, start: (T) -> CastPreparation<V>): CastPreparation<V>? {
        if (attempted || remainingMs !in 1L..25_000L) return null
        attempted = true
        val choice = peek() ?: return null
        preview = choice
        return start(choice.track).also { pending = it }
    }

    fun discard() {
        val old = pending
        pending = null
        preview = null
        if (old != null) {
            old.signal.cancel()
            onDiscard()
        }
    }

    // The normal phone advance consumes the queue synchronously. Validate before it edits the tail.
    fun finish(advance: () -> Unit) {
        advancing = preview?.stillCurrent?.invoke() == true
        try {
            advance()
        } finally {
            advancing = false
            discard()
        }
    }

    fun begin(track: T): CastPreparation<V>? {
        val match = if (advancing && preview?.track == track) pending else null
        if (match != null) pending = null
        discard()
        attempted = false
        return match
    }
}
