package app.dazzit.player.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.RemoteViews
import app.dazzit.player.R
import java.util.Locale

/**
 * Trip Playlist home-screen widget displaying live time remaining, progress bar,
 * current track info, and quick Play/Pause + Generate controls.
 */
class DazzitTripWidgetProvider : PlaybackWidget() {

    override fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val state = WidgetUpdater.current(context)
        val duration = state.durationMs.coerceAtLeast(0L)
        val pos = state.positionMs.coerceIn(0L, duration)
        val remaining = duration - pos
        val remainingText = if (duration > 0L) "${formatMmSs(remaining)} left" else "--:-- left"
        val title = state.title.ifBlank { "No active rive" }
        val subtitle = if (state.artist.isNotBlank()) {
            "${state.artist} • ${formatMmSs(pos)} / ${formatMmSs(duration)}"
        } else {
            "Tap to generate a Rive playlist"
        }

        val views = responsiveViews(manager, widgetId, WidgetSizeDp(180, 110)) { size ->
            val layout = if (size.height < 130) R.layout.widget_dazzit_trip_compact else R.layout.widget_dazzit_trip
            RemoteViews(context.packageName, layout).apply {
                setTextViewText(R.id.widget_trip_title, title)
                setTextViewText(R.id.widget_trip_subtitle, subtitle)
                setTextViewText(R.id.widget_trip_remaining, remainingText)
                setProgressBar(R.id.widget_trip_progress, 100, state.progressPercent, false)
                setTextViewText(R.id.widget_trip_play_pause, if (state.isPlaying) "Pause" else "Play")
                setOnClickPendingIntent(R.id.widget_trip_root, openAppIntent(context, 501))
                setOnClickPendingIntent(
                    R.id.widget_trip_play_pause,
                    WidgetCommands.intent(
                        context,
                        DazzitTripWidgetProvider::class.java,
                        if (state.isPlaying) WidgetCommands.PAUSE else WidgetCommands.PLAY,
                    ),
                )
                // The generator button lives on the Library's Playlists tab.
                setOnClickPendingIntent(R.id.widget_trip_next, openAppIntent(context, 503, "library:PLAYLISTS"))
            }
        }
        manager.updateAppWidget(widgetId, views)
    }

    private fun formatMmSs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }
}
