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
        when (intent.action) {
            ACTION_VOL_UP -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
            ACTION_VOL_DOWN -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
            ACTION_VOL_MUTE -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
            else -> return
        }
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, DazzitVolumeWidgetProvider::class.java))
        updateAll(context, manager, ids)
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

        ids.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_dazzit_volume).apply {
                setTextViewText(R.id.widget_volume_percent, if (muted) "Muted" else "$pct%")
                setProgressBar(R.id.widget_volume_bar, 100, pct, false)
                setOnClickPendingIntent(R.id.widget_volume_down, actionIntent(context, ACTION_VOL_DOWN, 401))
                setOnClickPendingIntent(R.id.widget_volume_mute, actionIntent(context, ACTION_VOL_MUTE, 402))
                setOnClickPendingIntent(R.id.widget_volume_up, actionIntent(context, ACTION_VOL_UP, 403))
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
