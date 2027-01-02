package app.dazzit.player

import android.app.Application
import android.app.Service
import android.content.Intent
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackAutoRules
import app.dazzit.player.core.PlaybackAutoRulesPrefs
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.hardware.PlaybackService
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.hardware.PlaybackSessionTransport
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackgroundPlaybackTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val song = LibraryTrack("song", "Song", "Artist", "Album", LocalCodec.FLAC,
        AudioFormat(44100, 16, 2), 60000, 0)
    private val active = MediaSessionSnapshot(song, true, false, 0, 60000, OutputStatus.PROCESSING)

    @Test fun stopBeforeCreationLetsThePendingForegroundStartFinish() {
        PlaybackSessionBridge.updateSnapshot(context, active)
        val start = requireNotNull(shadowOf(context).nextStartedService)
        assertEquals(PlaybackService.ACTION_SYNC, start.action)
        PlaybackSessionBridge.stopService(context)
        assertNull(shadowOf(context).nextStoppedService)
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        try {
            val service = controller.get()
            service.onStartCommand(start, 0, 1)
            val shadow = shadowOf(service as Service)
            assertEquals(PlaybackService.NOTIFICATION_ID, shadow.lastForegroundNotificationId)
            assertTrue(shadow.isForegroundStopped)
            assertTrue(shadow.isStoppedBySelf)
        } finally { controller.destroy() }
    }

    @Test fun idleSyncAfterProcessRecreationPromotesBeforeStopping() {
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        try {
            val service = controller.get()
            val result = service.onStartCommand(Intent(PlaybackService.ACTION_SYNC), 0, 1)
            assertEquals(Service.START_NOT_STICKY, result)
            val shadow = shadowOf(service as Service)
            assertEquals(PlaybackService.NOTIFICATION_ID, shadow.lastForegroundNotificationId)
            assertTrue(shadow.isStoppedBySelf)
        } finally { controller.destroy() }
    }

    @Test fun idleNullIntentRestartStopsItselfWithoutStayingSticky() {
        PlaybackSessionBridge.stopService(context)
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        try {
            val service = controller.get()
            val result = service.onStartCommand(null, 0, 1)
            assertEquals(Service.START_NOT_STICKY, result)
            assertTrue(shadowOf(service as Service).isStoppedBySelf)
        } finally { controller.destroy() }
    }

    @Test fun pausedSnapshotDoesNotRequestStickyRestart() {
        PlaybackSessionBridge.updateSnapshot(context, active.copy(isPlaying = false, isPaused = true))
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        try {
            val service = controller.get()
            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(Intent(PlaybackService.ACTION_SYNC), 0, 1))
        } finally {
            PlaybackSessionBridge.stopService(context)
            controller.destroy()
        }
    }

    @Test fun connectedRouteStillPromotesWhenTheTrackIsHidden() {
        PlaybackSessionBridge.updateSnapshot(context, active.copy(track = null, route = "Sending"))
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        try {
            val shadow = shadowOf(controller.get() as Service)
            assertEquals(PlaybackService.NOTIFICATION_ID, shadow.lastForegroundNotificationId)
            assertNotNull(requireNotNull(shadow.lastForegroundNotification).smallIcon)
            assertFalse(shadow.isStoppedBySelf)
        } finally {
            PlaybackSessionBridge.stopService(context)
            controller.destroy()
        }
    }

    @Test fun onlyAnActualTransientInterruptionCanResume() {
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        val service = controller.get()
        val audio = context.getSystemService(AudioManager::class.java)!!
        val calls = mutableListOf<String>()
        val transport = object : PlaybackSessionTransport {
            override fun onFocusLost() { calls += "lost" }
            override fun onPauseFromSession() { calls += "pause" }
            override fun onPlayFromSession() { calls += "resume" }
            override fun onSkipNextFromSession() {}
            override fun onSkipPreviousFromSession() {}
            override fun onSeekToFromSession(positionMs: Long) {}
            override fun onStopFromSession() {}
            override fun onAudioFocusDuck(duck: Boolean) {}
            override fun onBecomingNoisy() {}
        }
        PlaybackSessionBridge.registerTransport(transport)
        val rules = PlaybackAutoRules(pauseOnOtherMediaStart = false)
        PlaybackAutoRulesPrefs.save(context, rules)
        fun interrupt(loss: Int, call: Boolean = false): List<String> {
            calls.clear()
            PlaybackSessionBridge.updateSnapshot(context, active.copy(transportLocked = true, inRoom = true))
            if (call) audio.mode = AudioManager.MODE_IN_CALL
            service.audioFocusListener.onAudioFocusChange(loss)
            audio.mode = AudioManager.MODE_NORMAL
            PlaybackSessionBridge.updateSnapshot(context, active.copy(isPlaying = false, isPaused = true))
            service.audioFocusListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            return calls.toList()
        }
        try {
            assertEquals(listOf("lost"), interrupt(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
            assertEquals(listOf("lost"), interrupt(AudioManager.AUDIOFOCUS_LOSS))
            assertEquals(listOf("lost", "pause", "resume"), interrupt(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true))
            assertEquals(listOf("lost", "pause"), interrupt(AudioManager.AUDIOFOCUS_LOSS, true))
            PlaybackAutoRulesPrefs.save(context, rules.copy(pauseOnOtherMediaStart = true, resumeOnOtherMediaStop = false))
            assertEquals(listOf("lost", "pause"), interrupt(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        } finally {
            PlaybackSessionBridge.unregisterTransport(transport)
            PlaybackSessionBridge.stopService(context)
            controller.destroy()
        }
    }
}
