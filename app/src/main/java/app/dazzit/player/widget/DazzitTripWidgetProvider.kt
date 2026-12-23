package app.dazzit.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.dazzit.player.MainActivity
import app.dazzit.player.R
import app.dazzit.player.hardware.PlaybackService
import app.dazzit.player.hardware.PlaybackSessionBridge
import java.util.Locale

/**
 * Trip Playlist home-screen widget displaying live time remaining, progress bar,
 * current track info, and quick Play/Pause + Skip controls.
 */
class DazzitTripWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val snap = PlaybackSessionBridge.currentSnapshot()
        val duration = snap.durationMs.coerceAtLeast(0L)
        val pos = snap.positionMs.coerceIn(0L, duration)
        val remaining = (duration - pos).coerceAtLeast(0L)
        val progress = if (duration > 0L) ((pos * 100L) / duration).toInt().coerceIn(0, 100) else 0
        val remainingText = if (duration > 0L) "${formatMmSs(remaining)} left" else "--:-- left"
        val title = snap.track?.title?.takeIf { it.isNotBlank() } ?: "No active rive"
        val artistName = snap.track?.artist?.takeIf { it.isNotBlank() }
        val subtitle = if (artistName != null) "$artistName • ${formatMmSs(pos)} / ${formatMmSs(duration)}"
        else "Tap to generate a Rive playlist"

        val openApp = PendingIntent.getActivity(
            context,
            501,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val playPauseIntent = PendingIntent.getService(
            context,
            502,
            Intent(context, PlaybackService::class.java).apply { action = PlaybackService.ACTION_PLAY_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val generateRiveIntent = PendingIntent.getActivity(
            context,
            503,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_rive_generator", true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        ids.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_dazzit_trip).apply {
                setTextViewText(R.id.widget_trip_title, title)
                setTextViewText(R.id.widget_trip_subtitle, subtitle)
                setTextViewText(R.id.widget_trip_remaining, remainingText)
                setProgressBar(R.id.widget_trip_progress, 100, progress, false)
                setTextViewText(R.id.widget_trip_play_pause, if (snap.isPlaying) "Pause" else "Play")
                setOnClickPendingIntent(R.id.widget_trip_root, openApp)
                setOnClickPendingIntent(R.id.widget_trip_play_pause, playPauseIntent)
                setOnClickPendingIntent(R.id.widget_trip_next, generateRiveIntent)
            }
            manager.updateAppWidget(widgetId, views)
        }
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
