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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
data class ListeningStatsData(
    val totalListeningMs: Long = 0L,
    val totalPlays: Int = 0,
    val losslessListeningMs: Long = 0L,
    val tracks: Map<String, TrackStatEntry> = emptyMap(),
    val hourlyPlays: List<Int> = List(24) { 0 },
    val activeDates: Set<String> = emptySet(),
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
)

fun recordPlayStartInStats(
    data: ListeningStatsData,
    track: LibraryTrack,
    hourOfDay: Int,
    dateIso: String,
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

    return data.copy(
        totalPlays = data.totalPlays + 1,
        tracks = data.tracks + (track.id to updatedEntry),
        hourlyPlays = buckets.take(24),
        activeDates = data.activeDates + dateIso,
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
    return data.copy(
        totalListeningMs = data.totalListeningMs + deltaMs,
        losslessListeningMs = data.losslessListeningMs + if (isLossless) deltaMs else 0L,
        tracks = data.tracks + (track.id to updatedEntry),
        activeDates = data.activeDates + dateIso,
    )
}

fun computeDazzWazzItSummary(data: ListeningStatsData): DazzWazzItSummary {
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
        "$peakDepth-bit / $kHz kHz"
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
    return "$h12 $amPm · $mood"
}

class ListeningStatsRepository(private val context: Context) {

    private object Keys {
        val STATS_JSON = stringPreferencesKey("stats_json")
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

    suspend fun recordPlayStart(track: LibraryTrack, hourOfDay: Int, dateIso: String) {
        context.listeningStatsDataStore.edit { prefs ->
            val current = decode(prefs[Keys.STATS_JSON])
            val updated = recordPlayStartInStats(current, track, hourOfDay, dateIso)
            prefs[Keys.STATS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun recordListeningDuration(track: LibraryTrack, deltaMs: Long, dateIso: String) {
        if (deltaMs <= 0L) return
        context.listeningStatsDataStore.edit { prefs ->
            val current = decode(prefs[Keys.STATS_JSON])
            val updated = recordListeningDurationInStats(current, track, deltaMs, dateIso)
            prefs[Keys.STATS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun clearStats() {
        context.listeningStatsDataStore.edit { prefs ->
            prefs[Keys.STATS_JSON] = json.encodeToString(ListeningStatsData())
        }
    }

    private fun decode(raw: String?): ListeningStatsData {
        if (raw.isNullOrBlank()) return ListeningStatsData()
        return runCatching { json.decodeFromString<ListeningStatsData>(raw) }
            .getOrDefault(ListeningStatsData())
    }
}
