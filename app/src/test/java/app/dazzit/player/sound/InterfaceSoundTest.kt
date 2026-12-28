package app.dazzit.player.sound

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.stream.cast.CastTarget
import app.dazzit.player.stream.cast.CastUiState
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.iconMorphScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterfaceSoundTest {
    private val idle = DazzitUiState()
    private val enabled = idle.copy(settings = idle.settings.copy(interfaceSoundsEnabled = true))
    private val format = AudioFormat(44_100, 16, 2)

    private fun blocked(
        state: DazzitUiState = enabled,
        cast: CastUiState = CastUiState(),
        peer: Boolean = false,
        direct: Boolean = false,
        usb: Boolean = false,
    ) = interfaceSoundsBlockedByOutput(state, cast.blocksUiSounds(), peer, direct, usb)

    @Test fun controlsHaveTheirOwnOptInAndRespectPlaybackMute() {
        assertFalse(idle.settings.interfaceSoundsEnabled)
        assertFalse(interfaceSoundAllowed(idle) { error("Disabled controls must skip route work") })
        assertTrue(interfaceSoundAllowed(enabled) { blocked() })
        val muted = enabled.copy(settings = enabled.settings.copy(muteUiSoundsWhilePlaying = true))
        assertTrue(interfaceSoundAllowed(muted) { false })
        assertFalse(interfaceSoundAllowed(muted.copy(isPlaying = true)) { false })
        assertFalse(interfaceSoundAllowed(enabled) { true })
    }

    @Test fun discoveryIsQuietlyIndependentOfConnectingAndCasting() {
        val google = CastTarget("google", "Living room")
        val upnp = CastTarget("upnp", "Office")
        assertFalse(blocked(cast = CastUiState(searching = true, googleDevices = listOf(google))))
        assertTrue(blocked(cast = CastUiState(connecting = google)))
        assertTrue(blocked(cast = CastUiState(target = google)))
        assertTrue(blocked(cast = CastUiState(target = upnp)))
    }

    @Test fun exclusiveFactsOverrideIdleOrLossyLabelsEvenWhenPaused() {
        val facts = OutputFacts(1, OutputDeviceType.USB_DAC, MixerBehavior.DEFAULT, format,
            false, VolumeMode.HARDWARE, Verification.VERIFIED)
        val paused = enabled.copy(playbackState = PlaybackState.Paused(1), outputFacts = facts)
        assertFalse(blocked(paused))
        assertTrue(blocked(paused.copy(outputStatus = OutputStatus.BIT_PERFECT)))
        for (grant in listOf(MixerBehavior.BIT_PERFECT, MixerBehavior.EXCLUSIVE_DIRECT)) {
            assertTrue(blocked(paused.copy(outputStatus = OutputStatus.LOSSY,
                outputFacts = facts.copy(mixerBehaviorGranted = grant))))
        }
    }

    @Test fun directOutputAndRouteChangesAreProtectedBeforeFactsArrive() {
        val exclusive = enabled.copy(settings = enabled.settings.copy(tierBUsbExclusiveEnabled = true))
        assertTrue(blocked(exclusive, usb = true))
        assertTrue(blocked(exclusive.copy(activeOutputDeviceType = OutputDeviceType.USB_DAC)))
        assertTrue(blocked(enabled.copy(usbLockedRateHz = 96_000)))
        assertTrue(blocked(enabled.copy(usbTakeoverEnabled = true)))
        assertTrue(blocked(enabled.copy(nativePrompt = true)))
        assertTrue(blocked(enabled.copy(playbackState = PlaybackState.RenegotiatingHardware(format))))
        assertTrue(blocked(enabled.copy(playbackState = PlaybackState.Buffering)))
        assertTrue(blocked(direct = true))
        val track = LibraryTrack("dsd", "Test", "", "", LocalCodec.DSF, format, 1000L, 0)
        assertTrue(blocked(enabled.copy(activeTrack = track,
            settings = enabled.settings.copy(dsdOutputMode = DsdOutputMode.NATIVE_RAW))))
        assertTrue(blocked(enabled.copy(activeTrack = track.copy(codec = LocalCodec.WAV, isReferenceTone = true))))
    }

    @Test fun peerSessionsStayProtectedBetweenTracks() {
        assertTrue(blocked(peer = true))
        assertTrue(blocked(enabled.copy(dacItSending = true)))
        assertTrue(blocked(enabled.copy(sendingTrack = "Connecting")))
        assertTrue(blocked(enabled.copy(receiverSnapshot = enabled.receiverSnapshot.copy(listening = true))))
    }

    @Test fun repeatedClicksDropWithoutDelayingTheNextRealAction() {
        val limiter = InterfaceSoundLimiter()
        assertTrue(limiter.tryAcquire(0L))
        assertFalse(limiter.tryAcquire(99L))
        assertTrue(limiter.tryAcquire(100L))
        assertTrue(toggleSound(true).rate > toggleSound(false).rate)
    }

    @Test fun pressingAnIconTakesPriorityAndReleaseRestoresItsSelectedSize() {
        assertEquals(1f, iconMorphScale(false, 1.08f, false), 0f)
        assertTrue(iconMorphScale(true, 1.08f, true) < 1f)
        assertEquals(1.08f, iconMorphScale(true, 1.08f, false), 0f)
    }
}
