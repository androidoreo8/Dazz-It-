package app.dazzit.player.stream.server

import app.dazzit.player.stream.SubsonicClient
import app.dazzit.player.stream.SubsonicServerConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Reply parsing for the public Subsonic / OpenSubsonic browsing calls. */
internal object SubsonicReplies {
    private val json = Json { ignoreUnknownKeys = true }

    /** The body of a successful reply. An error reply becomes a [ServerError] with a safe message. */
    fun root(raw: String): JsonObject {
        val root = runCatching { (json.parseToJsonElement(raw) as? JsonObject)?.obj("subsonic-response") }
            .getOrNull() ?: throw ServerError("That address didn't answer like a Subsonic server")
        if (root.text("status") == "ok") return root
        val error = root.obj("error")
        throw ServerError(
            when (error?.int("code")) {
                40 -> "Wrong username or password"
                41 -> "This account can't use token sign-in"
                70 -> "The server couldn't find that"
                else -> error?.text("message")?.let { ServerLinks.redact(it).take(160) } ?: "Request failed"
            },
        )
    }

    fun artists(raw: String): List<ServerArtist> =
        root(raw).obj("artists")?.get("index").objects().flatMap { index ->
            val letter = index.text("name") ?: "#"
            index["artist"].objects().mapNotNull { artist(it, letter) }
        }.distinctBy { it.id }

    fun artistAlbums(raw: String): List<ServerAlbum> =
        albumList(root(raw).obj("artist")?.get("album").objects())

    fun albumList(raw: String): List<ServerAlbum> =
        albumList(root(raw).obj("albumList2")?.get("album").objects())

    /** How many entries the reply held, used to tell whether another page may follow. */
    fun albumListSize(raw: String): Int = root(raw).obj("albumList2")?.get("album").objects().size

    fun albumSongs(raw: String): List<ServerSong> = songs(root(raw).obj("album")?.get("song").objects())

    fun playlists(raw: String): List<ServerPlaylist> =
        root(raw).obj("playlists")?.get("playlist").objects().mapNotNull { obj ->
            val id = obj.text("id") ?: return@mapNotNull null
            ServerPlaylist(id, obj.text("name") ?: "Playlist", obj.int("songCount") ?: 0, obj.text("coverArt"))
        }.distinctBy { it.id }

    fun playlistSongs(raw: String): List<ServerSong> =
        songs(root(raw).obj("playlist")?.get("entry").objects())

    fun starred(raw: String): ServerShelf = shelf(root(raw).obj("starred2"))

    fun search(raw: String): ServerShelf = shelf(root(raw).obj("searchResult3"))

    private fun shelf(obj: JsonObject?) = ServerShelf(
        artists = obj?.get("artist").objects()
            .mapNotNull { artist(it, "") }.distinctBy { it.id },
        albums = albumList(obj?.get("album").objects()),
        songs = songs(obj?.get("song").objects()),
    )

    private fun artist(obj: JsonObject, letter: String): ServerArtist? {
        val id = obj.text("id") ?: return null
        return ServerArtist(
            id = id,
            name = obj.text("name") ?: "Unknown Artist",
            letter = letter,
            albumCount = obj.int("albumCount") ?: 0,
            coverId = obj.text("coverArt"),
        )
    }

    private fun albumList(objects: List<JsonObject>): List<ServerAlbum> = objects.mapNotNull { obj ->
        val id = obj.text("id") ?: return@mapNotNull null
        ServerAlbum(
            id = id,
            title = obj.text("name") ?: obj.text("title") ?: obj.text("album") ?: "Unknown Album",
            artist = obj.text("artist") ?: "Unknown Artist",
            songCount = obj.int("songCount") ?: 0,
            year = obj.int("year")?.takeIf { it > 0 },
            coverId = obj.text("coverArt"),
        )
    }.distinctBy { it.id }

    private fun songs(objects: List<JsonObject>): List<ServerSong> = objects.mapNotNull { obj ->
        if (obj.flag("isVideo") == true) return@mapNotNull null
        val track = SubsonicClient.parseSongObject(obj) ?: return@mapNotNull null
        ServerSong(
            id = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationSec * 1000L,
            bitrateKbps = track.bitRateKbps,
            sampleRateHz = track.sampleRateHz,
            bitDepth = track.bitDepth,
            channels = track.channels,
            suffix = track.suffix,
            contentType = track.contentType,
            coverId = track.coverArtId,
            replayGainTrackDb = track.replayGainTrackDb,
            replayGainAlbumDb = track.replayGainAlbumDb,
        )
    }
}

/**
 * A Subsonic / Navidrome server. One [salt] is kept per saved server, so a song or cover has the
 * same address each time and cached artwork is found again.
 */
internal class SubsonicServer(
    private val config: SubsonicServerConfig,
    private val salt: String,
    private val fetch: suspend (String) -> String = { fetchServerText(it) },
) : MusicServer {
    override val kind = ServerKind.SUBSONIC
    override val serverId: String = config.id
    override val name: String = config.name

    private fun url(endpoint: String, params: Map<String, String> = emptyMap()): String =
        SubsonicClient.buildEndpointUrl(config, "$endpoint.view", params, salt)

    private suspend fun get(endpoint: String, params: Map<String, String> = emptyMap()): String =
        fetch(url(endpoint, params))

    suspend fun ping() {
        SubsonicReplies.root(get("ping"))
    }

    // The protocol returns every artist at once; the list itself is shown lazily.
    override suspend fun artists(offset: Int, limit: Int): ServerPage<ServerArtist> =
        ServerPage(SubsonicReplies.artists(get("getArtists")), null)

    override suspend fun artistAlbums(artist: ServerArtist): List<ServerAlbum> =
        SubsonicReplies.artistAlbums(get("getArtist", mapOf("id" to artist.id)))

    override suspend fun albums(sort: AlbumSort, offset: Int, limit: Int): ServerPage<ServerAlbum> {
        val size = limit.coerceIn(1, 500)
        val type = when (sort) {
            AlbumSort.NEWEST -> "newest"
            AlbumSort.A_TO_Z -> "alphabeticalByName"
            AlbumSort.RECENT -> "recent"
            AlbumSort.RANDOM -> "random"
        }
        val raw = get(
            "getAlbumList2",
            mapOf("type" to type, "size" to size.toString(), "offset" to offset.coerceAtLeast(0).toString()),
        )
        // A second random page would repeat albums, so random is a single page.
        val more = sort != AlbumSort.RANDOM && SubsonicReplies.albumListSize(raw) >= size
        return ServerPage(SubsonicReplies.albumList(raw), if (more) offset + size else null)
    }

    override suspend fun albumSongs(albumId: String): List<ServerSong> =
        SubsonicReplies.albumSongs(get("getAlbum", mapOf("id" to albumId)))

    override suspend fun playlists(): List<ServerPlaylist> = SubsonicReplies.playlists(get("getPlaylists"))

    override suspend fun playlistSongs(playlistId: String): List<ServerSong> =
        SubsonicReplies.playlistSongs(get("getPlaylist", mapOf("id" to playlistId)))

    override suspend fun starred(): ServerShelf = SubsonicReplies.starred(get("getStarred2"))

    override suspend fun search(query: String): ServerShelf = SubsonicReplies.search(
        get("search3", mapOf("query" to query, "artistCount" to "20", "albumCount" to "30", "songCount" to "50")),
    )

    override fun streamUrl(songId: String): String = SubsonicClient.buildStreamUrl(config, songId, salt)

    override fun coverUrl(coverId: String, sizePx: Int): String =
        SubsonicClient.buildCoverArtUrl(config, coverId, sizePx, salt)
}
