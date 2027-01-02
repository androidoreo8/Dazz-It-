package app.dazzit.player.data

import java.util.UUID

internal data class PlaylistMerge(val playlists: List<CustomPlaylist>, val ids: Map<String, String>)

internal fun mergeBackupPlaylists(existing: List<CustomPlaylist>, incoming: List<CustomPlaylist>): PlaylistMerge {
    val result = existing.toMutableList()
    val used = existing.mapTo(mutableSetOf()) { it.id }
    // Reserve exact matches first. Each existing list may satisfy only one incoming
    // ID, even when several independent lists have the same name and songs.
    val byId = existing.associateBy { it.id }
    val exact = incoming.filter { playlist ->
        val old = byId[playlist.id]
        old != null && old.name == playlist.name && old.trackIds == playlist.trackIds
    }.mapTo(mutableSetOf()) { it.id }
    val byContent = existing.asReversed().filterNot { it.id in exact }
        .groupByTo(mutableMapOf(), { it.name to it.trackIds }, { it.id })
    val ids = mutableMapOf<String, String>()
    for (playlist in incoming) {
        require(playlist.id.isNotBlank() && playlist.id !in ids && playlist.name.isNotBlank())
        val match = if (playlist.id in exact) playlist.id
            else byContent[playlist.name to playlist.trackIds]?.removeLastOrNull()
        val target = match ?: run {
            var id = playlist.id
            while (!used.add(id)) id = UUID.randomUUID().toString()
            result.add(playlist.copy(id = id))
            id
        }
        ids[playlist.id] = target
    }
    return PlaylistMerge(result, ids)
}

private fun <T> mergeCounters(a: Map<String, T>, b: Map<String, T>, combine: (T, T) -> T): Map<String, T> =
    a.toMutableMap().apply {
        for ((key, value) in b) this[key] = this[key]?.let { combine(it, value) } ?: value
    }

/** The log is capped. Count every known session once and keep larger lifetime counters. */
internal fun mergeListeningStats(a: ListeningStatsData, b: ListeningStatsData): ListeningStatsData {
    require(b.hourlyPlays.size == 24 && b.hourlyPlays.all { it >= 0 })
    require(b.totalPlays >= 0 && b.totalListeningMs >= 0 && b.losslessListeningMs >= 0)
    require(b.dailyPlays.values.all { it >= 0 } && b.dailyMs.values.all { it >= 0 })
    require(b.tracks.all { (id, track) -> id == track.id && track.plays >= 0 && track.listenMs >= 0 })
    require(b.playLog.size <= MAX_PLAY_LOG_ENTRIES && b.playLog.all { it.durationMs >= 0 })
    val sessions = (a.playLog + b.playLog).groupBy { it.id to it.startedAtMs }
        .values.map { matches -> matches.maxBy { it.durationMs } }
        .sortedByDescending { it.startedAtMs }
    val loggedTracks = sessions.groupBy { it.id }.mapValues { (id, plays) ->
        val track = plays.first()
        TrackStatEntry(id, track.title, track.artist, track.album, track.codecName, track.isLossless,
            track.sampleRate, track.bitDepth, plays.size, plays.sumOf { it.durationMs })
    }
    fun larger(old: TrackStatEntry, new: TrackStatEntry) =
        old.copy(plays = maxOf(old.plays, new.plays), listenMs = maxOf(old.listenMs, new.listenMs))
    val tracks = mergeCounters(mergeCounters(a.tracks, b.tracks, ::larger), loggedTracks, ::larger)
    val days = sessions.filter { it.dateIso.isNotBlank() }.groupBy { it.dateIso }
    val dailyMs = mergeCounters(mergeCounters(a.dailyMs, b.dailyMs, ::maxOf),
        days.mapValues { (_, plays) -> plays.sumOf { it.durationMs } }, ::maxOf)
    val dailyPlays = mergeCounters(mergeCounters(a.dailyPlays, b.dailyPlays, ::maxOf),
        days.mapValues { it.value.size }, ::maxOf)
    val hours = sessions.groupingBy { it.hourOfDay }.eachCount()
    return ListeningStatsData(
        totalListeningMs = maxOf(a.totalListeningMs, b.totalListeningMs, dailyMs.values.sum(), tracks.values.sumOf { it.listenMs }),
        totalPlays = maxOf(a.totalPlays, b.totalPlays, dailyPlays.values.sum(), tracks.values.sumOf { it.plays }),
        losslessListeningMs = maxOf(a.losslessListeningMs, b.losslessListeningMs,
            sessions.filter { it.isLossless }.sumOf { it.durationMs }),
        tracks = tracks,
        hourlyPlays = List(24) { maxOf(a.hourlyPlays.getOrElse(it) { 0 }, b.hourlyPlays[it], hours[it] ?: 0) },
        activeDates = a.activeDates + b.activeDates + days.keys,
        dailyMs = dailyMs,
        dailyPlays = dailyPlays,
        playLog = sessions.take(MAX_PLAY_LOG_ENTRIES),
    )
}

/** A profile already counted every writer. Local file IDs may differ for the same
 * play, so summing the per-file rows would count restored copies twice. */
internal fun mergeProfileHistory(local: ListeningStatsData, floors: ListeningStatsData): ListeningStatsData =
    mergeListeningStats(local, floors).copy(
        totalPlays = maxOf(local.totalPlays, floors.totalPlays),
        totalListeningMs = maxOf(local.totalListeningMs, floors.totalListeningMs),
        losslessListeningMs = maxOf(local.losslessListeningMs, floors.losslessListeningMs),
    )
