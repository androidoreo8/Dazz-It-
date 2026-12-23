package app.dazzit.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.dazzit.player.MainActivity
import app.dazzit.player.R

private fun updateStyledCompanionWidget(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
    badge: String,
    title: String,
    subtitle: String,
) {
    val openApp = PendingIntent.getActivity(
        context,
        title.hashCode(),
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    appWidgetIds.forEach { widgetId ->
        val views = RemoteViews(context.packageName, R.layout.widget_dazzit_companion).apply {
            setTextViewText(R.id.widget_companion_badge, badge)
            setTextViewText(R.id.widget_companion_title, title)
            setTextViewText(R.id.widget_companion_subtitle, subtitle)
            setOnClickPendingIntent(R.id.widget_companion_root, openApp)
        }
        appWidgetManager.updateAppWidget(widgetId, views)
    }
}

/** Home companion widget. */
class DazzitHomeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateStyledCompanionWidget(context, manager, ids, "HOME", "Dazz It! Home", "Tap to jump into your music")
    }
}

/** Player UI companion widget. */
class DazzitPlayerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateStyledCompanionWidget(context, manager, ids, "NOW PLAYING", "Dazz It! Player", "Tap to open the player deck")
    }
}

/** Library companion widget. */
class DazzitLibraryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateStyledCompanionWidget(context, manager, ids, "LIBRARY", "Dazz It! Library", "Tap to browse albums & playlists")
    }
}
