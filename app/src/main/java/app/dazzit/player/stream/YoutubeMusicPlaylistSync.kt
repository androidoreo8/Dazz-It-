package app.dazzit.player.stream

import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class YoutubeMusicSyncedPlaylist(
    val id: String,
    val browseId: String,
    val name: String,
    val coverUrl: String = "",
    val tracks: List<LibraryTrack> = emptyList(),
)

data class PlaylistSyncReport(
    val provider: String,
    val importedPlaylists: Int = 0,
    val importedTracks: Int = 0,
    val exportedPlaylists: Int = 0,
    val exportedTracks: Int = 0,
    val summary: String,
)

/**
 * Two-way YouTube Music playlist synchronization (Import & Export) over authenticated
 * InnerTube sessions (`FEmusic_liked_playlists`, `playlist/create`, `browse/edit_playlist`).
 */
object YoutubeMusicPlaylistSync {

    private val VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")

    fun normalizePlaylistKey(name: String): String =
        name.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

    /**
     * Pure deduplication helper for exporting local tracks to an existing YouTube Music playlist.
     */
    fun planExportVideoIds(
        candidateVideoIds: List<String>,
        existingRemoteVideoIds: Set<String>,
    ): List<String> {
        val seen = existingRemoteVideoIds.toMutableSet()
        val toAdd = mutableListOf<String>()
        for (raw in candidateVideoIds) {
            val clean = raw.trim()
            if (clean.matches(VIDEO_ID_REGEX) && seen.add(clean)) {
                toAdd += clean
            }
        }
        return toAdd
    }

    /**
     * Imports the signed-in user's YouTube Music playlists and Liked Songs.
     */
    internal fun importPlaylists(
        session: InnerTubeSession,
        maxPlaylists: Int = 20,
    ): List<YoutubeMusicSyncedPlaylist> {
        val out = mutableListOf<YoutubeMusicSyncedPlaylist>()

        // 1. Liked Songs
        runCatching {
            val likedTracks = likedMusic(session)
            if (likedTracks.isNotEmpty()) {
                out += YoutubeMusicSyncedPlaylist(
                    id = "ytm_liked",
                    browseId = "FEmusic_liked_videos",
                    name = "YouTube Music Likes",
                    coverUrl = likedTracks.firstOrNull()?.coverUrl.orEmpty(),
                    tracks = likedTracks,
                )
            }
        }

        // 2. User playlists from Library -> Playlists (with automatic browseId fallbacks on HTTP 400)
        val browseCandidates = listOf(
            "FEmusic_liked_playlists",
            "FEmusic_library_landing",
            "FEmusic_library_corpus_track_artists",
        )
        var headers: List<YoutubeMusicSyncedPlaylist> = emptyList()
        var lastError: Exception? = null
        for (browseId in browseCandidates) {
            try {
                val libraryData = request(
                    endpoint = "browse",
                    args = JSONObject().put("browseId", browseId),
                    session = session,
                )
                val parsed = parsePlaylistHeaders(libraryData).take(maxPlaylists)
                if (parsed.isNotEmpty()) {
                    headers = parsed
                    lastError = null
                    break
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (headers.isEmpty() && out.isEmpty() && lastError != null) {
            throw lastError
        }
        for (header in headers) {
            val tracks = runCatching {
                val detail = request(
                    endpoint = "browse",
                    args = JSONObject().put("browseId", header.browseId),
                    session = session,
                )
                parseTrackNodes(detail)
            }.getOrDefault(emptyList())
            out += header.copy(
                tracks = tracks,
                coverUrl = header.coverUrl.ifBlank { tracks.firstOrNull()?.coverUrl.orEmpty() },
            )
        }
        return out
    }

    /**
     * Exports local [playlists] to the signed-in YouTube Music account, creating missing
     * playlists and appending only tracks not already present remotely.
     */
    internal fun exportPlaylists(
        session: InnerTubeSession,
        playlists: List<CustomPlaylist>,
        trackLookup: Map<String, LibraryTrack>,
    ): PlaylistSyncReport {
        if (playlists.isEmpty()) {
            return PlaylistSyncReport(
                provider = "YouTube Music",
                summary = "No local playlists to export.",
            )
        }
        val existingRemote = runCatching { importPlaylists(session, maxPlaylists = 30) }
            .getOrDefault(emptyList())
        val remoteByName = existingRemote.associateBy { normalizePlaylistKey(it.name) }

        var exportedPlaylists = 0
        var exportedTracks = 0

        for (pl in playlists) {
            val localTracks = pl.trackIds.mapNotNull { trackLookup[it] }
            if (localTracks.isEmpty()) continue

            val resolvedIds = localTracks.mapNotNull { t ->
                t.videoId?.takeIf { it.matches(VIDEO_ID_REGEX) }
                    ?: runCatching {
                        val query = listOf(t.title, t.artist).filter { it.isNotBlank() }.joinToString(" ")
                        if (query.isBlank()) null else catalogue(query, session).firstOrNull()?.videoId
                    }.getOrNull()
            }
            if (resolvedIds.isEmpty()) continue

            val existing = remoteByName[normalizePlaylistKey(pl.name)]
            if (existing != null && existing.id.isNotBlank() && existing.id != "ytm_liked") {
                val existingIds = existing.tracks.mapNotNull { it.videoId }.toSet()
                val toAdd = planExportVideoIds(resolvedIds, existingIds)
                if (toAdd.isNotEmpty()) {
                    val actions = JSONArray()
                    toAdd.forEach { vid ->
                        actions.put(
                            JSONObject()
                                .put("action", "ACTION_ADD_VIDEO")
                                .put("addedVideoId", vid),
                        )
                    }
                    runCatching {
                        request(
                            endpoint = "browse/edit_playlist",
                            args = JSONObject()
                                .put("playlistId", existing.id)
                                .put("actions", actions),
                            session = session,
                        )
                        exportedPlaylists++
                        exportedTracks += toAdd.size
                    }
                }
            } else {
                val toCreate = planExportVideoIds(resolvedIds, emptySet())
                if (toCreate.isNotEmpty()) {
                    val idArr = JSONArray().apply { toCreate.forEach { put(it) } }
                    runCatching {
                        request(
                            endpoint = "playlist/create",
                            args = JSONObject()
                                .put("title", pl.name)
                                .put("privacyStatus", "PRIVATE")
                                .put("videoIds", idArr),
                            session = session,
                        )
                        exportedPlaylists++
                        exportedTracks += toCreate.size
                    }
                }
            }
        }

        val summary = if (exportedTracks > 0) {
            "Exported $exportedTracks track(s) across $exportedPlaylists YouTube Music playlist(s)."
        } else {
            "YouTube Music playlists are already up to date."
        }
        return PlaylistSyncReport(
            provider = "YouTube Music",
            exportedPlaylists = exportedPlaylists,
            exportedTracks = exportedTracks,
            summary = summary,
        )
    }

    internal fun parsePlaylistHeaders(data: JSONObject): List<YoutubeMusicSyncedPlaylist> {
        val seen = linkedSetOf<String>()
        val out = mutableListOf<YoutubeMusicSyncedPlaylist>()
        for (node in objects(data)) {
            val item = node.optJSONObject("musicTwoRowItemRenderer") ?: continue
            val browseEndpoint = item.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint") ?: continue
            val browseId = browseEndpoint.optString("browseId").trim()
            if (!browseId.startsWith("VL") && !browseId.startsWith("PL")) continue
            val rawPlaylistId = browseId.removePrefix("VL")
            if (rawPlaylistId == "LM" || rawPlaylistId.isBlank()) continue
            if (!seen.add(rawPlaylistId)) continue
            val title = item.optJSONObject("title")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                .orEmpty()
            if (title.isBlank()) continue
            val art = objects(item)
                .map { it.optString("url") }
                .lastOrNull { it.startsWith("https://") }
                .orEmpty()
            out += YoutubeMusicSyncedPlaylist(
                id = rawPlaylistId,
                browseId = if (browseId.startsWith("VL")) browseId else "VL$rawPlaylistId",
                name = title,
                coverUrl = upgradeYouTubeArtworkUrl(art),
            )
        }
        return out
    }
}
