package app.dazzit.player.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.ArtistSplitter
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class DetailFailure { OFFLINE, FAILED }

/** Online results for one page. Null [tracks] means they are still loading. */
internal data class DetailCatalogue(val tracks: List<LibraryTrack>?, val failure: DetailFailure? = null) {
    val loading: Boolean get() = tracks == null
}

/**
 * Keeps one page's online results for as long as the page is on the back stack, so Back from a
 * deeper page or a rotation shows the same rows at the same place without loading again.
 */
internal class DetailPageModel : ViewModel() {
    var catalogue by mutableStateOf(DetailCatalogue(null))
        private set
    private var key: Any? = null
    private var job: Job? = null
    private var fetch: (suspend () -> DetailCatalogue)? = null

    fun load(next: Any, load: suspend () -> DetailCatalogue) {
        if (key == next) return
        key = next
        fetch = load
        start()
    }

    fun retry() {
        if (key != null) start()
    }

    /** Local mode holds no online results. */
    fun clear() {
        job?.cancel()
        key = null
        fetch = null
        catalogue = DetailCatalogue(emptyList())
    }

    private fun start() {
        val load = fetch ?: return
        job?.cancel()
        catalogue = DetailCatalogue(null)
        job = viewModelScope.launch { catalogue = load() }
    }
}

internal enum class DetailStatus { READY, LOADING, OFFLINE, FAILED, EMPTY }

/** Songs already at hand are always shown, whatever happened online. */
internal fun detailStatus(loading: Boolean, failure: DetailFailure?, hasTracks: Boolean): DetailStatus = when {
    hasTracks -> DetailStatus.READY
    loading -> DetailStatus.LOADING
    failure == DetailFailure.OFFLINE -> DetailStatus.OFFLINE
    failure == DetailFailure.FAILED -> DetailStatus.FAILED
    else -> DetailStatus.EMPTY
}

internal fun songCount(count: Int): String = if (count == 1) "1 song" else "$count songs"

/** Total running time, or blank when any song's length is unknown. */
internal fun detailLength(durationsMs: List<Long>): String {
    if (durationsMs.isEmpty() || durationsMs.any { it <= 0L }) return ""
    val minutes = durationsMs.sum() / 60_000L
    return when {
        minutes < 1L -> "under 1 min"
        minutes < 60L -> "$minutes min"
        minutes % 60L == 0L -> "${minutes / 60L} hr"
        else -> "${minutes / 60L} hr ${minutes % 60L} min"
    }
}

internal fun detailMeta(vararg parts: String): String = parts.filter { it.isNotBlank() }.joinToString(" · ")

/** The year most songs are tagged with, the earliest on a tie, or blank when none are tagged. */
internal fun releaseYear(releaseDates: List<String>): String = releaseDates
    .mapNotNull { date -> date.trim().take(4).toIntOrNull()?.takeIf { it in 1000..2999 } }
    .groupingBy { it }
    .eachCount()
    .entries
    .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
    .firstOrNull()?.key?.toString().orEmpty()

internal data class AlbumPageTracks(val tracks: List<LibraryTrack>, val isAlbum: Boolean)

/**
 * The songs known to be on this release: library songs plus online songs naming the same album and
 * artist. A search that names neither is returned as search results, never counted as the album.
 */
internal fun albumPageTracks(
    local: List<LibraryTrack>,
    remote: List<LibraryTrack>,
    albumTitle: String,
    artistName: String,
): AlbumPageTracks {
    val title = albumTitle.trim()
    val artist = artistName.trim()
    val matching = remote.filter { track ->
        track.album.trim().equals(title, ignoreCase = true) &&
            (artist.isEmpty() || track.artist.contains(artist, ignoreCase = true) ||
                track.albumArtist.contains(artist, ignoreCase = true))
    }
    val album = (local + matching).distinctBy { it.videoId ?: it.id }
    return if (album.isNotEmpty()) AlbumPageTracks(album, true)
    else AlbumPageTracks(remote.distinctBy { it.videoId ?: it.id }, false)
}

/** A search also returns other people's songs. Keep the artist's own unless none carry the name. */
internal fun artistPageTracks(remote: List<LibraryTrack>, artistName: String): List<LibraryTrack> {
    val names = ArtistSplitter.split(artistName).map { it.lowercase() }
    return remote.filter { track -> ArtistSplitter.split(track.artist).any { it.lowercase() in names } }
        .ifEmpty { remote.filter { it.artist.contains(artistName.trim(), ignoreCase = true) } }
        .ifEmpty { remote }
}

/** Releases named by the songs themselves. A song with no album name is not turned into one. */
internal fun artistReleases(tracks: List<LibraryTrack>): List<Pair<String, List<LibraryTrack>>> = tracks
    .filter { it.album.isNotBlank() }
    .groupBy { it.album.trim().lowercase() }
    .values
    .map { songs -> songs.first().album.trim() to songs }

/** 0 with the header fully open, 1 once it has scrolled [rangePx]. Reduced motion gets no in-between. */
internal fun headerCollapse(firstIndex: Int, offsetPx: Int, rangePx: Int, animate: Boolean): Float {
    val progress = if (firstIndex > 0 || rangePx <= 0) 1f else (offsetPx.toFloat() / rangePx).coerceIn(0f, 1f)
    return if (animate) progress else if (progress >= 0.5f) 1f else 0f
}
