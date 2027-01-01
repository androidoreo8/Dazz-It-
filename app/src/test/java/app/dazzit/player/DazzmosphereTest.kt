package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.core.dsp.Dazzmosphere
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.EarProfile
import app.dazzit.player.core.dsp.HeadphoneRooms
import app.dazzit.player.data.ConfigJson
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.isPortableSetting
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DazzmosphereTest {
    private val room = Dazzmosphere(enabled = true, ears = EarProfile.candidates.last())
    private val saved = UserSettings(
        headphoneRooms = HeadphoneRooms().withRoom("a", room),
        crossfeed = CrossfeedLevel.STRONG,
    )
    private val state = DazzitUiState(
        settings = saved, headphoneKey = "a", activeOutputDeviceType = OutputDeviceType.USB_DAC,
        rustFidelityActive = true,
    )

    @Test
    fun headphoneChoiceSurvivesBackupAndSupersedesCrossfeedOnlyOnThatOutput() {
        assertFalse(isPortableSetting("dazzmosphere_json"))
        val json = ConfigJson.encodeToString(saved.headphoneRooms)
        assertEquals(room, ConfigJson.decodeFromString<HeadphoneRooms>(json)["a"])
        assertEquals(CrossfeedLevel.OFF, state.dspExtras().crossfeed)
        assertTrue(DspChainComposer.nonEqActive(state.dspExtras()))
        val other = state.copy(headphoneKey = "b").dspExtras()
        assertFalse(other.dazzmosphere.enabled)
        assertEquals(CrossfeedLevel.STRONG, other.crossfeed)
        val trial = state.copy(roomPreview = room.copy(ears = EarProfile.candidates.first()))
        assertEquals(EarProfile.candidates.first(), trial.dspExtras().dazzmosphere.ears)
        assertEquals(room, trial.settings.headphoneRooms["a"])
    }

    @Test
    fun bypassAndIncomingDsdOverrideEvenALivePreview() {
        val live = state.copy(roomPreview = room)
        val dsd = LibraryTrack("x", "", "", "", LocalCodec.DSF, AudioFormat(2_822_400, 1, 2), 0L, 0)
        assertFalse(live.dspExtras(saved, dsd).dazzmosphere.enabled)
        assertFalse(live.copy(casting = true).dspExtras().dazzmosphere.enabled)
        assertFalse(live.copy(rustFidelityActive = false).dspExtras().dazzmosphere.enabled)
        assertFalse(live.copy(settings = saved.copy(pureMode = true)).dspExtras().dazzmosphere.enabled)
        assertFalse(live.copy(eqAudition = live.eqPreset).dspExtras().dazzmosphere.enabled)
        val speaker = live.copy(activeOutputDeviceType = OutputDeviceType.SPEAKER).dspExtras()
        assertFalse(speaker.dazzmosphere.enabled)
        assertEquals(CrossfeedLevel.OFF, speaker.crossfeed)
    }
}
