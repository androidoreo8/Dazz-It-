package app.dazzit.player

import android.app.Notification
import android.media.session.MediaSession
import app.dazzit.player.hardware.PlaybackNotificationFactory
import app.dazzit.player.hardware.PlaybackShortcutRouter
import app.dazzit.player.hardware.ShortcutTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackServiceSplitTest {

    @Test
    fun shortcutIconMapsEveryKnownIdAndFallsBack() {
        assertEquals(android.R.drawable.btn_star_big_off, PlaybackNotificationFactory.shortcutIcon("like"))
        assertEquals(android.R.drawable.ic_menu_info_details, PlaybackNotificationFactory.shortcutIcon("lyrics"))
        assertEquals(android.R.drawable.ic_menu_info_details, PlaybackNotificationFactory.shortcutIcon("info"))
        assertEquals(android.R.drawable.ic_menu_preferences, PlaybackNotificationFactory.shortcutIcon("equalizer"))
        assertEquals(android.R.drawable.ic_menu_preferences, PlaybackNotificationFactory.shortcutIcon("pipeline"))
        assertEquals(android.R.drawable.ic_menu_rotate, PlaybackNotificationFactory.shortcutIcon("playback_mode"))
        assertEquals(android.R.drawable.ic_menu_sort_by_size, PlaybackNotificationFactory.shortcutIcon("queue"))
        assertEquals(android.R.drawable.ic_menu_sort_by_size, PlaybackNotificationFactory.shortcutIcon("play_next_queue"))
        assertEquals(android.R.drawable.ic_menu_share, PlaybackNotificationFactory.shortcutIcon("share"))
        assertEquals(android.R.drawable.ic_menu_gallery, PlaybackNotificationFactory.shortcutIcon("open_file"))
        assertEquals(android.R.drawable.ic_menu_gallery, PlaybackNotificationFactory.shortcutIcon("go_to_album"))
        assertEquals(android.R.drawable.ic_menu_add, PlaybackNotificationFactory.shortcutIcon("add_to_playlist"))
        assertEquals(android.R.drawable.ic_menu_recent_history, PlaybackNotificationFactory.shortcutIcon("sleep_timer"))
        assertEquals(android.R.drawable.ic_menu_myplaces, PlaybackNotificationFactory.shortcutIcon("go_to_artist"))
        assertEquals(android.R.drawable.ic_lock_silent_mode_off, PlaybackNotificationFactory.shortcutIcon("output"))
        assertEquals(android.R.drawable.ic_lock_silent_mode_off, PlaybackNotificationFactory.shortcutIcon("dac_probe"))
        assertEquals(android.R.drawable.ic_media_play, PlaybackNotificationFactory.shortcutIcon("start_radio"))
        assertEquals(android.R.drawable.ic_media_play, PlaybackNotificationFactory.shortcutIcon("smart_dj"))
        assertEquals(android.R.drawable.ic_menu_manage, PlaybackNotificationFactory.shortcutIcon("unknown_action"))
    }

    @Test
    fun shortcutRouterResolvesDockActions() {
        val available = listOf("like", "playback_mode", "queue")
        assertEquals(ShortcutTarget.Like, PlaybackShortcutRouter.resolve("dock.like", available))
        assertEquals(ShortcutTarget.CycleMode, PlaybackShortcutRouter.resolve("dock.playback_mode", available))
        assertEquals(ShortcutTarget.OpenApp("queue"), PlaybackShortcutRouter.resolve("dock.queue", available))
        assertNull(PlaybackShortcutRouter.resolve("dock.share", available))
        assertNull(PlaybackShortcutRouter.resolve("like", available))
        assertNull(PlaybackShortcutRouter.resolve("", available))
    }

    @Test
    fun waitingNotificationHasTwoActionsAndMediaSession() {
        val context = RuntimeEnvironment.getApplication()
        val session = MediaSession(context, "SplitTestSession")
        try {
            val notification = PlaybackNotificationFactory(context)
                .buildWaitingNotification("Wi-Fi", session.sessionToken)
            assertEquals(2, notification.actions.size)
            assertEquals("Play", notification.actions[0].title.toString())
            assertEquals("Disconnect", notification.actions[1].title.toString())
            assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
            assertEquals(Notification.CATEGORY_TRANSPORT, notification.category)
            assertTrue(notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION))
            assertEquals("Dazz It · Wi-Fi", notification.extras.getString(Notification.EXTRA_TITLE))
            assertEquals("Waiting for playback", notification.extras.getString(Notification.EXTRA_TEXT))
        } finally {
            session.release()
        }
    }
}
