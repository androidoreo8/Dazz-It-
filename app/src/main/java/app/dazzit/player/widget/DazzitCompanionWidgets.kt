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

private fun openAppIntent(context: Context, requestCode: Int): PendingIntent =
    PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

private fun playbackActionIntent(context: Context, action: String, requestCode: Int): PendingIntent =
    PendingIntent.getService(
        context,
        requestCode,
        Intent(context, PlaybackService::class.java).apply { this.action = action },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

/** Home hub widget with live track title + Play / Recap quick pills. */
class DazzitHomeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val snap = PlaybackSessionBridge.currentSnapshot()
        val label = snap.track?.title?.takeIf { it.isNotBlank() } ?: "Jump into your music"
        ids.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_dazzit_home).apply {
                setTextViewText(R.id.widget_home_now_playing, label)
                setTextViewText(R.id.widget_home_btn_play, if (snap.isPlaying) "Pause" else "Play")
                setOnClickPendingIntent(R.id.widget_home_root, openAppIntent(context, 101))
                setOnClickPendingIntent(
                    R.id.widget_home_btn_play,
                    playbackActionIntent(context, PlaybackService.ACTION_PLAY_PAUSE, 102),
                )
                setOnClickPendingIntent(R.id.widget_home_btn_recap, openAppIntent(context, 103))
            }
            manager.updateAppWidget(widgetId, views)
        }
    }
}

/**
 * Responsive Now Playing widget: adapts artwork, artist name, codec badge, seekbar,
 * and transport controls automatically based on the user's home-screen widget size.
 */
class DazzitPlayerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { widgetId -> updateWidget(context, manager, widgetId) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        updateWidget(context, manager, widgetId)
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val snap = PlaybackSessionBridge.currentSnapshot()
        val opts = manager.getAppWidgetOptions(widgetId)
        val minW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220) ?: 220
        val minH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 90) ?: 90
        val isCompact = minH < 90 || minW < 190
        val isWide = minW >= 250

        val title = snap.track?.title?.takeIf { it.isNotBlank() } ?: "Not Playing"
        val artist = snap.track?.artist?.takeIf { it.isNotBlank() } ?: "Tap to open Dazz It!"
        val progress = if (snap.durationMs > 0L) {
            ((snap.positionMs * 100L) / snap.durationMs).toInt().coerceIn(0, 100)
        } else 0
        val codecBadge = snap.route?.takeIf { it.isNotBlank() }?.uppercase() ?: "READY"
        val artBmp = runCatching {
            val uri = snap.track?.uri ?: return@runCatching null
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val optsBounds = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                android.graphics.BitmapFactory.decodeStream(stream, null, optsBounds)
            }
        }.getOrNull()

        val views = RemoteViews(context.packageName, R.layout.widget_dazzit_player).apply {
            setTextViewText(R.id.widget_player_title, title)
            setTextViewText(R.id.widget_player_artist, artist)
            setTextViewText(R.id.widget_player_codec, codecBadge)
            setProgressBar(R.id.widget_player_progress, 100, progress, false)

            // Size-responsive visibility
            setViewVisibility(R.id.widget_player_badge, if (isCompact) android.view.View.GONE else android.view.View.VISIBLE)
            setViewVisibility(R.id.widget_player_artist, if (isCompact) android.view.View.GONE else android.view.View.VISIBLE)
            setViewVisibility(R.id.widget_player_codec, if (isWide && !isCompact) android.view.View.VISIBLE else android.view.View.GONE)
            setViewVisibility(R.id.widget_player_progress, if (isCompact) android.view.View.GONE else android.view.View.VISIBLE)
            setViewVisibility(R.id.widget_player_prev, if (minW < 160) android.view.View.GONE else android.view.View.VISIBLE)

            if (artBmp != null) {
                setImageViewBitmap(R.id.widget_player_artwork, artBmp)
            } else {
                setImageViewResource(R.id.widget_player_artwork, android.R.drawable.ic_media_play)
            }
            setImageViewResource(
                R.id.widget_player_play_pause,
                if (snap.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            )
            setOnClickPendingIntent(R.id.widget_player_root, openAppIntent(context, 201))
            setOnClickPendingIntent(
                R.id.widget_player_artwork,
                openAppIntent(context, 205),
            )
            setOnClickPendingIntent(
                R.id.widget_player_prev,
                playbackActionIntent(context, PlaybackService.ACTION_PREV, 202),
            )
            setOnClickPendingIntent(
                R.id.widget_player_play_pause,
                playbackActionIntent(context, PlaybackService.ACTION_PLAY_PAUSE, 203),
            )
            setOnClickPendingIntent(
                R.id.widget_player_next,
                playbackActionIntent(context, PlaybackService.ACTION_NEXT, 204),
            )
        }
        manager.updateAppWidget(widgetId, views)
    }
}

/** Library quick-jump widget (Songs / Albums / Artists / Playlists). */
class DazzitLibraryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val open = openAppIntent(context, 301)
        ids.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_dazzit_library).apply {
                setOnClickPendingIntent(R.id.widget_library_root, open)
                setOnClickPendingIntent(R.id.widget_lib_songs, open)
                setOnClickPendingIntent(R.id.widget_lib_albums, open)
                setOnClickPendingIntent(R.id.widget_lib_artists, open)
                setOnClickPendingIntent(R.id.widget_lib_playlists, open)
            }
            manager.updateAppWidget(widgetId, views)
        }
    }
}
