package app.dazzit.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.dazzit.player.MainActivity
import app.dazzit.player.R
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.data.formatWrappedDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Local-first home screen widget summarizing today's listening journal, streak, and top artist.
 * Reads only cached in-app stats written by ListeningStatsRepository (no notification listening).
 */
class DazzWazzItWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val figures = wazzItFiguresFor(
            cachedDate = prefs.getString(KEY_DATE, null),
            today = LocalDate.now(),
            cached = WazzItFigures(
                todayTime = prefs.getString(KEY_TODAY_TIME, "0m") ?: "0m",
                subtitle = prefs.getString(KEY_SUBTITLE, "Today · 0 plays") ?: "Today · 0 plays",
                streak = prefs.getString(KEY_STREAK, "0d streak") ?: "0d streak",
            ),
        )
        val topArtist = prefs.getString(KEY_TOP_ARTIST, "Play a track to start") ?: "Play a track to start"

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        appWidgetIds.forEach { widgetId ->
            val views = responsiveViews(appWidgetManager, widgetId, WidgetSizeDp(180, 110)) { size ->
                val layout = if (size.height < 115) {
                    R.layout.widget_dazz_wazz_it_compact
                } else {
                    R.layout.widget_dazz_wazz_it
                }
                RemoteViews(context.packageName, layout).apply {
                    setTextViewText(R.id.widget_today_time, figures.todayTime)
                    setTextViewText(R.id.widget_streak, figures.streak)
                    setTextViewText(R.id.widget_subtitle, figures.subtitle)
                    setTextViewText(R.id.widget_top_artist, topArtist)
                    setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                }
            }
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    /** Figures are only kept while a widget is placed, so a new one starts by reading the history. */
    override fun onEnabled(context: Context) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                syncAndRefresh(app, ListeningStatsRepository(app).statsFlow.first())
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "dazz_wazz_it_widget_cache"
        private const val KEY_TODAY_TIME = "today_time"
        private const val KEY_DATE = "date"
        private const val KEY_STREAK = "streak"
        private const val KEY_SUBTITLE = "subtitle"
        private const val KEY_TOP_ARTIST = "top_artist"

        fun syncAndRefresh(
            context: Context,
            stats: ListeningStatsData,
            todayIso: String = LocalDate.now().toString(),
        ) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, DazzWazzItWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                val summary = computeDazzWazzItSummary(stats, todayIso)
                val todayDuration = formatWrappedDuration(summary.todayListeningMs)
                val playLabel = if (summary.todayPlays == 1) "1 play" else "${summary.todayPlays} plays"
                val topArtistText = summary.topArtists.firstOrNull()?.let { "Top: ${it.artist}" }
                    ?: "Play a track to start"
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putString(KEY_DATE, todayIso)
                    .putString(KEY_TODAY_TIME, todayDuration)
                    .putString(KEY_STREAK, "${summary.currentStreakDays}d streak")
                    .putString(KEY_SUBTITLE, "Today · $playLabel")
                    .putString(KEY_TOP_ARTIST, topArtistText)
                    .apply()

                DazzWazzItWidgetProvider().onUpdate(context, manager, ids)
            }
        }
    }
}
