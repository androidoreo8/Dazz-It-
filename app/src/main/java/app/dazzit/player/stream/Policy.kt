package app.dazzit.player.stream

import java.util.Locale
import kotlin.math.abs
import kotlin.coroutines.cancellation.CancellationException

enum class Resolver { InnerTube, NewPipeExtractor }

data class StreamSettings(
    val preferred: Resolver = Resolver.InnerTube,
    val fallback: Boolean = true,
    val mixed: Boolean = false,
    val preferLocal: Boolean = true,
    val limitGb: Int = 5,
    val mode: CacheMode = CacheMode.AUTO,
) {
    fun <T : Any> resolve(attempt: (Resolver) -> T): T {
        try {
            return attempt(preferred)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!fallback) throw e
            return attempt(Resolver.entries.first { it != preferred })
        }
    }
}

private fun String.key() = lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

data class Recording(val title: String, val artist: String, val album: String, val ms: Long) {
    fun matches(other: Recording): Boolean {
        if (minOf(ms, other.ms) <= 0 || abs(ms - other.ms) > 2000) return false
        if (title.key().isEmpty() || title.key() != other.title.key()) return false
        val who = artist.removeSuffix(" - Topic").key()
        if (who in setOf("", "unknown", "unknown artist") || who != other.artist.removeSuffix(" - Topic").key()) return false
        val version = Regex("\\b(live|remix|remaster(?:ed)?|acoustic|instrumental|demo|mono|karaoke)\\b")
        return version.findAll(album.key()).map { it.value }.toList() ==
            version.findAll(other.album.key()).map { it.value }.toList()
    }
}
