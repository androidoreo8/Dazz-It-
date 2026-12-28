package app.dazzit.player.widget

import java.time.LocalDate
import kotlin.math.abs

/** What the playback widgets show. Kept free of Android types so the rules can be unit tested. */
internal data class WidgetPlayerState(
    val title: String = "",
    val artist: String = "",
    val uri: String = "",
    val coverUrl: String = "",
    val codec: String = "",
    val route: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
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
): Boolean {
    if (last == null) return true
    if (last.copy(positionMs = 0L) != next.copy(positionMs = 0L)) return true
    if (!next.isPlaying) return next.positionMs != last.positionMs && elapsedSinceLastMs >= 1_000L
    val seeked = abs(next.positionMs - (last.positionMs + elapsedSinceLastMs)) > 5_000L
    return seeked || elapsedSinceLastMs >= 10_000L
}

internal enum class PlayerWidgetSize { SMALL, MEDIUM, LARGE }

internal fun playerWidgetSize(widthDp: Int, heightDp: Int): PlayerWidgetSize = when {
    heightDp < PLAYER_MEDIUM_MIN_HEIGHT_DP || widthDp < 180 -> PlayerWidgetSize.SMALL
    heightDp >= PLAYER_LARGE_MIN_HEIGHT_DP && widthDp >= 200 -> PlayerWidgetSize.LARGE
    else -> PlayerWidgetSize.MEDIUM
}

internal const val PLAYER_MEDIUM_MIN_HEIGHT_DP = 110
internal const val PLAYER_LARGE_MIN_HEIGHT_DP = 210

/** What still fits in the one-row player widget at this width. */
internal data class SmallPlayerParts(val artwork: Boolean, val previous: Boolean, val next: Boolean)

internal fun smallPlayerParts(widthDp: Int): SmallPlayerParts = SmallPlayerParts(
    artwork = widthDp >= 180,
    previous = widthDp >= 320,
    next = widthDp >= 230,
)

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

internal data class WazzItFigures(val todayTime: String, val subtitle: String, val streak: String)

/** Yesterday's cached "today" numbers must not survive midnight. */
internal fun wazzItFiguresFor(cachedDate: String?, today: LocalDate, cached: WazzItFigures): WazzItFigures {
    if (cachedDate == null || cachedDate == today.toString()) return cached
    val streakAlive = cachedDate == today.minusDays(1).toString()
    return WazzItFigures(
        todayTime = "0m",
        subtitle = "Today · 0 plays",
        streak = if (streakAlive) cached.streak else "0d streak",
    )
}
