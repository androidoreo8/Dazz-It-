package app.dazzit.player.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.widget.DazzWazzItWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

private val listeningStatsDataStores = ConcurrentHashMap<String, DataStore<Preferences>>()

private val Context.listeningStatsDataStore: DataStore<Preferences>
    get() {
        val appCtx = applicationContext ?: this
        val file = appCtx.preferencesDataStoreFile("dazzit_listening_stats")
        val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return listeningStatsDataStores.getOrPut(key) {
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                produceFile = { file },
            )
        }
    }

const val MAX_PLAY_LOG_ENTRIES = 500

enum class JournalRange(val label: String, val days: Int?) {
    DAYS_7("7D", 7),
    DAYS_30("30D", 30),
    YEAR("Year", null),
    ALL("All", null),
}

@Serializable
data class TrackStatEntry(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val codecName: String,
    val isLossless: Boolean,
    val sampleRate: Int,
    val bitDepth: Int,
    val plays: Int = 0,
    val listenMs: Long = 0L,
)

@Serializable
data class ListeningSessionEntry(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val codecName: String,
    val isLossless: Boolean,
    val sampleRate: Int = 0,
    val bitDepth: Int = 0,
    val startedAtMs: Long = 0L,
    val durationMs: Long = 0L,
    val dateIso: String = "",
    val hourOfDay: Int = 0,
)

@Serializable
data class ListeningStatsData(
    val totalListeningMs: Long = 0L,
    val totalPlays: Int = 0,
    val losslessListeningMs: Long = 0L,
    val tracks: Map<String, TrackStatEntry> = emptyMap(),
    val hourlyPlays: List<Int> = List(24) { 0 },
    val activeDates: Set<String> = emptySet(),
    val dailyMs: Map<String, Long> = emptyMap(),
    val dailyPlays: Map<String, Int> = emptyMap(),
    val playLog: List<ListeningSessionEntry> = emptyList(),
)

data class HeatmapCell(
    val dateIso: String,
    val listenMs: Long,
    val plays: Int,
    val intensity: Int, // 0..4
)

data class TrendBar(
    val label: String,
    val dateIso: String,
    val listenMs: Long,
    val plays: Int,
)

data class ArtistStatSummary(
    val artist: String,
    val plays: Int,
    val listenMs: Long,
)

data class TrackStatSummary(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val codecName: String,
    val isLossless: Boolean,
    val sampleRate: Int,
    val bitDepth: Int,
    val plays: Int,
    val listenMs: Long,
)

data class DazzWazzItSummary(
    val totalListeningMs: Long = 0L,
    val totalMinutes: Int = 0,
    val formattedDuration: String = "0m",
    val totalPlays: Int = 0,
    val uniqueArtistsCount: Int = 0,
    val uniqueTracksCount: Int = 0,
    val activeDaysCount: Int = 0,
    val losslessPercent: Int = 0,
    val topArtists: List<ArtistStatSummary> = emptyList(),
    val topTracks: List<TrackStatSummary> = emptyList(),
    val topAlbum: String? = null,
    val topCodec: String? = null,
    val peakSampleRateHz: Int = 0,
    val peakBitDepth: Int = 0,
    val peakFormatLabel: String = "—",
    val peakHour: Int? = null,
    val peakHourLabel: String = "Anytime",
    val hourlyPlays: List<Int> = List(24) { 0 },
    val listenerPersona: String = "Studio Explorer",
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val todayListeningMs: Long = 0L,
    val todayPlays: Int = 0,
)

fun recordPlayStartInStats(
    data: ListeningStatsData,
    track: LibraryTrack,
    hourOfDay: Int,
    dateIso: String,
    timestampMs: Long = System.currentTimeMillis(),
): ListeningStatsData {
    val existing = data.tracks[track.id]
    val updatedEntry = TrackStatEntry(
        id = track.id,
        title = track.title,
        artist = track.artist,
        album = track.album,
        codecName = track.codec.name,
        isLossless = track.codec.isLossless(),
        sampleRate = track.format.sampleRate,
        bitDepth = track.format.bitDepth,
        plays = (existing?.plays ?: 0) + 1,
        listenMs = existing?.listenMs ?: 0L,
    )
    val buckets = data.hourlyPlays.toMutableList().apply {
        while (size < 24) add(0)
    }
    val safeHour = hourOfDay.coerceIn(0, 23)
    buckets[safeHour] = buckets[safeHour] + 1

    val session = ListeningSessionEntry(
        id = track.id,
        title = track.title,
        artist = track.artist,
        album = track.album,
        codecName = track.codec.name,
        isLossless = track.codec.isLossless(),
        sampleRate = track.format.sampleRate,
        bitDepth = track.format.bitDepth,
        startedAtMs = timestampMs,
        durationMs = 0L,
        dateIso = dateIso,
        hourOfDay = safeHour,
    )
    val nextLog = (listOf(session) + data.playLog).take(MAX_PLAY_LOG_ENTRIES)
    val nextDailyPlays = data.dailyPlays + (dateIso to ((data.dailyPlays[dateIso] ?: 0) + 1))

    return data.copy(
        totalPlays = data.totalPlays + 1,
        tracks = data.tracks + (track.id to updatedEntry),
        hourlyPlays = buckets.take(24),
        activeDates = data.activeDates + dateIso,
        dailyPlays = nextDailyPlays,
        playLog = nextLog,
    )
}

fun recordListeningDurationInStats(
    data: ListeningStatsData,
    track: LibraryTrack,
    deltaMs: Long,
    dateIso: String,
): ListeningStatsData {
    if (deltaMs <= 0L) return data
    val existing = data.tracks[track.id]
    val isLossless = track.codec.isLossless()
    val updatedEntry = TrackStatEntry(
        id = track.id,
        title = track.title,
        artist = track.artist,
        album = track.album,
        codecName = track.codec.name,
        isLossless = isLossless,
        sampleRate = track.format.sampleRate,
        bitDepth = track.format.bitDepth,
        plays = existing?.plays ?: 0,
        listenMs = (existing?.listenMs ?: 0L) + deltaMs,
    )
    val nextDailyMs = data.dailyMs + (dateIso to ((data.dailyMs[dateIso] ?: 0L) + deltaMs))
    val nextLog = if (data.playLog.isNotEmpty()) {
        val matchIdx = data.playLog.indexOfFirst { it.id == track.id && it.dateIso == dateIso }
        if (matchIdx >= 0) {
            data.playLog.toMutableList().apply {
                val target = this[matchIdx]
                this[matchIdx] = target.copy(durationMs = target.durationMs + deltaMs)
            }
        } else {
            data.playLog
        }
    } else {
        data.playLog
    }

    return data.copy(
        totalListeningMs = data.totalListeningMs + deltaMs,
        losslessListeningMs = data.losslessListeningMs + if (isLossless) deltaMs else 0L,
        tracks = data.tracks + (track.id to updatedEntry),
        activeDates = data.activeDates + dateIso,
        dailyMs = nextDailyMs,
        playLog = nextLog,
    )
}

private fun parseIsoDate(raw: String): LocalDate? =
    runCatching { LocalDate.parse(raw.take(10)) }.getOrNull()

/** Counters only. The play log belongs to this device and is left alone. */
internal fun ListeningStatsData.minus(other: ListeningStatsData): ListeningStatsData {
    fun <T> Map<String, T>.less(more: Map<String, T>, zero: T, take: (T, T) -> T) =
        mapValues { (key, value) -> more[key]?.let { take(value, it) } ?: value }.filterValues { it != zero }
    val daily = dailyPlays.less(other.dailyPlays, 0) { a, b -> (a - b).coerceAtLeast(0) }
    val dailyTime = dailyMs.less(other.dailyMs, 0L) { a, b -> (a - b).coerceAtLeast(0L) }
    return copy(
        totalListeningMs = (totalListeningMs - other.totalListeningMs).coerceAtLeast(0L),
        totalPlays = (totalPlays - other.totalPlays).coerceAtLeast(0),
        losslessListeningMs = (losslessListeningMs - other.losslessListeningMs).coerceAtLeast(0L),
        tracks = tracks.mapValues { (id, old) ->
            val extra = other.tracks[id] ?: return@mapValues old
            old.copy(
                plays = (old.plays - extra.plays).coerceAtLeast(0),
                listenMs = (old.listenMs - extra.listenMs).coerceAtLeast(0L),
            )
        }.filterValues { it.plays > 0 || it.listenMs > 0L },
        hourlyPlays = hourlyPlays.mapIndexed { hour, plays ->
            (plays - other.hourlyPlays.getOrElse(hour) { 0 }).coerceAtLeast(0)
        },
        activeDates = activeDates.filterTo(linkedSetOf()) {
            it !in other.activeDates || it in daily || it in dailyTime
        },
        dailyMs = dailyTime,
        dailyPlays = daily,
    )
}

fun computeCurrentStreak(activeDates: Set<String>, todayIso: String = LocalDate.now().toString()): Int {
    val parsed = activeDates.mapNotNull(::parseIsoDate).toSet()
    if (parsed.isEmpty()) return 0
    val today = parseIsoDate(todayIso) ?: LocalDate.now()
    var cursor = if (today in parsed) today else today.minusDays(1)
    if (cursor !in parsed) return 0
    var streak = 0
    while (cursor in parsed) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}

fun computeLongestStreak(activeDates: Set<String>): Int {
    val sorted = activeDates.mapNotNull(::parseIsoDate).distinct().sorted()
    if (sorted.isEmpty()) return 0
    var longest = 1
    var run = 1
    for (i in 1 until sorted.size) {
        if (sorted[i] == sorted[i - 1].plusDays(1)) {
            run++
            if (run > longest) longest = run
        } else {
            run = 1
        }
    }
    return longest
}

fun buildCalendarHeatmap(
    data: ListeningStatsData,
    todayIso: String = LocalDate.now().toString(),
    weeks: Int = 12,
): List<HeatmapCell> {
    val totalDays = (weeks.coerceIn(4, 24)) * 7
    val today = parseIsoDate(todayIso) ?: LocalDate.now()
    val start = today.minusDays((totalDays - 1).toLong())
    val dates = (0 until totalDays).map { start.plusDays(it.toLong()).toString() }
    val maxMs = dates.maxOfOrNull { data.dailyMs[it] ?: 0L } ?: 0L
    val maxPlays = dates.maxOfOrNull { data.dailyPlays[it] ?: 0 } ?: 0

    return dates.map { iso ->
        val ms = data.dailyMs[iso] ?: 0L
        val plays = data.dailyPlays[iso] ?: 0
        val active = ms > 0L || plays > 0 || iso in data.activeDates
        val ratio = when {
            maxMs > 0L -> ms.toFloat() / maxMs.toFloat()
            maxPlays > 0 -> plays.toFloat() / maxPlays.toFloat()
            active -> 0.35f
            else -> 0f
        }
        val intensity = when {
            !active || ratio <= 0f -> 0
            ratio < 0.25f -> 1
            ratio < 0.50f -> 2
            ratio < 0.78f -> 3
            else -> 4
        }
        HeatmapCell(dateIso = iso, listenMs = ms, plays = plays, intensity = intensity)
    }
}

fun buildDailyTrendBars(
    data: ListeningStatsData,
    range: JournalRange,
    todayIso: String = LocalDate.now().toString(),
): List<TrendBar> {
    val today = parseIsoDate(todayIso) ?: LocalDate.now()
    val days = when (range) {
        JournalRange.DAYS_7 -> 7
        JournalRange.DAYS_30 -> 30
        JournalRange.YEAR -> {
            val months = (1..today.monthValue).map { today.withDayOfMonth(1).withMonth(it) }
            return months.map { first ->
                val last = minOf(first.lengthOfMonth(), if (first.month == today.month) today.dayOfMonth else 31)
                val dates = (1..last).map { first.withDayOfMonth(it).toString() }
                TrendBar(
                    label = first.format(DateTimeFormatter.ofPattern("MMM")),
                    dateIso = first.toString(),
                    listenMs = dates.sumOf { data.dailyMs[it] ?: 0L },
                    plays = dates.sumOf { data.dailyPlays[it] ?: 0 },
                )
            }
        }
        JournalRange.ALL -> 14
    }
    val fmt = DateTimeFormatter.ofPattern(if (days <= 7) "EEE" else "M/d")
    val start = today.minusDays((days - 1).toLong())
    return (0 until days).map { offset ->
        val d = start.plusDays(offset.toLong())
        val iso = d.toString()
        TrendBar(
            label = d.format(fmt),
            dateIso = iso,
            listenMs = data.dailyMs[iso] ?: 0L,
            plays = data.dailyPlays[iso] ?: 0,
        )
    }
}

fun groupTimelineByDate(
    playLog: List<ListeningSessionEntry>,
): List<Pair<String, List<ListeningSessionEntry>>> {
    if (playLog.isEmpty()) return emptyList()
    return playLog
        .sortedByDescending { it.startedAtMs }
        .groupBy { it.dateIso.ifBlank { "Recent" } }
        .entries
        .sortedByDescending { it.key }
        .map { it.key to it.value }
}

fun computeRangeSummary(
    data: ListeningStatsData,
    range: JournalRange,
    todayIso: String = LocalDate.now().toString(),
): DazzWazzItSummary {
    if (range == JournalRange.ALL) {
        return computeDazzWazzItSummary(data, todayIso)
    }
    val today = parseIsoDate(todayIso) ?: LocalDate.now()
    val cutoff = if (range == JournalRange.YEAR) today.withDayOfYear(1)
        else today.minusDays((requireNotNull(range.days) - 1).toLong())
    val filteredLog = data.playLog.filter { entry ->
        val d = parseIsoDate(entry.dateIso)
        d != null && !d.isBefore(cutoff) && !d.isAfter(today)
    }
    val dates = data.activeDates + data.dailyMs.filterValues { it > 0L }.keys +
        data.dailyPlays.filterValues { it > 0 }.keys + filteredLog.map { it.dateIso }
    val filteredDates = dates.filter { iso ->
        val d = parseIsoDate(iso)
        d != null && !d.isBefore(cutoff) && !d.isAfter(today)
    }.toSet()
    val hourly = IntArray(24)
    val trackMap = linkedMapOf<String, TrackStatEntry>()
    var losslessMs = 0L
    for (entry in filteredLog) {
        val h = entry.hourOfDay.coerceIn(0, 23)
        hourly[h]++
        if (entry.isLossless) losslessMs += entry.durationMs
        val prev = trackMap[entry.id]
        trackMap[entry.id] = TrackStatEntry(
            id = entry.id,
            title = entry.title,
            artist = entry.artist,
            album = entry.album,
            codecName = entry.codecName,
            isLossless = entry.isLossless,
            sampleRate = entry.sampleRate,
            bitDepth = entry.bitDepth,
            plays = (prev?.plays ?: 0) + 1,
            listenMs = (prev?.listenMs ?: 0L) + entry.durationMs,
        )
    }
    // Some imports and older sessions retain only daily counters. Merge per date so
    // covered days count once, and never substitute lifetime rankings for a range.
    val byDay = filteredLog.groupBy { it.dateIso }
    val effectiveTotalMs = filteredDates.sumOf { day ->
        maxOf(data.dailyMs[day] ?: 0L, byDay[day].orEmpty().sumOf { it.durationMs })
    }
    val plays = filteredDates.sumOf { day ->
        maxOf(data.dailyPlays[day] ?: 0, byDay[day].orEmpty().size)
    }
    val synthetic = ListeningStatsData(
        totalListeningMs = effectiveTotalMs,
        totalPlays = plays,
        losslessListeningMs = losslessMs,
        tracks = trackMap,
        hourlyPlays = hourly.toList(),
        activeDates = filteredDates,
        dailyMs = data.dailyMs,
        dailyPlays = data.dailyPlays,
        playLog = filteredLog,
    )
    return computeDazzWazzItSummary(synthetic, todayIso)
}

fun computeDazzWazzItSummary(
    data: ListeningStatsData,
    todayIso: String = LocalDate.now().toString(),
): DazzWazzItSummary {
    val entries = data.tracks.values.filter { it.plays > 0 || it.listenMs > 0L }
    val totalMinutes = (data.totalListeningMs / 60_000L).toInt()
    val formattedDuration = formatWrappedDuration(data.totalListeningMs)

    val topArtists = entries
        .groupBy { it.artist.ifBlank { "Unknown Artist" } }
        .map { (artist, group) ->
            ArtistStatSummary(
                artist = artist,
                plays = group.sumOf { it.plays },
                listenMs = group.sumOf { it.listenMs },
            )
        }
        .sortedWith(
            compareByDescending<ArtistStatSummary> { it.listenMs }
                .thenByDescending { it.plays }
                .thenBy { it.artist },
        )
        .take(5)

    val topTracks = entries
        .map {
            TrackStatSummary(
                id = it.id,
                title = it.title,
                artist = it.artist,
                album = it.album,
                codecName = it.codecName,
                isLossless = it.isLossless,
                sampleRate = it.sampleRate,
                bitDepth = it.bitDepth,
                plays = it.plays,
                listenMs = it.listenMs,
            )
        }
        .sortedWith(
            compareByDescending<TrackStatSummary> { it.listenMs }
                .thenByDescending { it.plays }
                .thenBy { it.title },
        )
        .take(5)

    val topAlbum = entries
        .groupBy { it.album.ifBlank { "Unknown Album" } }
        .maxByOrNull { (_, group) -> group.sumOf { it.listenMs } * 1000L + group.sumOf { it.plays } }
        ?.key

    val topCodec = entries
        .groupBy { it.codecName }
        .maxByOrNull { (_, group) -> group.sumOf { it.listenMs } * 1000L + group.sumOf { it.plays } }
        ?.key

    val losslessPercent = when {
        data.totalListeningMs > 0L ->
            ((data.losslessListeningMs.toDouble() / data.totalListeningMs.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 100)
        entries.isNotEmpty() -> {
            val totalTrackPlays = entries.sumOf { it.plays }.coerceAtLeast(1)
            val losslessPlays = entries.filter { it.isLossless }.sumOf { it.plays }
            ((losslessPlays.toDouble() / totalTrackPlays.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 100)
        }
        else -> 0
    }

    val peakRate = entries.maxOfOrNull { it.sampleRate } ?: 0
    val peakDepth = entries.filter { it.sampleRate == peakRate }.maxOfOrNull { it.bitDepth }
        ?: entries.maxOfOrNull { it.bitDepth }
        ?: 0
    val peakFormatLabel = if (peakRate > 0 && peakDepth > 0) {
        val kHz = if (peakRate % 1000 == 0) "${peakRate / 1000}" else String.format(java.util.Locale.US, "%.1f", peakRate / 1000f)
        "$peakDepth-bit, $kHz kHz"
    } else {
        "—"
    }

    val buckets = (0 until 24).map { idx -> data.hourlyPlays.getOrElse(idx) { 0 } }
    val peakHourEntry = buckets.withIndex().maxByOrNull { it.value }
    val peakHour = if (peakHourEntry != null && peakHourEntry.value > 0) peakHourEntry.index else null
    val peakHourLabel = peakHour?.let(::formatPeakHourLabel) ?: "Anytime"

    val persona = when {
        data.totalPlays == 0 -> "Studio Explorer"
        peakHour != null && (peakHour >= 22 || peakHour <= 4) -> "Night Owl"
        peakRate >= 88_200 -> "Hi-Res Explorer"
        losslessPercent >= 80 -> "Lossless Purist"
        topArtists.size >= 4 -> "Crate Digger"
        else -> "Studio Curator"
    }

    return DazzWazzItSummary(
        totalListeningMs = data.totalListeningMs,
        totalMinutes = totalMinutes,
        formattedDuration = formattedDuration,
        totalPlays = data.totalPlays,
        uniqueArtistsCount = entries.map { it.artist }.distinct().size,
        uniqueTracksCount = entries.size,
        activeDaysCount = data.activeDates.size,
        losslessPercent = losslessPercent,
        topArtists = topArtists,
        topTracks = topTracks,
        topAlbum = topAlbum,
        topCodec = topCodec,
        peakSampleRateHz = peakRate,
        peakBitDepth = peakDepth,
        peakFormatLabel = peakFormatLabel,
        peakHour = peakHour,
        peakHourLabel = peakHourLabel,
        hourlyPlays = buckets,
        listenerPersona = persona,
        currentStreakDays = computeCurrentStreak(data.activeDates, todayIso),
        longestStreakDays = computeLongestStreak(data.activeDates),
        todayListeningMs = data.dailyMs[todayIso] ?: 0L,
        todayPlays = data.dailyPlays[todayIso] ?: 0,
    )
}

fun formatWrappedDuration(ms: Long): String {
    if (ms <= 0L) return "0m"
    val totalSeconds = ms / 1000L
    if (totalSeconds < 60L) return "${totalSeconds}s"
    val totalMinutes = totalSeconds / 60L
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return when {
        hours > 0L && mins > 0L -> "${hours}h ${mins}m"
        hours > 0L -> "${hours}h"
        else -> "${totalMinutes}m"
    }
}

private fun formatPeakHourLabel(hour: Int): String {
    val h = hour.coerceIn(0, 23)
    val amPm = if (h < 12) "AM" else "PM"
    val h12 = when (val mod = h % 12) {
        0 -> 12
        else -> mod
    }
    val mood = when (h) {
        in 5..11 -> "Morning"
        in 12..16 -> "Afternoon"
        in 17..20 -> "Evening"
        else -> "Late Night"
    }
    return "$h12 $amPm, $mood"
}

class ListeningStatsRepository(private val context: Context) {

    private object Keys {
        val STATS_JSON = stringPreferencesKey("stats_json")
        val PROFILE_UNDO = stringPreferencesKey("profile_undo")
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val statsFlow: Flow<ListeningStatsData> = context.listeningStatsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            val raw = prefs[Keys.STATS_JSON]
            if (raw.isNullOrBlank()) {
                ListeningStatsData()
            } else {
                runCatching { json.decodeFromString<ListeningStatsData>(raw) }
                    .getOrDefault(ListeningStatsData())
            }
        }
        .flowOn(Dispatchers.IO)

    suspend fun recordPlayStart(track: LibraryTrack, hourOfDay: Int, dateIso: String) {
        var latest = ListeningStatsData()
        context.listeningStatsDataStore.edit { prefs ->
            val current = decode(prefs[Keys.STATS_JSON])
            latest = recordPlayStartInStats(current, track, hourOfDay, dateIso)
            prefs[Keys.STATS_JSON] = json.encodeToString(latest)
        }
        app.dazzit.player.sync.profileEdited()
        DazzWazzItWidgetProvider.syncAndRefresh(context, latest, dateIso)
    }

    suspend fun recordListeningDuration(track: LibraryTrack, deltaMs: Long, dateIso: String) {
        if (deltaMs <= 0L) return
        var latest = ListeningStatsData()
        context.listeningStatsDataStore.edit { prefs ->
            val current = decode(prefs[Keys.STATS_JSON])
            latest = recordListeningDurationInStats(current, track, deltaMs, dateIso)
            prefs[Keys.STATS_JSON] = json.encodeToString(latest)
        }
        app.dazzit.player.sync.profileEdited()
        DazzWazzItWidgetProvider.syncAndRefresh(context, latest, dateIso)
    }

    private fun snapshot(prefs: Preferences): ListeningStatsData =
        prefs[Keys.STATS_JSON]?.let { json.decodeFromString<ListeningStatsData>(it) } ?: ListeningStatsData()

    internal suspend fun backup() = snapshot(context.listeningStatsDataStore.data.first())

    internal suspend fun restore(incoming: ListeningStatsData, profile: Boolean = false) {
        var latest = ListeningStatsData()
        context.listeningStatsDataStore.edit { prefs ->
            latest = if (profile) mergeProfileHistory(snapshot(prefs), incoming)
                else mergeListeningStats(snapshot(prefs), incoming)
            prefs[Keys.STATS_JSON] = json.encodeToString(latest)
        }
        DazzWazzItWidgetProvider.syncAndRefresh(context, latest, LocalDate.now().toString())
    }

    /** Undo of a device sync. Anything played since stays counted. */
    internal suspend fun subtract(extra: ListeningStatsData, undoId: String) {
        var latest = ListeningStatsData()
        context.listeningStatsDataStore.edit { prefs ->
            latest = snapshot(prefs)
            if (prefs[Keys.PROFILE_UNDO] == undoId) return@edit
            latest = latest.minus(extra)
            prefs[Keys.PROFILE_UNDO] = undoId
            prefs[Keys.STATS_JSON] = json.encodeToString(latest)
        }
        DazzWazzItWidgetProvider.syncAndRefresh(context, latest, LocalDate.now().toString())
    }

    private fun decode(raw: String?): ListeningStatsData {
        if (raw.isNullOrBlank()) return ListeningStatsData()
        return runCatching { json.decodeFromString<ListeningStatsData>(raw) }
            .getOrDefault(ListeningStatsData())
    }
}
