package app.dazzit.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.widget.RemoteViews
import app.dazzit.player.R

/**
 * Interactive Apple-style volume control home-screen widget.
 * Supports live `%` readout, bar fill, and one-tap `-`, `Mute`, and `+` buttons.
 */
class DazzitVolumeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateAll(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val direction = when (intent.action) {
            ACTION_VOL_UP -> AudioManager.ADJUST_RAISE
            ACTION_VOL_DOWN -> AudioManager.ADJUST_LOWER
            ACTION_VOL_MUTE -> AudioManager.ADJUST_TOGGLE_MUTE
            else -> return
        }
        // Do Not Disturb can refuse volume changes.
        runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0) }
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, DazzitVolumeWidgetProvider::class.java))
        updateAll(context, manager, ids)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        updateAll(context, manager, intArrayOf(widgetId))
    }

    private fun actionIntent(context: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, DazzitVolumeWidgetProvider::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun updateAll(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        val pct = ((cur * 100f) / max.toFloat()).toInt().coerceIn(0, 100)
        val muted = cur == 0

        val streamMuted = audio.isStreamMute(AudioManager.STREAM_MUSIC)

        ids.forEach { widgetId ->
            val views = responsiveViews(manager, widgetId, WidgetSizeDp(180, 110)) { size ->
                val layout = if (size.height < 100) {
                    R.layout.widget_dazzit_volume_compact
                } else {
                    R.layout.widget_dazzit_volume
                }
                RemoteViews(context.packageName, layout).apply {
                    setTextViewText(R.id.widget_volume_percent, if (muted) "Muted" else "$pct%")
                    setProgressBar(R.id.widget_volume_bar, 100, pct, false)
                    setTextViewText(R.id.widget_volume_mute, if (streamMuted) "Unmute" else "Mute")
                    setOnClickPendingIntent(R.id.widget_volume_down, actionIntent(context, ACTION_VOL_DOWN, 401))
                    setOnClickPendingIntent(R.id.widget_volume_mute, actionIntent(context, ACTION_VOL_MUTE, 402))
                    setOnClickPendingIntent(R.id.widget_volume_up, actionIntent(context, ACTION_VOL_UP, 403))
                }
            }
            manager.updateAppWidget(widgetId, views)
        }
    }

    companion object {
        const val ACTION_VOL_UP = "app.dazzit.player.widget.VOL_UP"
        const val ACTION_VOL_DOWN = "app.dazzit.player.widget.VOL_DOWN"
        const val ACTION_VOL_MUTE = "app.dazzit.player.widget.VOL_MUTE"
    }
}
