package app.dazzit.player.sync

import app.dazzit.player.core.ArtistSplitter
import app.dazzit.player.core.BackupBundle
import app.dazzit.player.core.BackupPreference
import app.dazzit.player.data.AlbumGrouping
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.PlaylistReference
import app.dazzit.player.data.references
import app.dazzit.player.data.withReferences
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.data.TrackStatEntry
import app.dazzit.player.data.mergeProfileHistory
import app.dazzit.player.data.minus
import app.dazzit.player.ui.LibraryTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The joined profile as Rust reads it. Song positions refer to the library it was given. */
@Serializable
internal data class ProfileView(
    val songs: Map<String, Song> = emptyMap(),
    val aliases: Map<String, String> = emptyMap(),
    val likes: Map<String, List<String>> = emptyMap(),
    val pins: Map<String, Map<String, List<String>>> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
    val ratings: Map<String, Int> = emptyMap(),
    val playlists: Map<String, Playlist> = emptyMap(),
    val settings: Map<String, String> = emptyMap(),
    val totals: Count = Count(),
    val tracks: Map<String, Count> = emptyMap(),
    val daily: Map<String, Count> = emptyMap(),
    val hourly: List<Int> = emptyList(),
) {
    @Serializable
    data class Song(val local: List<Int> = emptyList(), val tags: Tags = Tags())

    @Serializable
    data class Tags(val title: String = "", val artist: String = "")

    @Serializable
    data class Playlist(val name: String, val items: List<Item> = emptyList())

    @Serializable
    data class Item(val song: String, val id: String = "")

    @Serializable
    data class Count(val plays: Long = 0L, val listenMs: Long = 0L, val losslessMs: Long = 0L)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun read(text: String): ProfileView = json.decodeFromString(text)
    }
}

/** Only differences, so choices that sync knows nothing about are never touched. */
@Serializable
internal data class ProfilePlan(
    val like: Set<String> = emptySet(),
    val unlike: Set<String> = emptySet(),
    val ratings: Map<String, Float> = emptyMap(),
    val addPins: List<SpeedDialPin> = emptyList(),
    val dropPins: List<SpeedDialPin> = emptyList(),
    val addShelf: Set<String> = emptySet(),
    val dropShelf: Set<String> = emptySet(),
    val putPlaylists: List<CustomPlaylist> = emptyList(),
    val dropPlaylists: Set<String> = emptySet(),
    val settings: Map<String, BackupPreference> = emptyMap(),
    /** Floors, not additions. */
    val history: ListeningStatsData = ListeningStatsData(),
    val clearSettings: Set<String> = emptySet(),
    val restoreQuickAdd: String? = null,
)

internal class ProfileChange(
    val plan: ProfilePlan,
    /** Puts back what [plan] replaces. Its history is what has to be taken away again. */
    val undo: ProfilePlan,
    val links: Map<String, String>,
    val review: ProfileReview,
)

internal data class ProfileReview(
    val likes: Int = 0,
    val unlikes: Int = 0,
    val ratings: Int = 0,
    val newPlaylists: List<String> = emptyList(),
    val changedPlaylists: List<String> = emptyList(),
    val removedPlaylists: List<String> = emptyList(),
    val pins: Int = 0,
    val settings: Int = 0,
    val plays: Int = 0,
    val historyChanged: Boolean = false,
    val clearedRatings: Int = 0,
    val removedPins: Int = 0,
    val removedItems: Int = 0,
    val missing: Int = 0,
    val missingTitles: List<String> = emptyList(),
) {
    val empty get() = this.copy(missing = 0, missingTitles = emptyList()) == ProfileReview()
}

private fun Long.count() = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

private fun settingType(name: String, value: String) = when {
    name.endsWith("_limit") -> "int"
    name == "custom_accent_argb" -> "long"
    value == "true" || value == "false" -> "boolean"
    else -> "string"
}

/**
 * @param before this device's journal before the other one's was joined to it.
 * @param playlistLibrary the library used for projection, with online matches appended.
 * @param links the journal's playlist id for each [profileRef] of a local playlist.
 */
internal fun profileChange(
    before: ProfileView,
    after: ProfileView,
    snapshot: BackupBundle,
    library: List<LibraryTrack>,
    links: Map<String, String>,
    previousLinks: Map<String, String> = links,
    playlistLibrary: List<LibraryTrack> = library,
): ProfileChange = ProfileDiff(before, after, snapshot, library, links, playlistLibrary).change(previousLinks)

internal fun historyFloors(view: ProfileView, library: List<LibraryTrack>, history: ListeningStatsData): ListeningStatsData =
    ProfileDiff(view, view, BackupBundle(BackupBundle.CURRENT_SCHEMA_VERSION), library, emptyMap()).floors(history)

private class ProfileDiff(
    private val before: ProfileView,
    private val after: ProfileView,
    private val snapshot: BackupBundle,
    private val library: List<LibraryTrack>,
    private val links: Map<String, String>,
    playlistLibrary: List<LibraryTrack> = library,
) {
    private val available = after.songs.mapValues { (_, song) -> song.local.map { playlistLibrary[it].id } }
    private val here = if (playlistLibrary === library) available else after.songs.mapValues { (_, song) ->
        song.local.mapNotNull { library.getOrNull(it)?.id }
    }
    private val tracks = library.associateBy { it.id }
    private val songsOf: Map<String, Set<String>> = buildMap<String, MutableSet<String>> {
        for ((song, ids) in available) for (id in ids) getOrPut(id) { mutableSetOf() }.add(song)
        for ((song, row) in before.songs) {
            for (i in row.local) getOrPut(playlistLibrary[i].id) { mutableSetOf() }.add(canon(song))
        }
    }
    private val missing = mutableSetOf<String>()

    private fun canon(song: String) = after.aliases[song] ?: song

    private fun copies(song: String): List<String> =
        here[song].orEmpty().also { if (available[song].isNullOrEmpty()) missing.add(song) }

    fun change(previousLinks: Map<String, String>): ProfileChange {
        val app = snapshot.appData
        val liked = app?.likedTrackIds.orEmpty()
        val like = after.likes.keys.map(::copies).filter { ids -> ids.isNotEmpty() && ids.none { it in liked } }
            .mapTo(linkedSetOf()) { it.first() }
        val gone = before.likes.keys.mapTo(linkedSetOf(), ::canon) - after.likes.keys
        val unlike = gone.flatMapTo(linkedSetOf()) { here[it].orEmpty() }.filterTo(linkedSetOf()) { it in liked }

        val stars = app?.starRatings.orEmpty()
        val ratings = ratings(stars)
        val lists = Lists(previousLinks).also { it.fill() }
        val (addPins, dropPins) = pins(lists.ids)
        val shelf = app?.artists.orEmpty().associateBy { it.trim().lowercase() }
        val (shelfIn, shelfOut) = moved("shelf")
        val addShelf = shelfIn.filter { it !in shelf }.mapTo(linkedSetOf()) { after.names[it] ?: it }
        val dropShelf = shelfOut.mapNotNullTo(linkedSetOf()) { shelf[it] }

        val saved = snapshot.preferences.orEmpty()
        val settings = after.settings.filter { (key, value) ->
            before.settings[key] != value && saved[key]?.value != value
        }.mapValues { (key, value) -> BackupPreference(saved[key]?.type ?: settingType(key, value), value) }

        val history = snapshot.history ?: ListeningStatsData()
        val floors = floors(history)
        val extra = mergeProfileHistory(history, floors).let { joined ->
            joined.minus(history).copy(activeDates = joined.activeDates - history.activeDates, playLog = emptyList())
        }
        // Likes, pins and history can mention the very same unavailable playlist song.
        missing.removeAll(lists.represented)
        val old = snapshot.playlists.orEmpty().associateBy { it.id }
        val touched = (lists.put.map { it.id } + lists.drop).mapNotNull { old[it] }
        return ProfileChange(
            plan = ProfilePlan(
                like, unlike, ratings, addPins, dropPins, addShelf, dropShelf, lists.put, lists.drop, settings,
                if (extra == ListeningStatsData()) ListeningStatsData() else floors,
            ),
            undo = ProfilePlan(
                unlike, like, ratings.mapValues { (id, _) -> stars[id] ?: 0f }, dropPins, addPins, dropShelf, addShelf,
                touched, lists.put.mapTo(linkedSetOf()) { it.id } - old.keys,
                settings.keys.mapNotNull { key -> saved[key]?.let { key to it } }.toMap(), extra,
                clearSettings = settings.keys - saved.keys,
                restoreQuickAdd = app?.speedDial?.quickAddId?.takeIf { it in lists.drop },
            ),
            links = lists.links,
            review = ProfileReview(
                likes = like.size, unlikes = unlike.size, ratings = ratings.size,
                newPlaylists = lists.put.filter { it.id !in old }.map { it.name },
                changedPlaylists = lists.put.filter { it.id in old }.map { it.name },
                removedPlaylists = lists.drop.mapNotNull { old[it]?.name },
                pins = addPins.size + addShelf.size,
                removedPins = dropPins.size + dropShelf.size,
                clearedRatings = ratings.values.count { it == 0f },
                removedItems = lists.removed,
                missingTitles = missing.map { after.songs[it]?.tags?.title.orEmpty() }.filter { it.isNotBlank() },
                settings = settings.size, plays = extra.totalPlays, missing = missing.size,
                historyChanged = extra != ListeningStatsData(),
            ),
        )
    }

    private fun ratings(stars: Map<String, Float>): Map<String, Float> = buildMap {
        val old = before.ratings.entries.associate { (song, quarters) -> canon(song) to quarters }
        for ((song, quarters) in after.ratings) {
            val ids = if (quarters > 0) copies(song) else here[song].orEmpty()
            val rated = ids.filter { it in stars }
            val value = quarters / 4f
            if (rated.isEmpty()) {
                if (quarters > 0) ids.firstOrNull()?.let { put(it, value) }
            } else if (old[song] != quarters) {
                for (id in rated) if (stars[id] != value) put(id, value)
            }
        }
    }

    private fun moved(kind: String): Pair<Set<String>, Set<String>> {
        val old = before.pins[kind]?.keys.orEmpty().mapTo(linkedSetOf()) { if (kind == "song") canon(it) else it }
        val new = after.pins[kind]?.keys.orEmpty()
        return new to (old - new)
    }

    private fun pins(playlistIds: Map<String, CustomPlaylist>): Pair<List<SpeedDialPin>, List<SpeedDialPin>> {
        val saved = snapshot.appData?.speedDial?.pins.orEmpty()
        val add = mutableListOf<SpeedDialPin>()
        val drop = mutableListOf<SpeedDialPin>()
        fun named(kind: PinKind) = saved.filter { it.kind == kind }.associateBy { it.title.trim().lowercase() }

        val (songs, oldSongs) = moved("song")
        val pinned = saved.filter { it.kind == PinKind.SONG }.associateBy { it.id }
        for (song in songs) {
            val ids = copies(song)
            if (ids.any { it in pinned }) continue
            val track = ids.firstOrNull()?.let(tracks::get) ?: continue
            add += SpeedDialPin(PinKind.SONG, track.id, track.title, track.artist)
        }
        for (song in oldSongs) here[song].orEmpty().mapNotNullTo(drop) { pinned[it] }

        val (lists, oldLists) = moved("playlist")
        val pinnedLists = saved.filter { it.kind == PinKind.PLAYLIST }.associateBy { it.id.removePrefix(LIST) }
        for (list in lists) {
            val target = playlistIds[list] ?: continue
            if (target.id !in pinnedLists) add += SpeedDialPin(PinKind.PLAYLIST, LIST + target.id, target.name)
        }
        for (list in oldLists) playlistIds[list]?.let { pinnedLists[it.id] }?.let(drop::add)

        val (artists, oldArtists) = moved("artist")
        val pinnedArtists = named(PinKind.ARTIST)
        if (artists.any { it !in pinnedArtists }) {
            val known = library.flatMap { ArtistSplitter.split(it.artist) }.associateBy { it.trim().lowercase() }
            for (artist in artists - pinnedArtists.keys) {
                val name = known[artist] ?: continue
                add += SpeedDialPin(PinKind.ARTIST, "artist_$name", name)
            }
        }
        oldArtists.mapNotNullTo(drop) { pinnedArtists[it] }

        val (albums, oldAlbums) = moved("album")
        val pinnedAlbums = named(PinKind.ALBUM)
        if (albums.any { it !in pinnedAlbums }) {
            val known = AlbumGrouping.groupByAlbum(library).associateBy { it.albumTitle.trim().lowercase() }
            for (album in albums - pinnedAlbums.keys) {
                val group = known[album] ?: continue
                add += SpeedDialPin(PinKind.ALBUM, "album_${group.key}", group.albumTitle, group.displayArtist)
            }
        }
        oldAlbums.mapNotNullTo(drop) { pinnedAlbums[it] }
        return add to drop
    }

    private inner class Lists(private val previousLinks: Map<String, String>) {
        val represented = mutableSetOf<String>()
        var removed = 0
        val put = mutableListOf<CustomPlaylist>()
        val drop = linkedSetOf<String>()
        val ids = mutableMapOf<String, CustomPlaylist>()
        val links = mutableMapOf<String, String>()

        fun fill() {
            val lists = snapshot.playlists.orEmpty()
            val current = lists.groupBy { this@ProfileDiff.links[profileRef(it.id)] }
            for ((id, row) in after.playlists) {
                val twins = current[id].orEmpty()
                val old = twins.firstOrNull()
                twins.drop(1).mapTo(drop) { it.id }
                val next = if (old == null) created(id, row) else updated(id, row, old)
                if (next != old) put += next
                ids[id] = next
                links[profileRef(next.id)] = id
            }
            for (id in before.playlists.keys - after.playlists.keys) {
                for (list in current[id].orEmpty()) {
                    drop += list.id
                    ids[id] = list
                }
            }
        }

        private fun reference(index: Int, item: ProfileView.Item): PlaylistReference {
            val key = "profile-" + item.id.ifEmpty { index.toString() }
            val title = after.songs[item.song]?.tags?.title.orEmpty()
            val track = available[item.song]?.firstOrNull()
            if (track != null) return PlaylistReference(key, track, title)
            missing += item.song
            return PlaylistReference(key, MISSING_PREFIX + item.song, title.ifBlank { "Missing song" }, "Missing")
        }

        private fun created(id: String, row: ProfileView.Playlist): CustomPlaylist =
            CustomPlaylist(id = "sync-$id", name = row.name).withReferences(row.items.mapIndexed(::reference))

        // Capture lists the occurrences in snapshot order, including tracks with no library
        // match. Invalid tags can leave some rows out. Match those lists by known copies.
        private fun align(prior: List<ProfileView.Item>, original: List<PlaylistReference>): List<Int?> {
            if (prior.size == original.size) return original.indices.toList()
            val bySong = mutableMapOf<String, ArrayDeque<Int>>()
            for ((index, entry) in original.withIndex()) {
                val track = entry.trackId
                val songs = if (track.startsWith(MISSING_PREFIX)) setOf(canon(track.removePrefix(MISSING_PREFIX)))
                    else songsOf[track].orEmpty()
                for (song in songs) bySong.getOrPut(song) { ArrayDeque() }.addLast(index)
            }
            var last = -1
            return prior.map { item ->
                val candidates = bySong[canon(item.song)] ?: return@map null
                while (candidates.isNotEmpty() && candidates.first() <= last) candidates.removeFirst()
                candidates.removeFirstOrNull()?.also { last = it }
            }
        }

        private fun updated(id: String, row: ProfileView.Playlist, old: CustomPlaylist): CustomPlaylist {
            val previousId = previousLinks[profileRef(old.id)] ?: id
            val was = before.playlists[previousId]
            val original = old.references()
            // Collapse replaces all item IDs with those of an identical twin. Only then
            // (or for views without item IDs) consume occurrences in canonical song order.
            fun key(item: ProfileView.Item) = if (previousId != id || item.id.isEmpty()) {
                "song:" + canon(item.song)
            } else item.id

            val prior = was?.items ?: row.items
            val slots = mutableMapOf<String, ArrayDeque<Int>>()
            val positions = IntArray(original.size) { -1 }
            align(prior, original).forEachIndexed { index, slot ->
                slots.getOrPut(key(prior[index])) { ArrayDeque() }.addLast(slot ?: -1)
                if (slot != null) positions[slot] = 0
            }
            val refs = buildList {
                for ((index, item) in row.items.withIndex()) {
                    val slot = slots[key(item)]?.removeFirstOrNull()
                    if (slot == null) {
                        add(reference(index, item))
                        continue
                    }
                    represented += item.song
                    // An unmatched prior item isn't a peer addition. Leave ambiguous
                    // local rows in place instead of adding another unavailable copy.
                    if (slot < 0) continue
                    positions[slot] = size + 1
                    val entry = original[slot]
                    val track = available[item.song]?.firstOrNull()
                    add(if (track != null && entry.trackId.startsWith(MISSING_PREFIX)) {
                        entry.copy(trackId = track, issue = "")
                    } else entry)
                }
            }
            // Only a mapped, unused slot was removed by the peer. Keep local-only rows
            // beside their old neighbours, even when a track occurs more than once.
            val kept = mutableMapOf<Int, MutableList<PlaylistReference>>()
            var at = 0
            for ((index, position) in positions.withIndex()) {
                when (position) {
                    -1 -> kept.getOrPut(at) { mutableListOf() }.add(original[index])
                    0 -> removed++
                    else -> at = position
                }
            }
            val ordered = if (kept.isEmpty()) refs else buildList {
                addAll(kept[0].orEmpty())
                refs.forEachIndexed { index, ref ->
                    add(ref)
                    addAll(kept[index + 1].orEmpty())
                }
            }
            val name = if (was?.name == row.name) old.name else row.name
            return if (ordered == original) {
                if (name == old.name) old else old.copy(name = name)
            } else old.copy(name = name).withReferences(ordered)
        }
    }

    fun floors(history: ListeningStatsData): ListeningStatsData {
        val rows = mutableMapOf<String, TrackStatEntry>()
        for ((song, count) in after.tracks) {
            val ids = copies(song)
            val id = ids.maxByOrNull { history.tracks[it]?.plays ?: -1 } ?: continue
            val old = history.tracks[id]
            if (old != null && old.plays >= count.plays && old.listenMs >= count.listenMs) continue
            val track = tracks.getValue(id)
            val base = old ?: TrackStatEntry(
                id, track.title, track.artist, track.album, track.codec.name, track.codec.isLossless(),
                track.format.sampleRate, track.format.bitDepth,
            )
            rows[id] = base.copy(plays = count.plays.count(), listenMs = count.listenMs)
        }
        return ListeningStatsData(
            totalListeningMs = after.totals.listenMs,
            totalPlays = after.totals.plays.count(),
            losslessListeningMs = after.totals.losslessMs,
            tracks = rows,
            hourlyPlays = List(24) { after.hourly.getOrElse(it) { 0 } },
            activeDates = after.daily.keys,
            dailyMs = after.daily.mapValues { it.value.listenMs },
            dailyPlays = after.daily.mapValues { it.value.plays.count() },
        )
    }

    private companion object {
        const val LIST = "custom_playlist_"
    }
}
