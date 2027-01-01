package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.Dazzhhh
import app.dazzit.player.core.dsp.DazzhhhLive
import app.dazzit.player.core.dsp.Dazzmosphere
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.EarProfile
import app.dazzit.player.core.dsp.HeadphoneRooms
import app.dazzit.player.core.dsp.TipSeal
import app.dazzit.player.data.ConfigJson
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.RustAudioEngineBridge
import app.dazzit.player.hardware.RustDspSnapshot
import app.dazzit.player.hardware.RustDspStage
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DazzhhhTest {
    private val room = Dazzmosphere(ears = EarProfile(seal = TipSeal.FOAM), compensation = Dazzhhh(true, 0.7f))
    private val rooms = HeadphoneRooms().withRoom("buds", room)
    private val format = AudioFormat(48000, 16, 2)
    private val facts = OutputFacts(
        7, OutputDeviceType.HEADSET, MixerBehavior.DEFAULT, format, false, VolumeMode.SOFTWARE, Verification.ASSUMED,
    )
    private val state = DazzitUiState(
        settings = UserSettings(headphoneRooms = rooms), activeOutputDeviceType = facts.deviceType,
        headphoneKey = "buds", rustFidelityActive = true, isPlaying = true, outputFacts = facts,
        activeTrack = LibraryTrack("id", "", "", "", LocalCodec.FLAC, format, 3000, 0),
    )

    @Test
    fun earFitAndSwitchRoundTripWithoutEnablingOtherOutputsOrOldBackups() {
        val saved = ConfigJson.decodeFromString<HeadphoneRooms>(ConfigJson.encodeToString(rooms))
        assertEquals(room, saved["buds"])
        assertFalse(saved["other"].compensation.enabled)
        val old = ConfigJson.decodeFromString<HeadphoneRooms>("""{"outputs":{"buds":{"enabled":true}}}""")
        assertTrue(old["buds"].enabled)
        assertFalse(old["buds"].compensation.enabled)
        assertEquals(TipSeal.SILICONE, old["buds"].ears.seal)
        assertEquals(0.6f, Dazzhhh(true, Float.NaN).clamped().strength)
    }

    @Test
    fun onlyActiveHeadphonePlaybackCanUseALiveSession() {
        assertEquals("buds", state.noiseRoute())
        assertFalse(DspChainComposer.nonEqActive(state.dspExtras()))
        val live = state.copy(noiseSession = DazzhhhLive("buds", null))
        assertTrue(DspChainComposer.nonEqActive(live.dspExtras()))
        listOf(
            live.copy(isPlaying = false), live.copy(outputFacts = null), live.copy(activeTrack = null),
            live.copy(rustFidelityActive = false), live.copy(casting = true), live.copy(headphoneKey = "other"),
            live.copy(settings = live.settings.copy(pureMode = true)), live.copy(eqAudition = live.eqPreset),
            live.copy(activeTrack = live.activeTrack!!.copy(codec = LocalCodec.DSF)),
            live.copy(outputFacts = facts.copy(deviceType = OutputDeviceType.SPEAKER)),
        ).forEach {
            assertNull(it.noiseRoute())
            assertNull(it.dspExtras().dazzhhh)
        }
    }

    @Test
    fun nativeEngineReceivesBothAttachAndDetach() {
        val off = RustDspSnapshot()
        val on = off.copy(dazzhhh = DazzhhhLive("buds", null))
        val changes = mutableListOf<RustDspStage>()
        RustAudioEngineBridge.syncRustDspDiff(on, off) { changes.add(it) }
        RustAudioEngineBridge.syncRustDspDiff(on, on) { changes.add(it) }
        RustAudioEngineBridge.syncRustDspDiff(off, on) { changes.add(it) }
        assertEquals(listOf(RustDspStage.DAZZHHH, RustDspStage.DAZZHHH), changes)
    }
}
