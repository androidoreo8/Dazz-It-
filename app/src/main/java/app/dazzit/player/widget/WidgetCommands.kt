package app.dazzit.player.widget

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Log
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.hardware.PlaybackOwner
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.ui.DazzitViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What a widget button asks for. The names are part of the broadcast, so placed widgets keep working. */
internal enum class WidgetCommand {
    PLAY, PAUSE, NEXT, PREVIOUS, LIKE, MODE, RADIO, SMART_DJ, VOL_UP, VOL_DOWN, VOL_MUTE, PLAY_ITEM;

    val action: String get() = "app.dazzit.player.widget.$name"

    val isVolume: Boolean get() = this == VOL_UP || this == VOL_DOWN || this == VOL_MUTE

    /** These act on the song that is loaded, so a fresh process has to restore it first. */
    val needsSong: Boolean get() = this in setOf(PLAY, PAUSE, NEXT, PREVIOUS, LIKE, RADIO)

    companion object {
        fun of(action: String?): WidgetCommand? = entries.firstOrNull { it.action == action }
    }
}

/**
 * Widget buttons arrive as broadcasts and drive the same player as the app. A service start from a
 * widget would do nothing useful on a cold process, where the last track is restored a moment later.
 */
internal object WidgetCommands {
    private const val EXTRA_KEY = "key"
    private const val EXTRA_SOURCE = "source"
    private const val EXTRA_PLAYLIST = "playlist"

    // Main thread only.
    private var levelBeforeMute = 0.3f

    private fun base(context: Context, kind: WidgetKind, command: WidgetCommand) =
        Intent(context, kind.provider()).setAction(command.action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)

    private fun broadcast(context: Context, intent: Intent): PendingIntent =
        PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun intent(context: Context, kind: WidgetKind, command: WidgetCommand): PendingIntent =
        broadcast(context, base(context, kind, command))

    fun playItem(context: Context, kind: WidgetKind, widgetId: Int, index: Int, item: WidgetAction.PlayItem): PendingIntent =
        broadcast(
            context,
            base(context, kind, WidgetCommand.PLAY_ITEM)
                .setData(widgetItemUri(widgetId, index))
                .putExtra(EXTRA_KEY, item.key)
                .putExtra(EXTRA_SOURCE, item.source.name)
                .putExtra(EXTRA_PLAYLIST, item.playlistId),
        )

    fun handle(context: Context, command: WidgetCommand, intent: Intent, pending: BroadcastReceiver.PendingResult?) {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                when {
                    command.isVolume -> volume(context, command)
                    command == WidgetCommand.PLAY_ITEM -> playItem(context, intent)
                    // A fresh process is not playing anything, so there is nothing to pause or wake.
                    command == WidgetCommand.PAUSE && PlaybackSessionBridge.currentSnapshot().track == null -> Unit
                    else -> player(context, command)
                }
            } catch (error: Exception) {
                Log.w("DazzItWidgets", "Widget command failed", error)
            } finally {
                pending?.finish()
            }
        }
    }

    private suspend fun player(context: Context, command: WidgetCommand) {
        val player = PlaybackOwner.player(context as? Application ?: return)
        withTimeoutOrNull(7_000L) {
            // The saved song shows before the settings are read. Stay awake until Play can really start.
            player.settingsLoaded.await()
            player.uiState.first { if (command.needsSong) it.activeTrack != null else it.isStartupReady }
        } ?: return
        val transport = player.sessionTransport
        when (command) {
            WidgetCommand.PLAY -> transport.onPlayFromSession()
            WidgetCommand.PAUSE -> transport.onPauseFromSession()
            WidgetCommand.NEXT -> transport.onSkipNextFromSession()
            WidgetCommand.PREVIOUS -> transport.onSkipPreviousFromSession()
            WidgetCommand.LIKE -> player.toggleLikeTrack()
            WidgetCommand.MODE -> player.cyclePlaybackMode()
            WidgetCommand.RADIO -> player.uiState.value.activeTrack?.let { player.startTrackRadio(it) }
            WidgetCommand.SMART_DJ -> player.startSmartDj()
            else -> return
        }
        // Stay alive long enough for playback to start its foreground service.
        delay(800L)
    }

    private suspend fun playItem(context: Context, intent: Intent) {
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        val source = WidgetSource.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_SOURCE) } ?: return
        val playlist = intent.getStringExtra(EXTRA_PLAYLIST).orEmpty()
        val player = PlaybackOwner.player(context as? Application ?: return)
        val tracks = withContext(Dispatchers.IO) {
            WidgetShelf.items(WidgetShelf.library(context, source), source, playlist).firstOrNull { it.key == key }?.tracks
        } ?: return
        withTimeoutOrNull(6_000L) { player.uiState.first { it.isStartupReady } } ?: return
        player.playTrackList(tracks)
        delay(800L)
    }

    private fun volume(context: Context, command: WidgetCommand) {
        // Never start the player just to change the volume.
        val player = if (WidgetUpdater.hasPlayer) (context as? Application)?.let(PlaybackOwner::player) else null
        val step = when (command) {
            WidgetCommand.VOL_UP -> 1
            WidgetCommand.VOL_DOWN -> -1
            else -> 0
        }
        when {
            player != null && player.cast.active && step != 0 -> player.cast.adjustVolume(step * 4)
            // Android's volume does nothing while the player drives a DAC directly.
            player != null && player.isDirect() -> {
                val now = player.uiState.value.volume
                if (step == 0 && now > 0f) levelBeforeMute = now
                player.setVolume(if (step != 0) now + step * 0.05f else if (now > 0f) 0f else levelBeforeMute)
            }
            else -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                val direction = when (command) {
                    WidgetCommand.VOL_UP -> AudioManager.ADJUST_RAISE
                    WidgetCommand.VOL_DOWN -> AudioManager.ADJUST_LOWER
                    else -> AudioManager.ADJUST_TOGGLE_MUTE
                }
                // Do Not Disturb can refuse volume changes.
                runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0) }
                WidgetUpdater.volumeChanged(context)
            }
        }
    }

    private fun DazzitViewModel.isDirect(): Boolean =
        uiState.value.outputFacts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT
}
