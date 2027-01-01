package app.dazzit.player.stream

import java.util.Locale
import kotlin.math.abs
import kotlin.coroutines.cancellation.CancellationException

enum class Resolver {
    InnerTube, InnerTubeAlt,
    /** The separate YouTube add-on app. It goes first whenever it is installed, so it is never a [CHOICES] entry. */
    AddOn;

    companion object { val CHOICES = listOf(InnerTube, InnerTubeAlt) }
}

const val DEFAULT_STREAM_BUFFER_SECONDS = 15
const val MIN_STREAM_BUFFER_SECONDS = 5
const val MAX_STREAM_BUFFER_SECONDS = 60
const val UNLIMITED_STREAM_CACHE_MB = -1

data class StreamSettings(
    val preferred: Resolver = Resolver.InnerTube,
    val fallback: Boolean = true,
    val mixed: Boolean = false,
    val preferLocal: Boolean = true,
    val limitGb: Int = 5,
    val limitMb: Int = limitGb * 1000,
    val mode: CacheMode = CacheMode.AUTO,
    val bufferSeconds: Int = DEFAULT_STREAM_BUFFER_SECONDS,
) {
    fun clampedBufferSeconds(): Int =
        bufferSeconds.coerceIn(MIN_STREAM_BUFFER_SECONDS, MAX_STREAM_BUFFER_SECONDS)

    fun isUnlimitedCache(): Boolean = limitMb < 0

    fun formattedCacheLimit(): String = when {
        limitMb < 0 -> "∞ Unlimited"
        limitMb >= 1000 && limitMb % 1000 == 0 -> "${limitMb / 1000} GB"
        limitMb >= 1000 -> String.format(Locale.US, "%.1f GB (%d MB)", limitMb / 1000f, limitMb)
        else -> "$limitMb MB"
    }

    fun <T : Any> resolve(addOn: Boolean = false, attempt: (Resolver) -> T): T {
        if (!addOn) return resolveOwn(attempt)
        try {
            return attempt(Resolver.AddOn)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!fallback || isConnectionTrouble(e)) throw e
            try {
                return resolveOwn(attempt)
            } catch (own: CancellationException) {
                throw own
            } catch (_: Exception) {
                // The add-on's answer says more about the song than our own refused request.
                throw e
            }
        }
    }

    private fun <T : Any> resolveOwn(attempt: (Resolver) -> T): T {
        try {
            return attempt(preferred)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Typed explicit refusals (direct or wrapped) are terminal on every
            // path: never retry through the other resolver. Transient and
            // format failures may still fall back.
            if (!fallback || e.isTerminalProviderRefusal()) throw e
            try {
                return attempt(Resolver.CHOICES.first { it != preferred })
            } catch (fallbackError: Exception) {
                if (fallbackError is CancellationException) throw fallbackError
                // A sign-in refusal from the authorized primary path is the
                // actionable cause; don't mask it with a generic fallback error.
                if (streamFailureAction(e) == StreamFailureAction.SIGN_IN_REQUIRED) throw e
                if (fallbackError.isTerminalProviderRefusal()) throw fallbackError
                if (!isConnectionTrouble(e)) throw fallbackError
                throw e
            }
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
