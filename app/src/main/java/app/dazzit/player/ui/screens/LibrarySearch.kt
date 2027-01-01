package app.dazzit.player.ui.screens

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// LaunchedEffect cancels superseded searches. withContext discards late CPU results on return.
internal suspend fun <T> librarySearch(query: String, build: (String) -> T): T {
    if (query.isNotEmpty()) delay(150L)
    return withContext(Dispatchers.Default) { build(query) }
}
