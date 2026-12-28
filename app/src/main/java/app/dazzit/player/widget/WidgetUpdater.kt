package app.dazzit.player.widget

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import app.dazzit.player.MainActivity
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.hardware.PlaybackOwner
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.ui.screens.IzDazzItNotificationGuard
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The last track the widgets showed, so they still make sense after the app process is gone. */
internal object WidgetStateStore {
    private const val PREFS = "dazzit_widget_state"

    fun save(context: Context, state: WidgetPlayerState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("title", state.title)
            .putString("artist", state.artist)
            .putString("uri", state.uri)
            .putString("cover", state.coverUrl)
            .putString("codec", state.codec)
            .putLong("position", state.positionMs)
            .putLong("duration", state.durationMs)
            .apply()
    }

    fun load(context: Context): WidgetPlayerState? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val state = WidgetPlayerState(
            title = prefs.getString("title", "").orEmpty(),
            artist = prefs.getString("artist", "").orEmpty(),
            uri = prefs.getString("uri", "").orEmpty(),
            coverUrl = prefs.getString("cover", "").orEmpty(),
            codec = prefs.getString("codec", "").orEmpty(),
            positionMs = prefs.getLong("position", 0L),
            durationMs = prefs.getLong("duration", 0L),
        )
        return state.takeIf { it.hasTrack }
    }
}

/**
 * Keeps the home-screen widgets in step with playback. Widget drawing happens on one background
 * thread, in order, so a slow artwork decode can never overtake a newer state.
 */
internal object WidgetUpdater {
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "dazzit-widgets").apply { isDaemon = true }
    }

    @Volatile
    private var live: WidgetPlayerState? = null
    private var pushed: WidgetPlayerState? = null
    private var pushedAtMs = 0L

    // Widget thread only. The settings observer behind volumeChanged fires for unrelated changes too.
    private var shownVolume: Pair<Int, Boolean>? = null

    /** Called for every session snapshot, so it must stay cheap when nothing visible changed. */
    @Synchronized
    fun publish(context: Context, snapshot: MediaSessionSnapshot) {
        val state = snapshot.toWidgetState()
        live = state
        val now = SystemClock.elapsedRealtime()
        if (!shouldPushWidgets(pushed, state, now - pushedAtMs)) return
        pushed = state
        pushedAtMs = now
        val app = context.applicationContext
        run(null) {
            if (state.hasTrack) WidgetStateStore.save(app, state)
            refreshAll(app)
        }
    }

    fun current(context: Context): WidgetPlayerState =
        resolveWidgetState(live, WidgetStateStore.load(context), IzDazzItNotificationGuard.active)

    /** System volume may have changed while the app is alive. */
    fun volumeChanged(context: Context) {
        val app = context.applicationContext
        run(null) {
            val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@run
            val level = audio.getStreamVolume(AudioManager.STREAM_MUSIC) to
                audio.isStreamMute(AudioManager.STREAM_MUSIC)
            if (level != shownVolume) {
                shownVolume = level
                refresh(app, DazzitVolumeWidgetProvider())
            }
        }
    }

    /** Draws off the main thread; [pending] keeps a receiving process alive until it is done. */
    fun run(pending: BroadcastReceiver.PendingResult?, work: () -> Unit) {
        executor.execute {
            try {
                work()
            } catch (error: Exception) {
                Log.w("DazzItWidgets", "Widget update failed", error)
            } finally {
                pending?.finish()
            }
        }
    }

    private fun refreshAll(context: Context) {
        refresh(context, DazzitPlayerWidgetProvider())
        refresh(context, DazzitHomeWidgetProvider())
        refresh(context, DazzitTripWidgetProvider())
    }

    private fun refresh(context: Context, provider: PlaybackWidget) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, provider.javaClass))
        ids.forEach { provider.render(context, manager, it) }
    }

    private fun refresh(context: Context, provider: DazzitVolumeWidgetProvider) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, DazzitVolumeWidgetProvider::class.java))
        if (ids.isNotEmpty()) provider.onUpdate(context, manager, ids)
    }

    private fun MediaSessionSnapshot.toWidgetState(): WidgetPlayerState = WidgetPlayerState(
        title = track?.title.orEmpty(),
        artist = track?.artist.orEmpty(),
        uri = track?.uri?.toString().orEmpty(),
        coverUrl = track?.coverUrl.orEmpty(),
        codec = track?.codec?.name.orEmpty(),
        route = route.orEmpty(),
        positionMs = positionMs,
        durationMs = durationMs,
        isPlaying = isPlaying,
    )
}

/** Base of the widgets that show and control playback. */
abstract class PlaybackWidget : AppWidgetProvider() {

    /** Runs on the widget thread. */
    internal abstract fun render(context: Context, manager: AppWidgetManager, widgetId: Int)

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        WidgetUpdater.run(goAsync()) { ids.forEach { render(app, manager, it) } }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        val app = context.applicationContext
        WidgetUpdater.run(goAsync()) { render(app, manager, widgetId) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != null && WidgetCommands.isCommand(action)) {
            WidgetCommands.handle(context.applicationContext, action, goAsync())
        } else {
            super.onReceive(context, intent)
        }
    }
}

/**
 * Widget buttons arrive as broadcasts and drive the same player as the app. A service start from a
 * widget would do nothing useful on a cold process, where the last track is restored a moment later.
 */
internal object WidgetCommands {
    const val PLAY = "app.dazzit.player.widget.PLAY"
    const val PAUSE = "app.dazzit.player.widget.PAUSE"
    const val NEXT = "app.dazzit.player.widget.NEXT"
    const val PREVIOUS = "app.dazzit.player.widget.PREVIOUS"

    fun isCommand(action: String): Boolean =
        action == PLAY || action == PAUSE || action == NEXT || action == PREVIOUS

    fun intent(context: Context, receiver: Class<out PlaybackWidget>, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, receiver).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun handle(context: Context, action: String, pending: BroadcastReceiver.PendingResult?) {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                // A fresh process is not playing anything, so there is nothing to pause or wake.
                val idle = action == PAUSE && PlaybackSessionBridge.currentSnapshot().track == null
                val app = context as? Application
                if (!idle && app != null) {
                    val player = PlaybackOwner.player(app)
                    val ready = withTimeoutOrNull(7_000L) { player.uiState.first { it.activeTrack != null } }
                    if (ready != null) {
                        val transport = player.sessionTransport
                        when (action) {
                            PLAY -> transport.onPlayFromSession()
                            PAUSE -> transport.onPauseFromSession()
                            NEXT -> transport.onSkipNextFromSession()
                            PREVIOUS -> transport.onSkipPreviousFromSession()
                        }
                        // Stay alive long enough for playback to start its foreground service.
                        delay(800L)
                    }
                }
            } catch (error: Exception) {
                Log.w("DazzItWidgets", "Widget command failed", error)
            } finally {
                pending?.finish()
            }
        }
    }
}

/** Where a widget button should land inside the app; read by MainActivity. */
internal const val EXTRA_WIDGET_OPEN = "dazzit_widget_open"

internal fun openAppIntent(context: Context, requestCode: Int, destination: String? = null): PendingIntent =
    PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (destination != null) putExtra(EXTRA_WIDGET_OPEN, destination)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
