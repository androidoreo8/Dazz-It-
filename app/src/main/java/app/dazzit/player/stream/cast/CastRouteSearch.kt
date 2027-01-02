package app.dazzit.player.stream.cast

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** The picker can outlive a dynamic route. Keep discovery active through session startup. */
internal suspend fun <R : Any, T> withCastRoute(
    listen: (refresh: () -> Unit) -> (() -> Unit),
    find: () -> R?,
    timeoutMs: Long = 10_000,
    connect: suspend (R) -> T,
): T {
    val found = CompletableDeferred<R>()
    fun refresh() {
        if (!found.isCompleted) find()?.let { found.complete(it) }
    }
    val remove = listen(::refresh)
    try {
        refresh()
        val route = checkNotNull(withTimeoutOrNull(timeoutMs) { found.await() })
        return connect(route)
    } finally {
        remove()
    }
}
