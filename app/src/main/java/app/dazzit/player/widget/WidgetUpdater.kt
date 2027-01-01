package app.dazzit.player.widget

import app.dazzit.player.core.AppPowerPolicy
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.ui.screens.IzDazzItNotificationGuard
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The last song and listening numbers the widgets showed, so they still make sense after the app is gone. */
internal object WidgetStateStore {
    private const val PREFS = "dazzit_widget_state"
    private const val KEY_STATS = "stats"
    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, state: WidgetPlayerState) {
        prefs(context).edit()
            .putString("title", state.title)
            .putString("artist", state.artist)
            .putString("album", state.album)
            .putString("uri", state.uri)
            .putString("cover", state.coverUrl)
            .putString("codec", state.codec)
            .putString("mode", state.mode)
            .putBoolean("liked", state.liked)
            .putLong("position", state.positionMs)
            .putLong("duration", state.durationMs)
            .apply()
    }

    fun load(context: Context): WidgetPlayerState? {
        val prefs = prefs(context)
        fun text(key: String) = prefs.getString(key, "").orEmpty()
        return WidgetPlayerState(
            title = text("title"),
            artist = text("artist"),
            album = text("album"),
            uri = text("uri"),
            coverUrl = text("cover"),
            codec = text("codec"),
            mode = text("mode"),
            liked = prefs.getBoolean("liked", false),
            positionMs = prefs.getLong("position", 0L),
            durationMs = prefs.getLong("duration", 0L),
        ).takeIf { it.hasTrack }
    }

    fun saveStats(context: Context, stats: WidgetStatsState) {
        prefs(context).edit().putString(KEY_STATS, json.encodeToString(stats)).apply()
    }

    fun stats(context: Context): WidgetStatsState =
        prefs(context).getString(KEY_STATS, null)
            ?.let { text -> runCatching { json.decodeFromString<WidgetStatsState>(text) }.getOrNull() }
            ?: WidgetStatsState()
}

/** The numbers a stats widget needs, out of the whole history. */
internal fun widgetStats(data: ListeningStatsData, today: LocalDate): WidgetStatsState {
    val summary = computeDazzWazzItSummary(data, today.toString())
    return WidgetStatsState(
        date = today.toString(),
        todayMs = summary.todayListeningMs,
        todayPlays = summary.todayPlays,
        week = (6L downTo 0L).map { data.dailyMs[today.minusDays(it).toString()] ?: 0L },
        streak = summary.currentStreakDays,
        topArtist = summary.topArtists.firstOrNull()?.artist.orEmpty(),
        topSong = summary.topTracks.firstOrNull()?.title.orEmpty(),
    )
}

/**
 * Keeps the home-screen widgets in step with playback. Drawing happens on one background thread, in
 * order, so a slow cover can never overtake a newer state, and a widget that would look the same as
 * before is not drawn again.
 */
internal object WidgetUpdater {
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "dazzit-widgets").apply { isDaemon = true }
    }

    @Volatile
    private var live: WidgetPlayerState? = null
    private var pushed: WidgetPlayerState? = null
    private var pushedAtMs = 0L
    private var playerQueued = false
    private var pendingSong: WidgetPlayerState? = null
    private var includeStats = false
    private var volumeQueued = false
    // Discover placements once on the widget thread. Provider callbacks maintain the list.
    @Volatile private var placements: List<PlacedWidget>? = null
    private var observingScreen = false
    private var pendingStats: Pair<ListeningStatsData, LocalDate>? = null

    @Synchronized private fun ready(app: Context): Boolean {
        if (!observingScreen) {
            observingScreen = true
            AppPowerPolicy.initialize(app)
            CoroutineScope(Dispatchers.Default).launch(start = CoroutineStart.UNDISPATCHED) {
                AppPowerPolicy.state.map { it.screenInteractive }.distinctUntilChanged().drop(1).collect { on ->
                    if (on && placements?.isEmpty() != true) run(null) {
                        if (!AppPowerPolicy.state.value.screenInteractive || placed(app).isEmpty()) return@run
                        live?.takeIf { it.hasTrack }?.let { WidgetStateStore.save(app, it) }
                        synchronized(this@WidgetUpdater) { pendingStats.also { pendingStats = null } }?.let {
                            saveStatsIfPlaced(app, it.first, it.second)
                        }
                        refresh(app) { _, _ -> true }
                    }
                }
            }
        }
        return AppPowerPolicy.state.value.screenInteractive && placements?.isEmpty() != true
    }

    private fun placed(app: Context): List<PlacedWidget> {
        placements?.let { return it }
        val found = WidgetStore.placed(app)
        return synchronized(this) { placements ?: found.also { placements = it } }
    }

    /** The player's own level while it drives a DAC directly; Android's volume means nothing then. */
    @Volatile
    var playerLevel: Float? = null
        private set

    private var lastPlayId: String? = null
    private var watching = false
    private val shown = ConcurrentHashMap<Int, WidgetSignature>()

    // Widget thread only. The settings observer behind volumeChanged fires for unrelated changes too.
    private var shownVolume: WidgetVolume? = null

    val hasPlayer: Boolean get() = live != null

    /** Called for every session snapshot, so it must stay cheap when nothing visible changed. */
    @Synchronized
    fun publish(context: Context, snapshot: MediaSessionSnapshot) {
        val state = snapshot.toWidgetState(live)
        live = state
        val now = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        if (!ready(app)) return
        val last = pushed
        val every = if (WidgetViews.isWeak(app)) 60_000L else 30_000L
        if (!shouldPushWidgets(last, state, now - pushedAtMs, every)) return
        val onlyTime = last != null && last.copy(positionMs = 0L) == state.copy(positionMs = 0L)
        pushed = state
        pushedAtMs = now
        if (state.hasTrack && !snapshot.inRoom) pendingSong = state
        includeStats = includeStats || !onlyTime
        if (playerQueued) return
        playerQueued = true
        run(null) {
            // Only one redraw can wait behind a slow cover. Preserve any pending stats refresh.
            val (latest, stats) = synchronized(this) {
                playerQueued = false
                (pendingSong to includeStats).also {
                    pendingSong = null
                    includeStats = false
                }
            }
            if (!ready(app) || placed(app).isEmpty()) return@run
            if (latest != null) WidgetStateStore.save(app, latest)
            refresh(app) { kind, _ -> kind.showsSong || stats && kind == WidgetKind.STATS }
        }
    }

    fun current(context: Context): WidgetPlayerState {
        val current = live
        val masked = IzDazzItNotificationGuard.active
        if (current != null && (current.hasTrack || masked)) return current
        return resolveWidgetState(current, WidgetStateStore.load(context), masked)
    }

    /** The volume may have changed while the app is alive. */
    @Synchronized
    fun volumeChanged(context: Context, level: Float? = null) {
        val app = context.applicationContext
        playerLevel = level
        if (!ready(app) || volumeQueued) return
        volumeQueued = true
        run(null) {
            val latest = synchronized(this) {
                volumeQueued = false
                playerLevel
            }
            if (!ready(app) || placed(app).isEmpty()) return@run
            val volume = WidgetViews.volume(app, latest)
            if (volume != shownVolume) {
                shownVolume = volume
                refresh(app, ::showsVolume)
            }
        }
    }

    /** Leaving the app is when a new theme, like, pin or playlist has to be on the home screen. */
    fun appHidden(context: Context) {
        val app = context.applicationContext
        if (!ready(app)) return
        run(null) {
            if (!ready(app) || placed(app).isEmpty()) return@run
            refresh(app) { _, _ -> true }
            WidgetPickerPreviews.publish(app)
        }
    }

    /** One widget got a new look. */
    fun configChanged(context: Context, widgetId: Int, kind: WidgetKind) {
        val app = context.applicationContext
        rememberPlacement(widgetId, kind)
        if (ready(app)) run(null) {
            if (ready(app)) draw(app, AppWidgetManager.getInstance(app) ?: return@run, widgetId, kind)
        }
    }

    /** Listening was written down. Stats follow in visible steps, shelves only when another song was played. */
    fun listened(context: Context, stats: ListeningStatsData, today: LocalDate) {
        val app = context.applicationContext
        synchronized(this) {
            if (!ready(app)) {
                if (placements?.none { it.kind == WidgetKind.STATS } != true) pendingStats = stats to today
                return
            }
        }
        run(null) {
            if (!ready(app)) {
                synchronized(this) { pendingStats = stats to today }
                return@run
            }
            val placed = placed(app)
            if (placed.isEmpty()) return@run
            val played = stats.playLog.firstOrNull()?.id
            val another = played != lastPlayId
            lastPlayId = played
            val changed = saveStatsIfPlaced(app, stats, today)
            if (another || changed) refresh(app) { kind, config ->
                (changed && kind == WidgetKind.STATS) || (another && kind == WidgetKind.LIBRARY &&
                    (config.source == WidgetSource.RECENT || config.source == WidgetSource.MOST_PLAYED))
            }
        }
    }

    private fun saveStatsIfPlaced(app: Context, stats: ListeningStatsData, today: LocalDate): Boolean {
        if (placed(app).none { it.kind == WidgetKind.STATS }) return false
        val next = widgetStats(stats, today)
        if (!statsWorthDrawing(WidgetStateStore.stats(app).takeIf { it.date.isNotEmpty() }, next)) return false
        WidgetStateStore.saveStats(app, next)
        return true
    }

    @Synchronized private fun rememberPlacement(id: Int, kind: WidgetKind) {
        val known = placements ?: return
        if (known.none { it.id == id }) placements = known + PlacedWidget(id, kind)
    }

    @Synchronized fun forget(ids: IntArray) {
        ids.forEach { shown.remove(it) }
        placements = placements?.filterNot { it.id in ids }
        if (placements?.isEmpty() == true) pendingStats = null
    }

    /** Draws off the main thread; [pending] keeps a receiving process alive until it is done. */
    fun run(pending: BroadcastReceiver.PendingResult?, work: () -> Unit) {
        executor.execute {
            try {
                work()
            } catch (error: Exception) {
                Log.w("DazzItWidgets", "Widget update failed", error)
            } catch (error: OutOfMemoryError) {
                WidgetArt.clear()
                Log.w("DazzItWidgets", "Widget update ran out of memory", error)
            } finally {
                pending?.finish()
            }
        }
    }

    private fun refresh(context: Context, wanted: (WidgetKind, WidgetConfig) -> Boolean) {
        if (!ready(context)) return
        val placed = placed(context)
        if (placed.isEmpty()) return
        watch(context)
        val manager = AppWidgetManager.getInstance(context) ?: return
        placed.forEach { widget ->
            if (wanted(widget.kind, WidgetStore.load(context, widget.id, widget.kind))) {
                draw(context, manager, widget.id, widget.kind)
            }
        }
    }

    /** Widget thread only. Skips a widget that already looks right, unless the system asked for it. */
    fun draw(context: Context, manager: AppWidgetManager, widgetId: Int, kind: WidgetKind, force: Boolean = false) {
        if (force || placements?.none { it.id == widgetId } == true) rememberPlacement(widgetId, kind)
        if (!ready(context.applicationContext)) return
        val config = WidgetStore.load(context, widgetId, kind)
        val sizes = WidgetViews.sizes(manager.getAppWidgetOptions(widgetId), kind)
        val content = runBlocking { WidgetViews.content(context, kind, config, current(context)) }
        val signature = WidgetViews.signature(kind, config, sizes, content)
        if (!force && shown[widgetId] == signature) return
        if (!ready(context)) return
        val views = WidgetViews.build(context, widgetId, kind, config, sizes, content)
        if (!ready(context)) return
        manager.updateAppWidget(widgetId, views)
        shown[widgetId] = signature
    }

    /** Follows the system between light and dark for as long as the app is alive. */
    @Synchronized
    private fun watch(context: Context) {
        if (watching) return
        watching = true
        context.registerComponentCallbacks(object : ComponentCallbacks2 {
            private var dark = WidgetViews.systemDark(context)

            override fun onConfigurationChanged(newConfig: Configuration) {
                val now = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_NO
                if (now == dark) return
                dark = now
                run(null) { refresh(context) { _, config -> config.tone == WidgetTone.AUTO } }
            }

            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) WidgetArt.clear()
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = WidgetArt.clear()
        })
    }

    private fun MediaSessionSnapshot.toWidgetState(last: WidgetPlayerState?): WidgetPlayerState {
        val uri = track?.uri?.toString().orEmpty()
        val title = track?.title.orEmpty()
        val sameSong = last != null && last.uri == uri && last.title == title
        return WidgetPlayerState(
            title = title,
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
            uri = uri,
            coverUrl = track?.coverUrl.orEmpty(),
            codec = track?.codec?.name.orEmpty(),
            route = route.orEmpty(),
            positionMs = positionMs,
            durationMs = durationMs,
            isPlaying = isPlaying,
            liked = liked,
            mode = playbackMode,
            transportLocked = transportLocked,
            before = when {
                last == null || track == null -> WidgetNeighbour()
                sameSong -> last.before
                last.hasTrack -> WidgetNeighbour(last.title, last.uri, last.coverUrl)
                else -> last.before
            },
            after = upNext?.let { WidgetNeighbour(it.title, it.uri?.toString().orEmpty(), it.coverUrl) } ?: WidgetNeighbour(),
        )
    }
}
