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

/** One private preparation per playing song. No receiver URL exists until the phone commits. */
internal class CastPreload<T, V> {
    private var attempted = false
    private var preview: CastPreview<T>? = null
    private var pending: CastPreparation<V>? = null
    private var advancing = false

    fun validate() {
        if (preview?.stillCurrent?.invoke() == false) discard()
    }

    fun update(remainingMs: Long, peek: () -> CastPreview<T>?, start: (T) -> CastPreparation<V>) {
        if (attempted || remainingMs !in 1L..25_000L) return
        attempted = true
        val choice = peek() ?: return
        preview = choice
        pending = start(choice.track)
    }

    fun discard() {
        pending?.signal?.cancel()
        pending = null
        preview = null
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
