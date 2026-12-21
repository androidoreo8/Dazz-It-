package app.dazzit.player.hardware

import app.dazzit.player.ui.LibraryTrack
import java.util.Locale

data class DuplicateDownloadMatch(
    val existingTrack: LibraryTrack,
    val reason: String,
)

/**
 * Checks whether a candidate track has already been downloaded into the local library
 * before starting a network transfer.
 */
object DuplicateDownloadGuard {
    private val NOISE_BRACKETS_REGEX = Regex("\\s*[(\\[](official|audio|video|lyrics?|mv|hd|4k|flac|hi-?res|remaster(ed)?|explicit|clean|single|album version)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

    fun normalizeToken(raw: String): String {
        val stripped = NOISE_BRACKETS_REGEX.replace(raw, "")
        return NON_ALNUM_REGEX.replace(stripped.lowercase(Locale.US), " ").trim()
    }

    fun findDuplicate(
        candidate: LibraryTrack,
        downloadedTracks: List<LibraryTrack>,
        libraryTracks: List<LibraryTrack>,
    ): DuplicateDownloadMatch? {
        val candVideoId = candidate.videoId?.trim()?.takeIf { it.isNotEmpty() }
        val candTitle = normalizeToken(candidate.title)
        val candArtist = normalizeToken(candidate.artist)
        val combinedPool = downloadedTracks + libraryTracks.filter { tr ->
            tr.videoId == null || tr.uri != null && tr.uri.scheme == "file" || tr.uri?.authority?.contains("externalstorage") == true
        }

        if (candVideoId != null) {
            val videoMatch = downloadedTracks.firstOrNull { existing ->
                !existing.isReferenceTone && existing.videoId == candVideoId
            }
            if (videoMatch != null) {
                return DuplicateDownloadMatch(
                    existingTrack = videoMatch,
                    reason = "Already downloaded (same track ID)",
                )
            }
        }

        if (candTitle.isNotEmpty()) {
            val metaMatch = combinedPool.firstOrNull { existing ->
                if (existing.isReferenceTone || existing.id == candidate.id) return@firstOrNull false
                val existingTitle = normalizeToken(existing.title)
                if (existingTitle != candTitle) return@firstOrNull false
                val existingArtist = normalizeToken(existing.artist)
                candArtist.isEmpty() || existingArtist.isEmpty() ||
                    candArtist == existingArtist ||
                    candArtist.contains(existingArtist) ||
                    existingArtist.contains(candArtist)
            }
            if (metaMatch != null) {
                return DuplicateDownloadMatch(
                    existingTrack = metaMatch,
                    reason = "Already in library (${metaMatch.title})",
                )
            }
        }
        return null
    }
}
