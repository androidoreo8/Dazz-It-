package app.dazzit.player.sync

import app.dazzit.player.core.BackupBundle
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.references
import app.dazzit.player.ui.LibraryTrack
import java.security.MessageDigest
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uniffi.dazzit_core.syncPortableSetting

internal const val MISSING_PREFIX = "unresolved:profile:"

/** A private stand-in for a local id. It is only ever compared on this device. */
internal fun profileRef(id: String): String =
    MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

/** Indices in the returned view refer to this exact library snapshot. */
internal fun localProfileTags(library: List<LibraryTrack>): String = buildJsonArray {
    for (track in library) add(buildJsonObject {
        put("title", track.title)
        put("artist", track.artist)
        put("album", track.album)
        put("durationMs", track.durationMs.coerceAtLeast(0L))
    })
}.toString()

/** Read only the selected profile sections. IDs are lookup keys within this function. */
internal fun profileFacts(snapshot: BackupBundle, library: List<LibraryTrack>): String {
    require(snapshot.schemaVersion in 1..BackupBundle.CURRENT_SCHEMA_VERSION)
    val app = snapshot.appData
    val history = snapshot.history ?: ListeningStatsData()
    val lists = snapshot.playlists.orEmpty()
    val pins = app?.speedDial?.pins.orEmpty()
    val songs = pins.filter { it.kind == PinKind.SONG }.associateBy { it.id }
    val playlists = pins.filter { it.kind == PinKind.PLAYLIST }.map { it.id.removePrefix("custom_playlist_") }
    val names = lists.flatMap { it.references() }.associate { it.trackId to it.title }
    val referenced = buildSet {
        addAll(app?.likedTrackIds.orEmpty())
        addAll(app?.starRatings.orEmpty().keys)
        addAll(songs.keys)
        addAll(history.tracks.keys)
        addAll(names.keys)
    }.sorted()
    val indices = referenced.withIndex().associate { it.value to it.index }
    val local = library.associateBy { it.id }
    val linked = snapshot.linkedTracks.associateBy { it.id }
    val legacyArtists = snapshot.pinnedArtistsJson?.let { Json.decodeFromString<Set<String>>(it) }
    val days = (history.activeDates + history.dailyPlays.keys + history.dailyMs.keys)
        .filter { runCatching { LocalDate.parse(it).toString() == it }.getOrDefault(false) }

    return buildJsonObject {
        put("tracks", buildJsonArray {
            for (id in referenced) {
                val track = local[id]
                val ref = linked[id]
                val stats = history.tracks[id]
                val title = listOf(track?.title, ref?.title, stats?.title, songs[id]?.title, names[id])
                    .firstOrNull { !it.isNullOrBlank() } ?: "Missing song"
                val rating = app?.starRatings?.get(id) ?: 0f
                require(rating in 0f..5f)
                add(buildJsonObject {
                    put("id", profileRef(id))
                    if (id.startsWith(MISSING_PREFIX)) put("placeholder", id.removePrefix(MISSING_PREFIX))
                    put("tags", buildJsonObject {
                        put("title", title)
                        put("artist", track?.artist ?: ref?.artist ?: stats?.artist ?: songs[id]?.subtitle.orEmpty())
                        put("album", track?.album ?: ref?.album ?: stats?.album.orEmpty())
                        put("durationMs", (track?.durationMs ?: ref?.durationMs ?: 0L).coerceAtLeast(0L))
                    })
                    put("liked", id in app?.likedTrackIds.orEmpty())
                    put("pinned", id in songs)
                    put("quarters", (rating * 4).roundToInt())
                    put("plays", stats?.plays ?: 0)
                    put("listenMs", stats?.listenMs ?: 0L)
                    put("losslessMs", if (stats?.isLossless == true) stats.listenMs else 0L)
                })
            }
        })
        put("playlists", buildJsonArray {
            for (list in lists) add(buildJsonObject {
                put("id", profileRef(list.id))
                put("name", list.name)
                put("pinned", list.id in playlists)
                put("songs", JsonArray(list.trackIds.map { JsonPrimitive(indices.getValue(it)) }))
            })
        })
        put("shelf", JsonArray((app?.artists ?: legacyArtists.orEmpty()).sorted().map { JsonPrimitive(it) }))
        put("artists", JsonArray(pins.filter { it.kind == PinKind.ARTIST }.map { JsonPrimitive(it.title) }))
        put("albums", JsonArray(pins.filter { it.kind == PinKind.ALBUM }.map { JsonPrimitive(it.title) }))
        put("settings", buildJsonObject {
            for ((name, setting) in snapshot.preferences.orEmpty()) {
                if (syncPortableSetting(name, setting.value)) put(name, setting.value)
            }
            if (snapshot.schemaVersion == 1) {
                snapshot.settings?.smartLyricSyncEnabled?.let { put("smart_lyric_sync_enabled", it.toString()) }
                snapshot.settings?.seamlessQualityUpgradeEnabled?.let {
                    put("seamless_quality_upgrade_enabled", it.toString())
                }
            }
        })
        put("plays", history.totalPlays)
        put("listenMs", history.totalListeningMs)
        put("losslessMs", history.losslessListeningMs)
        put("daily", buildJsonObject {
            for (date in days) put(date, JsonArray(listOf(
                JsonPrimitive(history.dailyPlays[date] ?: 0),
                JsonPrimitive(history.dailyMs[date] ?: 0L),
            )))
        })
        put("hourly", JsonArray(history.hourlyPlays.map { JsonPrimitive(it) }))
    }.toString()
}
