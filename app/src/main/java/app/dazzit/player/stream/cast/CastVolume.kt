package app.dazzit.player.stream.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main thread. Only the UPnP reads and writes suspend on the serial command lane. */
internal class CastVolume(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val read: suspend () -> Int?,
    private val write: suspend (Int) -> Unit,
    private val display: (Int?) -> Unit,
    private val failed: () -> Unit,
) {
    private var confirmed: Int? = null
    private var requested: Int? = null
    private var nextSend = 0L
    private var job: Job? = null
    private val steps = mutableListOf<Int>()
    private var feedback: (Int) -> Unit = {}

    suspend fun refresh() {
        val before = job
        if (requested != null) return
        val level = reading() ?: return
        if (before === job) {
            confirmed = level
            display(level)
        }
    }

    fun adjust(step: Int, onLevel: (Int) -> Unit) {
        val base = requested ?: confirmed ?: return
        feedback = onLevel
        val level = (base + step).coerceIn(0, 100)
        if (requested != null && steps.isEmpty()) return set(level, onLevel)

        // Give immediate feedback, but never send a key change based on a stale poll.
        requested = level
        display(level)
        feedback(level)
        steps += step
        if (steps.size > 1) return
        job = scope.launch {
            val live = reading()
            if (live != null) confirmed = live
            val target = live?.let { steps.fold(it) { value, delta -> (value + delta).coerceIn(0, 100) } }
            steps.clear()
            if (target == null) {
                settle(confirmed)
                failed()
                return@launch
            }
            if (requested != target) {
                requested = target
                display(target)
                feedback(target)
            }
            send(target)
        }
    }

    fun set(percent: Int, onLevel: (Int) -> Unit = {}) {
        steps.clear()
        job?.cancel()
        feedback = onLevel
        val level = percent.coerceIn(0, 100)
        requested = level
        display(level)
        feedback(level)
        job = scope.launch { send(level) }
    }

    private suspend fun send(level: Int) {
        // Replacing a pending write keeps its deadline, so dragging sends live changes.
        delay(nextSend - now())
        nextSend = now() + 60L
        val sent = try {
            write(level)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (sent) delay(650L)
        val actual = reading()
        settle(actual ?: confirmed)
        if (!sent || actual == null) failed()
    }

    private suspend fun reading(): Int? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun settle(actual: Int?) {
        confirmed = actual
        display(actual)
        if (actual != null && actual != requested) feedback(actual)
        requested = null
        feedback = {}
    }

    fun close() {
        job?.cancel()
    }
}
