package app.dazzit.player.stream.spotify

import org.json.JSONArray
import org.json.JSONObject

internal enum class SpotifyEditAction { UP, DOWN, REMOVE }

/** The sheet captures the exact synced order, independent of local sorting and filtering. */
internal data class SpotifyPlaylistEdit(
    val playlist: SpotifySyncedPlaylist,
    val index: Int,
    val action: SpotifyEditAction,
) {
    val destination: Int? get() = when (action) {
        SpotifyEditAction.UP -> index - 1
        SpotifyEditAction.DOWN -> index + 1
        SpotifyEditAction.REMOVE -> null
    }

    fun <T> applyTo(items: List<T>): List<T> = items.toMutableList().apply {
        val moved = removeAt(index)
        destination?.let { add(it, moved) }
    }

    fun validate() {
        require(!playlist.isLikedSongs && spotifyId.matches(playlist.id))
        require(index in playlist.tracks.indices)
        destination?.let { require(it in playlist.tracks.indices) }
        require(playlist.tracks.all { spotifyId.matches(it.spotifyId) })
    }

    fun request(snapshot: String): JSONObject {
        validate()
        require(snapshot.isNotBlank() && snapshot != "null")
        val body = JSONObject().put("snapshot_id", snapshot)
        val to = destination
        if (to == null) {
            val uri = "spotify:track:${playlist.tracks[index].spotifyId}"
            body.put("items", JSONArray().put(JSONObject().put("uri", uri)))
        } else {
            // Spotify counts the insertion point before cutting out the moved item.
            body.put("range_start", index).put("range_length", 1)
                .put("insert_before", if (to > index) to + 1 else to)
        }
        return body
    }

    /** Read every page, including the tail outside the import limit. Never retry a write. */
    fun execute(
        snapshot: () -> String,
        readIds: () -> List<String>,
        write: (String, JSONObject) -> String,
    ): SpotifySyncedPlaylist {
        validate()
        val version = snapshot()
        val before = readIds()
        val cached = playlist.tracks.map { it.spotifyId }
        check(before.take(cached.size) == cached && before.size >= playlist.totalTracks)
        // DELETE is URI-based. A duplicate beyond the visible page would be removed too.
        if (action == SpotifyEditAction.REMOVE && before.count { it == cached[index] } != 1) {
            throw DuplicateSpotifyTrack()
        }
        check(snapshot() == version)
        val next = write(if (destination == null) "DELETE" else "PUT", request(version))
        check(next.isNotBlank() && next != "null" && next != version)
        check(readIds() == applyTo(before) && snapshot() == next)
        return playlist.copy(
            tracks = applyTo(playlist.tracks),
            totalTracks = before.size - if (destination == null) 1 else 0,
        )
    }
}

internal class DuplicateSpotifyTrack : IllegalStateException()

private val spotifyId = Regex("[A-Za-z0-9]{22}")

/** Position-sensitive reads must never collapse null, local, relinked or unsupported rows. */
internal fun spotifyPlaylistIds(page: (offset: Int) -> JSONObject): List<String> {
    val ids = mutableListOf<String>()
    var total: Int? = null
    do {
        val response = page(ids.size)
        check(response.getInt("offset") == ids.size)
        val count = response.getInt("total")
        check(count >= 0 && (total == null || total == count))
        total = count
        val items = response.getJSONArray("items")
        check(items.length() > 0 || count == 0)
        repeat(items.length()) { i ->
            val row = items.getJSONObject(i)
            val track = if (row.has("item")) row.getJSONObject("item") else row.getJSONObject("track")
            val uri = track.getString("uri")
            val id = uri.removePrefix("spotify:track:")
            check(!row.optBoolean("is_local") && !track.optBoolean("is_local") &&
                track.isNull("linked_from") && uri.startsWith("spotify:track:") && spotifyId.matches(id))
            ids.add(id)
        }
        check(ids.size <= count)
    } while (ids.size < count)
    return ids
}
