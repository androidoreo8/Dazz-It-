package app.dazzit.player.ui

import app.dazzit.player.core.ParsedPlaylistLink
import app.dazzit.player.core.PlaylistProvider
import app.dazzit.player.stream.DeezerPlaylistApi
import app.dazzit.player.stream.InnerTubeSession
import app.dazzit.player.stream.LinkImportException
import app.dazzit.player.stream.LinkPlaylist
import app.dazzit.player.stream.MAX_LINK_TRACKS
import app.dazzit.player.stream.YoutubeMusicLinkPlaylist
import app.dazzit.player.stream.findPlaylistLink
import app.dazzit.player.stream.matchLinkedTracks
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.stream.spotify.SpotifyManager
import app.dazzit.player.stream.spotify.SpotifySessionExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class LinkImportResult(
    val playlistName: String,
    val total: Int,
    val added: Int,
    /** Songs found in the local library. */
    val matched: Int,
    /** "Artist - Title" of songs added as online tracks instead. */
    val misses: List<String>,
    val truncated: Boolean,
)

internal data class LinkImportState(
    val busy: Boolean = false,
    val error: String? = null,
    val result: LinkImportResult? = null,
)

/** Paste-a-link playlist import. One run at a time; cancelling leaves playlists untouched. */
internal class LinkImportCommands(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<DazzitUiState>,
    private val playlists: () -> PlaylistEdits,
    private val spotify: () -> SpotifyManager,
    private val youtubeSession: () -> InnerTubeSession?,
    private val keepOnlineTracks: suspend (List<LibraryTrack>) -> Unit,
) {
    private val mutable = MutableStateFlow(LinkImportState())
    val state = mutable.asStateFlow()
    private var job: Job? = null

    /** @param targetId an existing custom playlist, or null to make a new one. */
    fun start(text: String, targetId: String?) {
        if (mutable.value.busy) return
        val link = findPlaylistLink(text)
        if (link == null) {
            mutable.value = LinkImportState(error = "Paste a full playlist link.")
            return
        }
        mutable.value = LinkImportState(busy = true)
        job = scope.launch {
            try {
                val result = addToLibrary(fetch(link), targetId)
                mutable.value = LinkImportState(result = result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LinkImportException) {
                ensureActive()
                mutable.value = LinkImportState(error = e.message)
            } catch (e: Exception) {
                ensureActive()
                mutable.value = LinkImportState(error = "Import failed. Check the link and your connection.")
            }
        }
    }

    /** Stops any run and forgets the last result. */
    fun reset() {
        job?.cancel()
        job = null
        mutable.value = LinkImportState()
    }

    private suspend fun fetch(link: ParsedPlaylistLink): LinkPlaylist {
        if (uiState.value.localOnly) throw LinkImportException("Turn off Local only to import from a link.")
        return when (link.provider) {
            PlaylistProvider.DEEZER -> DeezerPlaylistApi.fetch(link.playlistId)
            PlaylistProvider.YOUTUBE_MUSIC -> YoutubeMusicLinkPlaylist.fetch(link.playlistId, youtubeSession())
            PlaylistProvider.SPOTIFY -> fetchSpotify(link.playlistId)
            PlaylistProvider.APPLE_MUSIC ->
                throw LinkImportException("Apple Music playlists can't be read. Export a playlist file instead.")
            PlaylistProvider.QOBUZ ->
                throw LinkImportException("Qobuz playlists can't be read. Export a playlist file instead.")
        }
    }

    private suspend fun fetchSpotify(playlistId: String): LinkPlaylist {
        val signIn = "Sign in to Spotify first: Settings › Streaming."
        val manager = spotify()
        if (!uiState.value.settings.spotifyUnofficialEnabled || !manager.isSignedIn) {
            throw LinkImportException(signIn)
        }
        return withContext(Dispatchers.IO) {
            try {
                val auth = manager.ensureValidTokens() ?: throw LinkImportException(signIn)
                val token = auth.accessToken ?: throw LinkImportException(signIn)
                val found = SpotifyClient.fetchPlaylistForImport(
                    token, auth.clientToken, playlistId, MAX_LINK_TRACKS,
                ) { ensureActive() }
                LinkPlaylist(
                    name = found.name.take(120).ifBlank { "Spotify playlist" },
                    tracks = found.tracks.map { it.toLibraryTrack() },
                    truncated = found.truncated,
                )
            } catch (e: SpotifySessionExpiredException) {
                throw LinkImportException("Spotify refused. Check the playlist is visible to you, or sign in again.")
            }
        }
    }

    private suspend fun addToLibrary(source: LinkPlaylist, targetId: String?): LinkImportResult {
        fun requireOnline() {
            if (uiState.value.localOnly) throw LinkImportException("Import stopped in Local mode.")
        }
        requireOnline()
        if (source.tracks.isEmpty()) throw LinkImportException("No tracks found in that playlist.")
        val local = uiState.value.queue.filter { it.uri != null && it.videoId == null && !it.isReferenceTone }
        val match = withContext(Dispatchers.Default) { matchLinkedTracks(source.tracks, local) }
        // Save the online songs before the playlist that points at them.
        requireOnline()
        keepOnlineTracks(match.misses)
        requireOnline()
        val ids = match.entries.map { it.id }.distinct()
        var added = ids.size
        val name = if (targetId == null) {
            playlists().importPlaylist(source.name, ids)
            source.name
        } else {
            val target = uiState.value.customPlaylists.firstOrNull { it.id == targetId }
                ?: throw LinkImportException("That playlist was deleted.")
            val existing = target.trackIds.toHashSet()
            added = ids.count { it !in existing }
            playlists().appendTrackIds(targetId, ids)
            target.name
        }
        return LinkImportResult(
            playlistName = name,
            total = source.tracks.size,
            added = added,
            matched = match.matched,
            misses = match.misses.map { "${it.artist} - ${it.title}" },
            truncated = source.truncated,
        )
    }
}
