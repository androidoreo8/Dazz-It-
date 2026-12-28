package app.dazzit.player.stream.server

import app.dazzit.player.stream.JellyfinClient
import app.dazzit.player.stream.JellyfinServerConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder

/** Reply parsing for the public Jellyfin API. */
internal object JellyfinReplies {
    private val json = Json { ignoreUnknownKeys = true }

    class Page(val items: List<JsonObject>, val total: Int)

    fun page(raw: String): Page {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw ServerError("That address didn't answer like a Jellyfin server")
        if ("Items" !in root) throw ServerError("The server sent an unexpected reply")
        val items = root["Items"].objects()
        return Page(items, root.int("TotalRecordCount") ?: items.size)
    }

    fun artists(items: List<JsonObject>): List<ServerArtist> = items.mapNotNull { obj ->
        val id = obj.text("Id") ?: return@mapNotNull null
        val name = obj.text("Name") ?: "Unknown Artist"
        val first = (obj.text("SortName") ?: name).trim().firstOrNull()
        ServerArtist(
            id = id,
            name = name,
            letter = if (first != null && first.isLetter()) first.uppercaseChar().toString() else "#",
            albumCount = obj.int("AlbumCount") ?: 0,
            coverId = if (hasImage(obj)) id else null,
        )
    }.distinctBy { it.id }

    fun albums(items: List<JsonObject>): List<ServerAlbum> = items.mapNotNull { obj ->
        val id = obj.text("Id") ?: return@mapNotNull null
        ServerAlbum(
            id = id,
            title = obj.text("Name") ?: "Unknown Album",
            artist = obj.text("AlbumArtist") ?: firstText(obj, "Artists") ?: "Unknown Artist",
            songCount = obj.int("ChildCount") ?: 0,
            year = obj.int("ProductionYear")?.takeIf { it > 0 },
            coverId = if (hasImage(obj)) id else null,
        )
    }.distinctBy { it.id }

    /** The albums a list of songs belongs to, in the order first seen. */
    fun albumsOfSongs(items: List<JsonObject>): List<ServerAlbum> = items.mapNotNull { obj ->
        val id = obj.text("AlbumId") ?: return@mapNotNull null
        ServerAlbum(
            id = id,
            title = obj.text("Album") ?: "Unknown Album",
            artist = obj.text("AlbumArtist") ?: firstText(obj, "Artists") ?: "Unknown Artist",
            year = obj.int("ProductionYear")?.takeIf { it > 0 },
            coverId = if (obj.text("AlbumPrimaryImageTag") != null) id else null,
        )
    }.distinctBy { it.id }

    fun playlists(items: List<JsonObject>): List<ServerPlaylist> = items.mapNotNull { obj ->
        val id = obj.text("Id") ?: return@mapNotNull null
        if (obj.text("MediaType")?.equals("Video", ignoreCase = true) == true) return@mapNotNull null
        ServerPlaylist(id, obj.text("Name") ?: "Playlist", obj.int("ChildCount") ?: 0, if (hasImage(obj)) id else null)
    }.distinctBy { it.id }

    fun songs(items: List<JsonObject>): List<ServerSong> = items.mapNotNull { obj ->
        val id = obj.text("Id") ?: return@mapNotNull null
        val type = obj.text("Type")
        if (type != null && !type.equals("Audio", ignoreCase = true)) return@mapNotNull null
        val source = obj["MediaSources"].objects().firstOrNull()
        val streams = obj["MediaStreams"].objects().ifEmpty { source?.get("MediaStreams").objects() }
        val audio = streams.firstOrNull { it.text("Type").equals("Audio", ignoreCase = true) }
        // Jellyfin may list several names for one file type, such as "mov,mp4,m4a".
        val container = (obj.text("Container") ?: source?.text("Container")).orEmpty()
            .substringBefore(',').lowercase()
        val codecName = audio?.text("Codec")?.lowercase().orEmpty()
        ServerSong(
            id = id,
            title = obj.text("Name") ?: "Untitled",
            artist = firstText(obj, "Artists") ?: obj.text("AlbumArtist") ?: "Unknown Artist",
            album = obj.text("Album") ?: "Unknown Album",
            durationMs = ((obj.long("RunTimeTicks") ?: 0L) / 10_000L).coerceAtLeast(0L),
            bitrateKbps = (audio?.int("BitRate") ?: 0) / 1000,
            sampleRateHz = audio?.int("SampleRate")?.takeIf { it > 0 } ?: 44_100,
            bitDepth = audio?.int("BitDepth")?.takeIf { it > 0 } ?: 16,
            channels = audio?.int("Channels")?.takeIf { it > 0 } ?: 2,
            suffix = if (codecName == "alac") "alac" else container.ifBlank { codecName.ifBlank { "flac" } },
            coverId = when {
                hasImage(obj) -> id
                obj.text("AlbumPrimaryImageTag") != null -> obj.text("AlbumId")
                else -> null
            },
        )
    }

    private fun hasImage(obj: JsonObject): Boolean = obj.obj("ImageTags")?.text("Primary") != null

    private fun firstText(obj: JsonObject, key: String): String? {
        val value = obj[key]
        val first = if (value is JsonArray) value.firstOrNull() else value
        return (first as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    }
}

internal class JellyfinServer(
    private val config: JellyfinServerConfig,
    private val fetch: suspend (String, Map<String, String>) -> String =
        { url, headers -> fetchServerText(url, headers) },
) : MusicServer {
    override val kind = ServerKind.JELLYFIN
    override val serverId: String = config.id
    override val name: String = config.name

    private val root = config.baseUrl.trim().trimEnd('/')
    private val user = encode(config.userId)

    private suspend fun page(path: String): JellyfinReplies.Page = JellyfinReplies.page(
        fetch(
            "$root$path",
            mapOf(
                "X-Emby-Token" to config.accessToken,
                "X-Emby-Authorization" to JellyfinClient.CLIENT_HEADER,
            ),
        ),
    )

    private fun items(query: String) = "/Users/$user/Items?$query"

    private fun paging(offset: Int, limit: Int) =
        "StartIndex=${offset.coerceAtLeast(0)}&Limit=${limit.coerceIn(1, 500)}"

    private fun nextOffset(offset: Int, page: JellyfinReplies.Page): Int? =
        (offset + page.items.size).takeIf { page.items.isNotEmpty() && it < page.total }

    override suspend fun artists(offset: Int, limit: Int): ServerPage<ServerArtist> {
        val page = page(
            "/Artists/AlbumArtists?userId=$user&Recursive=true&SortBy=SortName&SortOrder=Ascending" +
                "&Fields=SortName&${paging(offset, limit)}",
        )
        return ServerPage(JellyfinReplies.artists(page.items), nextOffset(offset, page))
    }

    override suspend fun artistAlbums(artist: ServerArtist): List<ServerAlbum> = JellyfinReplies.albums(
        page(
            items(
                "IncludeItemTypes=MusicAlbum&Recursive=true&AlbumArtistIds=${encode(artist.id)}" +
                    "&SortBy=ProductionYear,SortName&SortOrder=Ascending&Fields=ChildCount",
            ),
        ).items,
    )

    override suspend fun albums(sort: AlbumSort, offset: Int, limit: Int): ServerPage<ServerAlbum> {
        // Jellyfin records plays on songs, not albums, so recent albums come from recent songs.
        if (sort == AlbumSort.RECENT) {
            val page = page(
                items(
                    "IncludeItemTypes=Audio&Recursive=true&Filters=IsPlayed&SortBy=DatePlayed" +
                        "&SortOrder=Descending&${paging(offset, limit)}",
                ),
            )
            return ServerPage(JellyfinReplies.albumsOfSongs(page.items), nextOffset(offset, page))
        }
        val order = when (sort) {
            AlbumSort.NEWEST -> "SortBy=DateCreated,SortName&SortOrder=Descending"
            AlbumSort.RANDOM -> "SortBy=Random"
            else -> "SortBy=SortName&SortOrder=Ascending"
        }
        val page = page(
            items("IncludeItemTypes=MusicAlbum&Recursive=true&$order&Fields=ChildCount&${paging(offset, limit)}"),
        )
        val next = if (sort == AlbumSort.RANDOM) null else nextOffset(offset, page)
        return ServerPage(JellyfinReplies.albums(page.items), next)
    }

    override suspend fun albumSongs(albumId: String): List<ServerSong> = JellyfinReplies.songs(
        page(
            items(
                "ParentId=${encode(albumId)}&IncludeItemTypes=Audio&Recursive=true" +
                    "&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending&Fields=MediaStreams,MediaSources",
            ),
        ).items,
    )

    override suspend fun playlists(): List<ServerPlaylist> = JellyfinReplies.playlists(
        page(items("IncludeItemTypes=Playlist&Recursive=true&SortBy=SortName&Fields=ChildCount")).items,
    )

    override suspend fun playlistSongs(playlistId: String): List<ServerSong> = JellyfinReplies.songs(
        page("/Playlists/${encode(playlistId)}/Items?userId=$user&Fields=MediaStreams,MediaSources").items,
    )

    override suspend fun starred(): ServerShelf {
        val artists = page("/Artists?userId=$user&Recursive=true&isFavorite=true&SortBy=SortName")
        val albums = page(
            items("IncludeItemTypes=MusicAlbum&Recursive=true&Filters=IsFavorite&SortBy=SortName&Fields=ChildCount"),
        )
        val songs = page(
            items(
                "IncludeItemTypes=Audio&Recursive=true&Filters=IsFavorite&SortBy=SortName" +
                    "&Fields=MediaStreams,MediaSources&Limit=500",
            ),
        )
        return ServerShelf(
            JellyfinReplies.artists(artists.items),
            JellyfinReplies.albums(albums.items),
            JellyfinReplies.songs(songs.items),
        )
    }

    override suspend fun search(query: String): ServerShelf {
        val term = encode(query)
        val artists = page("/Artists?userId=$user&searchTerm=$term&Limit=20")
        val albums = page(items("IncludeItemTypes=MusicAlbum&Recursive=true&searchTerm=$term&Limit=30&Fields=ChildCount"))
        val songs = page(
            items("IncludeItemTypes=Audio&Recursive=true&searchTerm=$term&Limit=50&Fields=MediaStreams,MediaSources"),
        )
        return ServerShelf(
            JellyfinReplies.artists(artists.items),
            JellyfinReplies.albums(albums.items),
            JellyfinReplies.songs(songs.items),
        )
    }

    override fun streamUrl(songId: String): String = JellyfinClient.buildStreamUrl(config, songId)

    override fun coverUrl(coverId: String, sizePx: Int): String =
        JellyfinClient.buildCoverArtUrl(config, coverId, sizePx)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
