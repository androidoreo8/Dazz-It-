package app.dazzit.player.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.ListeningStatsRepository
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Base of every widget. The classes below only say which kind they are; how a widget looks is up to
 * its own [WidgetConfig]. Their names must not change, or widgets already placed would disappear.
 */
abstract class LookWidget internal constructor(internal val kind: WidgetKind) : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        WidgetUpdater.run(goAsync()) {
            WidgetStore.migrate(app)
            ids.forEach { id ->
                // A widget added from inside the app gets the look that was chosen there.
                if (WidgetStore.saved(app, id) == null) {
                    WidgetStore.takePending(app, kind)?.let { WidgetStore.save(app, id, it) }
                }
                WidgetUpdater.draw(app, manager, id, kind, force = true)
            }
            WidgetStore.touched()
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, widgetId: Int, newOptions: Bundle) {
        val app = context.applicationContext
        WidgetUpdater.run(goAsync()) { WidgetUpdater.draw(app, manager, widgetId, kind) }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        WidgetUpdater.forget(ids)
        WidgetStore.delete(context, ids)
    }

    override fun onRestored(context: Context, oldIds: IntArray, newIds: IntArray) {
        WidgetUpdater.forget(oldIds + newIds)
        WidgetStore.restored(context, oldIds, newIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val command = WidgetCommand.of(intent.action)
        if (command != null) {
            WidgetCommands.handle(context.applicationContext, command, intent, goAsync())
        } else {
            super.onReceive(context, intent)
        }
    }
}

/** The song, on any of the decks. */
class DazzitPlayerWidgetProvider : LookWidget(WidgetKind.PLAYER)

/** Covers from the library. */
class DazzitLibraryWidgetProvider : LookWidget(WidgetKind.LIBRARY)

/** A row of buttons, or the volume. */
class DazzitVolumeWidgetProvider : LookWidget(WidgetKind.CONTROLS)

/** The song and quick jumps into the app. */
class DazzitHomeWidgetProvider : LookWidget(WidgetKind.HOME)

/** The song, the time left and the Rive generator. */
class DazzitTripWidgetProvider : LookWidget(WidgetKind.TRIP)

/** Listening numbers from the app's own journal; nothing outside the app is read. */
class DazzWazzItWidgetProvider : LookWidget(WidgetKind.STATS) {

    /** Numbers are only kept while a widget is placed, so a new one starts by reading the history. */
    override fun onEnabled(context: Context) {
        val app = context.applicationContext
        WidgetUpdater.run(goAsync()) {
            val today = LocalDate.now()
            val stats = runBlocking { ListeningStatsRepository(app).statsFlow.first() }
            WidgetStateStore.saveStats(app, widgetStats(stats, today))
            val manager = AppWidgetManager.getInstance(app) ?: return@run
            WidgetStore.ids(app, kind).forEach { WidgetUpdater.draw(app, manager, it, kind) }
        }
    }

    companion object {
        fun syncAndRefresh(context: Context, stats: ListeningStatsData, todayIso: String = LocalDate.now().toString()) {
            runCatching { WidgetUpdater.listened(context, stats, LocalDate.parse(todayIso)) }
        }
    }
}
