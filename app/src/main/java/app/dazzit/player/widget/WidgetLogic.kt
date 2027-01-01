package app.dazzit.player.widget

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** The song on either side of the playing one, for faces that show more than one cover. */
internal data class WidgetNeighbour(val title: String = "", val uri: String = "", val coverUrl: String = "") {
    val isEmpty: Boolean get() = title.isBlank() && uri.isBlank()
}

/** What the playback widgets show. Kept free of Android types so the rules can be unit tested. */
internal data class WidgetPlayerState(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val uri: String = "",
    val coverUrl: String = "",
    val codec: String = "",
    val route: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val liked: Boolean = false,
    val mode: String = "",
    val before: WidgetNeighbour = WidgetNeighbour(),
    val after: WidgetNeighbour = WidgetNeighbour(),
    val transportLocked: Boolean = false,
) {
    val hasTrack: Boolean get() = title.isNotBlank() || uri.isNotBlank()
    val progressPercent: Int
        get() = if (durationMs > 0L) ((positionMs * 100L) / durationMs).toInt().coerceIn(0, 100) else 0
}

/**
 * [live] is what this process has published, or null if it has not published anything yet (the app
 * was killed). A saved track is only ever shown as paused. [masked] hides the track on purpose.
 */
internal fun resolveWidgetState(
    live: WidgetPlayerState?,
    saved: WidgetPlayerState?,
    masked: Boolean,
): WidgetPlayerState {
    val remembered = saved?.copy(isPlaying = false, route = "")
    return when {
        live == null -> remembered ?: WidgetPlayerState()
        live.hasTrack || masked -> live
        else -> remembered ?: live
    }
}

/** Redraw on anything visible changing, and otherwise only often enough to move the progress bar. */
internal fun shouldPushWidgets(
    last: WidgetPlayerState?,
    next: WidgetPlayerState,
    elapsedSinceLastMs: Long,
    everyMs: Long = 30_000L,
): Boolean {
    if (last == null) return true
    if (last.copy(positionMs = 0L) != next.copy(positionMs = 0L)) return true
    if (!next.isPlaying) return next.positionMs != last.positionMs && elapsedSinceLastMs >= 1_000L
    val seeked = abs(next.positionMs - (last.positionMs + elapsedSinceLastMs)) > 5_000L
    return seeked || elapsedSinceLastMs >= everyMs
}

internal data class WidgetSizeDp(val width: Int, val height: Int)

/**
 * The launcher reports the portrait cell as (minWidth, maxHeight) and the landscape cell as
 * (maxWidth, minHeight). Returns portrait to landscape.
 */
internal fun widgetOrientationSizes(
    minWidth: Int,
    maxWidth: Int,
    minHeight: Int,
    maxHeight: Int,
    fallback: WidgetSizeDp,
): Pair<WidgetSizeDp, WidgetSizeDp> {
    fun pick(value: Int, other: Int) = if (value > 0) value else other
    val portrait = WidgetSizeDp(pick(minWidth, fallback.width), pick(maxHeight, pick(minHeight, fallback.height)))
    val landscape = WidgetSizeDp(pick(maxWidth, pick(minWidth, fallback.width)), pick(minHeight, fallback.height))
    return portrait to landscape
}

/** The listening numbers the stats widget shows, kept so it can draw without the whole history. */
@Serializable
internal data class WidgetStatsState(
    val date: String = "",
    val todayMs: Long = 0L,
    val todayPlays: Int = 0,
    /** Listening time of the last seven days, today last. */
    val week: List<Long> = List(7) { 0L },
    val streak: Int = 0,
    val topArtist: String = "",
    val topSong: String = "",
) {
    val weekMs: Long get() = week.sum()

    /** Today against the best of the last seven days. */
    val todayShare: Float
        get() {
            val best = week.maxOrNull() ?: 0L
            return if (best <= 0L) 0f else (todayMs.toFloat() / best).coerceIn(0f, 1f)
        }
}

/** Yesterday's "today" must not survive midnight, so the saved week moves on by the days that passed. */
internal fun statsForToday(saved: WidgetStatsState, today: LocalDate): WidgetStatsState {
    val then = runCatching { LocalDate.parse(saved.date) }.getOrNull() ?: return saved
    val passed = ChronoUnit.DAYS.between(then, today)
    if (passed <= 0L) return saved
    val gap = passed.coerceAtMost(7L).toInt()
    return saved.copy(
        date = today.toString(),
        todayMs = 0L,
        todayPlays = 0,
        week = (saved.week + List(gap) { 0L }).takeLast(7),
        streak = if (passed == 1L) saved.streak else 0,
    )
}

/** Listening is recorded twice a minute; the widget only follows in steps a person would notice. */
internal fun statsWorthDrawing(shown: WidgetStatsState?, next: WidgetStatsState): Boolean {
    if (shown == null || shown.date != next.date || shown.streak != next.streak) return true
    if (shown.todayPlays != next.todayPlays || shown.topArtist != next.topArtist || shown.topSong != next.topSong) return true
    return abs(next.todayMs - shown.todayMs) >= 5 * 60_000L || next.weekMs < shown.weekMs
}

/** "3 min left" rather than seconds, which would be wrong again a moment later. */
internal fun timeLeft(positionMs: Long, durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val minutes = ((durationMs - positionMs).coerceAtLeast(0L) + 30_000L) / 60_000L
    return when {
        minutes <= 0L -> "Under a minute left"
        minutes < 60L -> "$minutes min left"
        else -> "${minutes / 60L} h ${minutes % 60L} min left"
    }
}
