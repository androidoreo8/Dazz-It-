package app.dazzit.player.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import app.dazzit.player.R

/** One RemoteViews per orientation, built for the size the launcher reports for it. */
internal fun responsiveViews(
    manager: AppWidgetManager,
    widgetId: Int,
    fallback: WidgetSizeDp,
    build: (WidgetSizeDp) -> RemoteViews,
): RemoteViews {
    val options = manager.getAppWidgetOptions(widgetId)
    val (portrait, landscape) = widgetOrientationSizes(
        minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0,
        maxWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0,
        minHeight = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0,
        maxHeight = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0,
        fallback = fallback,
    )
    return if (portrait == landscape) build(portrait) else RemoteViews(build(landscape), build(portrait))
}

/** Home hub widget with live track title + Play / Recap quick pills. */
class DazzitHomeWidgetProvider : PlaybackWidget() {
    override fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val state = WidgetUpdater.current(context)
        val views = responsiveViews(manager, widgetId, WidgetSizeDp(180, 64)) { size ->
            val layout = if (size.height < 110) R.layout.widget_dazzit_home_compact else R.layout.widget_dazzit_home
            RemoteViews(context.packageName, layout).apply {
                setTextViewText(R.id.widget_home_now_playing, state.title.ifBlank { "Jump into your music" })
                setTextViewText(R.id.widget_home_btn_play, if (state.isPlaying) "Pause" else "Play")
                setOnClickPendingIntent(R.id.widget_home_root, openAppIntent(context, 101))
                setOnClickPendingIntent(
                    R.id.widget_home_btn_play,
                    WidgetCommands.intent(
                        context,
                        DazzitHomeWidgetProvider::class.java,
                        if (state.isPlaying) WidgetCommands.PAUSE else WidgetCommands.PLAY,
                    ),
                )
                setOnClickPendingIntent(R.id.widget_home_btn_recap, openAppIntent(context, 103, "recap"))
            }
        }
        manager.updateAppWidget(widgetId, views)
    }
}

/** Library quick-jump widget (Songs / Albums / Artists / Playlists). */
class DazzitLibraryWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { widgetId -> update(context, manager, widgetId) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        update(context, manager, widgetId)
    }

    private fun update(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val views = responsiveViews(manager, widgetId, WidgetSizeDp(180, 64)) { size ->
            val layout = if (size.height < 130) {
                R.layout.widget_dazzit_library_compact
            } else {
                R.layout.widget_dazzit_library
            }
            RemoteViews(context.packageName, layout).apply {
                setOnClickPendingIntent(R.id.widget_library_root, openAppIntent(context, 301))
                listOf(
                    Triple(R.id.widget_lib_songs, 302, "SONGS"),
                    Triple(R.id.widget_lib_albums, 303, "ALBUMS"),
                    Triple(R.id.widget_lib_artists, 304, "ARTISTS"),
                    Triple(R.id.widget_lib_playlists, 305, "PLAYLISTS"),
                ).forEach { (button, requestCode, category) ->
                    setOnClickPendingIntent(button, openAppIntent(context, requestCode, "library:$category"))
                }
            }
        }
        manager.updateAppWidget(widgetId, views)
    }
}
