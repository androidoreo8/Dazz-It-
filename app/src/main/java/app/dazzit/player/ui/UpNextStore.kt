package app.dazzit.player.ui

import app.dazzit.player.data.PersistedPlaybackCheckpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Keeps the queue the listener built, so it survives Android closing the app. */
internal class UpNextStore(private val file: File, private val checkpoints: PlaybackCheckpoints) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun save(tracks: List<LibraryTrack>) = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) {
            file.delete()
            return@withContext
        }
        val saved = tracks.asSequence().filter(checkpoints::canRestore).take(MAX_TRACKS)
            .map { checkpoints.snapshot(it, 0L, it.durationMs) }.toList()
        val temp = File(file.path + ".tmp")
        temp.writeText(json.encodeToString(saved))
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    suspend fun load(): List<LibraryTrack> = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext emptyList()
        runCatching { json.decodeFromString<List<PersistedPlaybackCheckpoint>>(file.readText()) }
            .getOrDefault(emptyList()).mapNotNull { checkpoints.restore(it)?.first }
    }

    private companion object {
        const val MAX_TRACKS = 1000
    }
}
