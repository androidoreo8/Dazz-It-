package app.dazzit.player.stream

import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    internal suspend fun importPlaylists(
        session: InnerTubeSession,
        maxPlaylists: Int = 20,
        open: StreamConnection = ::connect,
    ): List<YoutubeMusicSyncedPlaylist> {
        val out = mutableListOf<YoutubeMusicSyncedPlaylist>()

        // 1. Liked Songs
        currentCoroutineContext().ensureActive()
        try {
            val likedTracks = likedMusic(session, open)
            if (likedTracks.isNotEmpty()) {
                out += YoutubeMusicSyncedPlaylist(
                    id = "ytm_liked",
                    browseId = "FEmusic_liked_videos",
                    name = "YouTube Music Likes",
                    coverUrl = likedTracks.firstOrNull()?.coverUrl.orEmpty(),
                    tracks = likedTracks,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.throwIfCancelledOrRefused()
            // Likes are optional and never used to decide whether to create a playlist.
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
            currentCoroutineContext().ensureActive()
            try {
                val libraryData = request(
                    endpoint = "browse",
                    args = JSONObject().put("browseId", browseId),
                    session = session,
                    open = open,
                )
                val parsed = parsePlaylistHeaders(libraryData).take(maxPlaylists)
                if (parsed.isNotEmpty()) {
                    headers = parsed
                    lastError = null
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.throwIfCancelledOrRefused()
                lastError = e
            }
        }
        if (headers.isEmpty() && lastError != null) {
            throw lastError
        }
        for (header in headers) {
            currentCoroutineContext().ensureActive()
            val detail = request(
                endpoint = "browse",
                args = JSONObject().put("browseId", header.browseId),
                session = session,
                open = open,
            )
            val tracks = parseTrackNodes(episodes = true, data = checkNotNull(YoutubeMusicLinkPlaylist.shelf(detail)) {
                "Couldn’t read a YouTube Music playlist."
            })
            out += header.copy(
                tracks = tracks,
                coverUrl = header.coverUrl.ifBlank { tracks.firstOrNull()?.coverUrl.orEmpty() },
            )
        }
        return out
    }

    /**
     * Only a complete library listing can establish that a playlist is missing.
     * The limited import preview and its fallback landing pages are unsafe for this.
     */
    private suspend fun readPlaylistRows(
        browseId: String,
        call: (String, JSONObject) -> JSONObject,
        consume: (JSONObject) -> Unit,
    ) {
        val library = browseId == "FEmusic_liked_playlists"
        val seen = mutableSetOf<String>()
        var args = JSONObject().put("browseId", browseId)
        val unreadable = "Couldn’t verify YouTube Music playlists. Nothing exported."
        while (true) {
            currentCoroutineContext().ensureActive()
            val data = call("browse", args)
            currentCoroutineContext().ensureActive()
            check(!data.has("error") && data.optJSONObject("responseContext")?.optBoolean("loggedOut") != true) { unreadable }
            val page = when {
                seen.isNotEmpty() -> YoutubeMusicLinkPlaylist.continuationRows(data)
                    ?: objects(data).firstNotNullOfOrNull { it.optJSONObject("gridContinuation") }
                library -> objects(data).firstNotNullOfOrNull { it.optJSONObject("gridRenderer") }
                else -> YoutubeMusicLinkPlaylist.shelf(data)
            }
            checkNotNull(page) { unreadable }
            val rows = checkNotNull(page.optJSONArray("items") ?: page.optJSONArray("contents")) { unreadable }
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                if (!row.has("continuationItemRenderer")) consume(row)
            }
            val next = YoutubeMusicLinkPlaylist.continuationToken(page)
            if (next == null) {
                check((page.optJSONArray("continuations")?.length() ?: 0) == 0 &&
                    objects(page).none { it.has("continuationItemRenderer") }) { unreadable }
                return
            }
            check(seen.size < 100 && seen.add(next)) { unreadable }
            args = JSONObject().put("continuation", next)
        }
    }

    internal suspend fun exportPlaylists(
        session: InnerTubeSession,
        playlists: List<CustomPlaylist>,
        trackLookup: Map<String, LibraryTrack>,
        open: StreamConnection = ::connect,
        call: (String, JSONObject) -> JSONObject = { endpoint, args -> request(endpoint, args, session, open) },
    ): PlaylistSyncReport {
        if (playlists.isEmpty()) {
            return PlaylistSyncReport(provider = "YouTube Music", summary = "No local playlists to export.")
        }
        check(session.hasValidAuth) { "Sign into YouTube Music first." }
        val targets = playlists.groupBy { normalizePlaylistKey(it.name) }
        val remoteByName = mutableMapOf<String, YoutubeMusicSyncedPlaylist>()
        readPlaylistRows("FEmusic_liked_playlists", call) { row ->
            if (row.has("musicNewPlaylistButtonRenderer")) return@readPlaylistRows
            val browseId = row.optJSONObject("musicTwoRowItemRenderer")?.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint")?.optString("browseId")
            if (browseId == "VLLM") return@readPlaylistRows
            val header = checkNotNull(parsePlaylistHeaders(row).singleOrNull()) {
                "Couldn’t verify the YouTube Music library. Nothing exported."
            }
            val key = normalizePlaylistKey(header.name)
            if (key in targets) {
                val previous = remoteByName.put(key, header)
                check(previous == null || previous.id == header.id) {
                    "Multiple YouTube Music playlists have the same name. Nothing exported."
                }
            }
        }

        // Finish every destination read before the first write, including continuation pages.
        val existingIds = remoteByName.mapValues { (_, header) ->
            val ids = mutableSetOf<String>()
            readPlaylistRows(header.browseId, call) { row ->
                ids += checkNotNull(parseTrackNodes(row, episodes = true).singleOrNull()?.videoId) {
                    "Couldn’t verify all YouTube Music tracks. Nothing exported."
                }
            }
            ids
        }
        var exportedPlaylists = 0
        var exportedTracks = 0
        var unmatched = 0
        for ((key, group) in targets) {
            val resolvedIds = group.flatMap { it.trackIds }.distinct().mapNotNull { id ->
                currentCoroutineContext().ensureActive()
                val track = trackLookup[id]
                val videoId = track?.videoId?.takeIf { it.matches(VIDEO_ID_REGEX) } ?: track?.let {
                    val query = listOf(it.title, it.artist).filter(String::isNotBlank).joinToString(" ")
                    if (query.isBlank()) null else try {
                        currentCoroutineContext().ensureActive()
                        searchCatalogueRanked(query, session, open = open).tracks.firstOrNull()?.videoId
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.throwIfCancelledOrRefused()
                        null
                    }
                }
                if (videoId == null) unmatched++
                videoId
            }
            val toAdd = planExportVideoIds(resolvedIds, existingIds[key].orEmpty())
            if (toAdd.isEmpty()) continue
            val existing = remoteByName[key]
            val endpoint: String
            val args = JSONObject()
            if (existing == null) {
                endpoint = "playlist/create"
                args.put("title", group.first().name)
                    .put("privacyStatus", "PRIVATE")
                    .put("videoIds", JSONArray(toAdd))
            } else {
                endpoint = "browse/edit_playlist"
                val actions = JSONArray()
                toAdd.forEach { id ->
                    actions.put(JSONObject().put("action", "ACTION_ADD_VIDEO").put("addedVideoId", id))
                }
                args.put("playlistId", existing.id).put("actions", actions)
            }
            currentCoroutineContext().ensureActive()
            try {
                val reply = call(endpoint, args)
                currentCoroutineContext().ensureActive()
                check(!reply.has("error"))
                if (existing == null) {
                    check(!reply.isNull("playlistId") && reply.getString("playlistId").isNotBlank())
                    check(!reply.has("status") || reply.optString("status") == "STATUS_SUCCEEDED")
                } else {
                    check(reply.optString("status") == "STATUS_SUCCEEDED")
                    if (reply.has("playlistEditResults")) {
                        check(reply.getJSONArray("playlistEditResults").length() == toAdd.size)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                throw IllegalStateException(
                    "Confirmed $exportedTracks tracks before an unconfirmed write. Check YouTube Music.", e,
                )
            }
            exportedPlaylists++
            exportedTracks += toAdd.size
        }
        val summary = when {
            unmatched > 0 -> "Exported $exportedTracks tracks to YouTube Music. Skipped $unmatched unmatched tracks."
            exportedTracks > 0 -> "Exported $exportedTracks track(s) across $exportedPlaylists YouTube Music playlist(s)."
            else -> "YouTube Music playlists are already up to date."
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
