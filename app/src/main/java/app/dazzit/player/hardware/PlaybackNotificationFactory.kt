package app.dazzit.player.hardware

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.session.MediaSession
import android.os.Build
import app.dazzit.player.MainActivity
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.data.SpeedDial
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.screens.PlayerControls

internal class PlaybackNotificationFactory(private val context: Context) {

    companion object {
        fun shortcutIcon(id: String): Int = when (id) {
            "like" -> android.R.drawable.btn_star_big_off
            "lyrics", "info" -> android.R.drawable.ic_menu_info_details
            "equalizer", "pipeline" -> android.R.drawable.ic_menu_preferences
            "playback_mode" -> android.R.drawable.ic_menu_rotate
            "queue", "play_next_queue" -> android.R.drawable.ic_menu_sort_by_size
            "share" -> android.R.drawable.ic_menu_share
            "open_file", "go_to_album" -> android.R.drawable.ic_menu_gallery
            "add_to_playlist" -> android.R.drawable.ic_menu_add
            "sleep_timer" -> android.R.drawable.ic_menu_recent_history
            "go_to_artist" -> android.R.drawable.ic_menu_myplaces
            "output", "dac_probe", "dac_it" -> android.R.drawable.ic_lock_silent_mode_off
            "start_radio", "smart_dj" -> android.R.drawable.ic_media_play
            else -> android.R.drawable.ic_menu_manage
        }
    }

    fun buildWaitingNotification(
        route: String?,
        sessionToken: MediaSession.Token,
    ): Notification {
        val stop = servicePendingIntent(5, PlaybackService.ACTION_STOP)
        return Notification.Builder(context, PlaybackService.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(if (route.isNullOrBlank()) "Dazz It!" else "Dazz It!, $route")
            .setContentText("Waiting for playback")
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(sessionToken)
                    .setShowActionsInCompactView(0, 1),
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_play,
                    "Play",
                    servicePendingIntent(3, PlaybackService.ACTION_PLAY_PAUSE),
                ).build(),
            )
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    1,
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Disconnect",
                    stop,
                ).build(),
            )
            .build()
    }

    fun buildNotification(
        snapshot: MediaSessionSnapshot,
        track: LibraryTrack,
        sessionToken: MediaSession.Token,
        artBitmap: Bitmap?,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val prevPending = servicePendingIntent(2, PlaybackService.ACTION_PREV)
        val playPausePending = servicePendingIntent(3, PlaybackService.ACTION_PLAY_PAUSE)
        val nextPending = servicePendingIntent(4, PlaybackService.ACTION_NEXT)
        val stopPending = servicePendingIntent(5, PlaybackService.ACTION_STOP)

        val fidelityTag = when (snapshot.outputStatus) {
            OutputStatus.BIT_PERFECT -> "Bit-Perfect"
            OutputStatus.PROCESSING -> "Processing"
            OutputStatus.LOSSY -> "Lossy"
            OutputStatus.IDLE -> "Idle"
        }

        val builder = Notification.Builder(context, PlaybackService.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track.title)
            .setContentText("${track.artist}, $fidelityTag")
            .setSubText("${track.codec.name} ${track.format.formatted()}")
            .setContentIntent(openAppIntent)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setDeleteIntent(if (snapshot.needsForeground) null else stopPending)
            .apply {
                if (Build.VERSION.SDK_INT >= 31) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(snapshot.needsForeground)

        if (snapshot.transportLocked) {
            builder.setStyle(Notification.MediaStyle().setMediaSession(sessionToken))
        } else {
            builder
                .addAction(
                    Notification.Action.Builder(
                        android.R.drawable.ic_media_previous,
                        "Previous",
                        prevPending,
                    ).build(),
                )
                .addAction(
                    Notification.Action.Builder(
                        if (snapshot.isPlaying || snapshot.buffering) {
                            android.R.drawable.ic_media_pause
                        } else {
                            android.R.drawable.ic_media_play
                        },
                        if (snapshot.isPlaying || snapshot.buffering) "Pause" else "Play",
                        playPausePending,
                    ).build(),
                )
                .addAction(
                    Notification.Action.Builder(
                        android.R.drawable.ic_media_next,
                        "Next",
                        nextPending,
                    ).build(),
                )
                .setStyle(
                    Notification.MediaStyle()
                        .setMediaSession(sessionToken)
                        .setShowActionsInCompactView(0, 1, 2),
                )
        }

        val hasQuickAdd = SpeedDial.load(context).quickAddId != null
        PlayerControls.actions(context).filterNot { snapshot.transportLocked && it.id == "playback_mode" }.forEachIndexed { i, item ->
            builder.addAction(
                Notification.Action.Builder(
                    shortcutIcon(item.id),
                    PlaybackShortcutRouter.label(item.id, item.label, hasQuickAdd),
                    if (PlaybackShortcutRouter.needsActivity(item.id, hasQuickAdd)) {
                        PlaybackShortcutRouter.activityPendingIntent(context, 30 + i, item.id)
                    } else {
                        servicePendingIntent(20 + i, "dock." + item.id)
                    },
                ).build(),
            )
        }
        artBitmap?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    fun servicePendingIntent(reqCode: Int, action: String): PendingIntent {
        val intent = Intent(context, PlaybackService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
