package app.dazzit.player.data

import java.util.UUID

internal data class PlaylistMerge(val playlists: List<CustomPlaylist>, val ids: Map<String, String>)

internal fun mergeBackupPlaylists(existing: List<CustomPlaylist>, incoming: List<CustomPlaylist>): PlaylistMerge {
    val result = existing.toMutableList()
    val used = existing.mapTo(mutableSetOf()) { it.id }
    val byContent = existing.associate { (it.name to it.trackIds) to it.id }.toMutableMap()
    val ids = mutableMapOf<String, String>()
    for (playlist in incoming) {
        require(playlist.id.isNotBlank() && playlist.id !in ids && playlist.name.isNotBlank())
        val content = playlist.name to playlist.trackIds
        ids[playlist.id] = byContent.getOrPut(content) {
            var id = playlist.id
            while (!used.add(id)) id = UUID.randomUUID().toString()
            result.add(playlist.copy(id = id))
            id
        }
    }
    return PlaylistMerge(result, ids)
}

private fun <T> mergeCounters(a: Map<String, T>, b: Map<String, T>, combine: (T, T) -> T): Map<String, T> =
    a.toMutableMap().apply {
        for ((key, value) in b) this[key] = this[key]?.let { combine(it, value) } ?: value
    }

/** Each counter is a lifetime high-water mark. Sessions may have grown since the last export. */
internal fun mergeListeningStats(a: ListeningStatsData, b: ListeningStatsData): ListeningStatsData {
    require(b.hourlyPlays.size == 24 && b.hourlyPlays.all { it >= 0 })
    require(b.totalPlays >= 0 && b.totalListeningMs >= 0 && b.losslessListeningMs >= 0)
    require(b.dailyPlays.values.all { it >= 0 } && b.dailyMs.values.all { it >= 0 })
    require(b.tracks.all { (id, track) -> id == track.id && track.plays >= 0 && track.listenMs >= 0 })
    require(b.playLog.size <= MAX_PLAY_LOG_ENTRIES && b.playLog.all { it.durationMs >= 0 })
    val tracks = mergeCounters(a.tracks, b.tracks) { old, new ->
        old.copy(plays = maxOf(old.plays, new.plays), listenMs = maxOf(old.listenMs, new.listenMs))
    }
    val dailyMs = mergeCounters(a.dailyMs, b.dailyMs, ::maxOf)
    val dailyPlays = mergeCounters(a.dailyPlays, b.dailyPlays, ::maxOf)
    val sessions = (a.playLog + b.playLog).groupBy { it.id to it.startedAtMs }
        .values.map { matches -> matches.maxBy { it.durationMs } }
        .sortedByDescending { it.startedAtMs }.take(MAX_PLAY_LOG_ENTRIES)
    return ListeningStatsData(
        totalListeningMs = maxOf(a.totalListeningMs, b.totalListeningMs, dailyMs.values.sum(), tracks.values.sumOf { it.listenMs }),
        totalPlays = maxOf(a.totalPlays, b.totalPlays, dailyPlays.values.sum(), tracks.values.sumOf { it.plays }),
        losslessListeningMs = maxOf(a.losslessListeningMs, b.losslessListeningMs),
        tracks = tracks,
        hourlyPlays = List(24) { maxOf(a.hourlyPlays.getOrElse(it) { 0 }, b.hourlyPlays[it]) },
        activeDates = a.activeDates + b.activeDates,
        dailyMs = dailyMs,
        dailyPlays = dailyPlays,
        playLog = sessions,
    )
}
