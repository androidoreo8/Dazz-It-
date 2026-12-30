package app.dazzit.player.hardware

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import app.dazzit.player.MainActivity
import app.dazzit.player.core.QuickAddOutcome
import app.dazzit.player.data.SpeedDial
import app.dazzit.player.ui.screens.PlayerControls

internal sealed interface ShortcutTarget {
    data object Like : ShortcutTarget
    data object CycleMode : ShortcutTarget
    /** Add the playing song to the quick-add playlist without opening the app. */
    data object QuickAdd : ShortcutTarget
    data class OpenApp(val id: String) : ShortcutTarget
}

/**
 * Where a player shortcut goes. Android 12+ won't let a service tapped from a notification start an
 * activity, so shortcuts that need the app carry an activity PendingIntent instead.
 */
internal object PlaybackShortcutRouter {
    const val ADD_TO_PLAYLIST = "add_to_playlist"
    const val EXTRA_SHORTCUT = "app.dazzit.player.extra.SHORTCUT"
    private const val CHANNEL_ID = "dazzit_shortcuts"
    private const val NOTIFICATION_ID = 4108

    fun resolve(action: String, availableIds: List<String>, hasQuickAdd: Boolean = false): ShortcutTarget? {
        val matchedId = availableIds.firstOrNull { action == "dock.$it" } ?: return null
        return when {
            matchedId == "like" -> ShortcutTarget.Like
            matchedId == "playback_mode" -> ShortcutTarget.CycleMode
            matchedId == "quick_add" || (matchedId == ADD_TO_PLAYLIST && hasQuickAdd) -> ShortcutTarget.QuickAdd
            else -> ShortcutTarget.OpenApp(matchedId)
        }
    }

    fun needsActivity(id: String, hasQuickAdd: Boolean): Boolean =
        resolve("dock.$id", listOf(id), hasQuickAdd) is ShortcutTarget.OpenApp

    fun label(id: String, label: String, hasQuickAdd: Boolean): String =
        if (id == ADD_TO_PLAYLIST && hasQuickAdd) "Quick add" else label

    fun activityIntent(context: Context, id: String): Intent =
        Intent(context, MainActivity::class.java)
            // A distinct action keeps one shortcut's PendingIntent from replacing another's.
            .setAction("app.dazzit.player.shortcut.$id")
            .putExtra(EXTRA_SHORTCUT, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun activityPendingIntent(context: Context, requestCode: Int, id: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            activityIntent(context, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Calls arrive on the main thread, from the media session or a notification action. */
    fun dispatch(service: Service, action: String) {
        val ids = PlayerControls.actions(service).map { it.id }
        val hasQuickAdd = SpeedDial.load(service).quickAddId != null
        when (val target = resolve(action, ids, hasQuickAdd)) {
            null -> return
            ShortcutTarget.Like -> PlaybackOwner.player(service.application).toggleLikeTrack()
            ShortcutTarget.CycleMode -> PlaybackOwner.player(service.application).cyclePlaybackMode()
            ShortcutTarget.QuickAdd -> quickAdd(service)
            is ShortcutTarget.OpenApp -> openApp(service, target.id)
        }
    }

    private fun quickAdd(service: Service) {
        val message = when (val outcome = PlaybackOwner.player(service.application).quickAddActiveTrack()) {
            is QuickAddOutcome.Add -> "Added to ${outcome.playlistName}"
            is QuickAddOutcome.Duplicate -> "Already in ${outcome.playlistName}"
            QuickAddOutcome.NoTrack -> "Nothing is playing"
            QuickAddOutcome.NotReady -> "Still loading. Try again."
            QuickAddOutcome.NoTarget -> {
                SpeedDial.clearQuickAdd(service)
                openApp(service, ADD_TO_PLAYLIST)
                return
            }
        }
        toast(service, message)
    }

    private fun openApp(service: Service, id: String) {
        // Android 10+ silently drops activity starts from the background, so offer a tap instead.
        if (Build.VERSION.SDK_INT < 29 || PlaybackOwner.player(service.application).isAppVisible) {
            runCatching { service.startActivity(activityIntent(service, id)) }
        } else {
            offerTapToOpen(service, id)
        }
    }

    private fun offerTapToOpen(service: Service, id: String) {
        val manager = service.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) {
            toast(service, "Open Dazz It! to continue")
            return
        }
        runCatching {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Shortcuts", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null)
                    setShowBadge(false)
                },
            )
            val name = PlayerControls.actions(service).firstOrNull { it.id == id }?.label
                ?: if (id == ADD_TO_PLAYLIST) "Add to playlist" else "Dazz It!"
            manager.notify(
                NOTIFICATION_ID,
                Notification.Builder(service, CHANNEL_ID)
                    .setSmallIcon(PlaybackNotificationFactory.shortcutIcon(id))
                    .setContentTitle(name)
                    .setContentText("Tap to open")
                    .setContentIntent(activityPendingIntent(service, 40, id))
                    .setAutoCancel(true)
                    .setTimeoutAfter(30_000L)
                    .build(),
            )
        }
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
    }
}
